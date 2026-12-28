package org.cryptomator.data.cloud.protondrive.auth

import org.cryptomator.data.cloud.protondrive.ProtonSession
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.ProtonDriveLoginException
import org.cryptomator.domain.exception.ProtonDriveLoginException.Reason
import org.cryptomator.domain.exception.authentication.AuthenticationException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import timber.log.Timber

// Protocol reference: the MIT-licensed ProtonMail/go-proton-api (manager_auth.go, manager_auth_types.go, salt_types.go, keyring.go).
// License notice: presentation/src/experimental/assets/third_party_notices/go-proton-api-LICENSE.txt.

/**
 * The result of a login. The caller owns [keyPassphrase] and zeroes it once it is stored.
 */
internal class ProtonLoginResult(val session: ProtonSession, val userId: String, val username: String, val keyPassphrase: ByteArray) {

	override fun toString(): String {
		return "ProtonLoginResult(<redacted>)"
	}
}

/**
 * Logs in to a Proton account with SRP and derives the passphrase of the user keys, proving it by unlocking them.
 *
 * Every login is complete or fails: if Proton needs a second factor or the mailbox password that wasn't entered, the new session is ended
 * and a [ProtonDriveLoginException] tells the user what to add before trying again. No server state is kept between attempts.
 */
internal class ProtonAuthenticator(private val api: ProtonAccountApi, private val srp: ProtonSrp, private val unlocker: ProtonKeyUnlocker) {

	@Throws(BackendException::class)
	fun login(credentials: ProtonDriveCredentials): ProtonLoginResult {
		val skeleton = ProtonDriveCloud.aProtonDriveCloud().withUsername(credentials.username).build()
		val password = credentials.password.toByteArray(Charsets.UTF_8)
		val mailboxPassword = credentials.mailboxPassword?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
		try {
			val attempt = authenticate(credentials.username, password, skeleton)
			val auth = attempt.auth
			// diagnostics only: no secrets, just the account's login mode
			Timber.tag(TAG).i("Login step auth succeeded: passwordMode=%s, 2FA enabled=%s, mailbox password entered=%s", auth.passwordMode, auth.twoFactor?.enabled, mailboxPassword != null)
			try {
				verifyServerProof(attempt)
				val twoFactorCodeUsed = completeSecondFactor(auth, attempt.session, credentials.twoFactorCode)
				val keyPassword = if (auth.passwordMode == ProtonAuth.TWO_PASSWORD_MODE) mailboxPassword else password
				return unlockKeys(auth, attempt.session, credentials.username, keyPassword, twoFactorCodeUsed, skeleton)
			} catch (e: Exception) {
				api.logoutQuietly(attempt.session)
				throw e
			}
		} catch (e: BackendException) {
			throw e
		} catch (e: FatalBackendException) {
			throw e
		} catch (e: AuthenticationException) {
			throw e
		} catch (e: ProtonApiException) {
			Timber.tag(TAG).w("Login failed with Proton API error: HTTP %d, code %s", e.httpStatus, e.code)
			throw if (e.isHumanVerificationRequired) ProtonDriveLoginException(Reason.HUMAN_VERIFICATION_REQUIRED) else FatalBackendException(e)
		} catch (e: IOException) {
			Timber.tag(TAG).w("Login failed with network error")
			throw NetworkConnectionException(e)
		} catch (e: Exception) {
			// the native SRP implementation rejects invalid challenges with plain exceptions
			Timber.tag(TAG).w("Login failed with unexpected error")
			throw FatalBackendException(e)
		} finally {
			password.fill(0)
			mailboxPassword?.fill(0)
		}
	}

	private fun authenticate(username: String, password: ByteArray, skeleton: ProtonDriveCloud): Attempt {
		val info = try {
			api.authInfo(username)
		} catch (e: ProtonApiException) {
			Timber.tag(TAG).w("Login step auth/info failed: HTTP %d, code %s", e.httpStatus, e.code)
			throw e
		}
		Timber.tag(TAG).i("Login step auth/info succeeded")
		val proofs = srp.generateProofs( //
			info.version ?: throw FatalBackendException("Proton sent no SRP version"), //
			username, //
			password, //
			info.salt ?: throw FatalBackendException("Proton sent no SRP salt"), //
			info.modulus ?: throw FatalBackendException("Proton sent no SRP modulus"), //
			info.serverEphemeral ?: throw FatalBackendException("Proton sent no SRP server ephemeral")
		)
		val auth = try {
			api.auth(username, base64(proofs.clientEphemeral), base64(proofs.clientProof), info.srpSession ?: throw FatalBackendException("Proton sent no SRP session"))
		} catch (e: ProtonApiException) {
			Timber.tag(TAG).w("Login step auth (password) failed: HTTP %d, code %s", e.httpStatus, e.code)
			if (e.isWrongCredentials && !e.isHumanVerificationRequired) {
				throw WrongCredentialsException(skeleton)
			}
			throw e
		} finally {
			proofs.clientProof.fill(0)
		}
		val session = ProtonSession( //
			auth.uid ?: throw FatalBackendException("Proton sent no session"), //
			auth.accessToken ?: throw FatalBackendException("Proton sent no session"), //
			auth.refreshToken ?: throw FatalBackendException("Proton sent no session")
		)
		return Attempt(auth, session, proofs.expectedServerProof)
	}

