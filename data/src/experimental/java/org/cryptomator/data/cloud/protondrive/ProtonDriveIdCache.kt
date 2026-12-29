package org.cryptomator.data.cloud.protondrive

/**
 * Maps paths to Proton node UIDs, keeping the [maxEntries] most recently used ones.
 *
 * Every removal advances the [generation]. Callers read it before they ask Proton for a node and pass it to [add], which drops the
 * result if anything was removed in the meantime, so that a response that was already outdated when it arrived can't restore an
 * invalidated entry. A dropped result also drops the complete mark of its folder.
 *
 * Folders whose children are all cached are marked complete: those that were listed with [replaceChildren] and those just created with
 * [addCreatedFolder]. A child that isn't cached is then known to be absent (see [isKnownAbsent]). The mark is dropped when the folder or
 * one of its children is removed or evicted, and when an event reports a change in the folder ([forgetFolder]).
 */
internal class ProtonDriveIdCache(private val maxEntries: Int = MAX_ENTRIES) {

	private val cache = object : LinkedHashMap<String, ProtonNodeInfo>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ProtonNodeInfo>): Boolean {
			if (size <= maxEntries) {
				return false
			}
			// the folder holding the evicted node isn't fully cached anymore, and the evicted folder's own children can't be trusted alone
			completeFolders.remove(parentPath(eldest.key))
			completeFolders.remove(eldest.key)
			return true
		}
	}

	// path of a complete folder -> its uid
	private val completeFolders = HashMap<String, String>()

	private var generation = 0L

	@Synchronized
	operator fun get(path: String): ProtonNodeInfo? {
		return cache[path]
	}

	@Synchronized
	fun generation(): Long {
		return generation
	}

	@Synchronized
	fun add(path: String, info: ProtonNodeInfo, generation: Long): Boolean {
		return addAll(mapOf(path to info), generation)
	}

	/**
	 * Adds [entries] unless the cache changed since [generation]. Drops the cached descendants as well if a path now belongs to another
	 * node, as theirs belong to the replaced one.
	 *
	 * If [entries] aren't added, they may still exist, for example as the result of a write that succeeded. Their folders then aren't
	 * complete anymore, and the [generation] advances, so that a listing read before the write can't mark them complete again.
	 *
	 * @return whether [entries] were added
	 */
	@Synchronized
	fun addAll(entries: Map<String, ProtonNodeInfo>, generation: Long): Boolean {
		if (generation != this.generation) {
			entries.keys.forEach { completeFolders.remove(parentPath(it)) }
			this.generation++
			return false
		}
		var replaced = false
		entries.forEach { (path, info) ->
			if (cache[path]?.uid?.equals(info.uid) == false) {
				removeChildren(path)
				completeFolders.remove(path)
				replaced = true
			}
			cache[path] = info
		}
		if (replaced) {
			this.generation++
		}
		return true
	}

	/**
	 * Adds the folder that was just created at [path] and marks it complete, as it has no children yet, unless the cache changed since
	 * [generation].
	 *
	 * @return whether the folder was added
	 */
	@Synchronized
	fun addCreatedFolder(path: String, info: ProtonNodeInfo, generation: Long): Boolean {
		if (!add(path, info, generation)) {
			return false
		}
		if (cache.containsKey(path) && childPaths(path).isEmpty()) {
			completeFolders[path] = info.uid
		}
		return true
	}

	/**
	 * Replaces the cached children of the folder at [path] with [children], the complete listing of the folder with [folderUid], unless
	 * the cache changed since [generation].
	 *
	 * The folder is marked complete unless the listing lacks a cached child. That child may have been added by an upload that finished
	 * while the listing was read, so the listing isn't trusted to prove that other names are absent.
	 *
	 * @return whether the children were replaced
	 */
	@Synchronized
	fun replaceChildren(path: String, folderUid: String, children: Map<String, ProtonNodeInfo>, generation: Long): Boolean {
		if (generation != this.generation) {
			return false
		}
		val vanished = childPaths(path) - children.keys
		// marked first, so that an eviction while the children are added drops the mark again
		if (vanished.isEmpty() && (path == ROOT_PATH || cache.containsKey(path))) {
			completeFolders[path] = folderUid
		}
		addAll(children, generation)
		vanished.forEach { remove(it) }
		return true
	}

	/**
	 * Whether no node exists at [path], because it isn't cached although its parent folder is complete.
	 */
	@Synchronized
	fun isKnownAbsent(path: String): Boolean {
		return path != ROOT_PATH && !cache.containsKey(path) && completeFolders.containsKey(parentPath(path))
	}

	@Synchronized
	fun isComplete(path: String): Boolean {
		return completeFolders.containsKey(path)
	}

	/**
	 * Removes [path] and its descendants. The parent folder isn't complete anymore, as the node may still exist under another uid.
	 */
	@Synchronized
	fun remove(path: String) {
		generation++
		removeChildren(path)
		cache.remove(path)
		completeFolders.remove(path)
		completeFolders.remove(parentPath(path))
	}

	/**
	 * Removes every path of the node with [uid], together with their descendants.
	 */
	@Synchronized
	fun removeUid(uid: String) {
		generation++
		for ((path, info) in HashMap(cache)) {
			if (info.uid == uid) {
				removeChildren(path)
				cache.remove(path)
				completeFolders.remove(path)
				completeFolders.remove(parentPath(path))
			}
		}
		completeFolders.values.removeAll { it == uid }
	}

	/**
	 * Drops the complete mark of the folder with [uid], as its children changed.
	 */
	@Synchronized
	fun forgetFolder(uid: String) {
		generation++
		completeFolders.values.removeAll { it == uid }
	}

	@Synchronized
	fun childPaths(path: String): List<String> {
		val prefix = "$path/"
		return cache.keys.filter { it.startsWith(prefix) && it.indexOf('/', prefix.length) == -1 }
	}

	@Synchronized
	fun clear() {
		generation++
		cache.clear()
		completeFolders.clear()
	}

	private fun removeChildren(path: String) {
		val prefix = "$path/"
		cache.keys.removeAll { it.startsWith(prefix) }
		completeFolders.keys.removeAll { it.startsWith(prefix) }
	}

	private fun parentPath(path: String): String {
		return path.substringBeforeLast('/', ROOT_PATH)
	}

	companion object {

		const val MAX_ENTRIES = 1000
		private const val ROOT_PATH = ""
	}
}
