package org.cryptomator.data.cloud.protondrive

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import okhttp3.HttpUrl.Companion.toHttpUrl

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
