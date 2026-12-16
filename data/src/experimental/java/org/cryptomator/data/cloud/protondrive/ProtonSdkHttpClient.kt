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
 */
internal class ProtonSdkHttpClient(private val httpClient: OkHttpClient, private val sessions: ProtonSessionProvider) : SdkHttpClient {

	private val authenticationFailure = AtomicReference<RuntimeException?>()

	override suspend fun execute(request: SdkHttpRequest): SdkHttpResponse {
		val url = request.url.toHttpUrl()
		val authorized = ProtonDriveHttpClient.isApiUrl(url)
		val replayable = authorized && request.type == SdkHttpRequestType.API
		val body = requestBody(request)
		var session = if (authorized) {
			sessionOrNull { sessions.current() } ?: return unauthorized()
		} else {
			null
		}
		var response = call(toOkHttpRequest(request, url, body, session))
		if (response.code == 401 && replayable && session != null) {
			response.close()
			val rejected: ProtonSession = session
			session = sessionOrNull { sessions.refresh(rejected) } ?: return unauthorized()
			response = call(toOkHttpRequest(request, url, body, session))
		}
		return toSdkResponse(response)
	}

	/**
	 * Returns and clears the authentication failure that made a request end with a 401, so that callers can report it instead of the
	 * SDK's error.
	 */
	fun takeAuthenticationFailure(): RuntimeException? {
		return authenticationFailure.getAndSet(null)
	}

	private suspend fun sessionOrNull(load: () -> ProtonSession): ProtonSession? {
		return try {
			withContext(Dispatchers.IO) { load() }
		} catch (e: AuthenticationException) {
			authenticationFailure.set(e)
			null
		}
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
			if (!name.equals("Content-Type", ignoreCase = true) && !name.equals("Content-Length", ignoreCase = true)) {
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

	companion object {

		const val UID_HEADER = "x-pm-uid"

		private val METHODS_WITHOUT_BODY = setOf("GET", "HEAD")
	}
}
