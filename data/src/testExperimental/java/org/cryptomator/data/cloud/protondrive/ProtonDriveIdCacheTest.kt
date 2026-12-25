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
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())
		inTest.add("/a/b/c", folder("c"), inTest.generation())
		inTest.add("/d", folder("d"), inTest.generation())

		inTest.removeUid("a")

		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
		assertThat(inTest["/a/b/c"], `is`(nullValue()))
		assertThat(inTest["/d"], `is`(notNullValue()))
	}

	@Test
	fun testRemovingAUidOfALeafKeepsItsParent() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())

		inTest.removeUid("b")

		assertThat(inTest["/a"], `is`(notNullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	@Test
	fun testReplacedUidDropsTheChildren() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())

		inTest.add("/a", folder("otherA"), inTest.generation())

		assertThat(inTest["/a"]?.uid, `is`("otherA"))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	@Test
	fun testSameUidKeepsTheChildren() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())

		inTest.add("/a", folder("a"), inTest.generation())

		assertThat(inTest["/a/b"], `is`(notNullValue()))
	}

	@Test
	fun testChildPathsAreTheDirectChildrenOnly() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())
		inTest.add("/a/b/c", folder("c"), inTest.generation())
		inTest.add("/a/d", folder("d"), inTest.generation())

		assertThat(inTest.childPaths("/a").sorted(), `is`(listOf("/a/b", "/a/d")))
		assertThat(inTest.childPaths(""), `is`(listOf("/a")))
	}

	@Test
	fun testClearEvictsEverything() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())

		inTest.clear()

		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
	}

	@Test
	fun testNodeReadBeforeARemovalIsNotAdded() {
		val generation = inTest.generation()

		inTest.removeUid("a")

		assertThat(inTest.add("/a", folder("a"), generation), `is`(false))
		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest.add("/a", folder("a"), inTest.generation()), `is`(true))
		assertThat(inTest["/a"]?.uid, `is`("a"))
	}

	@Test
	fun testNodesReadBeforeAClearAreNotAdded() {
		val generation = inTest.generation()

		inTest.clear()

		assertThat(inTest.addAll(mapOf("/a" to folder("a")), generation), `is`(false))
		assertThat(inTest["/a"], `is`(nullValue()))
	}

	@Test
	fun testReplacingAUidInvalidatesNodesReadBefore() {
		inTest.add("/a", folder("a"), inTest.generation())
		val generation = inTest.generation()

		inTest.add("/a", folder("otherA"), inTest.generation())

		assertThat(inTest.add("/a/b", folder("b"), generation), `is`(false))
	}

	@Test
	fun testReplacingChildrenRemovesTheVanishedOnes() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.add("/a/b", folder("b"), inTest.generation())
		inTest.add("/a/b/c", folder("c"), inTest.generation())

		assertThat(inTest.replaceChildren("/a", mapOf("/a/d" to folder("d")), inTest.generation()), `is`(true))

		assertThat(inTest["/a"], `is`(notNullValue()))
		assertThat(inTest["/a/b"], `is`(nullValue()))
		assertThat(inTest["/a/b/c"], `is`(nullValue()))
		assertThat(inTest["/a/d"], `is`(notNullValue()))
	}

	@Test
	fun testChildrenReadBeforeARemovalAreNotReplaced() {
		inTest.add("/a/b", folder("b"), inTest.generation())
		val generation = inTest.generation()

		inTest.removeUid("x")

		assertThat(inTest.replaceChildren("/a", mapOf("/a/d" to folder("d")), generation), `is`(false))
		assertThat(inTest["/a/b"], `is`(notNullValue()))
		assertThat(inTest["/a/d"], `is`(nullValue()))
	}

	private fun folder(uid: String): ProtonNodeInfo {
		return ProtonNodeInfo(uid, "parent", uid, true, null, null, null, false, "scope")
	}
}
