package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.authentication.AuthenticationException

internal class ProtonSession(val uid: String, val accessToken: String, val refreshToken: String) {

	override fun toString(): String {
		return "ProtonSession(<redacted>)"
	}
}

internal interface ProtonSessionProvider {

	fun current(): ProtonSession

	/**
	 * Returns a session to use instead of [rejected], which Proton refused.
	 *
	 * @throws AuthenticationException if the session can't be renewed
	 */
	fun refresh(rejected: ProtonSession): ProtonSession
}
