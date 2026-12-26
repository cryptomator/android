package org.cryptomator.presentation.docprovider

import android.os.ProxyFileDescriptorCallback
import android.system.ErrnoException
import android.system.OsConstants
import org.cryptomator.domain.repository.CloudFileReader
import org.cryptomator.util.named
import timber.log.Timber

private val LOG = Timber.named("StreamCallback")

/**
 * Answers the reads of another app from [reader]. A read that fails for any reason, e.g. since the vault was locked or
 * the file has changed, is an I/O error for the app, never the end of the file. [used] is called after each read that
 * succeeds, and [released] once the app has closed the file.
 */
internal class StreamCallback(private val reader: CloudFileReader, private val used: () -> Unit, private val released: () -> Unit) : ProxyFileDescriptorCallback() {

	override fun onGetSize(): Long {
		return reader.size
	}

	@Throws(ErrnoException::class)
	override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
		try {
			val bytes = reader.read(offset, size)
			used()
			bytes.copyInto(data)
			bytes.fill(0)
			return bytes.size
		} catch (e: Exception) {
			LOG.e(e, "Reading a stream failed")
			throw ErrnoException("read", OsConstants.EIO, e)
		}
	}

	override fun onRelease() {
		try {
			reader.close()
		} finally {
			released()
		}
	}
}
