package org.cryptomator.domain.repository

import org.cryptomator.domain.exception.BackendException
import java.io.Closeable

/**
 * Reads parts of a file in a cloud. All of them are from the version of the file that was read first: once the file has
 * changed, reading fails, so that parts of different versions are never mixed up.
 */
interface CloudFileReader : Closeable {

	/**
	 * The size of the file in bytes. Only known once something was read, unless the implementation says otherwise.
	 */
	val size: Long

	/**
	 * @return exactly [length] bytes from [position], or fewer only if the file ends before
	 * @throws org.cryptomator.domain.exception.PartialReadNotSupportedException If the cloud can't read parts of the file
	 */
	@Throws(BackendException::class)
	fun read(position: Long, length: Int): ByteArray
}
