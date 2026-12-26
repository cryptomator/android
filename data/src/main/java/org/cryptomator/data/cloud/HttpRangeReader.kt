package org.cryptomator.data.cloud

import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.PartialReadNotSupportedException
import org.cryptomator.domain.repository.CloudFileReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import okhttp3.Headers

private const val ATTEMPTS = 2

/**
 * Reads a file with HTTP range requests. A server may ignore the range, answer with another one or serve a file that has
 * changed meanwhile, so a response is only used if it says that it is exactly the requested range of the version that was
 * read first, and if it is complete. A range whose transfer breaks off is requested once more.
 *
 * [request] requests the bytes from the first to the last position, both inclusive.
 */
internal class HttpRangeReader(private val request: (first: Long, last: Long) -> Response) : CloudFileReader {

	class Response(val headers: Headers, val body: InputStream) : Closeable by body

	private class Version(val tag: String, val size: Long)

	@Volatile
	private var version: Version? = null

	override val size: Long
		get() = checkNotNull(version) { "Nothing was read yet" }.size

	@Throws(BackendException::class)
	override fun read(position: Long, length: Int): ByteArray {
		require(position >= 0 && length > 0)
		var attempt = 1
		while (true) {
			try {
				return request(position, position + length - 1).use { readRange(it, position, length) }
			} catch (e: Exception) {
				if (e !is IOException && e.cause !is IOException) {
					throw e
				}
				if (attempt++ == ATTEMPTS) {
					throw if (e is IOException) FatalBackendException(e) else e
				}
			}
		}
	}

	private fun readRange(response: Response, position: Long, length: Int): ByteArray {
		val (first, last, size) = contentRange(response.headers)
		val version = pinned(Version(versionTag(response.headers), size))
		val expected = minOf(length.toLong(), version.size - position).toInt()
		if (first != position || last != position + expected - 1) {
			throw FatalBackendException("Requested $length bytes from $position, but got $first-$last/$size")
		}
		val bytes = ByteArray(expected)
		var read = 0
		while (read < expected) {
			val count = response.body.read(bytes, read, expected - read)
			if (count == -1) {
				throw IOException("Response ended after $read of $expected bytes")
			}
			read += count
		}
		return bytes
	}

	private fun contentRange(headers: Headers): Triple<Long, Long, Long> {
		if (headers["Content-Encoding"].let { it != null && !it.equals("identity", ignoreCase = true) }) {
			throw PartialReadNotSupportedException("The range is of encoded content")
		}
		val numbers = headers["Content-Range"]?.let(CONTENT_RANGE::matchEntire)?.groupValues?.drop(1)?.map { it.toLongOrNull() }
		if (numbers == null || null in numbers) {
			throw PartialReadNotSupportedException("The response is no range of known size")
		}
		return Triple(numbers[0]!!, numbers[1]!!, numbers[2]!!)
	}

	/**
	 * A weak ETag gets strong once the file is no longer brand-new, e.g. in Apache, so the two aren't told apart.
	 */
	private fun versionTag(headers: Headers): String {
		return headers["ETag"]?.removePrefix("W/") ?: headers["Last-Modified"] ?: throw PartialReadNotSupportedException("The response has no version")
	}

	@Synchronized
	private fun pinned(current: Version): Version {
		val pinned = version ?: current.also { version = it }
		if (pinned.tag != current.tag || pinned.size != current.size) {
			throw FatalBackendException("The file has changed since it was opened")
		}
		return pinned
	}

	override fun close() {
		// each request is closed once it was read
	}

	private companion object {

		val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)
	}
}
