package org.cryptomator.domain.usecases.cloud

/**
 * A read-only tree selected for a single upload. IDs are opaque and only meaningful within this tree.
 */
interface FolderUploadSource {

	class Entry(val id: String, val name: String, val isFolder: Boolean)

	fun root(): Entry
	fun children(folderId: String): List<Entry>
	fun data(fileId: String): DataSource
	fun cancel()
}
