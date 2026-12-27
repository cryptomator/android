package org.cryptomator.presentation.model.comparator

import org.cryptomator.domain.CachedVaultFile
import org.cryptomator.domain.CachedVaultFolder
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.CloudNodeModel
import org.cryptomator.presentation.util.FileIcon
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Date

class CloudNodeModelNameComparatorTest {

	private val parent = CachedVaultFolder(null, "/a")

	@Test
	fun `numbered files are listed in counting order`() {
		assertOrder("1", "2", "3", "10", "11")
	}

	@Test
	fun `numbered folders are listed in counting order`() {
		val folders = listOf("10", "2", "11", "1", "3").map { folder(it) }

		assertEquals(listOf("1", "2", "3", "10", "11"), folders.sortedWith(CloudNodeModelNameAZComparator()).map { it.name })
		assertEquals(listOf("11", "10", "3", "2", "1"), folders.sortedWith(CloudNodeModelNameZAComparator()).map { it.name })
	}

	@Test
	fun `folders stay ahead of files`() {
		val nodes = listOf(file("a"), folder("b"), file("c"))

		assertEquals(listOf("b", "a", "c"), nodes.sortedWith(CloudNodeModelNameAZComparator()).map { it.name })
		assertEquals(listOf("b", "c", "a"), nodes.sortedWith(CloudNodeModelNameZAComparator()).map { it.name })
	}

	@Test
	fun `numbers count wherever they are in the name`() {
		assertOrder("img1.png", "img2.png", "img12.png")
		assertOrder("s1e2", "s1e10", "s2e1")
	}

	@Test
	fun `text is still compared ignoring case`() {
		assertOrder("A", "a1", "b", "C")
		assertOrder("file (1)", "file1")
	}

	@Test
	fun `letters outside the basic multilingual plane are compared ignoring case too`() {
		// Deseret: U+10428 is the lower case of U+10400, U+10401 is the next upper case letter
		assertOrder("𐐨 1", "𐐀 2", "𐐁")
	}

	@Test
	fun `numbers too large for a Long are compared by value`() {
		assertOrder("id 99999999999999999999", "id 100000000000000000000")
	}

	@Test
	fun `leading zeros only decide between otherwise equal names`() {
		assertOrder("01", "1", "2")
		assertOrder("1a2", "01a10")
		assertOrder("1", "01a")
		assertOrder("0", "00", "1")
		assertOrder("a00b", "a0c")
	}

	@Test
	fun `a name that ends early comes first`() {
		assertOrder("", "1", "a1", "a1b", "a2")
	}

	@Test
	fun `full width digits are not read as numbers`() {
		assertOrder("１０", "２")
	}

	private fun assertOrder(vararg expected: String) {
		val files = expected.reversed().map { file(it) }

		assertEquals(expected.toList(), files.sortedWith(CloudNodeModelNameAZComparator()).map { it.name })
		assertEquals(expected.reversed(), files.sortedWith(CloudNodeModelNameZAComparator()).map { it.name })
	}

	private fun file(name: String): CloudFileModel {
		return CloudFileModel(CachedVaultFile(parent, name, 3, Date(1_000), CachedVaultFile.Upload.NONE, null), FileIcon.UNKNOWN)
	}

	private fun folder(name: String): CloudFolderModel {
		return CloudFolderModel(CachedVaultFolder(null, "/a/$name"))
	}
}
