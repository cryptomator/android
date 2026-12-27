package org.cryptomator.presentation.model.comparator

internal object NaturalNameComparator : Comparator<String> {

	override fun compare(o1: String, o2: String): Int {
		var i = 0
		var j = 0
		while (i < o1.length && j < o2.length) {
			if (isDigit(o1[i]) && isDigit(o2[j])) {
				val end1 = digitRunEnd(o1, i)
				val end2 = digitRunEnd(o2, j)
				val result = o1.substring(i, end1).toBigInteger().compareTo(o2.substring(j, end2).toBigInteger())
				if (result != 0) {
					return result
				}
				i = end1
				j = end2
			} else {
				val codePoint1 = o1.codePointAt(i)
				val codePoint2 = o2.codePointAt(j)
				val result = foldCase(codePoint1).compareTo(foldCase(codePoint2))
				if (result != 0) {
					return result
				}
				i += Character.charCount(codePoint1)
				j += Character.charCount(codePoint2)
			}
		}
		val result = (o1.length - i).compareTo(o2.length - j)
		return if (result != 0) result else o1.compareTo(o2, true)
	}

	private fun isDigit(char: Char) = char in '0'..'9'

	private fun digitRunEnd(name: String, start: Int): Int {
		var end = start
		while (end < name.length && isDigit(name[end])) {
			end++
		}
		return end
	}

	private fun foldCase(codePoint: Int) = Character.toLowerCase(Character.toUpperCase(codePoint))
}
