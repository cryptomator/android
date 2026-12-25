package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.instanceOf
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

class ProtonBlockingTest {

	@Test
	fun testValueIsReturned() {
		assertThat(ProtonBlocking.run { "value" }, `is`("value"))
	}

	@Test
	fun testInterruptingTheBlockedThreadIsACancellation() {
		val started = CountDownLatch(1)
		var thrown: Throwable? = null
		var interruptFlagSet = false
		val thread = Thread {
			try {
				ProtonBlocking.run {
					started.countDown()
					delay(60_000)
				}
			} catch (e: Throwable) {
				thrown = e
				interruptFlagSet = Thread.currentThread().isInterrupted
			}
		}
		thread.start()
		assertThat(started.await(10, TimeUnit.SECONDS), `is`(true))

		thread.interrupt()
		thread.join(10_000)

		assertThat(thread.isAlive, `is`(false))
		assertThat(thrown, instanceOf(CancellationException::class.java))
		assertThat(interruptFlagSet, `is`(true))
	}

	@Test
	fun testCancelledCoroutineIsACancellation() {
		assertThrows(CancellationException::class.java) {
			ProtonBlocking.run {
				cancel()
				awaitCancellation()
			}
		}
	}
}
