package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.proton.drive.sdk.SdkHttpRequest
import me.proton.drive.sdk.SdkHttpRequestType
import me.proton.drive.sdk.SdkHttpResponse
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl

class ProtonSdkHttpClientTest {

	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()
	private val responses = RecordingResponses()
	private val httpClient = ProtonDriveHttpClient.create().newBuilder().addInterceptor(responses).build()
	private val sessions = FakeSessions()
	private val inTest = ProtonSdkHttpClient(httpClient, sessions)

	@Test
	fun testApiRequestCarriesTheSessionAndTheAppVersion() {
		responses.add(200, "{}")

		execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", "$API/drive/volumes", mapOf("Accept" to "application/vnd.protonmail.v1+json") + SDK_SESSION_HEADERS, null, 0))

		val request = responses.requests.single().request
		assertThat(request.headers("x-pm-uid"), `is`(listOf("uid")))
		assertThat(request.headers("Authorization"), `is`(listOf("Bearer accessToken")))
		assertThat(request.header("x-pm-appversion"), `is`(ProtonAppVersion.current))
		assertThat(request.header("Accept"), `is`("application/vnd.protonmail.v1+json"))
	}

	@Test
	fun testRequestsToOtherHostsCarryNoSession() {
		responses.add(200)
		responses.add(200)

		execute(SdkHttpRequest(SdkHttpRequestType.STORAGE_DOWNLOAD, "GET", "https://storage.proton.me/blocks/block", SDK_SESSION_HEADERS, null, 0))
		execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", "http://drive-api.proton.me/drive/volumes", SDK_SESSION_HEADERS, null, 0))

		assertThat(responses.requestCount, `is`(2))
		responses.requests.forEach {
			assertThat(it.request.header("x-pm-uid"), `is`(nullValue()))
			assertThat(it.request.header("Authorization"), `is`(nullValue()))
		}
		assertThat(sessions.currentCount, `is`(0))
	}

	@ParameterizedTest
	@EnumSource(value = SdkHttpRequestType::class, names = ["API"], mode = EnumSource.Mode.EXCLUDE)
	fun testStorageRequestsToTheApiHostCarryNoSession(type: SdkHttpRequestType) {
		responses.add(200)

		execute(SdkHttpRequest(type, "POST", "$API/storage/blocks", SDK_SESSION_HEADERS, ByteArrayInputStream(ByteArray(3)), 3))

		val request = responses.requests.single().request
		assertThat(request.header("x-pm-uid"), `is`(nullValue()))
		assertThat(request.header("Authorization"), `is`(nullValue()))
		assertThat(sessions.currentCount, `is`(0))
	}

