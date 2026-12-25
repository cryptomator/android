package org.cryptomator.data.cloud.protondrive

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class ProtonAppVersionTest {

	@ParameterizedTest
	@CsvSource("3.2.0-SNAPSHOT, external-drive-cryptomator_android@3.2.0-alpha", "1.12.3, external-drive-cryptomator_android@1.12.3-alpha", "2.0.1-beta1, external-drive-cryptomator_android@2.0.1-alpha")
	fun testVersionNameIsMappedToProtonsFormat(versionName: String, expected: String) {
		assertThat(ProtonAppVersion.of(versionName), `is`(expected))
	}

	@Test
	fun testVersionNameWithoutPatchIsRejected() {
		assertThrows(IllegalArgumentException::class.java) { ProtonAppVersion.of("3.2-SNAPSHOT") }
	}

	@Test
	fun testCurrentVersionIsWellFormed() {
		assertThat(ProtonAppVersion.current.matches(Regex("external-drive-cryptomator_android@\\d+\\.\\d+\\.\\d+-alpha")), `is`(true))
	}
}
