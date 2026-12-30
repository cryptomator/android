package org.cryptomator.data.cloud.protondrive

/**
 * Forwards the transferred bytes the SDK reports to [report] only when the percentage of [total] changed or at least [intervalMillis] of
 * [clock] passed since the last report. The SDK reports progress far more often than the app can show it, and every report would
 * otherwise reach the app, because the app's own throttling lets each new progress state through.
 *
 * Calls must not overlap. After a completed transfer, [flush] reports the last value if it was held back.
 */
internal class ProtonProgressThrottle(
	private val total: Long,
	private val clock: () -> Long,
	private val intervalMillis: Long = ProtonDriveLimits.PROGRESS_INTERVAL_MILLIS,
	private val report: (Long) -> Unit
) : (Long) -> Unit {

	private var latest: Long? = null
	private var lastReported: Long? = null
	private var lastPercentage = -1
	private var lastReportTime = 0L

	override fun invoke(transferred: Long) {
		latest = transferred
		val percentage = percentage(transferred)
		val now = clock()
		// a clock that went back doesn't hold progress back for longer
		if (lastReported == null || percentage != lastPercentage || now - lastReportTime !in 0 until intervalMillis) {
			forward(transferred, percentage, now)
		}
	}

	fun flush() {
		val value = latest ?: return
		if (value != lastReported) {
			forward(value, percentage(value), clock())
		}
	}

	private fun forward(transferred: Long, percentage: Int, now: Long) {
		lastReported = transferred
		lastPercentage = percentage
		lastReportTime = now
		report(transferred)
	}

	private fun percentage(transferred: Long): Int {
		if (total <= 0) {
			return 100
		}
		return Math.round(100.0 * transferred.coerceIn(0, total) / total).toInt()
	}
}
