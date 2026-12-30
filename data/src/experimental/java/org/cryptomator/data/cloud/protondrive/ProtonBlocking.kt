package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException as CoroutineCancellationException

/**
 * Runs the SDK's coroutines for the blocking repository calls. Interrupting the calling thread cancels the coroutine, so Cryptomator's
 * cancel-by-interrupt keeps working.
 */
internal object ProtonBlocking {

	fun <T> run(block: suspend CoroutineScope.() -> T): T {
		return try {
			runBlocking(Dispatchers.IO, block)
		} catch (e: InterruptedException) {
			Thread.currentThread().interrupt()
			throw CancellationException(e)
		} catch (e: CoroutineCancellationException) {
			throw CancellationException(e)
		}
	}
}
