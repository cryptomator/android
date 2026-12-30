package org.cryptomator.data.cloud.protondrive

import java.io.InputStream
import java.io.OutputStream
import java.util.Date

/**
 * The blocking view of Proton Drive the repository works with. [SdkProtonDriveGateway] implements it with the native SDK, which can't run
 * in JVM unit tests, so tests use a mock instead. Closing it releases the SDK client.
 */
internal interface ProtonDriveGateway : AutoCloseable {

	fun myFilesFolder(): ProtonNodeInfo

	/**
	 * Lists the children of a folder, including trashed ones. Children whose name can't be decrypted are left out.
	 */
	fun children(folderUid: String): List<ProtonNodeInfo>

	/**
	 * Returns `null` if no node with [uid] exists.
	 */
	fun node(uid: String): ProtonNodeInfo?

	fun createFolder(parentUid: String, name: String): ProtonNodeInfo

	fun move(item: ProtonNodeInfo, targetParentUid: String, targetName: String): ProtonNodeInfo

	/**
	 * Moves the node to Proton's trash. Nothing is deleted permanently.
	 */
	fun trash(uid: String)

	fun upload(parent: ProtonNodeInfo, name: String, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo

	fun uploadRevision(file: ProtonNodeInfo, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo

	fun download(file: ProtonNodeInfo, data: OutputStream, progress: (Long) -> Unit)

	/**
	 * Returns the changes in the event scope since [cursor], or since now if [cursor] is `null`.
	 */
	fun events(scopeId: String, cursor: String?): ProtonDriveEvents
}

internal class ProtonNodeInfo(
	val uid: String,
	val parentUid: String?,
	val name: String,
	val isFolder: Boolean,
	val size: Long?,
	val modified: Date?,
	val activeRevisionUid: String?,
	val isTrashed: Boolean,
	val eventScopeId: String?
)

/**
 * @param resetRequired whether the changes are incomplete, so that nothing cached can be trusted anymore
 * @param changedParentUids the folders the changed nodes are in, whose children therefore changed
 */
internal class ProtonDriveEvents(val cursor: String?, val changedNodeUids: Set<String>, val resetRequired: Boolean, val changedParentUids: Set<String> = emptySet())

internal fun interface ProtonDriveGatewayProvider {

	fun gateway(): ProtonDriveGateway
}

internal object ProtonDriveLimits {

	const val BLOCK_TRANSFER_PARALLELISM = 2
	const val MAX_CONCURRENT_TRANSFERS = 2
	const val PROGRESS_INTERVAL_MILLIS = 100L
	const val NODE_BATCH_SIZE = 100
	const val EVENT_SYNC_INTERVAL_MILLIS = 30_000L
	const val MAX_EVENTS_PER_SYNC = 500
	const val EVENTS_TIMEOUT_MILLIS = 15_000L
}
