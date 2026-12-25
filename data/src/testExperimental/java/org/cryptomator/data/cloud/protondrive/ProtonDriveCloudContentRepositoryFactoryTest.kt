package org.cryptomator.data.cloud.protondrive

import android.content.Context
import org.cryptomator.domain.BoxCloud
import org.cryptomator.domain.ProtonDriveCloud
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

class ProtonDriveCloudContentRepositoryFactoryTest {

	private val clientProvider = mock<ProtonDriveClientProvider>()
	private val inTest = ProtonDriveCloudContentRepositoryFactory(mock<Context>(), clientProvider)
	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()

	@Test
	fun testSupportsOnlyProtonDriveClouds() {
		assertThat(inTest.supports(cloud), `is`(true))
		assertThat(inTest.supports(BoxCloud.aBoxCloud().withId(2L).withUserId("userId").build()), `is`(false))
	}

	@Test
	fun testCreatingARepositoryDoesNotConnect() {
		mapBackedLruCaches().use {
			inTest.cloudContentRepositoryFor(cloud)
		}

		verify(clientProvider, never()).gatewayFor(any())
	}

	@Test
	fun testDeletedCloudClosesItsClient() {
		inTest.cloudDeleted(cloud)

		verify(clientProvider).invalidate(cloud)
	}
}
