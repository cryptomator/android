package org.cryptomator.domain

/**
 * What the user enters to log in to Proton Drive. [twoFactorCode] and [mailboxPassword] are only needed if the account requires them.
 */
class ProtonDriveCredentials(val username: String, val password: String, val twoFactorCode: String?, val mailboxPassword: String?) {

	override fun toString(): String {
		return "ProtonDriveCredentials(username=$username)"
	}
}
