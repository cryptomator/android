package org.cryptomator.data.cloud.protondrive

import android.util.LruCache

/**
 * Maps paths to Proton node UIDs.
 *
 * Every removal advances the [generation]. Callers read it before they ask Proton for a node and pass it to [add], which drops the
 * result if anything was removed in the meantime, so that a response that was already outdated when it arrived can't restore an
 * invalidated entry.
 */
internal class ProtonDriveIdCache {

	private val cache: LruCache<String, ProtonNodeInfo> = LruCache(1000)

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
	 * @return whether [entries] were added
	 */
	@Synchronized
	fun addAll(entries: Map<String, ProtonNodeInfo>, generation: Long): Boolean {
		if (generation != this.generation) {
			return false
		}
		var replaced = false
		entries.forEach { (path, info) ->
			if (cache[path]?.uid?.equals(info.uid) == false) {
				removeChildren(path)
				replaced = true
			}
			cache.put(path, info)
		}
		if (replaced) {
			this.generation++
		}
		return true
	}

	/**
	 * Replaces the cached children of [path] with [children] unless the cache changed since [generation].
	 *
	 * @return whether the children were replaced
	 */
	@Synchronized
	fun replaceChildren(path: String, children: Map<String, ProtonNodeInfo>, generation: Long): Boolean {
		if (generation != this.generation) {
			return false
		}
		val vanished = childPaths(path) - children.keys
		addAll(children, generation)
		vanished.forEach { remove(it) }
		return true
	}

	@Synchronized
	fun remove(path: String) {
		generation++
		removeChildren(path)
		cache.remove(path)
	}

	/**
	 * Removes every path of the node with [uid], together with their descendants.
	 */
	@Synchronized
	fun removeUid(uid: String) {
		generation++
		for ((path, info) in cache.snapshot()) {
			if (info.uid == uid) {
				removeChildren(path)
				cache.remove(path)
			}
		}
	}

	@Synchronized
	fun childPaths(path: String): List<String> {
		val prefix = "$path/"
		return cache.snapshot().keys.filter { it.startsWith(prefix) && it.indexOf('/', prefix.length) == -1 }
	}

	@Synchronized
	fun clear() {
		generation++
		cache.evictAll()
	}

	private fun removeChildren(path: String) {
		val prefix = "$path/"
		for (key in cache.snapshot().keys) {
			if (key.startsWith(prefix)) {
				cache.remove(key)
			}
		}
	}
}
