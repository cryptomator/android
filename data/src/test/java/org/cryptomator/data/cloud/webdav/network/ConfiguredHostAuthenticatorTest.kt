package org.cryptomator.data.cloud.webdav.network

import com.burgstaller.okhttp.AuthenticationCacheInterceptor
import com.burgstaller.okhttp.digest.CachingAuthenticator
import com.burgstaller.okhttp.digest.Credentials
import org.hamcrest.CoreMatchers
import org.hamcrest.MatcherAssert
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.concurrent.ConcurrentHashMap
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response

class ConfiguredHostAuthenticatorTest {

	private lateinit var configuredServer: MockWebServer
	private lateinit var redirectTarget: MockWebServer

	@BeforeEach
	fun setup() {
		configuredServer = MockWebServer()
		configuredServer.start()
		redirectTarget = MockWebServer()
		redirectTarget.start()
	}

	@AfterEach
	fun tearDown() {
		configuredServer.close()
		redirectTarget.close()
	}

	@Test
	@DisplayName("credentials are sent to the configured server and reused for the following request")
	fun testCredentialsAreSentToTheConfiguredServer() {
		configuredServer.enqueue(basicChallenge())
		configuredServer.enqueue(MockResponse.Builder().code(207).build())
		configuredServer.enqueue(MockResponse.Builder().code(207).build())

		val handler = redirectHandlerFor(configuredUrl())

		handler.executeFollowingRedirects(propfind(configuredUrl())).use { response ->
			MatcherAssert.assertThat(response.code, CoreMatchers.`is`(207))
		}
		handler.executeFollowingRedirects(propfind(configuredUrl())).use { response ->
			MatcherAssert.assertThat(response.code, CoreMatchers.`is`(207))
		}

		val authorizations = recordedRequests(configuredServer).map { it.headers["Authorization"] }
		MatcherAssert.assertThat(authorizations, CoreMatchers.`is`(listOf(null, BASIC_CREDENTIALS, BASIC_CREDENTIALS)))
	}

	/**
	 * A server the configured one redirects to must not receive the credentials by asking for them.
	 * see https://github.com/cryptomator/android/security/advisories/GHSA-8q3h-3qm4-px68
	 */
	@Test
	@DisplayName("credentials are not sent to another host the configured server redirects to")
	fun testCredentialsAreNotSentToAnotherHost() {
		configuredServer.enqueue(basicChallenge())
		configuredServer.enqueue(redirectTo(otherHostUrl()))
		redirectTarget.enqueue(basicChallenge())

		val handler = redirectHandlerFor(configuredUrl())

		handler.executeFollowingRedirects(propfind(configuredUrl())).use { response ->
			MatcherAssert.assertThat(response.code, CoreMatchers.`is`(401))
		}

		val requestsToRedirectTarget = recordedRequests(redirectTarget)
		MatcherAssert.assertThat(requestsToRedirectTarget.size, CoreMatchers.`is`(1))
		MatcherAssert.assertThat(requestsToRedirectTarget.first().headers["Authorization"], CoreMatchers.nullValue())
	}

	@Test
	@DisplayName("credentials are sent to another port of the configured host it redirects to")
	fun testCredentialsAreSentToAnotherPortOfTheConfiguredHost() {
		configuredServer.enqueue(redirectTo(sameHostUrl()))
		redirectTarget.enqueue(basicChallenge())
		redirectTarget.enqueue(MockResponse.Builder().code(207).build())

		val handler = redirectHandlerFor(configuredUrl())

		handler.executeFollowingRedirects(propfind(configuredUrl())).use { response ->
			MatcherAssert.assertThat(response.code, CoreMatchers.`is`(207))
		}

		val authorizations = recordedRequests(redirectTarget).map { it.headers["Authorization"] }
		MatcherAssert.assertThat(authorizations, CoreMatchers.`is`(listOf(null, BASIC_CREDENTIALS)))
	}

	@ParameterizedTest(name = "configured {0}, challenge from {1}: authenticates = {2}")
	@CsvSource(
		"https://example.com/dav/, https://example.com/dav/, true",
		"https://example.com/dav/, https://example.com:8443/, true",
		"http://example.com/dav/, https://example.com/dav/, true",
		"http://example.com/dav/, http://example.com:8080/, true",
		"https://example.com/dav/, https://EXAMPLE.com/dav/, true",
		"https://example.com/dav/, http://example.com/dav/, false",
		"https://example.com/dav/, https://evil.example/dav/, false",
		"https://example.com/dav/, https://example.com.evil.example/, false",
		"https://example.com/dav/, https://sub.example.com/, false",
		"http://example.com/dav/, http://evil.example/dav/, false",
	)
	fun testAuthenticatesChallengesOfTheConfiguredHostOnly(configuredUrl: String, challengingUrl: String, authenticates: Boolean) {
		val authenticated = Request.Builder().url(challengingUrl).header("Authorization", BASIC_CREDENTIALS).build()
		val inTest = ConfiguredHostAuthenticator(configuredUrl.toHttpUrl(), Authenticator { _, _ -> authenticated })

		val challenge = Response.Builder() //
			.request(Request.Builder().url(challengingUrl).build()) //
			.protocol(Protocol.HTTP_1_1) //
			.code(401) //
			.message("Unauthorized") //
			.build()

		MatcherAssert.assertThat(inTest.authenticate(null, challenge), CoreMatchers.`is`(if (authenticates) authenticated else null))
	}

	private fun redirectHandlerFor(configuredUrl: HttpUrl): WebDavRedirectHandler {
		val authCache: Map<String, CachingAuthenticator> = ConcurrentHashMap()
		val client = OkHttpClient.Builder() //
			.followRedirects(false) //
			.authenticator(WebDavCompatibleHttpClient.httpAuthenticator(configuredUrl, Credentials(USERNAME, PASSWORD), authCache)) //
			.addInterceptor(AuthenticationCacheInterceptor(authCache)) //
			.build()
		return WebDavRedirectHandler(client)
	}

	private fun configuredUrl(): HttpUrl = configuredServer.url("/vault/").newBuilder().host("127.0.0.1").build()

	private fun sameHostUrl(): HttpUrl = redirectTarget.url("/vault/").newBuilder().host("127.0.0.1").build()

	private fun otherHostUrl(): HttpUrl = redirectTarget.url("/vault/").newBuilder().host("localhost").build()

	private fun propfind(url: HttpUrl): Request = Request.Builder().url(url).method("PROPFIND", null).build()

	private fun basicChallenge(): MockResponse = MockResponse.Builder().code(401).addHeader("WWW-Authenticate", "Basic realm=\"dav\"").build()

	private fun redirectTo(url: HttpUrl): MockResponse = MockResponse.Builder().code(302).addHeader("Location", url.toString()).build()

	private fun recordedRequests(server: MockWebServer): List<RecordedRequest> {
		return (0 until server.requestCount).map { server.takeRequest() }
	}

	companion object {

		private const val USERNAME = "u"
		private const val PASSWORD = "p"
		private const val BASIC_CREDENTIALS = "Basic dTpw"

	}
}
