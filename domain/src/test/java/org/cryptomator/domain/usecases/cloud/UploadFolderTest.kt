package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.VaultPath
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.IllegalFileNameException
import org.cryptomator.domain.repository.VaultDocumentChange
import org.cryptomator.domain.repository.VaultDocumentChangeResult
import org.cryptomator.domain.repository.VaultDocumentImport
import org.cryptomator.domain.repository.VaultDocumentRepository
import org.cryptomator.domain.usecases.cloud.FolderUploadSource.Entry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.io.IOException

class UploadFolderTest {

	private val parent: CloudFolder = mock()
	private val target = VaultPath(Vault.aVault().withId(1L).withName("vault").withPath("/vault").withCloudType(CloudType.LOCAL).withPosition(0).build(), "target")
	private val repository: VaultDocumentRepository = mock()
	private val source: FolderUploadSource = mock()
	private val upload = UploadFolder(repository, parent, source)
	private val root = Entry("root", "Photos", true)

	@Test
	fun `keeps empty folders and files of the same name in different folders under the actual created path`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("sub", "Albums", true), Entry("1", "photo.jpg", false)))
		whenever(source.children("sub")).thenReturn(listOf(Entry("empty", "Empty", true), Entry("2", "photo.jpg", false)))
		whenever(source.children("empty")).thenReturn(emptyList())
		whenever(repository.currentPathOf(parent)).thenReturn(target)
		val actual = target.resolve("Photos (1234)")
		val sub = actual.resolve("Albums")
		createFolder(target, "Photos", actual)
		createFolder(actual, "Albums", sub)
		createFolder(sub, "Empty", sub.resolve("Empty"))
		val first = importFile(actual, "1")
		val second = importFile(sub, "2")

		val progress = mutableListOf<Int>()
		upload.execute { progress.add(it.asPercentage()) }

		verify(first).await()
		verify(second).await()
		verify(repository).createFolder(sub, "Empty", false)
		assertEquals(listOf(0, 20, 40, 60, 80, 100), progress)
	}

	@Test
	fun `an empty root is created and progress reaches completion`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(emptyList())
		whenever(repository.currentPathOf(parent)).thenReturn(target)
		createFolder(target, "Photos", target.resolve("Photos"))

		val progress = mutableListOf<Int>()
		upload.execute { progress.add(it.asPercentage()) }

		verify(repository).createFolder(target, "Photos", false)
		verify(source, never()).data(any())
		assertEquals(listOf(0, 100), progress)
	}

	@Test
	fun `cancelling at the first progress event leaves the destination untouched`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(emptyList())
		whenever(repository.currentPathOf(parent)).thenReturn(target)

		assertThrows<CancellationException> { upload.execute { upload.onCancel() } }

		verify(source).cancel()
		verify(repository, never()).createFolder(any(), any(), any())
	}

	@Test
	fun `a conflicting root is never merged or replaced`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("1", "photo.jpg", false)))
		whenever(repository.currentPathOf(parent)).thenReturn(target)
		whenever(repository.createFolder(target, "Photos", false)).thenThrow(CloudNodeAlreadyExistsException("Photos"))

		assertThrows<CloudNodeAlreadyExistsException> { upload.execute {} }
		verify(source, never()).data(any())
	}

	@ParameterizedTest
	@ValueSource(strings = ["", "  ", ".", "..", "a/b", "a\\b", "a\u0000b"])
	fun `rejects unsafe path elements before writing`(name: String) {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("file", name, false)))

		assertThrows<IllegalFileNameException> { upload.execute {} }
		verifyNoInteractions(repository)
	}

	@Test
	fun `a cycle cannot create an endless import`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(root))

		assertThrows<IllegalFileNameException> { upload.execute {} }
		verifyNoInteractions(repository)
	}

	@Test
	fun `does not silently lose a file when a provider returns duplicate names`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("1", "a", true), Entry("2", "a", false)))

		assertThrows<CloudNodeAlreadyExistsException> { upload.execute {} }
		verifyNoInteractions(repository)
	}

	@Test
	fun `an incomplete listing leaves no partial destination`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("sub", "Albums", true)))
		whenever(source.children("sub")).thenAnswer { throw IOException() }

		assertThrows<IOException> { upload.execute {} }
		verifyNoInteractions(repository)
	}

	@Test
	fun `cancelling while uploading stops the current import and does not open the next file`() {
		whenever(source.root()).thenReturn(root)
		whenever(source.children("root")).thenReturn(listOf(Entry("1", "photo.jpg", false), Entry("2", "other.jpg", false)))
		whenever(repository.currentPathOf(parent)).thenReturn(target)
		val created = target.resolve("Photos")
		createFolder(target, "Photos", created)
		val first = importFile(created, "1")
		whenever(first.await()).thenAnswer {
			upload.onCancel()
			throw CancellationException()
		}

		assertThrows<CancellationException> { upload.execute {} }
		verify(first).cancel()
		verify(source).cancel()
		verify(source, never()).data("2")
	}

	private fun createFolder(parent: VaultPath, name: String, actual: VaultPath) {
		val change: VaultDocumentChange<CloudFolder> = mock()
		val result = VaultDocumentChangeResult<CloudFolder>(actual, mock())
		whenever(change.await()).thenReturn(result)
		whenever(repository.createFolder(parent, name, false)).thenReturn(change)
	}

	private fun importFile(parent: VaultPath, id: String): VaultDocumentImport {
		val change: VaultDocumentImport = mock()
		val data: DataSource = mock()
		val result = VaultDocumentChangeResult<CloudFile>(parent.resolve("photo.jpg"), mock())
		whenever(source.data(id)).thenReturn(data)
		whenever(change.await()).thenReturn(result)
		whenever(repository.importFile(eq(parent), eq("photo.jpg"), any(), eq(false), eq(false), eq(false), any())).thenReturn(change)
		return change
	}
}
