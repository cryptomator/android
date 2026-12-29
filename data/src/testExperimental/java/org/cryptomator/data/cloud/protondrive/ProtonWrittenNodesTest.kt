package org.cryptomator.data.cloud.protondrive

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import java.util.Date

class ProtonWrittenNodesTest {

	private val modified = Date(1_700_000_000_123L)

	@Test
	fun testUploadedFileIsInItsParentWithTheNewRevision() {
		val parent = ProtonNodeInfo("parentUid", "grandParentUid", "parent", true, null, null, null, false, "parentScope")

		val info = ProtonWrittenNodes.uploaded(parent, "file", 42L, modified, "fileUid", "revisionUid")

		assertThat(info.uid, `is`("fileUid"))
		assertThat(info.parentUid, `is`("parentUid"))
		assertThat(info.name, `is`("file"))
		assertThat(info.isFolder, `is`(false))
		assertThat(info.size, `is`(42L))
		assertThat(info.modified, `is`(modified))
		assertThat(info.activeRevisionUid, `is`("revisionUid"))
		assertThat(info.isTrashed, `is`(false))
		assertThat(info.eventScopeId, `is`("parentScope"))
	}

	@Test
	fun testUploadedFileWithoutParentScopeHasNone() {
		val parent = ProtonNodeInfo("parentUid", null, "", true, null, null, null, false, null)

		val info = ProtonWrittenNodes.uploaded(parent, "file", 0L, modified, "fileUid", "revisionUid")

		assertThat(info.eventScopeId, `is`(nullValue()))
	}

	@Test
	fun testRevisionReplacesSizeModificationTimeAndRevisionOnly() {
		val file = ProtonNodeInfo("fileUid", "parentUid", "file", false, 3L, Date(0L), "oldRevision", false, "scope")

		val info = ProtonWrittenNodes.revisionUploaded(file, 42L, modified, "newRevision")

		assertThat(info.uid, `is`("fileUid"))
		assertThat(info.parentUid, `is`("parentUid"))
		assertThat(info.name, `is`("file"))
		assertThat(info.isFolder, `is`(false))
		assertThat(info.size, `is`(42L))
		assertThat(info.modified, `is`(modified))
		assertThat(info.activeRevisionUid, `is`("newRevision"))
		assertThat(info.isTrashed, `is`(false))
		assertThat(info.eventScopeId, `is`("scope"))
	}

	@Test
	fun testMovedFileKeepsItsContent() {
		val file = ProtonNodeInfo("fileUid", "oldParentUid", "old", false, 3L, modified, "revision", false, "scope")

		val info = ProtonWrittenNodes.moved(file, "newParentUid", "new")

		assertThat(info.uid, `is`("fileUid"))
		assertThat(info.parentUid, `is`("newParentUid"))
		assertThat(info.name, `is`("new"))
		assertThat(info.isFolder, `is`(false))
		assertThat(info.size, `is`(3L))
		assertThat(info.modified, `is`(modified))
		assertThat(info.activeRevisionUid, `is`("revision"))
		assertThat(info.isTrashed, `is`(false))
		assertThat(info.eventScopeId, `is`("scope"))
	}

	@Test
	fun testMovedFolderStaysAFolder() {
		val folder = ProtonNodeInfo("folderUid", "oldParentUid", "old", true, null, null, null, false, "scope")

		val info = ProtonWrittenNodes.moved(folder, "newParentUid", "new")

		assertThat(info.isFolder, `is`(true))
		assertThat(info.parentUid, `is`("newParentUid"))
		assertThat(info.name, `is`("new"))
		assertThat(info.activeRevisionUid, `is`(nullValue()))
	}
}
