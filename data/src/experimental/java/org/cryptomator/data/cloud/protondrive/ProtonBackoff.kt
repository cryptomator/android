package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import okhttp3.Response

/**
 * Retries requests Proton rejects as rate limited (429) or temporarily unavailable (503), waiting as long as `Retry-After` demands or
 * exponentially longer otherwise. Only for the app's own account calls: the SDK retries its requests itself.
 */
internal class ProtonBackoff(
	private val maxAttempts: Int = 5,
	private val baseDelayMillis: Long = 1_000,
	private val maxDelayMillis: Long = 32_000,
	private val sleep: (Long) -> Unit = { Thread.sleep(it) }
) {

	/**
	 * Returns the first response that is not retried, or the last one when the attempts run out. Discarded responses are closed.
	 */
	fun execute(call: () -> Response): Response {
		var retryIndex = 0
		while (true) {
			val response = call()
			if (!isRetryable(response) || retryIndex >= maxAttempts - 1) {
				return response
			}
			val delay = delayMillis(response, retryIndex)
			response.close()
			try {
				sleep(delay)
			} catch (e: InterruptedException) {
				Thread.currentThread().interrupt()
				throw CancellationException(e)
			}
			retryIndex++
		}
	}

	private fun isRetryable(response: Response): Boolean {
		return response.code == 429 || response.code == 503
	}

	private fun delayMillis(response: Response, retryIndex: Int): Long {
		val retryAfterSeconds = response.header("Retry-After")?.trim()?.toLongOrNull()
		val delay = if (retryAfterSeconds != null) {
			retryAfterSeconds.coerceIn(0, maxDelayMillis / 1000) * 1000
		} else {
			baseDelayMillis shl retryIndex.coerceAtMost(MAX_SHIFT)
		}
		return delay.coerceIn(0, maxDelayMillis)
	}

	companion object {

		private const val MAX_SHIFT = 30
	}
}
