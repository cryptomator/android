package org.cryptomator.data.cloud.protondrive.auth

import java.io.IOException

/**
 * Proton answered with an error status or an API code other than success. The message contains only the status and the code, because
 * Proton's error texts may repeat what was sent.
 */
internal class ProtonApiException(val httpStatus: Int, val code: Int?, val error: String?) : IOException("Proton API responded with $httpStatus (code $code)") {

	val isHumanVerificationRequired: Boolean
		get() = code == HUMAN_VERIFICATION_REQUIRED

	val isWrongCredentials: Boolean
		get() = httpStatus == 422

	val isUnauthorized: Boolean
		get() = httpStatus == 401

	/**
	 * Whether the session can't be used or refreshed anymore, so the user has to log in again.
	 */
	val isInvalidSession: Boolean
		get() = httpStatus == 400 || httpStatus == 401 || httpStatus == 422 || code == INVALID_REFRESH_TOKEN

	companion object {

		const val HUMAN_VERIFICATION_REQUIRED = 9001
		const val INVALID_REFRESH_TOKEN = 10013
	}
}
