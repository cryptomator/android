package org.cryptomator.data.cloud.protondrive

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.notNullValue
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class ProtonDriveIdCacheTest {

	private val inTest = ProtonDriveIdCache()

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

		assertThat(inTest.replaceChildren("/a", "a", mapOf("/a/d" to folder("d")), inTest.generation()), `is`(true))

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

		assertThat(inTest.replaceChildren("/a", "a", mapOf("/a/d" to folder("d")), generation), `is`(false))
		assertThat(inTest["/a/b"], `is`(notNullValue()))
		assertThat(inTest["/a/d"], `is`(nullValue()))
	}

	@Test
	fun testListedFolderIsCompleteAndItsMissingChildrenAreAbsent() {
		inTest.add("/a", folder("a"), inTest.generation())

		assertThat(inTest.replaceChildren("/a", "a", mapOf("/a/b" to folder("b")), inTest.generation()), `is`(true))

		assertThat(inTest.isComplete("/a"), `is`(true))
		assertThat(inTest.isKnownAbsent("/a/x"), `is`(true))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
		// only the direct children are known
		assertThat(inTest.isKnownAbsent("/a/b/x"), `is`(false))
	}

	@Test
	fun testListedRootIsComplete() {
		inTest.replaceChildren("", "root", mapOf("/a" to folder("a")), inTest.generation())

		assertThat(inTest.isKnownAbsent("/x"), `is`(true))
		assertThat(inTest.isKnownAbsent(""), `is`(false))
	}

	@Test
	fun testFolderWithoutCachedEntryIsNotMarkedComplete() {
		inTest.replaceChildren("/a", "a", mapOf("/a/b" to folder("b")), inTest.generation())

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/x"), `is`(false))
	}

	@Test
	fun testListingWithoutACachedChildIsNotTrustedAsComplete() {
		inTest.add("/a", folder("a"), inTest.generation())
		// added by an upload that finished while the listing was read
		inTest.add("/a/new", folder("new"), inTest.generation())

		assertThat(inTest.replaceChildren("/a", "a", mapOf("/a/b" to folder("b")), inTest.generation()), `is`(true))

		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testOutdatedListingDoesNotMarkTheFolder() {
		inTest.add("/a", folder("a"), inTest.generation())
		val generation = inTest.generation()
		inTest.removeUid("x")

		assertThat(inTest.replaceChildren("/a", "a", emptyMap(), generation), `is`(false))

		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testCreatedFolderIsComplete() {
		assertThat(inTest.addCreatedFolder("/a", folder("a"), inTest.generation()), `is`(true))

		assertThat(inTest.isComplete("/a"), `is`(true))
		assertThat(inTest.isKnownAbsent("/a/x"), `is`(true))
	}

	@Test
	fun testFolderCreatedWhileTheCacheChangedIsNotAdded() {
		val generation = inTest.generation()
		inTest.removeUid("x")

		assertThat(inTest.addCreatedFolder("/a", folder("a"), generation), `is`(false))

		assertThat(inTest["/a"], `is`(nullValue()))
		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testRejectedChildDropsTheMarkOfItsFolder() {
		inTest.addCreatedFolder("/a", folder("a"), inTest.generation())
		val generation = inTest.generation()
		inTest.forgetFolder("other")

		assertThat(inTest.add("/a/b", folder("b"), generation), `is`(false))

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
	}

	@Test
	fun testRejectedCreatedFolderDropsTheMarkOfItsParent() {
		inTest.addCreatedFolder("/a", folder("a"), inTest.generation())
		val generation = inTest.generation()
		inTest.forgetFolder("other")

		assertThat(inTest.addCreatedFolder("/a/b", folder("b"), generation), `is`(false))

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
	}

	@Test
	fun testListingReadBeforeARejectedChildDoesNotMarkTheFolder() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.forgetFolder("other")
		val listingGeneration = inTest.generation()
		inTest.add("/a/b", folder("b"), listingGeneration - 1)

		assertThat(inTest.replaceChildren("/a", "a", emptyMap(), listingGeneration), `is`(false))

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
	}

	@Test
	fun testAddingAChildKeepsTheFolderComplete() {
		inTest.addCreatedFolder("/a", folder("a"), inTest.generation())

		inTest.add("/a/b", folder("b"), inTest.generation())

		assertThat(inTest.isComplete("/a"), `is`(true))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
	}

	@Test
	fun testRemovingAChildDropsTheMarkOfItsFolder() {
		completeFolderWithChild()

		inTest.remove("/a/b")

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/b"), `is`(false))
	}

	@Test
	fun testRemovingAFolderDropsItsMarkAndThoseOfItsDescendants() {
		completeFolderWithChild()
		inTest.addCreatedFolder("/a/b/c", folder("c"), inTest.generation())

		inTest.remove("/a")

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isComplete("/a/b/c"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/b/c/x"), `is`(false))
	}

	@Test
	fun testRemovingTheUidOfAChildDropsTheMarkOfItsFolder() {
		completeFolderWithChild()

		inTest.removeUid("b")

		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testRemovingTheUidOfAFolderDropsItsMark() {
		completeFolderWithChild()

		inTest.removeUid("a")

		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testRemovingTheUidOfTheRootDropsItsMark() {
		inTest.replaceChildren("", "root", emptyMap(), inTest.generation())

		inTest.removeUid("root")

		assertThat(inTest.isKnownAbsent("/x"), `is`(false))
	}

	@Test
	fun testForgettingAFolderDropsItsMarkOnly() {
		completeFolderWithChild()
		inTest.addCreatedFolder("/d", folder("d"), inTest.generation())
		val generation = inTest.generation()

		inTest.forgetFolder("a")

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest["/a/b"], `is`(notNullValue()))
		assertThat(inTest.isComplete("/d"), `is`(true))
		// a listing that was read before can't mark it again
		assertThat(inTest.replaceChildren("/a", "a", mapOf("/a/b" to folder("b")), generation), `is`(false))
	}

	@Test
	fun testForgettingTheRootDropsItsMark() {
		inTest.replaceChildren("", "root", emptyMap(), inTest.generation())

		inTest.forgetFolder("root")

		assertThat(inTest.isKnownAbsent("/x"), `is`(false))
	}

	@Test
	fun testClearDropsAllMarks() {
		completeFolderWithChild()

		inTest.clear()

		assertThat(inTest.isComplete("/a"), `is`(false))
		assertThat(inTest.isKnownAbsent("/a/x"), `is`(false))
	}

	@Test
	fun testReplacingTheUidOfAFolderDropsItsMark() {
		completeFolderWithChild()

		inTest.add("/a", folder("otherA"), inTest.generation())

		assertThat(inTest.isComplete("/a"), `is`(false))
	}

	@Test
	fun testEvictingAChildDropsTheMarkOfItsFolder() {
		val small = ProtonDriveIdCache(4)
		small.add("/a", folder("a"), small.generation())
		small.replaceChildren("/a", "a", mapOf("/a/b" to folder("b"), "/a/c" to folder("c")), small.generation())
		small.addCreatedFolder("/d", folder("d"), small.generation())
		assertThat(small.isComplete("/a"), `is`(true))

		// evicts the least recently used entry, /a/b
		small["/a"]
		small["/a/c"]
		small["/d"]
		small.add("/e", folder("e"), small.generation())

		assertThat(small["/a/b"], `is`(nullValue()))
		assertThat(small.isComplete("/a"), `is`(false))
		assertThat(small.isKnownAbsent("/a/b"), `is`(false))
		assertThat(small.isComplete("/d"), `is`(true))
	}

	@Test
	fun testEvictingAFolderDropsItsMark() {
		val small = ProtonDriveIdCache(2)
		small.addCreatedFolder("/a", folder("a"), small.generation())
		small.add("/b", folder("b"), small.generation())

		small.add("/c", folder("c"), small.generation())

		assertThat(small["/a"], `is`(nullValue()))
		assertThat(small.isComplete("/a"), `is`(false))
	}

	@Test
	fun testListingLargerThanTheCacheIsNotComplete() {
		val small = ProtonDriveIdCache(2)
		small.add("/a", folder("a"), small.generation())

		small.replaceChildren("/a", "a", mapOf("/a/b" to folder("b"), "/a/c" to folder("c"), "/a/d" to folder("d")), small.generation())

		assertThat(small.isComplete("/a"), `is`(false))
		assertThat(small.isKnownAbsent("/a/b"), `is`(false))
	}

	private fun completeFolderWithChild() {
		inTest.add("/a", folder("a"), inTest.generation())
		inTest.replaceChildren("/a", "a", mapOf("/a/b" to folder("b")), inTest.generation())
		assertThat(inTest.isComplete("/a"), `is`(true))
	}

	private fun folder(uid: String): ProtonNodeInfo {
		return ProtonNodeInfo(uid, "parent", uid, true, null, null, null, false, "scope")
	}
}
