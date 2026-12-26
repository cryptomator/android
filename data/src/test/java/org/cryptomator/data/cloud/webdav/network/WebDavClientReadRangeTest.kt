package org.cryptomator.data.cloud.webdav.network

import org.cryptomator.data.cloud.HttpRangeReader
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.PartialReadNotSupportedException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer

class WebDavClientReadRangeTest {

	private val server = MockWebServer()
	private val httpClient: WebDavCompatibleHttpClient = mock()
	private val client = WebDavClient(httpClient)
	private val inTest = HttpRangeReader { first, last -> client.readRange(server.url("/file").toString(), first, last) }
	private val content = ByteArray(100) { it.toByte() }

	@BeforeEach
	fun setup() {
		server.start()
		val okHttp = OkHttpClient()
		whenever(httpClient.execute(any())).thenAnswer { okHttp.newCall(it.getArgument<Request.Builder>(0).build()).execute() }
	}

	@AfterEach
	fun tearDown() {
		server.close()
	}

	@Test
	fun `exactly the requested bytes are read`() {
		server.enqueue(range(10, 19))

		assertArrayEquals(content.copyOfRange(10, 20), inTest.read(10, 10))

		assertEquals("bytes=10-19", server.takeRequest().headers["Range"])
		assertEquals(100, inTest.size)
	}

	@Test
	fun `a read beyond the end stops at the end`() {
		server.enqueue(range(90, 99))

		assertArrayEquals(content.copyOfRange(90, 100), inTest.read(90, 50))
	}

	@Test
	fun `a server that ignores the range isn't supported, rather than taking the start of the file for the range`() {
		server.enqueue(response(200, content))

		assertThrows<PartialReadNotSupportedException> { inTest.read(10, 10) }
	}

	@Test
	fun `a range without position, known size or version isn't supported`() {
		server.enqueue(range(10, 19) { removeHeader("Content-Range") })
		server.enqueue(range(10, 19) { setHeader("Content-Range", "bytes 10-19/*") })
		server.enqueue(range(10, 19) { removeHeader("ETag") })
		server.enqueue(range(10, 19) { setHeader("Content-Encoding", "gzip") })

		repeat(4) { assertThrows<PartialReadNotSupportedException> { inTest.read(10, 10) } }
	}

	@Test
	fun `another range than the requested one fails`() {
		server.enqueue(range(0, 9))
		server.enqueue(range(10, 18))

		repeat(2) { assertThrows<FatalBackendException> { inTest.read(10, 10) } }
	}

	@Test
	fun `a file that changed since the first read fails, also if it kept its size`() {
		server.enqueue(range(0, 9))
		server.enqueue(range(10, 19) { setHeader("ETag", "\"b\"") })
		server.enqueue(range(10, 19) { setHeader("Content-Range", "bytes 10-19/101") })
		inTest.read(0, 10)

		repeat(2) { assertThrows<FatalBackendException> { inTest.read(10, 10) } }
	}

	@Test
	fun `versions are told apart by modification date without an ETag`() {
		server.enqueue(range(0, 9) { removeHeader("ETag").setHeader("Last-Modified", "Sat, 26 Dec 2026 10:00:00 GMT") })
		server.enqueue(range(10, 19) { removeHeader("ETag").setHeader("Last-Modified", "Sat, 26 Dec 2026 10:00:01 GMT") })
		inTest.read(0, 10)

		assertThrows<FatalBackendException> { inTest.read(10, 10) }
	}

	@Test
	fun `a weak ETag that gets strong is the same version`() {
		server.enqueue(range(0, 9) { setHeader("ETag", "W/\"a\"") })
		server.enqueue(range(10, 19))
		inTest.read(0, 10)

		assertArrayEquals(content.copyOfRange(10, 20), inTest.read(10, 10))
	}

	@Test
	fun `a response that ends early is requested once more and then fails, rather than being taken for the end of the file`() {
		server.enqueue(range(10, 14) { setHeader("Content-Range", "bytes 10-19/100") })
		server.enqueue(range(10, 19))
		assertArrayEquals(content.copyOfRange(10, 20), inTest.read(10, 10))

		repeat(2) { server.enqueue(range(20, 24) { setHeader("Content-Range", "bytes 20-29/100") }) }
		assertThrows<FatalBackendException> { inTest.read(20, 10) }
		assertEquals(4, server.requestCount)
	}

	private fun range(first: Int, last: Int, change: MockResponse.Builder.() -> Unit = {}): MockResponse {
		return response(206, content.copyOfRange(first, last + 1)) {
			setHeader("Content-Range", "bytes $first-$last/100")
			setHeader("ETag", "\"a\"")
			change()
		}
	}

	private fun response(code: Int, body: ByteArray, change: MockResponse.Builder.() -> Unit = {}): MockResponse {
		return MockResponse.Builder().code(code).body(Buffer().write(body)).apply(change).build()
	}
}
