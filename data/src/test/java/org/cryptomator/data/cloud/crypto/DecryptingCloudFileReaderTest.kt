package org.cryptomator.data.cloud.crypto

import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.api.CryptorProvider
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.EncryptingWritableByteChannel
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.repository.CloudFileReader
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.security.SecureRandom
import java.util.Random

class DecryptingCloudFileReaderTest {

	private val random = Random(1)
	private val cleartext = ByteArray(5 * WINDOW + 12_345).also(random::nextBytes)

	private class InMemory(var content: ByteArray) : CloudFileReader {

		var reads = 0
		var beforeReturn: () -> Unit = {}

		override val size: Long
			get() = content.size.toLong()

		override fun read(position: Long, length: Int): ByteArray {
			reads++
			return content.copyOfRange(position.toInt(), minOf(position + length, size).toInt()).also { beforeReturn() }
		}

		override fun close() {}
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `any range is what a full decryption gives`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		val inTest = DecryptingCloudFileReader(InMemory(encrypt(cryptor, cleartext))) { cryptor }

		assertEquals(cleartext.size.toLong(), inTest.size)
		val edges = listOf(0, 1, CHUNK - 1, CHUNK, WINDOW - 1, WINDOW, cleartext.size - 1, cleartext.size, cleartext.size + 5)
		val ranges = edges.flatMap { start -> listOf(0, 1, CHUNK, WINDOW + 1).map { start to it } } + List(300) { random.nextInt(cleartext.size) to random.nextInt(200_000) }
		ranges.forEach { (start, length) ->
			val end = minOf(start + length, cleartext.size)
			assertArrayEquals(if (start >= end) ByteArray(0) else cleartext.copyOfRange(start, end), inTest.read(start.toLong(), length), "$start+$length")
		}
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `files that end with a chunk or a window are read to their end`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		listOf(1, CHUNK, CHUNK + 1, WINDOW, 2 * WINDOW).forEach { size ->
			val content = cleartext.copyOf(size)
			assertArrayEquals(content, DecryptingCloudFileReader(InMemory(encrypt(cryptor, content))) { cryptor }.read(0, size + 1))
		}
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `reading on within a window doesn't ask the cloud again`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		val ciphertext = InMemory(encrypt(cryptor, cleartext))
		val inTest = DecryptingCloudFileReader(ciphertext) { cryptor }

		(0 until WINDOW step CHUNK).forEach { inTest.read(it.toLong(), CHUNK) }

		assertEquals(2, ciphertext.reads) // the header and the window
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `modified, exchanged and foreign chunks are rejected`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		val header = cryptor.fileHeaderCryptor().headerSize()
		val chunk = cryptor.fileContentCryptor().ciphertextChunkSize()
		val original = encrypt(cryptor, cleartext)
		val other = encrypt(cryptor, cleartext)
		val modified = original.copyOf().also { it[header + chunk + 100] = (it[header + chunk + 100] + 1).toByte() }
		val exchanged = original.copyOf().also { original.copyInto(it, header + chunk, header, header + chunk) }
		val foreign = original.copyOf().also { other.copyInto(it, header + chunk, header + chunk, header + 2 * chunk) }

		listOf(modified, exchanged, foreign).forEach { content ->
			val inTest = DecryptingCloudFileReader(InMemory(content)) { cryptor }
			repeat(2) { assertThrows<FatalBackendException> { inTest.read(CHUNK.toLong(), 10) } }
		}
		assertThrows<FatalBackendException> { DecryptingCloudFileReader(InMemory(original.copyOf().also { it[20] = (it[20] + 1).toByte() })) { cryptor } }
		assertThrows<FatalBackendException> { DecryptingCloudFileReader(InMemory(original.copyOf(header - 1))) { cryptor } }
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `nothing is read once the vault is locked, also not from memory or if it is locked during a read`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		var locked = false
		val ciphertext = InMemory(encrypt(cryptor, cleartext))
		val inTest = DecryptingCloudFileReader(ciphertext) { if (locked) throw MissingCryptorException() else cryptor }
		inTest.read(0, 10)

		ciphertext.beforeReturn = { locked = true }
		assertThrows<MissingCryptorException> { inTest.read(WINDOW.toLong(), 10) }
		assertThrows<MissingCryptorException> { inTest.read(0, 10) }
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `nothing is read once it is closed, also if it is closed during a read or the vault is unlocked again`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		val ciphertext = InMemory(encrypt(cryptor, cleartext))
		val inTest = DecryptingCloudFileReader(ciphertext) { cryptor }
		inTest.read(0, 10)

		ciphertext.beforeReturn = { inTest.close() }
		assertThrows<FatalBackendException> { inTest.read(WINDOW.toLong(), 10) }
		assertThrows<FatalBackendException> { inTest.read(0, 10) }
		inTest.close()
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun `a window that the cloud returns incomplete fails`(scheme: CryptorProvider.Scheme) {
		val cryptor = cryptor(scheme)
		val ciphertext = encrypt(cryptor, cleartext)
		val chunk = cryptor.fileContentCryptor().ciphertextChunkSize()
		val truncating = object : CloudFileReader by InMemory(ciphertext) {
			override fun read(position: Long, length: Int): ByteArray {
				return ciphertext.copyOfRange(position.toInt(), position.toInt() + if (length > chunk) chunk else length)
			}
		}

		assertThrows<FatalBackendException> { DecryptingCloudFileReader(truncating) { cryptor }.read(0, 10) }
	}

	private fun cryptor(scheme: CryptorProvider.Scheme): Cryptor {
		return CryptorProvider.forScheme(scheme).provide(Masterkey.generate(SecureRandom()), SecureRandom())
	}

	private fun encrypt(cryptor: Cryptor, content: ByteArray): ByteArray {
		val encrypted = ByteArrayOutputStream()
		EncryptingWritableByteChannel(Channels.newChannel(encrypted), cryptor).use { it.write(ByteBuffer.wrap(content)) }
		return encrypted.toByteArray().also { assertTrue(it.size > content.size) }
	}

	private companion object {

		const val CHUNK = 32 * 1024
		const val WINDOW = DecryptingCloudFileReader.CHUNKS_PER_WINDOW * CHUNK
	}
}
