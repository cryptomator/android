package org.cryptomator.data.cloud.protondrive.auth

import com.google.gson.JsonSyntaxException
import org.cryptomator.data.cloud.protondrive.ProtonBackoff
import org.cryptomator.data.cloud.protondrive.ProtonDriveHttpClient
import org.cryptomator.data.cloud.protondrive.ProtonSdkHttpClient
import org.cryptomator.data.cloud.protondrive.ProtonSession
import org.cryptomator.data.cloud.protondrive.ProtonSessionProvider
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber

/**
 * The account calls Proton Drive needs besides the SDK: SRP login, second factor, session refresh and logout, and the user's keys and
 * addresses. Endpoints and payloads follow the MIT-licensed ProtonMail/go-proton-api (manager_auth.go, keyring.go, salt_types.go, keys.go).
 *
 * Unlike the SDK's requests, these are retried here on 429 and 503 by [ProtonBackoff].
 */
internal class ProtonAccountApi(private val httpClient: OkHttpClient, private val backoff: ProtonBackoff = ProtonBackoff()) {

	private val random = SecureRandom()

	@Throws(IOException::class)
	fun authInfo(username: String): ProtonAuthInfo {
		return execute(post("auth/v4/info", ProtonAuthInfoRequest(username), null), ProtonAuthInfo::class.java)
	}

	@Throws(IOException::class)
	fun auth(username: String, clientEphemeral: String, clientProof: String, srpSession: String): ProtonAuth {
		return execute(post("auth/v4", ProtonAuthRequest(username, clientEphemeral, clientProof, srpSession), null), ProtonAuth::class.java)
	}

	@Throws(IOException::class)
	fun twoFactor(session: ProtonSession, code: String) {
		execute(post("auth/v4/2fa", ProtonTwoFactorRequest(code), session), ProtonResponse::class.java)
	}

	/**
	 * Returns the renewed session. Proton rotates the refresh token, so the returned one replaces the old one.
	 */
	@Throws(IOException::class)
	fun refresh(session: ProtonSession): ProtonSession {
		val request = ProtonRefreshRequest( //
			uid = session.uid, //
			refreshToken = session.refreshToken, //
			responseType = "token", //
			grantType = "refresh_token", //
			redirectUri = "https://protonmail.ch", //
			state = randomState()
		)
		// Only the UID header: the access token was rejected
		val builder = Request.Builder() //
			.url(url("auth/v4/refresh")) //
			.header(ProtonSdkHttpClient.UID_HEADER, session.uid) //
			.post(json(request))
		val refreshed = execute(builder, ProtonRefresh::class.java)
		return ProtonSession( //
			uid = refreshed.uid ?: session.uid, //
			accessToken = refreshed.accessToken ?: throw ProtonApiException(200, null, "No access token"), //
			refreshToken = refreshed.refreshToken ?: throw ProtonApiException(200, null, "No refresh token")
		)
	}

	@Throws(IOException::class)
	fun logout(session: ProtonSession) {
		execute(authenticated(Request.Builder().url(url("auth/v4")).delete(), session), ProtonResponse::class.java)
	}

	/**
	 * Ends the session on Proton's side if possible. Failing to do so leaves a session that expires on its own, so it is only logged.
	 */
	fun logoutQuietly(session: ProtonSession) {
		try {
			logout(session)
		} catch (e: ProtonApiException) {
			Timber.tag(TAG).w("Logout failed with HTTP %d", e.httpStatus)
		} catch (e: IOException) {
			Timber.tag(TAG).w("Logout failed: %s", e.javaClass.simpleName)
		}
	}

	@Throws(IOException::class)
	fun user(session: ProtonSession): ProtonUser {
		return execute(get("core/v4/users", session), ProtonUserResponse::class.java).user ?: throw ProtonApiException(200, null, "No user")
	}

	@Throws(IOException::class)
	fun keySalts(session: ProtonSession): List<ProtonKeySalt> {
		return execute(get("core/v4/keys/salts", session), ProtonKeySaltsResponse::class.java).keySalts.orEmpty()
	}

	@Throws(IOException::class)
	fun addresses(session: ProtonSession): List<ProtonAddress> {
		return execute(get("core/v4/addresses", session), ProtonAddressesResponse::class.java).addresses.orEmpty()
	}

	@Throws(IOException::class)
	fun publicKeys(session: ProtonSession, email: String): List<ProtonPublicKey> {
		val url = url("core/v4/keys").toHttpUrl().newBuilder().addQueryParameter("Email", email).build()
		return execute(authenticated(Request.Builder().url(url).get(), session), ProtonPublicKeysResponse::class.java).keys.orEmpty()
	}

	/**
	 * Runs [call] with the current session and, if Proton rejects it with a 401, once more with a refreshed one.
	 */
	@Throws(IOException::class)
	fun <T> withSession(sessions: ProtonSessionProvider, call: (ProtonSession) -> T): T {
		val session = sessions.current()
		return try {
			call(session)
		} catch (e: ProtonApiException) {
			if (!e.isUnauthorized) {
				throw e
			}
			call(sessions.refresh(session))
		}
	}

	private fun get(path: String, session: ProtonSession): Request.Builder {
		return authenticated(Request.Builder().url(url(path)).get(), session)
	}

	private fun post(path: String, body: Any, session: ProtonSession?): Request.Builder {
		val builder = Request.Builder().url(url(path)).post(json(body))
		return if (session == null) builder else authenticated(builder, session)
	}

	private fun authenticated(builder: Request.Builder, session: ProtonSession): Request.Builder {
		return builder //
			.header(ProtonSdkHttpClient.UID_HEADER, session.uid) //
			.header("Authorization", "Bearer ${session.accessToken}")
	}

	private fun url(path: String): String {
		return ProtonDriveHttpClient.BASE_URL + path
	}

	private fun json(body: Any): RequestBody {
		return ProtonDriveHttpClient.gson.toJson(body).toRequestBody(JSON)
	}

	/**
	 * Returns the parsed body of a response with a success status and API code, and throws a [ProtonApiException] for any other.
	 */
	@Throws(IOException::class)
	private fun <T> execute(builder: Request.Builder, type: Class<T>): T {
		val request = builder.header("Accept", ACCEPT).build()
		backoff.execute { httpClient.newCall(request).execute() }.use { response ->
			val body = response.body.string()
			val status = parse(body, ProtonResponse::class.java)
			if (!response.isSuccessful || status?.code != SUCCESS) {
				throw ProtonApiException(response.code, status?.code, status?.error)
			}
			return parse(body, type) ?: throw ProtonApiException(response.code, status.code, "Empty body")
		}
	}

	private fun <T> parse(body: String, type: Class<T>): T? {
		return try {
			ProtonDriveHttpClient.gson.fromJson(body, type)
		} catch (e: JsonSyntaxException) {
			null
		}
	}

	private fun randomState(): String {
		val bytes = ByteArray(32)
		random.nextBytes(bytes)
		return Base64.getEncoder().encodeToString(bytes)
	}

	companion object {

		private const val TAG = "ProtonAccountApi"
		private const val SUCCESS = 1000
		private const val ACCEPT = "application/vnd.protonmail.v1+json"
		private val JSON = "application/json".toMediaType()
	}
}
