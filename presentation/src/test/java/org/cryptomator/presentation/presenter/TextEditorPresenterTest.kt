package org.cryptomator.presentation.presenter

import android.net.Uri
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.ui.activity.view.TextEditorView
import org.cryptomator.util.file.FileCacheUtils
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException

class TextEditorPresenterTest {

	private val tmpFile: Uri = mock()
	private val fileCacheUtils: FileCacheUtils = mock()
	private val uploadFilesUseCase: UploadFilesUseCase = mock()
	private val uploads = mutableListOf<ResultHandler<List<CloudFile>>>()
	private val view: TextEditorView = mock { on { textFileContent } doReturn "changed" }

	init {
		val tmpFileBuilder: FileCacheUtils.TmpFileBuilder = mock()
		whenever(fileCacheUtils.tmpFile()).thenReturn(tmpFileBuilder)
		whenever(tmpFileBuilder.withContent(anyOrNull())).thenReturn(tmpFileBuilder)
		whenever(tmpFileBuilder.create()).thenReturn(tmpFile)
		val upload: UploadFilesUseCase.Launcher = mock()
		whenever(uploadFilesUseCase.withParent(any())).thenReturn(upload)
		whenever(upload.andFiles(any())).thenReturn(upload)
		doAnswer { uploads.add(it.getArgument(0)) }.whenever(upload).run(any())
	}

	private val inTest = TextEditorPresenter(fileCacheUtils, mock(), uploadFilesUseCase, mock()).also {
		val folder: CloudFolder = mock()
		val parent: CloudFolderModel = mock { on { toCloudNode() } doReturn folder }
		val textFile: CloudFileModel = mock {
			on { name } doReturn "note.txt"
			on { this.parent } doReturn parent
		}
		it.view = view
		it.setTextFile(textFile)
	}

	@Test
	fun `the temporary file holding the text is kept while the text is saved`() {
		inTest.saveChanges()

		verify(fileCacheUtils, never()).deleteTmpFile(any())
	}

	@Test
	fun `the temporary file holding the text is deleted once the text is saved`() {
		inTest.saveChanges()
		uploads.single().onSuccess(emptyList())
		uploads.single().onFinished()

		verify(fileCacheUtils).deleteTmpFile(tmpFile)
	}

	@Test
	fun `the temporary file holding the text is deleted when saving the text failed`() {
		inTest.saveChanges()
		uploads.single().onError(IOException())
		uploads.single().onFinished()

		verify(fileCacheUtils).deleteTmpFile(tmpFile)
	}
}
