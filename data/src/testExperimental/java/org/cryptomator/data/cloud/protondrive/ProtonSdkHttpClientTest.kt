package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import me.proton.drive.sdk.SdkHttpRequest
import me.proton.drive.sdk.SdkHttpRequestType
import me.proton.drive.sdk.SdkHttpResponse

class ProtonSdkHttpClientTest {

	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()
	private val responses = RecordingResponses()
	private val httpClient = ProtonDriveHttpClient.create().newBuilder().addInterceptor(responses).build()
	private val sessions = FakeSessions()
	private val inTest = ProtonSdkHttpClient(httpClient, sessions)

	@Test
	fun testApiRequestCarriesTheSessionAndTheAppVersion() {
		responses.add(200, "{}")

		execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", "$API/drive/volumes", mapOf("Accept" to "application/vnd.protonmail.v1+json"), null, 0))

		val request = responses.requests.single().request
		assertThat(request.header("x-pm-uid"), `is`("uid"))
		assertThat(request.header("Authorization"), `is`("Bearer accessToken"))
		assertThat(request.header("x-pm-appversion"), `is`(ProtonAppVersion.current))
		assertThat(request.header("Accept"), `is`("application/vnd.protonmail.v1+json"))
	}

	@Test
	fun testRequestsToOtherHostsCarryNoSession() {
		responses.add(200)
		responses.add(200)

		execute(SdkHttpRequest(SdkHttpRequestType.STORAGE_DOWNLOAD, "GET", "https://storage.proton.me/blocks/block", emptyMap(), null, 0))
		execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", "http://drive-api.proton.me/drive/volumes", emptyMap(), null, 0))

		responses.requests.forEach {
			assertThat(it.request.header("x-pm-uid"), `is`(nullValue()))
			assertThat(it.request.header("Authorization"), `is`(nullValue()))
		}
	}

	@Test
	fun testRejectedApiRequestIsReplayedOnceWithTheRefreshedSession() {
		responses.add(401)
		responses.add(200, "ok")

		val response = execute(apiPost("""{"Name":"value"}"""))

		assertThat(response.statusCode, `is`(200))
		assertThat(sessions.refreshCount, `is`(1))
		val (rejected, replayed) = responses.requests
		assertThat(replayed.request.header("x-pm-uid"), `is`("refreshedUid"))
		assertThat(replayed.request.header("Authorization"), `is`("Bearer refreshedAccessToken"))
		assertThat(String(replayed.body!!), `is`("""{"Name":"value"}"""))
		assertThat(String(rejected.body!!), `is`("""{"Name":"value"}"""))
	}

	@Test
	fun testSecondRejectionIsReturnedWithoutAnotherRefresh() {
		responses.add(401)
		responses.add(401)

		val response = execute(apiPost("{}"))

		assertThat(response.statusCode, `is`(401))
		assertThat(sessions.refreshCount, `is`(1))
		assertThat(responses.requestCount, `is`(2))
	}

	@Test
	fun testFailedRefreshEndsWithA401AndIsReported() {
		val failure = WrongCredentialsException(cloud)
		sessions.refreshFailure = failure
		responses.add(401)

		val response = execute(apiPost("{}"))

		assertThat(response.statusCode, `is`(401))
		assertThat(responses.requestCount, `is`(1))
		assertThat(inTest.takeAuthenticationFailure() === failure, `is`(true))
		assertThat(inTest.takeAuthenticationFailure(), `is`(nullValue()))
	}

	@Test
	fun testRejectedStorageRequestIsNotRefreshed() {
		responses.add(401)

		val response = execute(SdkHttpRequest(SdkHttpRequestType.STORAGE_UPLOAD, "POST", "$API/storage/blocks", emptyMap(), ByteArrayInputStream(ByteArray(3)), 3))

		assertThat(response.statusCode, `is`(401))
		assertThat(sessions.refreshCount, `is`(0))
	}

	@ParameterizedTest
	@ValueSource(ints = [429, 500, 503])
	fun testTemporaryErrorsAreLeftToTheSdk(code: Int) {
		responses.add(code, headers = mapOf("Retry-After" to "0"))

		val response = execute(apiPost("{}"))

		assertThat(response.statusCode, `is`(code))
		assertThat(responses.requestCount, `is`(1))
	}

	@Test
	fun testStorageBodyIsStreamedWithItsLengthAndType() {
		responses.add(200)
		val content = byteArrayOf(1, 2, 3, 4, 5)

		execute(SdkHttpRequest(SdkHttpRequestType.STORAGE_UPLOAD, "POST", "https://storage.proton.me/blocks", mapOf("Content-Type" to "application/octet-stream"), ByteArrayInputStream(content), 5))

		val recorded = responses.requests.single()
		val body = recorded.request.body!!
		assertThat(body.isOneShot(), `is`(true))
		assertThat(body.contentLength(), `is`(5L))
		assertThat(body.contentType().toString(), `is`("application/octet-stream"))
		assertThat(recorded.body!!.toList(), `is`(content.toList()))
	}

	@Test
	fun testResponseIsPassedOn() {
		responses.add(200, "content", mapOf("X-Custom" to "value"))

		val response = execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", "$API/drive/volumes", emptyMap(), null, 0))

		assertThat(response.headers["x-custom"], `is`(listOf("value")))
		assertThat(response.body!!.use { String(it.readBytes()) }, `is`("content"))
	}

	private fun apiPost(body: String): SdkHttpRequest {
		val bytes = body.toByteArray()
		return SdkHttpRequest(SdkHttpRequestType.API, "POST", "$API/drive/folders", mapOf("Content-Type" to "application/json"), ByteArrayInputStream(bytes), bytes.size.toLong())
	}

	private fun execute(request: SdkHttpRequest): SdkHttpResponse {
		return runBlocking { inTest.execute(request) }
	}

	private class FakeSessions : ProtonSessionProvider {

		private var session = ProtonSession("uid", "accessToken", "refreshToken")
		var refreshCount = 0
		var refreshFailure: RuntimeException? = null

		override fun current(): ProtonSession {
			return session
		}

		override fun refresh(rejected: ProtonSession): ProtonSession {
			refreshCount++
			refreshFailure?.let { throw it }
			session = ProtonSession("refreshedUid", "refreshedAccessToken", "refreshedRefreshToken")
			return session
		}
	}

	companion object {

		private const val API = "https://drive-api.proton.me"
	}
}
