package org.cryptomator.presentation.docprovider

import android.system.ErrnoException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.repository.CloudFileReader
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.io.IOException

class StreamCallbackTest {

	private val reader: CloudFileReader = mock()
	private var used = 0
	private var released = 0
	private val inTest = StreamCallback(reader, { used++ }, { released++ })

	@Test
	fun `a read returns what was read and counts as use`() {
		whenever(reader.read(7, 4)).thenReturn(byteArrayOf(1, 2, 3))
		val data = ByteArray(4)

		assertEquals(3, inTest.onRead(7, 4, data))

		assertArrayEquals(byteArrayOf(1, 2, 3, 0), data)
		assertEquals(1, used)
	}

	@Test
	fun `a read that fails is an error, not the end of the file, and doesn't count as use`() {
		whenever(reader.read(any(), any())).thenThrow(FatalBackendException("changed")).thenAnswer { throw MissingCryptorException() }

		repeat(2) { assertThrows<ErrnoException> { inTest.onRead(0, 4, ByteArray(4)) } }

		assertEquals(0, used)
	}

	@Test
	fun `the app is told about the release even if closing fails`() {
		whenever(reader.close()).thenAnswer { throw IOException() }

		assertThrows<IOException> { inTest.onRelease() }

		assertEquals(1, released)
	}
}
