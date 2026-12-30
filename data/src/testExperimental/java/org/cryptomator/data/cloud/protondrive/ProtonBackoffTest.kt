package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import okhttp3.OkHttpClient
import okhttp3.Request

class ProtonBackoffTest {

	private val responses = RecordingResponses()
	private val httpClient = OkHttpClient.Builder().addInterceptor(responses).build()
	private val sleeps = ArrayList<Long>()
	private val inTest = ProtonBackoff(sleep = { sleeps.add(it) })

	@Test
	fun testRateLimitIsRetriedAfterTheDelayProtonDemands() {
		responses.add(429, headers = mapOf("Retry-After" to "0"))
		responses.add(200, "{}")

		val response = inTest.execute { call() }

		assertThat(response.code, `is`(200))
		assertThat(sleeps, `is`(listOf(0L)))
	}

	@Test
	fun testUnavailableIsRetriedWithExponentialDelays() {
		repeat(3) { responses.add(503) }
		responses.add(200)

		val response = inTest.execute { call() }

		assertThat(response.code, `is`(200))
		assertThat(sleeps, `is`(listOf(1_000L, 2_000L, 4_000L)))
	}

	@Test
	fun testDelaysAreClamped() {
		responses.add(429, headers = mapOf("Retry-After" to "3600"))
		repeat(5) { responses.add(503) }

		ProtonBackoff(maxAttempts = 6, baseDelayMillis = 10_000, sleep = { sleeps.add(it) }).execute { call() }

		assertThat(sleeps, `is`(listOf(32_000L, 20_000L, 32_000L, 32_000L, 32_000L)))
	}

	@Test
	fun testLastResponseIsReturnedWhenTheAttemptsRunOut() {
		repeat(5) { responses.add(429, headers = mapOf("Retry-After" to "1")) }

		val response = inTest.execute { call() }

		assertThat(response.code, `is`(429))
		assertThat(responses.requestCount, `is`(5))
		assertThat(sleeps.size, `is`(4))
	}

	@Test
	fun testServerErrorIsNotRetried() {
		responses.add(500)

		val response = inTest.execute { call() }

		assertThat(response.code, `is`(500))
		assertThat(responses.requestCount, `is`(1))
	}

	@Test
	fun testInterruptedWaitIsACancellation() {
		responses.add(429)
		val interrupting = ProtonBackoff(sleep = { throw InterruptedException() })

		try {
			assertThrows(CancellationException::class.java) { interrupting.execute { call() } }
			assertThat(Thread.currentThread().isInterrupted, `is`(true))
		} finally {
			Thread.interrupted()
		}
	}

	private fun call() = httpClient.newCall(Request.Builder().url("https://drive-api.proton.me/core/v4/users").build()).execute()
}