	/**
	 * A server that knows the password verifier proves it with the server proof. A mismatch means the login was not answered by Proton.
	 */
	private fun verifyServerProof(attempt: Attempt) {
		val serverProof = attempt.auth.serverProof?.let { decodeOrNull(it) }
		if (serverProof == null || !MessageDigest.isEqual(serverProof, attempt.expectedServerProof)) {
			Timber.tag(TAG).w("Login step server proof failed")
			throw FatalBackendException("Proton server proof mismatch")
		}
	}

	private fun decodeOrNull(base64: String): ByteArray? {
		return try {
			Base64.getDecoder().decode(base64)
		} catch (e: IllegalArgumentException) {
			null
		}
	}

	/**
	 * Returns whether Proton accepted a two-factor code. An accepted code can't be used again, so a later attempt needs a new one.
	 */
	private fun completeSecondFactor(auth: ProtonAuth, session: ProtonSession, twoFactorCode: String?): Boolean {
		val enabled = auth.twoFactor?.enabled ?: 0
		if (enabled == ProtonTwoFactorInfo.FIDO2) {
			throw ProtonDriveLoginException(Reason.SECURITY_KEY_UNSUPPORTED)
		}
		if (enabled and ProtonTwoFactorInfo.TOTP == 0) {
			return false
		}
		if (twoFactorCode.isNullOrBlank()) {
			throw ProtonDriveLoginException(Reason.TWO_FACTOR_CODE_REQUIRED)
		}
		try {
			api.twoFactor(session, twoFactorCode.trim())
			Timber.tag(TAG).i("Login step 2FA succeeded")
			return true
		} catch (e: ProtonApiException) {
			Timber.tag(TAG).w("Login step 2FA failed: HTTP %d, code %s", e.httpStatus, e.code)
			if (e.isWrongCredentials && !e.isHumanVerificationRequired) {
				// a wrong code and an already used one are rejected the same way
				throw ProtonDriveLoginException(Reason.TWO_FACTOR_CODE_REJECTED)
			}
			throw e
		}
	}

	private fun unlockKeys(auth: ProtonAuth, session: ProtonSession, username: String, keyPassword: ByteArray?, twoFactorCodeUsed: Boolean, skeleton: ProtonDriveCloud): ProtonLoginResult {
		if (keyPassword == null) {
			throw ProtonDriveLoginException(if (twoFactorCodeUsed) Reason.MAILBOX_PASSWORD_AND_NEW_TWO_FACTOR_CODE_REQUIRED else Reason.MAILBOX_PASSWORD_REQUIRED)
		}
		val user = api.user(session)
		val salts = api.keySalts(session)
		val keys = user.keys.orEmpty()
		val primaryKey = keys.firstOrNull { it.isPrimary && it.isActive } ?: keys.firstOrNull { it.isActive } ?: throw FatalBackendException("Proton account has no active user key")
		val keySalt = salts.firstOrNull { it.id == primaryKey.id }?.keySalt ?: throw FatalBackendException("Proton sent no salt for the primary user key")
		val userId = auth.userId ?: user.id ?: throw FatalBackendException("Proton account has no id")
		val passphrase = srp.keyPassphrase(keyPassword, Base64.getDecoder().decode(keySalt))
		Timber.tag(TAG).i("Login step key unlock started")
		try {
			unlocker.unlockUserKeys(keys, passphrase).close()
			Timber.tag(TAG).i("Login step key unlock succeeded")
		} catch (e: ProtonKeyUnlockException) {
			Timber.tag(TAG).w("Login step key unlock failed: the key password did not unlock the user keys (passwordMode=%s)", auth.passwordMode)
			passphrase.fill(0)
			throw WrongCredentialsException(skeleton)
		} catch (e: Exception) {
			passphrase.fill(0)
			throw e
		}
		val accountName = user.email?.takeIf { it.isNotEmpty() } ?: user.name?.takeIf { it.isNotEmpty() } ?: username
		return ProtonLoginResult(session, userId, accountName, passphrase)
	}

	private fun base64(bytes: ByteArray): String {
		return Base64.getEncoder().encodeToString(bytes)
	}

	private class Attempt(val auth: ProtonAuth, val session: ProtonSession, val expectedServerProof: ByteArray)

	companion object {
		private const val TAG = "ProtonDriveLogin"
	}
}
