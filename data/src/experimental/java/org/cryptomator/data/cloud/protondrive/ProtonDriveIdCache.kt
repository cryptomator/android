package org.cryptomator.data.cloud.protondrive

import android.util.LruCache

internal class ProtonDriveIdCache {

	private val cache: LruCache<String, ProtonNodeInfo> = LruCache(1000)

	operator fun get(path: String): ProtonNodeInfo? {
		return cache[path]
	}

	/**
	 * Drops the cached descendants as well if the path now belongs to another node, as theirs belong to the replaced one.
	 */
	fun add(path: String, info: ProtonNodeInfo) {
		if (cache[path]?.uid?.equals(info.uid) == false) {
			removeChildren(path)
		}
		cache.put(path, info)
	}

	fun remove(path: String) {
		removeChildren(path)
		cache.remove(path)
	}

	/**
	 * Removes every path of the node with [uid], together with their descendants.
	 */
	fun removeUid(uid: String) {
		for ((path, info) in cache.snapshot()) {
			if (info.uid == uid) {
				remove(path)
			}
		}
	}

	fun childPaths(path: String): List<String> {
		val prefix = "$path/"
		return cache.snapshot().keys.filter { it.startsWith(prefix) && it.indexOf('/', prefix.length) == -1 }
	}

	fun clear() {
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
