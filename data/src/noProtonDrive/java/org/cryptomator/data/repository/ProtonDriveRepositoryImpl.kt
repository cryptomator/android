package org.cryptomator.data.repository

import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.repository.ProtonDriveRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtonDriveRepositoryImpl @Inject constructor() : ProtonDriveRepository {

	override fun authenticate(credentials: ProtonDriveCredentials): ProtonDriveCloud {
		throw FatalBackendException("Proton Drive is only supported in the experimental flavor")
	}

	override fun reauthenticate(cloud: ProtonDriveCloud, credentials: ProtonDriveCredentials): ProtonDriveCloud {
		throw FatalBackendException("Proton Drive is only supported in the experimental flavor")
	}
}
