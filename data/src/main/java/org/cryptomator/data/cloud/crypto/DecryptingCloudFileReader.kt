package org.cryptomator.data.cloud.crypto

import org.cryptomator.cryptolib.api.CryptoException
import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.api.FileHeader
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.repository.CloudFileReader
import java.io.IOException
import java.nio.ByteBuffer
import java.util.function.Supplier
import javax.security.auth.Destroyable

/**
 * Decrypts the parts of a file that are read. Each chunk is authenticated, which also covers its position and the file it
 * belongs to. That doesn't cover whether a chunk is outdated, so [ciphertext] has to stick to one version of the file.
 *
 * The ciphertext is read in windows of [CHUNKS_PER_WINDOW] chunks, of which the latest are kept decrypted, in memory only.
 * [cryptor] is asked for before every read, also if the window is there, so that nothing is read once the vault is locked:
 * the header alone would be enough to go on decrypting. [close] wipes the header and the windows. It doesn't wait for a
 * window that is being read from the cloud, which isn't decrypted any more then.
 */
internal class DecryptingCloudFileReader @Throws(BackendException::class) constructor(private val ciphertext: CloudFileReader, private val cryptor: Supplier<Cryptor>) : CloudFileReader {

	private val headerSize = cryptor.get().fileHeaderCryptor().headerSize()
	private val cleartextChunkSize = cryptor.get().fileContentCryptor().cleartextChunkSize()
	private val ciphertextChunkSize = cryptor.get().fileContentCryptor().ciphertextChunkSize()
	private val windowSize = CHUNKS_PER_WINDOW * cleartextChunkSize
	private val header: FileHeader
	override val size: Long

	/**
	 * The decrypted windows by index, the least recently used first; guarded by this, like [closed].
	 */
	private val windows = LinkedHashMap<Long, ByteArray>(MAX_WINDOWS, 0.75f, true)
	private var closed = false

	init {
		val encryptedHeader = ciphertext.read(0, headerSize)
		if (encryptedHeader.size != headerSize) {
			throw FatalBackendException("The file is too short for a header")
		}
		size = decrypting { cryptor.get().fileContentCryptor().cleartextSize(ciphertext.size - headerSize) }
		// last, since nobody would wipe it if anything after it failed
		header = decrypting { cryptor.get().fileHeaderCryptor().decryptHeader(ByteBuffer.wrap(encryptedHeader)) }
	}

	@Throws(BackendException::class)
	override fun read(position: Long, length: Int): ByteArray {
		require(position >= 0 && length >= 0)
		val result = ByteArray(minOf(length.toLong(), maxOf(size - position, 0)).toInt())
		var copied = 0
		while (copied < result.size) {
			val index = (position + copied) / windowSize
			val offset = ((position + copied) % windowSize).toInt()
			if (copyFromWindow(index, offset, result, copied)) {
				copied += minOf(windowSize - offset, result.size - copied)
			} else {
				decryptWindow(index, readWindow(index))
			}
		}
		return result
	}

	@Synchronized
	private fun copyFromWindow(index: Long, offset: Int, target: ByteArray, targetOffset: Int): Boolean {
		requireOpen()
		val window = windows[index] ?: return false
		window.copyInto(target, targetOffset, offset, offset + minOf(windowSize - offset, target.size - targetOffset))
		return true
	}

	private fun readWindow(index: Long): ByteArray {
		val windowCiphertextSize = CHUNKS_PER_WINDOW * ciphertextChunkSize
		val start = headerSize + index * windowCiphertextSize
		val encrypted = ciphertext.read(start, windowCiphertextSize)
		if (encrypted.size.toLong() != minOf(windowCiphertextSize.toLong(), ciphertext.size - start)) {
			throw FatalBackendException("Window $index is incomplete")
		}
		return encrypted
	}

	@Synchronized
	private fun decryptWindow(index: Long, encrypted: ByteArray) {
		val contentCryptor = requireOpen().fileContentCryptor()
		val window = ByteArray(windowSize)
		try {
			decrypting {
				for (chunk in 0..(encrypted.size - 1) / ciphertextChunkSize) {
					val start = chunk * ciphertextChunkSize
					// slices, since the cryptors expect a chunk to begin at position 0
					val source = ByteBuffer.wrap(encrypted, start, minOf(ciphertextChunkSize, encrypted.size - start)).slice()
					val target = ByteBuffer.wrap(window, chunk * cleartextChunkSize, cleartextChunkSize).slice()
					contentCryptor.decryptChunk(source, target, index * CHUNKS_PER_WINDOW + chunk, header, true)
				}
			}
		} catch (e: Exception) {
			window.fill(0)
			throw e
		}
		windows[index] = window
		if (windows.size > MAX_WINDOWS) {
			windows.remove(windows.keys.first())?.fill(0)
		}
	}

	private fun requireOpen(): Cryptor {
		if (closed) {
			throw FatalBackendException("The reader is closed")
		}
		return cryptor.get()
	}

	private inline fun <T> decrypting(block: () -> T): T {
		try {
			return block()
		} catch (e: CryptoException) {
			throw FatalBackendException(e)
		} catch (e: IllegalArgumentException) {
			// e.g. a size no encrypted file has
			throw FatalBackendException(e)
		}
	}

	@Throws(IOException::class)
	override fun close() {
		synchronized(this) {
			closed = true
			windows.values.forEach { it.fill(0) }
			windows.clear()
			(header as? Destroyable)?.destroy()
		}
		ciphertext.close()
	}

	companion object {

		/**
		 * With chunks of 32 KiB, a window is 1 MiB.
		 */
		const val CHUNKS_PER_WINDOW = 32

		/**
		 * Players read audio and video from different places, and the index from the start or the end of the file.
		 */
		const val MAX_WINDOWS = 4
	}
}
