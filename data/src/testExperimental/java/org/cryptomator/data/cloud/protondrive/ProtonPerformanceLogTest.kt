package org.cryptomator.data.cloud.protondrive

import java.util.Collections
import java.util.concurrent.CountDownLatch
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import okhttp3.HttpUrl.Companion.toHttpUrl
import timber.log.Timber

class ProtonPerformanceLogTest {

	@Test
	fun `path template keeps endpoint names and hides ids`() {
		val url = "https://drive-api.proton.me/drive/shares/AbCdEfGhIjKlMnOpQrStUvWxYz012345==/links/9f8e7d/children?Page=2".toHttpUrl()

		assertThat(ProtonPerformanceLog.pathTemplate(url), `is`("/drive/shares/{id}/links/{id}/children"))
	}

	@Test
	fun `path template keeps short fixed segments`() {
		assertThat(ProtonPerformanceLog.pathTemplate("https://drive-api.proton.me/core/v4/users".toHttpUrl()), `is`("/core/v4/users"))
		assertThat(ProtonPerformanceLog.pathTemplate("https://drive-api.proton.me/auth/info".toHttpUrl()), `is`("/auth/info"))
	}

	@Test
	fun `measure returns the result and rethrows failures`() {
		assertThat(ProtonPerformanceLog.measure("test") { 42 }, `is`(42))
		assertThrows(IllegalStateException::class.java) {
			ProtonPerformanceLog.measure<Unit>("test") { throw IllegalStateException() }
		}
	}

	@Test
	fun `summary reports exact http figures when no operation overlaps`() {
		val line = ProtonPerformanceLog.summary("upload", "ok", 1000, 5, 800, approximate = false, detail = "42 bytes")

		assertThat(line, `is`("op upload ok in 1000 ms (http: 5 requests, ~800 ms; other ~200 ms), 42 bytes"))
	}

	@Test
	fun `summary marks http figures as approximate when operations overlap`() {
		val line = ProtonPerformanceLog.summary("upload", "ok", 1000, 5, 800, approximate = true, detail = "42 bytes")

		assertThat(line, `is`("op upload ok in 1000 ms (http: ~5 requests, ~800 ms, approximate: other operations overlapped; other ~200 ms), 42 bytes"))
	}

	@Test
	fun `measure flags overlapping operations and leaves a lone one exact`() {
		val lines = Collections.synchronizedList(mutableListOf<String>())
		val tree = object : Timber.Tree() {
			override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
				if (tag == "ProtonDrivePerf") {
					lines.add(message)
				}
			}
		}
		Timber.plant(tree)
		try {
			val bothRunning = CountDownLatch(2)
			val release = CountDownLatch(1)
			val overlapping = (1..2).map {
				Thread {
					ProtonPerformanceLog.measure<Unit>("overlap") {
						bothRunning.countDown()
						release.await()
					}
				}.apply { start() }
			}
			bothRunning.await()
			release.countDown()
			overlapping.forEach { it.join() }

			ProtonPerformanceLog.measure("lone") { 0 }
		} finally {
			Timber.uproot(tree)
		}

		val overlapLines = lines.filter { it.startsWith("op overlap") }
		assertThat(overlapLines.size, `is`(2))
		overlapLines.forEach { assertThat(it, containsString("approximate: other operations overlapped")) }
		val loneLine = lines.single { it.startsWith("op lone") }
		assertThat(loneLine, allOf(containsString("http: 0 requests"), not(containsString("approximate"))))
	}

	@Test
	fun `timing gateway delegates to the wrapped gateway`() {
		val delegate: ProtonDriveGateway = mock()
		val children = listOf<ProtonNodeInfo>()
		whenever(delegate.children("folder")).thenReturn(children)
		val inTest = TimingProtonDriveGateway(delegate)

		assertThat(inTest.children("folder"), `is`(children))
		inTest.trash("node")
		inTest.close()

		verify(delegate).trash("node")
		verify(delegate).close()
	}
}
