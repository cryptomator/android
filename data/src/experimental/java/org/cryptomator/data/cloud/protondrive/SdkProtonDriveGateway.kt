package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.FatalBackendException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import me.proton.drive.sdk.ProgressUpdate
import me.proton.drive.sdk.ProtonDriveClient
import me.proton.drive.sdk.ProtonDriveSdkException
import me.proton.drive.sdk.Uploader
import me.proton.drive.sdk.entity.DriveEvent
import me.proton.drive.sdk.entity.DriveEventId
import me.proton.drive.sdk.entity.FileDownloaderRequest
import me.proton.drive.sdk.entity.FileNode
import me.proton.drive.sdk.entity.FileRevisionUploaderRequest
import me.proton.drive.sdk.entity.FileUploaderRequest
import me.proton.drive.sdk.entity.FolderNode
import me.proton.drive.sdk.entity.Node
import me.proton.drive.sdk.entity.NodeMoveItem
import me.proton.drive.sdk.entity.NodeResultPair
import me.proton.drive.sdk.entity.NodeUid
import me.proton.drive.sdk.entity.RevisionUid
import me.proton.drive.sdk.entity.ScopeId
import me.proton.drive.sdk.entity.UploadResult
import timber.log.Timber

/**
 * [ProtonDriveGateway] on top of the native Proton Drive SDK. Not unit tested, because the SDK can't be loaded in JVM tests.
 */
internal class SdkProtonDriveGateway(private val client: ProtonDriveClient, private val httpClient: ProtonSdkHttpClient) : ProtonDriveGateway {

	private val transfers = Semaphore(ProtonDriveLimits.MAX_CONCURRENT_TRANSFERS)

	override fun myFilesFolder(): ProtonNodeInfo {
		return call {
			val folder = client.getMyFilesFolder() ?: throw FatalBackendException("Proton Drive has no My files folder")
			toInfo(folder, folder.name.getOrNull() ?: "")
		}
	}

	override fun children(folderUid: String): List<ProtonNodeInfo> {
		return call {
			val uids = client.enumerateFolderChildrenNodeUids(NodeUid(folderUid)).toList()
			val result = ArrayList<ProtonNodeInfo>(uids.size)
			var unreadable = 0
			uids.chunked(ProtonDriveLimits.NODE_BATCH_SIZE).forEach { batch ->
				client.enumerateNodes(batch).collect { node ->
					val info = toInfoOrNull(node)
					if (info == null) {
						unreadable++
					} else {
						result.add(info)
					}
				}
			}
			if (unreadable > 0) {
				Timber.tag(TAG).w("Skipped %d nodes without a readable name or of an unsupported type", unreadable)
			}
			result
		}
	}

	override fun node(uid: String): ProtonNodeInfo? {
		return call {
			try {
				client.getNode(NodeUid(uid))?.let { toInfoOrNull(it) }
			} catch (e: ProtonDriveSdkException) {
				if (!ProtonDriveExceptionMapper.isNodeNotFound(e)) {
					throw e
				}
				null
			}
		}
	}

	override fun createFolder(parentUid: String, name: String): ProtonNodeInfo {
		return call {
			val folder = client.createFolder(NodeUid(parentUid), name, null) ?: throw FatalBackendException("Proton Drive returned no folder")
			toInfo(folder, name)
		}
	}

	override fun move(item: ProtonNodeInfo, targetParentUid: String, targetName: String): ProtonNodeInfo {
		val currentParentUid = item.parentUid ?: throw FatalBackendException("The root folder can't be moved")
		return call {
			val moveItem = NodeMoveItem(nodeUid = NodeUid(item.uid), currentParentUid = NodeUid(currentParentUid), currentName = item.name, targetName = targetName)
			client.moveNodes(listOf(moveItem), NodeUid(targetParentUid)).throwFailures()
			ProtonWrittenNodes.moved(item, targetParentUid, targetName)
		}
	}

	override fun trash(uid: String) {
		call {
			client.trashNodes(listOf(NodeUid(uid))).throwFailures()
		}
	}

