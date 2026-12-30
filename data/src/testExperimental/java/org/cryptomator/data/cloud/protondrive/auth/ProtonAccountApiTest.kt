package org.cryptomator.data.cloud.protondrive.auth

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.cryptomator.data.cloud.protondrive.ProtonAppVersion
import org.cryptomator.data.cloud.protondrive.ProtonBackoff
import org.cryptomator.data.cloud.protondrive.ProtonDriveHttpClient
import org.cryptomator.data.cloud.protondrive.ProtonSession
import org.cryptomator.data.cloud.protondrive.ProtonSessionProvider
import org.cryptomator.data.cloud.protondrive.RecordingResponses
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.Base64

class ProtonAccountApiTest {

	private val responses = RecordingResponses()
	private val httpClient = ProtonDriveHttpClient.create().newBuilder().addInterceptor(responses).build()
	private val sleeps = ArrayList<Long>()
	private val inTest = ProtonAccountApi(httpClient, ProtonBackoff(sleep = { sleeps.add(it) }))
	private val session = ProtonSession("uid", "accessToken", "refreshToken")

	@Test
	fun testEveryCallCarriesTheAppVersionAndOnlySessionCallsCarryTheSession() {
		responses.add(200, AUTH_INFO)
		responses.add(200, """{"Code":1000,"User":{"ID":"userId","Name":"user","Email":"user@proton.me","Keys":[]}}""")

		inTest.authInfo("user@proton.me")
		inTest.user(session)

		val (loginRequest, userRequest) = responses.requests.map { it.request }
		assertThat(loginRequest.header("x-pm-appversion"), `is`(ProtonAppVersion.current))
		assertThat(loginRequest.header("x-pm-uid"), `is`(nullValue()))
		assertThat(loginRequest.header("Authorization"), `is`(nullValue()))
		assertThat(userRequest.header("x-pm-appversion"), `is`(ProtonAppVersion.current))
		assertThat(userRequest.header("x-pm-uid"), `is`("uid"))
		assertThat(userRequest.header("Authorization"), `is`("Bearer accessToken"))
		assertThat(userRequest.url.toString(), `is`("https://drive-api.proton.me/core/v4/users"))
	}

	@Test
	fun testAuthInfoSendsTheUsernameAndParsesTheChallenge() {
		responses.add(200, AUTH_INFO)

		val info = inTest.authInfo("user@proton.me")

		val recorded = responses.requests.single()
		assertThat(recorded.request.method, `is`("POST"))
		assertThat(recorded.request.url.encodedPath, `is`("/auth/v4/info"))
		assertThat(body(recorded), `is`(JsonParser.parseString("""{"Username":"user@proton.me"}""")))
		assertThat(info.version, `is`(4))
		assertThat(info.srpSession, `is`("srpSession"))
		assertThat(info.twoFactor?.enabled, `is`(0))
	}

	@Test
	fun testAuthSendsTheProofs() {
		responses.add(200, """{"Code":1000,"UserID":"userId","UID":"uid","AccessToken":"a","RefreshToken":"r","ServerProof":"cHJvb2Y=","PasswordMode":1,"2FA":{"Enabled":1}}""")

		val auth = inTest.auth("user@proton.me", "ephemeral", "proof", "srpSession")

		val recorded = responses.requests.single()
		assertThat(recorded.request.url.encodedPath, `is`("/auth/v4"))
		assertThat(body(recorded), `is`(JsonParser.parseString("""{"Username":"user@proton.me","ClientEphemeral":"ephemeral","ClientProof":"proof","SRPSession":"srpSession"}""")))
		assertThat(auth.uid, `is`("uid"))
		assertThat(auth.passwordMode, `is`(1))
		assertThat(auth.twoFactor?.enabled, `is`(1))
	}

