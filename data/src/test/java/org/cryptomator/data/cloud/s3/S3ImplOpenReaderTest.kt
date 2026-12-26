package org.cryptomator.data.cloud.s3

import android.content.Context
import org.cryptomator.domain.S3Cloud
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NoSuchCloudFileException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
import io.minio.MinioClient
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class S3ImplOpenReaderTest {

	private val server = MockWebServer()
	private val cloud = S3Cloud.aS3Cloud().withS3Bucket("bucket").withAccessKey("access").withSecretKey("secret").build()
	private val file = S3CloudNodeFactory.file(RootS3Folder(cloud), "a")

	@BeforeEach
	fun setup() {
		server.start()
	}

	@AfterEach
	fun tearDown() {
		server.close()
	}

	@Test
	fun `parts of one version of an object are read`() {
		server.enqueue(range("bytes 2-4/10", "cde", "\"a\""))
		server.enqueue(range("bytes 0-1/10", "ab", "\"b\""))
		val inTest = reader()

		assertArrayEquals("cde".toByteArray(), inTest.read(2, 3))
		assertEquals("bytes=2-4", server.takeRequest().headers["Range"])
		assertEquals(10, inTest.size)
		assertThrows<FatalBackendException> { inTest.read(0, 2) }
	}

	@Test
	fun `an object that is gone is reported as such`() {
		server.enqueue(MockResponse.Builder().code(404).setHeader("Content-Type", "application/xml").body("<Error><Code>NoSuchKey</Code></Error>").build())

		assertThrows<NoSuchCloudFileException> { reader().read(0, 1) }
	}

	private fun reader() = S3Impl(cloud, client(), mock<Context>()).openReader(file)

	private fun client() = MinioClient.builder().endpoint(server.url("/").toString()).region("us-east-1").credentials("access", "secret").build()

	private fun range(range: String, body: String, etag: String): MockResponse {
		return MockResponse.Builder().code(206).setHeader("Content-Range", range).setHeader("ETag", etag).body(body).build()
	}
}
