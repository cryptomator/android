package org.cryptomator.data.cloud.protondrive

import android.util.LruCache
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.notNullValue
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedConstruction

class ProtonDriveIdCacheTest {

	private lateinit var lruCaches: MockedConstruction<LruCache<*, *>>
	private lateinit var inTest: ProtonDriveIdCache

	@BeforeEach
	fun setup() {
		lruCaches = mapBackedLruCaches()
		inTest = ProtonDriveIdCache()
	}

	@AfterEach
	fun tearDown() {
		lruCaches.close()
	}

	@Test
	fun testRemovingAUidEvictsItsPathAndDescendants() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))
		inTest.add("/a/b/c", folder("c"))
		inTest.add("/d", folder("d"))

		inTest.removeUid("a")

		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
		assertThat(inTest["/a/b/c"], `is`(nullValue()))
		assertThat(inTest["/d"], `is`(notNullValue()))
	}

	@Test
	fun testRemovingAUidOfALeafKeepsItsParent() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))

		inTest.removeUid("b")

		assertThat(inTest["/a"], `is`(notNullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	@Test
	fun testReplacedUidDropsTheChildren() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))

		inTest.add("/a", folder("otherA"))

		assertThat(inTest["/a"]?.uid, `is`("otherA"))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	@Test
	fun testSameUidKeepsTheChildren() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))

		inTest.add("/a", folder("a"))

		assertThat(inTest["/a/b"], `is`(notNullValue()))
	}

	@Test
	fun testChildPathsAreTheDirectChildrenOnly() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))
		inTest.add("/a/b/c", folder("c"))
		inTest.add("/a/d", folder("d"))

		assertThat(inTest.childPaths("/a").sorted(), `is`(listOf("/a/b", "/a/d")))
		assertThat(inTest.childPaths(""), `is`(listOf("/a")))
	}

	@Test
	fun testClearEvictsEverything() {
		inTest.add("/a", folder("a"))
		inTest.add("/a/b", folder("b"))

		inTest.clear()

		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	private fun folder(uid: String): ProtonNodeInfo {
		return ProtonNodeInfo(uid, "parent", uid, true, null, null, null, false, "scope")
	}
}