	@Test
	fun testRedirectToAnotherHostCarriesNoSession() {
		val apiServer = MockWebServer()
		val otherServer = MockWebServer()
		try {
			apiServer.start()
			otherServer.start()
			val apiUrl = apiServer.url("/drive/volumes").newBuilder().host("127.0.0.1").build()
			val otherUrl = otherServer.url("/elsewhere").newBuilder().host("localhost").build()
			apiServer.enqueue(MockResponse.Builder().code(302).addHeader("Location", otherUrl.toString()).build())
			otherServer.enqueue(MockResponse.Builder().code(200).build())
			// the local server stands in for Proton's API host
			val isApiUrl = { url: HttpUrl -> url.host == apiUrl.host && url.port == apiUrl.port }
			val client = ProtonSdkHttpClient(ProtonDriveHttpClient.create(isApiUrl), sessions, isApiUrl)

			val response = runBlocking { client.execute(SdkHttpRequest(SdkHttpRequestType.API, "GET", apiUrl.toString(), emptyMap(), null, 0)) }
			response.body?.close()

			assertThat(response.statusCode, `is`(200))
			val toApi = apiServer.takeRequest()
			assertThat(toApi.headers["x-pm-uid"], `is`("uid"))
			assertThat(toApi.headers["Authorization"], `is`("Bearer accessToken"))
			val redirected = otherServer.takeRequest()
			assertThat(redirected.headers["x-pm-uid"], `is`(nullValue()))
			assertThat(redirected.headers["Authorization"], `is`(nullValue()))
		} finally {
			apiServer.close()
			otherServer.close()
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
	fun testFailedRefreshEndsWithA401AndSticksUntilTheSessionIsReplaced() {
		val failure = WrongCredentialsException(cloud)
		sessions.refreshFailure = failure
		responses.add(401)

		val response = execute(apiPost("{}"))

		assertThat(response.statusCode, `is`(401))
		assertThat(responses.requestCount, `is`(1))
		assertSame(failure, inTest.authenticationFailure())
		assertSame(failure, inTest.authenticationFailure())

		val afterFailure = execute(apiPost("{}"))

		assertThat(afterFailure.statusCode, `is`(401))
		assertThat(responses.requestCount, `is`(1))
		assertThat(sessions.refreshCount, `is`(1))
		assertSame(failure, inTest.authenticationFailure())

		sessions.session = ProtonSession("newUid", "newAccessToken", "newRefreshToken")
		responses.add(200)

		val afterLogin = execute(apiPost("{}"))

		assertThat(afterLogin.statusCode, `is`(200))
		assertThat(responses.requests.last().request.header("x-pm-uid"), `is`("newUid"))
		assertThat(inTest.authenticationFailure(), `is`(nullValue()))
	}

	@Test
	fun testFailedLoadingOfTheSessionEndsWithA401WithoutSendingTheRequest() {
		val failure = WrongCredentialsException(cloud)
		sessions.currentFailure = failure

		val response = execute(apiPost("{}"))

		assertThat(response.statusCode, `is`(401))
		assertThat(responses.requestCount, `is`(0))
		assertSame(failure, inTest.authenticationFailure())
	}

	@Test
	fun testConcurrentlyFailingCallsAllSeeTheAuthenticationFailure() {
		val failure = WrongCredentialsException(cloud)
		sessions.refreshFailure = failure
		sessions.refreshGate = CountDownLatch(2)
		responses.add(401)
		responses.add(401)

		val codes = runBlocking(Dispatchers.IO) {
			listOf(async { inTest.execute(apiPost("{}")) }, async { inTest.execute(apiPost("{}")) }).awaitAll().map { it.statusCode }
		}

		assertThat(codes, `is`(listOf(401, 401)))
		assertThat(sessions.refreshCount, `is`(2))
		// each failed SDK call asks for the failure, and none of them consumes it for the other
		assertSame(failure, inTest.authenticationFailure())
		assertSame(failure, inTest.authenticationFailure())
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

		@Volatile
		var session = ProtonSession("uid", "accessToken", "refreshToken")

		@Volatile
		var currentFailure: RuntimeException? = null

		@Volatile
		var refreshFailure: RuntimeException? = null

		/**
		 * Holds each refresh until as many refreshes as the gate counts are running.
		 */
		@Volatile
		var refreshGate: CountDownLatch? = null

		private val currents = AtomicInteger()
		private val refreshes = AtomicInteger()

		val currentCount: Int
			get() = currents.get()

		val refreshCount: Int
			get() = refreshes.get()

		override fun current(): ProtonSession {
			currents.incrementAndGet()
			currentFailure?.let { throw it }
			return session
		}

		override fun refresh(rejected: ProtonSession): ProtonSession {
			refreshes.incrementAndGet()
			refreshGate?.let { gate ->
				gate.countDown()
				assertThat(gate.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), `is`(true))
			}
			refreshFailure?.let { throw it }
			session = ProtonSession("refreshedUid", "refreshedAccessToken", "refreshedRefreshToken")
			return session
		}
	}

	companion object {

		private const val API = "https://drive-api.proton.me"
		private const val TIMEOUT_SECONDS = 10L
		private val SDK_SESSION_HEADERS = mapOf("Authorization" to "Bearer sdkAccessToken", "x-pm-uid" to "sdkUid")
	}
}
