package org.cryptomator.data.repository

import org.cryptomator.data.cloud.protondrive.ProtonDriveClientProvider
import org.cryptomator.data.cloud.protondrive.ProtonDriveHttpClient
import org.cryptomator.data.cloud.protondrive.ProtonDriveSessionData
import org.cryptomator.data.cloud.protondrive.ProtonDriveSessionStore
import org.cryptomator.data.cloud.protondrive.auth.GolibProtonKeyUnlocker
import org.cryptomator.data.cloud.protondrive.auth.GolibProtonSrp
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonAuthenticator
import org.cryptomator.data.cloud.protondrive.auth.ProtonLoginResult
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.repository.CloudRepository
import org.cryptomator.domain.repository.ProtonDriveRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtonDriveRepositoryImpl internal constructor(
	private val cloudRepository: CloudRepository,
	private val sessionStore: ProtonDriveSessionStore,
	private val clientProvider: ProtonDriveClientProvider,
	private val api: ProtonAccountApi,
	private val authenticator: ProtonAuthenticator
) : ProtonDriveRepository {

	@Inject
	constructor(cloudRepository: CloudRepository, sessionStore: ProtonDriveSessionStore, clientProvider: ProtonDriveClientProvider) : this(
		cloudRepository, //
		sessionStore, //
		clientProvider, //
		ProtonAccountApi(ProtonDriveHttpClient.create())
	)

	private constructor(cloudRepository: CloudRepository, sessionStore: ProtonDriveSessionStore, clientProvider: ProtonDriveClientProvider, api: ProtonAccountApi) : this(
		cloudRepository, //
		sessionStore, //
		clientProvider, //
		api, //
		ProtonAuthenticator(api, GolibProtonSrp(), GolibProtonKeyUnlocker())
	)

	@Throws(BackendException::class)
	override fun authenticate(credentials: ProtonDriveCredentials): ProtonDriveCloud {
		val result = authenticator.login(credentials)
		try {
			val existingCloud = cloudRepository.clouds(CloudType.PROTON_DRIVE).map { it as ProtonDriveCloud }.firstOrNull { it.userId() == result.userId }
			return store(existingCloud ?: ProtonDriveCloud.aProtonDriveCloud().withUserId(result.userId).build(), result)
		} finally {
			result.keyPassphrase.fill(0)
		}
	}

	@Throws(BackendException::class)
	override fun reauthenticate(cloud: ProtonDriveCloud, credentials: ProtonDriveCredentials): ProtonDriveCloud {
		val result = try {
			authenticator.login(credentials)
		} catch (e: WrongCredentialsException) {
			throw WrongCredentialsException(cloud)
		}
		try {
			if (result.userId != cloud.userId()) {
				api.logoutQuietly(result.session)
				throw WrongCredentialsException(cloud)
			}
			return store(cloud, result)
		} finally {
			result.keyPassphrase.fill(0)
		}
	}

	private fun store(cloud: ProtonDriveCloud, result: ProtonLoginResult): ProtonDriveCloud {
		val storedCloud = cloudRepository.store(
			ProtonDriveCloud.aCopyOf(cloud) //
				.withUsername(result.username) //
				.build()
		) as ProtonDriveCloud
		sessionStore.store(storedCloud, ProtonDriveSessionData.of(result.session, result.keyPassphrase))
		// the next use opens a client with the new session
		clientProvider.invalidate(storedCloud)
		return storedCloud
	}
}
