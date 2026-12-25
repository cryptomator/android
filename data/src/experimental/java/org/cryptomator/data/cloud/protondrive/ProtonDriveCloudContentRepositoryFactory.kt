package org.cryptomator.data.cloud.protondrive

import android.content.Context
import org.cryptomator.data.repository.CloudContentRepositoryFactory
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.repository.CloudContentRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtonDriveCloudContentRepositoryFactory @Inject constructor(private val context: Context, private val clientProvider: ProtonDriveClientProvider) : CloudContentRepositoryFactory {

	override fun supports(cloud: Cloud): Boolean {
		return cloud.type() == CloudType.PROTON_DRIVE
	}

	/**
	 * Connects lazily: the SDK client is created by the first repository call that needs it.
	 */
	override fun cloudContentRepositoryFor(cloud: Cloud): CloudContentRepository<*, *, *, *> {
		val protonDriveCloud = cloud as ProtonDriveCloud
		return ProtonDriveCloudContentRepository(protonDriveCloud, { clientProvider.gatewayFor(protonDriveCloud) }, context)
	}

	/**
	 * Closes the connection's client, which zeroes its unlocked keys. The Proton session isn't revoked.
	 */
	override fun cloudDeleted(cloud: Cloud) {
		clientProvider.invalidate(cloud as ProtonDriveCloud)
	}
}
