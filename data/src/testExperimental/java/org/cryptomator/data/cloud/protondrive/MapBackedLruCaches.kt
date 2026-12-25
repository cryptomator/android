package org.cryptomator.data.cloud.protondrive

import android.util.LruCache
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.whenever

/**
 * android.util.LruCache is only a stub in JVM tests, so caches constructed while the returned mock is open get one backed by a map.
 */
@Suppress("UNCHECKED_CAST")
internal fun mapBackedLruCaches(): MockedConstruction<LruCache<*, *>> {
	return Mockito.mockConstruction(LruCache::class.java as Class<LruCache<*, *>>) { cache, _ ->
		val entries = LinkedHashMap<Any?, Any?>()
		cache as LruCache<Any?, Any?>
		doAnswer { entries[it.arguments[0]] }.whenever(cache).get(any())
		doAnswer { entries.put(it.arguments[0], it.arguments[1]) }.whenever(cache).put(any(), any())
		doAnswer { entries.remove(it.arguments[0]) }.whenever(cache).remove(any())
		doAnswer { LinkedHashMap(entries) }.whenever(cache).snapshot()
		doAnswer { entries.clear() }.whenever(cache).evictAll()
	}
}