	override fun upload(parent: ProtonNodeInfo, name: String, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo {
		val modificationTime = modified ?: Date()
		return call {
			val scope = this
			transfers.withPermit {
				val request = FileUploaderRequest( //
					parentFolderUid = NodeUid(parent.uid), //
					name = name, //
					mediaType = MEDIA_TYPE, //
					fileSize = size, //
					lastModificationTime = offsetDateTime(modificationTime), //
					overrideExistingDraftByOtherClient = false
				)
				val result = client.uploader(request).use { uploader -> uploadFrom(scope, uploader, data, progress) }
				ProtonWrittenNodes.uploaded(parent, name, size, modificationTime, result.nodeUid.value, result.revisionUid.value)
			}
		}
	}

	override fun uploadRevision(file: ProtonNodeInfo, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo {
		val activeRevisionUid = file.activeRevisionUid ?: throw FatalBackendException("File has no active revision")
		val modificationTime = modified ?: Date()
		return call {
			val scope = this
			transfers.withPermit {
				val request = FileRevisionUploaderRequest( //
					currentActiveRevisionUid = RevisionUid(activeRevisionUid), //
					lastModificationTime = offsetDateTime(modificationTime), //
					size = size
				)
				val result = client.uploader(request).use { uploader -> uploadFrom(scope, uploader, data, progress) }
				ProtonWrittenNodes.revisionUploaded(file, size, modificationTime, result.revisionUid.value)
			}
		}
	}

	private suspend fun uploadFrom(scope: CoroutineScope, uploader: Uploader, data: InputStream, progress: (Long) -> Unit): UploadResult {
		return uploader.uploadFromStream(scope, Channels.newChannel(data)).use { controller ->
			val progressJob = scope.launch { controller.progressFlow.collect { update: ProgressUpdate? -> update?.let { progress(it.bytesCompleted) } } }
			try {
				controller.awaitCompletion()
			} finally {
				progressJob.cancel()
			}
		}
	}

	override fun download(file: ProtonNodeInfo, data: OutputStream, progress: (Long) -> Unit) {
		val activeRevisionUid = file.activeRevisionUid ?: throw FatalBackendException("File has no active revision")
		call {
			val scope = this
			transfers.withPermit {
				client.downloader(FileDownloaderRequest(revisionUid = RevisionUid(activeRevisionUid))).use { downloader ->
					downloader.downloadToStream(scope, Channels.newChannel(data)).use { controller ->
						val progressJob = scope.launch { controller.progressFlow.collect { update: ProgressUpdate? -> update?.let { progress(it.bytesCompleted) } } }
						try {
							controller.awaitCompletion()
						} finally {
							progressJob.cancel()
						}
						if (controller.isDownloadCompleteWithVerificationIssue()) {
							// Cryptomator's authenticated encryption still checks the content
							Timber.tag(TAG).w("Download completed with a signature verification issue")
						}
					}
				}
			}
		}
	}

	override fun events(scopeId: String, cursor: String?): ProtonDriveEvents {
		return call {
			val changedNodeUids = HashSet<String>()
			var lastEventId = cursor
			var count = 0
			val changedParentUids = HashSet<String>()
			var resetRequired = false
			val completed = withTimeoutOrNull(ProtonDriveLimits.EVENTS_TIMEOUT_MILLIS) {
				client.enumerateEvents(ScopeId(scopeId), cursor?.let { DriveEventId(it) }).take(ProtonDriveLimits.MAX_EVENTS_PER_SYNC).collect { event ->
					count++
					lastEventId = event.id.value
					when (event) {
						// a node without a parent, like the root, is in no folder
						is DriveEvent.NodeUpdated -> {
							changedNodeUids.add(event.nodeUid.value)
							event.parentNodeUid?.let { changedParentUids.add(it.value) }
						}
						is DriveEvent.NodeDeleted -> {
							changedNodeUids.add(event.nodeUid.value)
							event.parentNodeUid?.let { changedParentUids.add(it.value) }
						}
						is DriveEvent.ContinuityLost, is DriveEvent.ScopeAccessLost -> resetRequired = true
						else -> Unit
					}
				}
				true
			}
			ProtonDriveEvents(lastEventId, changedNodeUids, resetRequired || completed == null || count >= ProtonDriveLimits.MAX_EVENTS_PER_SYNC, changedParentUids)
		}
	}

	override fun close() {
		client.close()
	}

	/**
	 * Runs [block] blocking and reports the authentication failure behind a 401 instead of the SDK's error.
	 */
	private fun <T> call(block: suspend CoroutineScope.() -> T): T {
		return try {
			ProtonBlocking.run(block)
		} catch (e: Exception) {
			httpClient.authenticationFailure()?.let { throw it }
			throw e
		}
	}

	private suspend fun Flow<NodeResultPair>.throwFailures() {
		collect { result ->
			if (result is NodeResultPair.Failure) {
				throw result.error
			}
		}
	}

	private fun toInfoOrNull(node: Node): ProtonNodeInfo? {
		if (node !is FileNode && node !is FolderNode) {
			return null
		}
		val name = node.name.getOrNull() ?: return null
		return toInfo(node, name)
	}

	private fun toInfo(node: Node, name: String): ProtonNodeInfo {
		val revision = (node as? FileNode)?.activeRevision
		return ProtonNodeInfo( //
			uid = node.uid.value, //
			parentUid = node.parentUid?.value, //
			name = name, //
			isFolder = node !is FileNode, //
			size = revision?.claimedSize, //
			modified = revision?.let { Date.from(it.claimedModificationTime?.toInstant() ?: it.creationTime) }, //
			activeRevisionUid = revision?.uid?.value, //
			isTrashed = node.trashTime != null, //
			eventScopeId = node.treeEventScopeId.id
		)
	}

	private fun offsetDateTime(date: Date): OffsetDateTime {
		return OffsetDateTime.ofInstant(date.toInstant(), ZoneOffset.UTC)
	}

	companion object {

		private const val TAG = "ProtonDriveGateway"
		private const val MEDIA_TYPE = "application/octet-stream"
	}
}
