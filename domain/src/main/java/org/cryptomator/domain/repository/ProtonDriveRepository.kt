package org.cryptomator.domain.repository

import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.BackendException

interface ProtonDriveRepository {

	/**
	 * Logs in with the credentials and stores the session for the account, adding a cloud for it unless one exists already. Returns the
	 * stored cloud. Throws a [org.cryptomator.domain.exception.ProtonDriveLoginException] if the login needs more than the given
	 * credentials or can't be done by this app.
	 */
	@Throws(BackendException::class)
	fun authenticate(credentials: ProtonDriveCredentials): ProtonDriveCloud

	/**
	 * Like [authenticate] but only for the account of the given cloud. Throws [org.cryptomator.domain.exception.authentication.WrongCredentialsException]
	 * without storing anything if another account logged in.
	 */
	@Throws(BackendException::class)
	fun reauthenticate(cloud: ProtonDriveCloud, credentials: ProtonDriveCredentials): ProtonDriveCloud
}
