package org.cryptomator.data.cloud.protondrive

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/**
 * Answers requests with canned responses in the order they were added and records what was sent.
 */
internal class RecordingResponses : Interceptor {

	private val pending = ArrayDeque<Canned>()
	private val recorded = ArrayList<RecordedRequest>()

	val requests: List<RecordedRequest>
		get() = synchronized(this) { ArrayList(recorded) }

	val requestCount: Int
		get() = requests.size

	fun add(code: Int, body: String = "", headers: Map<String, String> = emptyMap()) {
		synchronized(this) {
			pending.addLast(Canned(code, body, headers))
		}
	}

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val body = request.body?.let { requestBody ->
			val buffer = Buffer()
			requestBody.writeTo(buffer)
			buffer.readByteArray()
		}
		val canned = synchronized(this) {
			recorded.add(RecordedRequest(request, body))
			pending.removeFirst()
		}
		val builder = Response.Builder() //
			.request(request) //
			.protocol(Protocol.HTTP_1_1) //
			.code(canned.code) //
			.message("") //
			.body(canned.body.toResponseBody("application/json".toMediaType()))
		canned.headers.forEach { (name, value) -> builder.header(name, value) }
		return builder.build()
	}

	class RecordedRequest(val request: Request, val body: ByteArray?)

	private class Canned(val code: Int, val body: String, val headers: Map<String, String>)
}
