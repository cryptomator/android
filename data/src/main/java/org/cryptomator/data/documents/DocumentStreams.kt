package org.cryptomator.data.documents

import android.os.CancellationSignal
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.Vault
import org.cryptomator.domain.VaultPath
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.exception.PartialReadNotSupportedException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.repository.CloudFileReader
import org.cryptomator.util.named
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import timber.log.Timber

private val LOG = Timber.named("DocumentStreams")

/**
 * Reads audio and video files of vaults in the cloud part by part, so that they can be played without being downloaded
 * first. Nothing of them is stored, neither encrypted nor decrypted. The streams of a vault end when it is locked.
 */
class DocumentStreams(
	private val metadataCache: DocumentMetadataCache,
	private val contentCache: DocumentContentCache,
	private val scheduler: CloudTaskScheduler,
	private val contentRepository: CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>
) {

	private val streams: MutableSet<Stream> = ConcurrentHashMap.newKeySet()

	/**
	 * One for each stream that is open or being opened, also if whoever asked for it no longer waits.
	 */
	private val slots = Semaphore(MAX_STREAMS)

	private inner class Stream(val vault: Vault, private val reader: CloudFileReader) : CloudFileReader by reader {

		override fun close() {
			if (streams.remove(this)) {
				slots.release()
			}
			reader.close()
		}
	}

	/**
	 * Opens the version of [path] that is in the cloud. The caller closes it.
	 *
	 * @return null if the file has to be opened from its local copy instead: because it has a current one or one with
	 * changes, because it is small or neither audio nor video, or because its cloud can't or won't read parts of it
	 */
	fun open(path: VaultPath, signal: CancellationSignal? = null): CloudFileReader? {
		val metadata = metadataCache.requireCachedDocument(path)
		val size = metadata.size
		if (!metadata.isAudioOrVideo || metadata.isUploading || size == null || size < MIN_SIZE || contentCache.isPinned(path)) {
			return null
		}
		contentCache.currentCopy(path, metadata)?.let {
			contentCache.release(it)
			return null
		}
		val inCloud = metadataCache.readFromCloud(path)
		if (!slots.tryAcquire()) {
			LOG.w("Too many streams are open, downloading instead")
			return null
		}
		val opening = scheduler.read(path) {
			val cloudPath = inCloud()
			// looked up, since the content of a file with a shortened name is elsewhere
			val cloudFile = contentRepository.metadata(contentRepository.file(metadataCache.parentFolder(cloudPath), cloudPath.name)) ?: throw FileNotFoundException("${metadataCache.logId(path)} is gone from the cloud")
			Stream(path.vault, contentRepository.openReader(cloudFile)).also(streams::add)
		}
		opening.whenComplete { _, e ->
			if (e != null) {
				slots.release()
			}
		}
		val stream = try {
			opening.await(signal)
		} catch (e: PartialReadNotSupportedException) {
			LOG.i("Not streaming: ${e.message}")
			return null
		} catch (e: FatalBackendException) {
			// e.g. a server that rejects range requests; if there is more to it, the download fails, too
			LOG.w(e, "Streaming isn't possible, downloading instead")
			return null
		} catch (e: Exception) {
			// canceled while it was being opened
			opening.whenComplete { stream, _ -> stream?.close() }
			throw e
		}
		// it may have been locked before the stream was known to closeLocked
		if (scheduler.isLocked(path.vault)) {
			stream.close()
			throw MissingCryptorException()
		}
		return stream
	}

	/**
	 * Called whenever a vault was locked. Reading a stream of a locked vault fails anyway; this wipes what is left of it.
	 */
	fun closeLocked() {
		streams.filter { scheduler.isLocked(it.vault) }.forEach(Stream::close)
	}

	companion object {

		/**
		 * Smaller files are downloaded, which takes little longer and keeps them for later.
		 */
		const val MIN_SIZE = 4L * 1024 * 1024

		/**
		 * Limits the memory that other apps can make the app use.
		 */
		const val MAX_STREAMS = 8
	}
}
