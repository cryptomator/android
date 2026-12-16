package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.authentication.AuthenticationException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.proton.drive.sdk.SdkHttpClient
import me.proton.drive.sdk.SdkHttpRequest
import me.proton.drive.sdk.SdkHttpRequestType
import me.proton.drive.sdk.SdkHttpResponse
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source

/**
 * Sends the SDK's requests with the app's OkHttp client.
 *
 * The SDK retries API requests on 429 and 5xx itself, so they are passed through unchanged. It never refreshes the session, so a 401 from
 * the API is answered by refreshing the session once and replaying the request. API request bodies are small and buffered for that;
 * storage bodies are streamed and never replayed.
 *
 * The session headers are sent only with API requests to Proton's API host. `Authorization` and `x-pm-uid` headers coming from the SDK
 * are never passed on. The client from [ProtonDriveHttpClient.create] removes the session headers again from redirects that leave the host.
 *
 * Once the session can't be loaded or renewed, the failure sticks until the session provider returns another session: until then API
 * requests end with a 401 without being sent, and [authenticationFailure] reports the failure to every SDK call that fails.
 */
internal class ProtonSdkHttpClient(
	private val httpClient: OkHttpClient,
	private val sessions: ProtonSessionProvider,
	private val isApiUrl: (HttpUrl) -> Boolean = ProtonDriveHttpClient::isApiUrl
) : SdkHttpClient {

	private val authenticationFailure = AtomicReference<AuthenticationFailure?>()

	override suspend fun execute(request: SdkHttpRequest): SdkHttpResponse {
		val url = request.url.toHttpUrl()
		val body = requestBody(request)
		if (request.type != SdkHttpRequestType.API || !isApiUrl(url)) {
			return toSdkResponse(call(toOkHttpRequest(request, url, body, null)))
		}
		var session = currentSessionOrNull() ?: return unauthorized()
		var response = call(toOkHttpRequest(request, url, body, session))
		if (response.code == 401) {
			response.close()
			session = refreshedSessionOrNull(session) ?: return unauthorized()
			response = call(toOkHttpRequest(request, url, body, session))
		}
		return toSdkResponse(response)
	}

	/**
	 * Returns the authentication failure that makes API requests end with a 401, so that callers can report it instead of the SDK's error.
	 * It is kept until the session is replaced, so every call that failed because of it gets it.
	 */
	fun authenticationFailure(): AuthenticationException? {
		return authenticationFailure.get()?.exception
	}

	private suspend fun currentSessionOrNull(): ProtonSession? {
		val session = loadSession(null) { sessions.current() } ?: return null
		val failure = authenticationFailure.get() ?: return session
		if (failure.session != null && sameSession(failure.session, session)) {
			return null
		}
		// the session was replaced since it failed
		authenticationFailure.compareAndSet(failure, null)
		return session
	}

	private suspend fun refreshedSessionOrNull(rejected: ProtonSession): ProtonSession? {
		val failure = authenticationFailure.get()
		if (failure?.session != null && sameSession(failure.session, rejected)) {
			return null
		}
		return loadSession(rejected) { sessions.refresh(rejected) }
	}

	private suspend fun loadSession(failingSession: ProtonSession?, load: () -> ProtonSession): ProtonSession? {
		return try {
			withContext(Dispatchers.IO) { load() }
		} catch (e: AuthenticationException) {
			authenticationFailure.set(AuthenticationFailure(failingSession, e))
			null
		}
	}

	private fun sameSession(a: ProtonSession, b: ProtonSession): Boolean {
		return a.uid == b.uid && a.accessToken == b.accessToken
	}

	private fun unauthorized(): SdkHttpResponse {
		return SdkHttpResponse(401, emptyMap(), ByteArrayInputStream(ByteArray(0)))
	}

	private fun requestBody(request: SdkHttpRequest): RequestBody? {
		if (request.method.uppercase() in METHODS_WITHOUT_BODY) {
			return null
		}
		val contentType = header(request, "Content-Type")?.toMediaTypeOrNull()
		val input = request.body ?: return ByteArray(0).toRequestBody(contentType)
		return if (request.type == SdkHttpRequestType.API) {
			input.use { it.readBytes() }.toRequestBody(contentType)
		} else {
			StreamingRequestBody(input, contentType, request.contentLength)
		}
	}

	private fun toOkHttpRequest(request: SdkHttpRequest, url: HttpUrl, body: RequestBody?, session: ProtonSession?): Request {
		val builder = Request.Builder().url(url).method(request.method.uppercase(), body)
		request.headers.forEach { (name, value) ->
			if (HEADERS_NOT_PASSED_ON.none { it.equals(name, ignoreCase = true) }) {
				builder.header(name, value)
			}
		}
		if (session != null) {
			builder.header(UID_HEADER, session.uid)
			builder.header("Authorization", "Bearer ${session.accessToken}")
		}
		return builder.build()
	}

	private suspend fun call(request: Request): Response {
		return suspendCancellableCoroutine { continuation ->
			val call = httpClient.newCall(request)
			continuation.invokeOnCancellation { call.cancel() }
			call.enqueue(object : Callback {
				override fun onFailure(call: Call, e: IOException) {
					continuation.resumeWithException(e)
				}

				override fun onResponse(call: Call, response: Response) {
					continuation.resume(response) { _, _, _ -> response.close() }
				}
			})
		}
	}

	private fun toSdkResponse(response: Response): SdkHttpResponse {
		return SdkHttpResponse(response.code, response.headers.toMultimap(), response.body.byteStream())
	}

	private fun header(request: SdkHttpRequest, name: String): String? {
		return request.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
	}

	/**
	 * Streams a storage body without buffering it. It can be sent only once, which is all storage requests need.
	 */
	private class StreamingRequestBody(private val input: InputStream, private val contentType: MediaType?, private val contentLength: Long) : RequestBody() {

		override fun contentType(): MediaType? {
			return contentType
		}

		override fun contentLength(): Long {
			return if (contentLength >= 0) contentLength else -1
		}

		override fun isOneShot(): Boolean {
			return true
		}

		override fun writeTo(sink: BufferedSink) {
			input.source().use { sink.writeAll(it) }
		}
	}

	/**
	 * [exception] happened while renewing [session], or while loading the current session if [session] is `null`.
	 */
	private class AuthenticationFailure(val session: ProtonSession?, val exception: AuthenticationException)

	companion object {

		const val UID_HEADER = "x-pm-uid"

		private val METHODS_WITHOUT_BODY = setOf("GET", "HEAD")
		private val HEADERS_NOT_PASSED_ON = listOf("Content-Type", "Content-Length", "Authorization", UID_HEADER)
	}
}
