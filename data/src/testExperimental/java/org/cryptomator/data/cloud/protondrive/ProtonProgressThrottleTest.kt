package org.cryptomator.data.cloud.protondrive

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class ProtonProgressThrottleTest {

	private var now = 1_000L
	private val reported = ArrayList<Long>()
	private val inTest = ProtonProgressThrottle(total = 1_000, clock = { now }, intervalMillis = 100) { reported.add(it) }

	@Test
	fun testFirstValueIsReported() {
		inTest(0)

		assertThat(reported, `is`(listOf(0L)))
	}

	@Test
	fun testSamePercentageIsHeldBackWithinTheInterval() {
		inTest(10)
		inTest(10)
		now += 99
		inTest(14)

		assertThat(reported, `is`(listOf(10L)))
	}

	@Test
	fun testSamePercentageIsReportedOnceTheIntervalPassed() {
		inTest(10)
		now += 100
		inTest(14)

		assertThat(reported, `is`(listOf(10L, 14L)))
	}

	@Test
	fun testChangedPercentageIsReportedAtOnce() {
		inTest(10)
		inTest(20)
		inTest(30)

		assertThat(reported, `is`(listOf(10L, 20L, 30L)))
	}

	@Test
	fun testClockGoingBackReportsTheValue() {
		inTest(10)
		now -= 1
		inTest(11)

		assertThat(reported, `is`(listOf(10L, 11L)))
	}

	@Test
	fun testFlushReportsTheHeldBackFinalValue() {
		val throttle = ProtonProgressThrottle(total = 1_000_000, clock = { now }, intervalMillis = 100) { reported.add(it) }
		throttle(995_000)
		throttle(1_000_000)

		throttle.flush()

		assertThat(reported, `is`(listOf(995_000L, 1_000_000L)))
	}

	@Test
	fun testFlushDoesNotRepeatTheLastReportedValue() {
		inTest(10)
		inTest(1_000)

		inTest.flush()

		assertThat(reported, `is`(listOf(10L, 1_000L)))
	}

	@Test
	fun testFlushWithoutProgressReportsNothing() {
		inTest.flush()

		assertThat(reported, `is`(emptyList()))
	}

	@Test
	fun testUnknownTotalIsOnlyReportedByTime() {
		val throttle = ProtonProgressThrottle(total = Long.MAX_VALUE, clock = { now }, intervalMillis = 100) { reported.add(it) }
		throttle(1)
		throttle(1_000_000)
		now += 100
		throttle(2_000_000)

		assertThat(reported, `is`(listOf(1L, 2_000_000L)))
	}

	@Test
	fun testEmptyFileIsReportedOnce() {
		val throttle = ProtonProgressThrottle(total = 0, clock = { now }, intervalMillis = 100) { reported.add(it) }
		throttle(0)
		throttle(0)

		throttle.flush()

		assertThat(reported, `is`(listOf(0L)))
	}
}
