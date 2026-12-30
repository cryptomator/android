package org.cryptomator.data.cloud.protondrive

import java.io.InputStream
import java.io.OutputStream
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.HttpUrl
import okhttp3.Interceptor
import timber.log.Timber

/**
 * Performance diagnostics for the experimental Proton Drive provider: how long each gateway operation and each HTTP request takes.
 *
 * Logged at debug level, so the app only writes these lines to its log file while debug mode is enabled in the settings.
 *
 * Only timings, counts, sizes, HTTP methods, status codes and path templates are logged. Path segments that look like ids are replaced by
 * `{id}`, query strings and storage paths are left out, and no file names, node ids, tokens or keys are logged.
 *
 * The HTTP counters are global: the interceptor runs on shared OkHttp threads and can't tell which operation a request belongs to. An
 * operation's HTTP request count and time are therefore the difference of those counters, which only holds while it is the sole running
 * operation. When another operation overlaps it, the summary includes HTTP work that isn't the operation's own, so it is marked as
 * approximate.
 */
internal object ProtonPerformanceLog {

	private const val TAG = "ProtonDrivePerf"

	private val httpRequests = AtomicLong()
	private val httpNanos = AtomicLong()

	// one flag per running operation, each flipped to true as soon as another operation overlaps it; guarded by the set's monitor
	private val runningOperations = HashSet<AtomicBoolean>()

	fun httpInterceptor(isApiUrl: (HttpUrl) -> Boolean): Interceptor {
		return Interceptor { chain ->
			val request = chain.request()
			val start = System.nanoTime()
			var status = -1
			try {
				val response = chain.proceed(request)
				status = response.code
				response
			} finally {
				val nanos = System.nanoTime() - start
				httpRequests.incrementAndGet()
				httpNanos.addAndGet(nanos)
				val target = if (isApiUrl(request.url)) pathTemplate(request.url) else "storage"
				Timber.tag(TAG).d("http %s %s -> %d in %d ms", request.method, target, status, nanos / 1_000_000)
			}
		}
	}

	internal fun pathTemplate(url: HttpUrl): String {
		return url.pathSegments.joinToString("/", prefix = "/") { segment -> if (looksLikeId(segment)) "{id}" else segment }
	}

	private fun looksLikeId(segment: String): Boolean {
		return segment.length >= 16 || (segment.length >= 6 && segment.any { it.isDigit() }) || segment.contains('=') || segment.contains('~')
	}

	fun <T> measure(operation: String, details: (T) -> String = { "" }, block: () -> T): T {
		val overlapped = AtomicBoolean(false)
		synchronized(runningOperations) {
			if (runningOperations.isNotEmpty()) {
				overlapped.set(true)
				runningOperations.forEach { it.set(true) }
			}
			runningOperations.add(overlapped)
		}
		val requestsBefore = httpRequests.get()
		val httpNanosBefore = httpNanos.get()
		val start = System.nanoTime()
		var outcome = "failed"
		var detail = ""
		try {
			val result = block()
			outcome = "ok"
			detail = details(result)
			return result
		} finally {
			val totalMs = (System.nanoTime() - start) / 1_000_000
			val requests = httpRequests.get() - requestsBefore
			val httpMs = (httpNanos.get() - httpNanosBefore) / 1_000_000
			synchronized(runningOperations) { runningOperations.remove(overlapped) }
			Timber.tag(TAG).d("%s", summary(operation, outcome, totalMs, requests, httpMs, overlapped.get(), detail))
		}
	}

	/**
	 * Builds the operation summary line. When [approximate], the HTTP figures are flagged, because another operation overlapped this one
	 * and the global HTTP counters then mix in its requests.
	 */
	internal fun summary(operation: String, outcome: String, totalMs: Long, requests: Long, httpMs: Long, approximate: Boolean, detail: String): String {
		val otherMs = (totalMs - httpMs).coerceAtLeast(0)
		val http = if (approximate) {
			"http: ~%d requests, ~%d ms, approximate: other operations overlapped".format(requests, httpMs)
		} else {
			"http: %d requests, ~%d ms".format(requests, httpMs)
		}
		return "op %s %s in %d ms (%s; other ~%d ms)%s".format(operation, outcome, totalMs, http, otherMs, if (detail.isEmpty()) "" else ", $detail")
	}
}

/**
 * Logs the duration of every [ProtonDriveGateway] operation through [ProtonPerformanceLog].
 */
internal class TimingProtonDriveGateway(private val delegate: ProtonDriveGateway) : ProtonDriveGateway {

	override fun myFilesFolder(): ProtonNodeInfo {
		return ProtonPerformanceLog.measure("myFilesFolder") { delegate.myFilesFolder() }
	}

	override fun children(folderUid: String): List<ProtonNodeInfo> {
		return ProtonPerformanceLog.measure("children", { "${it.size} children" }) { delegate.children(folderUid) }
	}

	override fun node(uid: String): ProtonNodeInfo? {
		return ProtonPerformanceLog.measure("node", { if (it == null) "not found" else "found" }) { delegate.node(uid) }
	}

	override fun createFolder(parentUid: String, name: String): ProtonNodeInfo {
		return ProtonPerformanceLog.measure("createFolder") { delegate.createFolder(parentUid, name) }
	}

	override fun move(item: ProtonNodeInfo, targetParentUid: String, targetName: String): ProtonNodeInfo {
		return ProtonPerformanceLog.measure("move") { delegate.move(item, targetParentUid, targetName) }
	}

	override fun trash(uid: String) {
		ProtonPerformanceLog.measure("trash") { delegate.trash(uid) }
	}

	override fun upload(parent: ProtonNodeInfo, name: String, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo {
		return ProtonPerformanceLog.measure("upload", { "$size bytes" }) { delegate.upload(parent, name, size, modified, data, progress) }
	}

	override fun uploadRevision(file: ProtonNodeInfo, size: Long, modified: Date?, data: InputStream, progress: (Long) -> Unit): ProtonNodeInfo {
		return ProtonPerformanceLog.measure("uploadRevision", { "$size bytes" }) { delegate.uploadRevision(file, size, modified, data, progress) }
	}

	override fun download(file: ProtonNodeInfo, data: OutputStream, progress: (Long) -> Unit) {
		ProtonPerformanceLog.measure("download", { "${file.size ?: -1} bytes" }) { delegate.download(file, data, progress) }
	}

	override fun events(scopeId: String, cursor: String?): ProtonDriveEvents {
		return ProtonPerformanceLog.measure("events", { "${it.changedNodeUids.size} changed, reset=${it.resetRequired}" }) { delegate.events(scopeId, cursor) }
	}

	override fun close() {
		delegate.close()
	}
}