	@Test
	fun testRefreshSendsTheRefreshTokenWithTheUidOnly() {
		responses.add(200, """{"Code":1000,"UID":"uid","AccessToken":"newAccessToken","RefreshToken":"newRefreshToken"}""")

		val refreshed = inTest.refresh(session)

		val recorded = responses.requests.single()
		assertThat(recorded.request.url.encodedPath, `is`("/auth/v4/refresh"))
		assertThat(recorded.request.header("x-pm-uid"), `is`("uid"))
		assertThat(recorded.request.header("Authorization"), `is`(nullValue()))
		val body = body(recorded)
		assertThat(body.get("UID").asString, `is`("uid"))
		assertThat(body.get("RefreshToken").asString, `is`("refreshToken"))
		assertThat(body.get("ResponseType").asString, `is`("token"))
		assertThat(body.get("GrantType").asString, `is`("refresh_token"))
		assertThat(body.get("RedirectURI").asString, `is`("https://protonmail.ch"))
		assertThat(Base64.getDecoder().decode(body.get("State").asString).size, `is`(32))
		assertThat(refreshed.accessToken, `is`("newAccessToken"))
		assertThat(refreshed.refreshToken, `is`("newRefreshToken"))
	}

	@Test
	fun testHumanVerificationIsRecognized() {
		responses.add(422, """{"Code":9001,"Error":"Human verification required"}""")

		val e = assertThrows(ProtonApiException::class.java) { inTest.authInfo("user@proton.me") }

		assertThat(e.isHumanVerificationRequired, `is`(true))
		assertThat(e.code, `is`(9001))
	}

	@Test
	fun testErrorCodeInASuccessfulResponseIsAnError() {
		responses.add(200, """{"Code":2001,"Error":"Invalid input"}""")

		val e = assertThrows(ProtonApiException::class.java) { inTest.authInfo("user@proton.me") }

		assertThat(e.httpStatus, `is`(200))
		assertThat(e.code, `is`(2001))
	}

	@Test
	fun testRateLimitIsRetriedAfterTheDelayProtonDemands() {
		responses.add(429, """{"Code":2028}""", mapOf("Retry-After" to "0"))
		responses.add(200, AUTH_INFO)

		inTest.authInfo("user@proton.me")

		assertThat(responses.requestCount, `is`(2))
		assertThat(sleeps, `is`(listOf(0L)))
	}

	@Test
	fun testServerErrorIsNotRetried() {
		responses.add(500, """{"Code":500}""")

		val e = assertThrows(ProtonApiException::class.java) { inTest.authInfo("user@proton.me") }

		assertThat(e.httpStatus, `is`(500))
		assertThat(responses.requestCount, `is`(1))
	}

	@Test
	fun testWithSessionRefreshesOnceOn401AndReplays() {
		val refreshed = ProtonSession("uid", "newAccessToken", "newRefreshToken")
		val sessions = object : ProtonSessionProvider {
			var refreshes = 0

			override fun current(): ProtonSession {
				return session
			}

			override fun refresh(rejected: ProtonSession): ProtonSession {
				refreshes++
				return refreshed
			}
		}
		responses.add(401, """{"Code":401}""")
		responses.add(200, """{"Code":1000,"KeySalts":[{"ID":"keyId","KeySalt":"c2FsdA=="}]}""")

		val salts = inTest.withSession(sessions) { inTest.keySalts(it) }

		assertThat(sessions.refreshes, `is`(1))
		assertThat(salts.single().id, `is`("keyId"))
		assertThat(responses.requests.map { it.request.header("Authorization") }, `is`(listOf("Bearer accessToken", "Bearer newAccessToken")))
	}

	@Test
	fun testWithSessionDoesNotRefreshTwice() {
		val sessions = object : ProtonSessionProvider {
			override fun current(): ProtonSession {
				return session
			}

			override fun refresh(rejected: ProtonSession): ProtonSession {
				return ProtonSession("uid", "newAccessToken", "newRefreshToken")
			}
		}
		responses.add(401, """{"Code":401}""")
		responses.add(401, """{"Code":401}""")

		val e = assertThrows(ProtonApiException::class.java) { inTest.withSession(sessions) { inTest.addresses(it) } }

		assertThat(e.httpStatus, `is`(401))
		assertThat(responses.requestCount, `is`(2))
	}

	private fun body(recorded: RecordingResponses.RecordedRequest): JsonObject {
		return JsonParser.parseString(String(recorded.body ?: ByteArray(0))).asJsonObject
	}

	companion object {

		private const val AUTH_INFO = """{"Code":1000,"Version":4,"Modulus":"modulus","ServerEphemeral":"ephemeral","Salt":"salt","SRPSession":"srpSession","2FA":{"Enabled":0}}"""
	}
}
