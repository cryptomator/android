package org.cryptomator.presentation.presenter

import android.content.ContentResolver
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.cryptomator.domain.exception.IllegalFileNameException
import org.cryptomator.domain.usecases.cloud.DataSource
import org.cryptomator.domain.usecases.cloud.FolderUploadSource
import org.cryptomator.domain.usecases.cloud.FolderUploadSource.Entry
import org.cryptomator.presentation.util.FileNameValidator
import java.io.IOException

/**
 * Uses the temporary read grant from ACTION_OPEN_DOCUMENT_TREE. A failed or still loading listing must not
 * be mistaken for an empty folder.
 */
internal class DocumentTreeUploadSource(private val resolver: ContentResolver, private val tree: Uri) : FolderUploadSource {

	private val signal = CancellationSignal()

	override fun root(): Entry {
		val id = DocumentsContract.getTreeDocumentId(tree)
		return query(document(id)).singleOrNull()?.takeIf { it.id == id && it.isFolder } ?: throw IOException()
	}

	override fun children(folderId: String): List<Entry> {
		return query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId))
	}

	private fun query(uri: Uri): List<Entry> {
		val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
		val cursor = resolver.query(uri, columns, null, null, null, signal) ?: throw IOException()
		return cursor.use {
			if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || it.extras.containsKey(DocumentsContract.EXTRA_ERROR)) {
				throw IOException()
			}
			val id = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
			val name = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
			val type = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
			val entries = mutableListOf<Entry>()
			while (it.moveToNext()) {
				signal.throwIfCanceled()
				val displayName = it.getString(name) ?: throw IOException()
				if (FileNameValidator.isInvalidName(displayName)) {
					throw IllegalFileNameException()
				}
				val mimeType = it.getString(type) ?: throw IOException()
				entries.add(Entry(it.getString(id) ?: throw IOException(), displayName, mimeType == Document.MIME_TYPE_DIR))
			}
			entries
		}
	}

	private fun document(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

	override fun data(fileId: String): DataSource = UriBasedDataSource.from(document(fileId))

	override fun cancel() = signal.cancel()
}
