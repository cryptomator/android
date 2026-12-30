package org.cryptomator.data.cloud.protondrive

import android.content.Context
import android.os.SystemClock
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NoSuchCloudFileException
import org.cryptomator.domain.exception.ParentFolderIsNullException
import org.cryptomator.domain.exception.authentication.AuthenticationException
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.DataSource
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.domain.usecases.cloud.Progress
import org.cryptomator.domain.usecases.cloud.UploadState
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.locks.ReentrantLock
import timber.log.Timber

/**
 * Maps Cryptomator's path based operations to Proton Drive's node UIDs.
 *
 * Lookups trust the path cache. It is kept fresh by Proton's events, read at most once per [ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS]
 * of monotonic time when the repository is used; there is no timer and no recursive traversal. [metadata] and [write] re-read the single node they act on.
 * A name that isn't cached in a folder the cache knows completely (see [ProtonDriveIdCache.isKnownAbsent]) is trusted to be absent the same way.
 *
 * Operations run in parallel. Reading the events is exclusive, so an operation that starts while they are read waits for them to be
 * applied. A node Proton returned is only cached if the cache didn't change while it was asked for (see [ProtonDriveIdCache.generation]).
 */
internal class ProtonDriveImpl(
	private val cloud: ProtonDriveCloud,
	private val gateways: ProtonDriveGatewayProvider,
	private val idCache: ProtonDriveIdCache,
	private val context: Context,
	private val clock: () -> Long = SystemClock::elapsedRealtime
) {

	private val syncLock = ReentrantLock()

	@Volatile
	private var rootInfo: ProtonNodeInfo? = null

	// guarded by syncLock
	private var eventCursor: String? = null

	// guarded by syncLock
	private var lastEventSync: Long? = null

	private val gateway: ProtonDriveGateway
		get() = gateways.gateway()

	fun root(): ProtonDriveFolder {
		return RootProtonDriveFolder(cloud)
	}

	fun resolve(path: String): ProtonDriveFolder {
		val names = path.removePrefix("/").split("/").toTypedArray()
		var folder = root()
		for (name in names) {
			folder = folder(folder, name)
		}
		return folder
	}

	fun file(parent: ProtonDriveFolder, name: String, size: Long?): ProtonDriveFile {
		return ProtonDriveCloudNodeFactory.file(parent, name, size)
	}

	fun folder(parent: ProtonDriveFolder, name: String): ProtonDriveFolder {
		return ProtonDriveCloudNodeFactory.folder(parent, name)
	}

	@Throws(IOException::class)
	fun exists(node: ProtonDriveNode): Boolean {
		syncWithEvents()
		return nodeInfo(node) != null
	}

	@Throws(IOException::class)
	fun metadata(file: ProtonDriveFile): ProtonDriveFile? {
		syncWithEvents()
		val cached = nodeInfo(file) ?: return null
		val generation = idCache.generation()
		val current = currentInfo(file, cached)
		if (current == null) {
			idCache.remove(file.path)
			return null
		}
		idCache.add(file.path, current, generation)
		return ProtonDriveCloudNodeFactory.file(file.parent, current)
	}

	@Throws(IOException::class, BackendException::class)
	fun list(folder: ProtonDriveFolder): List<ProtonDriveNode> {
		syncWithEvents()
		val folderInfo = requireNodeInfo(folder)
		val generation = idCache.generation()
		val children = LinkedHashMap<String, ProtonNodeInfo>()
		val result: MutableList<ProtonDriveNode> = ArrayList()
		gateway.children(folderInfo.uid).filter { !it.isTrashed }.forEach { child ->
			val node = ProtonDriveCloudNodeFactory.from(folder, child)
			children[node.path] = child
			result.add(node)
		}
		idCache.replaceChildren(folder.path, folderInfo.uid, children, generation)
		return result
	}

	@Throws(IOException::class, BackendException::class)
	fun create(folder: ProtonDriveFolder): ProtonDriveFolder {
		syncWithEvents()
		val parent = folder.parent ?: throw ParentFolderIsNullException(folder.name)
		val parentUid = existingOrCreatedFolderInfo(parent).uid
		val generation = idCache.generation()
		val created = gateway.createFolder(parentUid, folder.name)
		idCache.addCreatedFolder(folder.path, created, generation)
		return ProtonDriveCloudNodeFactory.folder(parent, folder.name)
	}

	@Throws(IOException::class, BackendException::class)
	private fun existingOrCreatedFolderInfo(folder: ProtonDriveFolder): ProtonNodeInfo {
		return nodeInfo(folder) ?: requireNodeInfo(create(folder))
	}

	@Throws(IOException::class, BackendException::class)
	fun move(source: ProtonDriveNode, target: ProtonDriveNode): ProtonDriveNode {
		syncWithEvents()
		val targetParent = target.parent ?: throw ParentFolderIsNullException(target.name)
		if (nodeInfo(target) != null) {
			throw CloudNodeAlreadyExistsException(target.name)
		}
		val sourceInfo = requireNodeInfo(source)
		val targetParentUid = requireNodeInfo(targetParent).uid
		val generation = idCache.generation()
		val moved = gateway.move(sourceInfo, targetParentUid, target.name)
		val node = ProtonDriveCloudNodeFactory.from(targetParent, moved)
		idCache.add(node.path, moved, generation)
		idCache.remove(source.path)
		return node
	}

	@Throws(IOException::class, BackendException::class)
	fun write(file: ProtonDriveFile, data: DataSource, progressAware: ProgressAware<UploadState>, replace: Boolean, size: Long): ProtonDriveFile {
		syncWithEvents()
		val cached = nodeInfo(file)
		val existingFile = cached?.let { currentInfo(file, it) }
		if (cached != null && existingFile == null) {
			idCache.remove(file.path)
		}
		if (existingFile != null && !replace) {
			throw CloudNodeAlreadyExistsException(file.name)
		}
		val parentInfo = requireNodeInfo(file.parent)
		val generation = idCache.generation()
		val modified = data.modifiedDate(context).orElse(null)
		progressAware.onProgress(Progress.started(UploadState.upload(file)))
		val progress = ProtonProgressThrottle(size, clock) { transferred ->
			progressAware.onProgress(Progress.progress(UploadState.upload(file)).between(0).and(size).withValue(transferred))
		}
		val uploadedFile = (data.open(context) ?: throw FatalBackendException("InputStream shouldn't be null")).use { inputStream ->
			if (existingFile != null) {
				gateway.uploadRevision(existingFile, size, modified, inputStream, progress)
			} else {
				gateway.upload(parentInfo, file.name, size, modified, inputStream, progress)
			}
		}
		progress.flush()
		progressAware.onProgress(Progress.completed(UploadState.upload(file)))
		idCache.add(file.path, uploadedFile, generation)
		return ProtonDriveCloudNodeFactory.file(file.parent, uploadedFile)
	}

	@Throws(IOException::class, BackendException::class)
	fun read(file: ProtonDriveFile, data: OutputStream, progressAware: ProgressAware<DownloadState>) {
		syncWithEvents()
		progressAware.onProgress(Progress.started(DownloadState.download(file)))
		val nodeInfo = requireNodeInfo(file)
		val total = file.size ?: nodeInfo.size ?: Long.MAX_VALUE
		val progress = ProtonProgressThrottle(total, clock) { transferred ->
			progressAware.onProgress(Progress.progress(DownloadState.download(file)).between(0).and(total).withValue(transferred))
		}
		data.use { out ->
			gateway.download(nodeInfo, out, progress)
		}
		progress.flush()
		progressAware.onProgress(Progress.completed(DownloadState.download(file)))
	}

	@Throws(IOException::class, BackendException::class)
	fun delete(node: ProtonDriveNode) {
		syncWithEvents()
		gateway.trash(requireNodeInfo(node).uid)
		idCache.remove(node.path)
	}

	/**
	 * Proves that the stored session still works before returning the account name.
	 */
	fun currentAccount(): String {
		rootInfo = gateway.myFilesFolder()
		return cloud.username() ?: throw FatalBackendException("Proton Drive account has no username")
	}

	fun logout() {
		// connections are removed instead of being logged out
	}

	@Throws(NoSuchCloudFileException::class)
	private fun requireNodeInfo(node: ProtonDriveNode): ProtonNodeInfo {
		// no path in the message, as names must not end up in logs
		return nodeInfo(node) ?: throw NoSuchCloudFileException()
	}

	private fun nodeInfo(node: ProtonDriveNode): ProtonNodeInfo? {
		val parent = node.parent ?: return rootInfo()
		val info = idCache[node.path] ?: if (idCache.isKnownAbsent(node.path)) null else loadNodeInfo(node, parent)
		return info?.takeIf { it.isFolder == node.isFolder && !it.isTrashed }
	}

	/**
	 * Looks the node up in its parent folder, caching its siblings on the way and marking the parent complete.
	 */
	private fun loadNodeInfo(node: ProtonDriveNode, parent: ProtonDriveFolder): ProtonNodeInfo? {
		val parentInfo = nodeInfo(parent) ?: return null
		val generation = idCache.generation()
		val siblings = LinkedHashMap<String, ProtonNodeInfo>()
		var result: ProtonNodeInfo? = null
		gateway.children(parentInfo.uid).filter { !it.isTrashed }.forEach { child ->
			siblings[parent.path + "/" + child.name] = child
			if (child.name == node.name) {
				result = child
			}
		}
		idCache.replaceChildren(parent.path, parentInfo.uid, siblings, generation)
		return result
	}

	/**
	 * Asks Proton for the cached node again. Returns `null` if it is gone or no longer at the path of [file].
	 */
	private fun currentInfo(file: ProtonDriveFile, cached: ProtonNodeInfo): ProtonNodeInfo? {
		return gateway.node(cached.uid)?.takeIf { !it.isTrashed && !it.isFolder && it.name == file.name && it.parentUid == cached.parentUid }
	}

	private fun rootInfo(): ProtonNodeInfo {
		return rootInfo ?: gateway.myFilesFolder().also { rootInfo = it }
	}

	/**
	 * Applies Proton's events to the cache, at most once per [ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS]. If they can't be read, the
	 * cache is cleared instead, so that nothing outdated is trusted. Callers arriving while the events are read wait until they are applied.
	 */
	private fun syncWithEvents() {
		try {
			syncLock.lockInterruptibly()
		} catch (e: InterruptedException) {
			Thread.currentThread().interrupt()
			throw CancellationException(e)
		}
		try {
			val now = clock()
			val last = lastEventSync
			// a clock that went back doesn't keep the cache trusted for longer
			if (last != null && now - last in 0 until ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS) {
				return
			}
			lastEventSync = now
			val scopeId = rootInfo().eventScopeId ?: return
			applyEvents(scopeId)
		} finally {
			syncLock.unlock()
		}
	}

	private fun applyEvents(scopeId: String) {
		try {
			val events = gateway.events(scopeId, eventCursor)
			if (events.resetRequired) {
				idCache.clear()
			} else {
				events.changedNodeUids.forEach { idCache.removeUid(it) }
				events.changedParentUids.forEach { idCache.forgetFolder(it) }
			}
			eventCursor = events.cursor ?: eventCursor
		} catch (e: AuthenticationException) {
			throw e
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Timber.tag(TAG).w("Reading Proton Drive events failed, clearing the cache")
			idCache.clear()
		}
	}

	companion object {

		private const val TAG = "ProtonDriveImpl"
	}
}
