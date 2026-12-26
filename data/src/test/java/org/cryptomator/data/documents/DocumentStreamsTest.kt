package org.cryptomator.data.documents

import android.os.CancellationSignal
import org.cryptomator.data.db.entities.DocumentMetadataEntity
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.VaultPath
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.PartialReadNotSupportedException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.repository.CloudFileReader
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedDeque

class DocumentStreamsTest {

	private val vault = Vault.aVault().withId(1L).withName("vault").withPath("/vault").withCloudType(CloudType.WEBDAV).withPosition(0).withUnlocked(true).build()
	private val path = VaultPath(vault, "film.mp4")
	private val metadata = DocumentMetadataEntity().apply {
		id = 1
		vaultId = 1
		path = "film.mp4"
		name = "film.mp4"
		mimeType = "video/mp4"
		size = DocumentStreams.MIN_SIZE
		lastModified = 1_000
	}
	private val metadataCache: DocumentMetadataCache = mock()
	private val contentCache: DocumentContentCache = mock()
	private val scheduler = CloudTaskScheduler({ it.run() }, { it.run() }, { it.run() })
	private val namedFile: CloudFile = mock()
	private val cloudFile: CloudFile = mock()
	private val reader: CloudFileReader = mock()
	private val contentRepository: CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> = mock()
	private val inTest = DocumentStreams(metadataCache, contentCache, scheduler, contentRepository)

	init {
		whenever(metadataCache.requireCachedDocument(path)).thenReturn(metadata)
		doReturn({ path }).whenever(metadataCache).readFromCloud(path)
		whenever(metadataCache.parentFolder(path)).thenReturn(mock())
		whenever(contentRepository.file(any(), any())).thenReturn(namedFile)
		whenever(contentRepository.metadata(namedFile)).thenReturn(cloudFile)
		whenever(contentRepository.openReader(cloudFile)).thenReturn(reader)
	}

	@Test
	fun `a video that isn't there locally is streamed`() {
		whenever(reader.read(5, 2)).thenReturn(byteArrayOf(1, 2))

		val stream = requireNotNull(inTest.open(path))
		assertArrayEquals(byteArrayOf(1, 2), stream.read(5, 2))
		stream.close()

		verify(reader).close()
	}

	@Test
	fun `other, small, changed and edited files aren't streamed`() {
		metadata.mimeType = "application/pdf"
		assertNull(inTest.open(path))
		metadata.mimeType = "audio/flac"
		metadata.size = DocumentStreams.MIN_SIZE - 1
		assertNull(inTest.open(path))
		metadata.size = null
		assertNull(inTest.open(path))
		metadata.size = DocumentStreams.MIN_SIZE
		metadata.status = DocumentMetadataEntity.STATUS_UPLOADING
		assertNull(inTest.open(path))
		metadata.status = DocumentMetadataEntity.STATUS_SYNCED
		whenever(contentCache.isPinned(path)).thenReturn(true)
		assertNull(inTest.open(path))

		verify(contentRepository, never()).openReader(any())
	}

	@Test
	fun `a current copy is used instead`() {
		val copy = File("copy")
		whenever(contentCache.currentCopy(path, metadata)).thenReturn(copy)

		assertNull(inTest.open(path))

		verify(contentCache).release(copy)
		verify(contentRepository, never()).openReader(any())
	}

	@Test
	fun `a file in a cloud that only reads whole files isn't streamed`() {
		whenever(contentRepository.openReader(cloudFile)).thenAnswer { throw PartialReadNotSupportedException("no ranges") }

		assertNull(inTest.open(path))
	}

	@Test
	fun `a file whose server rejects range requests isn't streamed`() {
		whenever(contentRepository.openReader(cloudFile)).thenThrow(FatalBackendException("Response code isn't 206: 501"))

		assertNull(inTest.open(path))
	}

	@Test
	fun `without a connection, or if the file is gone, opening fails`() {
		whenever(contentRepository.openReader(cloudFile)).thenAnswer { throw NetworkConnectionException() }
		assertThrows<NetworkConnectionException> { inTest.open(path) }

		whenever(contentRepository.metadata(namedFile)).thenReturn(null)
		assertThrows<FileNotFoundException> { inTest.open(path) }
	}

	@Test
	fun `whether a file is streamed is decided without asking the cloud`() {
		metadata.mimeType = "application/pdf"

		inTest.open(path)

		verify(metadataCache, never()).requireCurrentDocument(any())
	}

	@Test
	fun `locking a vault closes its streams`() {
		var locked = false
		scheduler.isLocked = { locked }
		inTest.open(path)

		inTest.closeLocked()
		verify(reader, never()).close()

		locked = true
		inTest.closeLocked()
		verify(reader).close()
	}

	@Test
	fun `a stream of a vault that is locked while it is opened is closed`() {
		var locked = false
		scheduler.isLocked = { locked }
		whenever(contentRepository.openReader(cloudFile)).thenAnswer { locked = true; reader }

		assertThrows<MissingCryptorException> { inTest.open(path) }

		verify(reader).close()
	}

	@Test
	fun `only a limited number of streams is open at once`() {
		val streams = List(DocumentStreams.MAX_STREAMS) { inTest.open(path) }
		assertNull(inTest.open(path))

		streams.first()!!.close()
		assertNotNull(inTest.open(path))
	}

	@Test
	fun `streams being opened count, also after they were canceled, until they are closed`() {
		val pending = ConcurrentLinkedDeque<Runnable>()
		val inTest = DocumentStreams(metadataCache, contentCache, CloudTaskScheduler({ pending.add(it) }, { it.run() }, { it.run() }), contentRepository)
		repeat(DocumentStreams.MAX_STREAMS) {
			// canceled as soon as someone waits for it
			val signal: CancellationSignal = mock()
			doAnswer { it.getArgument<CancellationSignal.OnCancelListener?>(0)?.onCancel() }.whenever(signal).setOnCancelListener(any())
			assertThrows<CancellationException> { inTest.open(path, signal) }
		}
		assertNull(inTest.open(path))

		while (pending.isNotEmpty()) {
			pending.removeFirst().run()
		}
		verify(reader, times(DocumentStreams.MAX_STREAMS)).close()

		val opening = CompletableFuture.supplyAsync { inTest.open(path) }
		while (!opening.isDone) {
			pending.pollFirst()?.run()
		}
		assertNotNull(opening.get())
	}

	@Test
	fun `a stream that failed to open or is closed twice frees its place once`() {
		whenever(contentRepository.openReader(cloudFile)).thenThrow(FatalBackendException("failed"))
		repeat(DocumentStreams.MAX_STREAMS + 1) { inTest.open(path) }

		doReturn(reader).whenever(contentRepository).openReader(cloudFile)
		inTest.open(path)!!.run { close(); close() }
		repeat(DocumentStreams.MAX_STREAMS) { assertNotNull(inTest.open(path)) }
		assertNull(inTest.open(path))
	}
}
