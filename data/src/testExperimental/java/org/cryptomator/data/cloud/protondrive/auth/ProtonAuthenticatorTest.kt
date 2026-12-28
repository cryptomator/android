package org.cryptomator.data.cloud.protondrive.auth

import org.cryptomator.domain.CloudType
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.ProtonDriveLoginException
import org.cryptomator.domain.exception.ProtonDriveLoginException.Reason
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException
import java.util.Base64

class ProtonAuthenticatorTest {

	private val api = mock<ProtonAccountApi>()
	private val srp = FakeSrp()
	private val unlocker = FakeUnlocker()
	private val inTest = ProtonAuthenticator(api, srp, unlocker)

	@BeforeEach
	fun setup() {
		whenever(api.authInfo(any())).thenReturn(ProtonAuthInfo(4, "signedModulus", "serverEphemeral", "srpSalt", "srpSession", ProtonTwoFactorInfo(0)))
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = 0)
		whenever(api.user(any())).thenReturn(ProtonUser("userId", "user", "user@proton.me", listOf(USER_KEY)))
		whenever(api.keySalts(any())).thenReturn(listOf(ProtonKeySalt("otherKeyId", base64("other")), ProtonKeySalt("keyId", base64(KEY_SALT))))
	}

	@Test
	fun testOnePasswordLogin() {
		val result = inTest.login(credentials())

		assertThat(result.session.uid, `is`("uid"))
		assertThat(result.session.accessToken, `is`("accessToken"))
		assertThat(result.session.refreshToken, `is`("refreshToken"))
		assertThat(result.userId, `is`("userId"))
		assertThat(result.username, `is`("user@proton.me"))
		assertThat(String(result.keyPassphrase), `is`("passphrase(password,$KEY_SALT)"))
		assertThat(unlocker.unlockedWith, `is`(listOf("passphrase(password,$KEY_SALT)")))
		verify(api).auth(eq("user@proton.me"), eq(base64("clientEphemeral")), eq(base64("clientProof")), eq("srpSession"))
		verify(api, never()).twoFactor(any(), any())
		verify(api, never()).logoutQuietly(any())
	}

	@Test
	fun testTwoPasswordLoginUsesTheMailboxPassword() {
		givenAuth(passwordMode = ProtonAuth.TWO_PASSWORD_MODE, twoFactor = 0)

		val result = inTest.login(credentials(mailboxPassword = "mailbox"))

		assertThat(String(result.keyPassphrase), `is`("passphrase(mailbox,$KEY_SALT)"))
		assertThat(srp.loginPasswords, `is`(listOf("password")))
	}

	@Test
	fun testTwoPasswordLoginWithoutMailboxPasswordAsksForIt() {
		givenAuth(passwordMode = ProtonAuth.TWO_PASSWORD_MODE, twoFactor = 0)

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials()) }

		assertThat(e.reason(), `is`(Reason.MAILBOX_PASSWORD_REQUIRED))
		verify(api).logoutQuietly(argThat { uid == "uid" })
	}

	@Test
	fun testTotpWithoutCodeAsksForItWithoutReadingTheAccount() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP)

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials(twoFactorCode = " ")) }

		assertThat(e.reason(), `is`(Reason.TWO_FACTOR_CODE_REQUIRED))
		verify(api).logoutQuietly(any())
		verify(api, never()).twoFactor(any(), any())
		verify(api, never()).user(any())
	}

	@Test
	fun testTotpCodeIsSent() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP or ProtonTwoFactorInfo.FIDO2)

		inTest.login(credentials(twoFactorCode = "123456"))

		verify(api).twoFactor(argThat { uid == "uid" }, eq("123456"))
		verify(api, never()).logoutQuietly(any())
	}

	@Test
	fun testRejectedTotpCodeAsksForANewCode() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP)
		doThrow(ProtonApiException(422, 8002, null)).whenever(api).twoFactor(any(), any())

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials(twoFactorCode = "000000")) }

		assertThat(e.reason(), `is`(Reason.TWO_FACTOR_CODE_REJECTED))
		verify(api).logoutQuietly(any())
		verify(api, never()).user(any())
	}

	@Test
	fun testHumanVerificationOfTheTotpCodeIsReported() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP)
		doThrow(ProtonApiException(422, ProtonApiException.HUMAN_VERIFICATION_REQUIRED, null)).whenever(api).twoFactor(any(), any())

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials(twoFactorCode = "123456")) }

		assertThat(e.reason(), `is`(Reason.HUMAN_VERIFICATION_REQUIRED))
		verify(api).logoutQuietly(any())
	}

	@Test
	fun testTwoPasswordLoginWithoutMailboxPasswordAfterAnAcceptedTotpCodeAsksForANewCode() {
		givenAuth(passwordMode = ProtonAuth.TWO_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP)

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials(twoFactorCode = "123456")) }

		assertThat(e.reason(), `is`(Reason.MAILBOX_PASSWORD_AND_NEW_TWO_FACTOR_CODE_REQUIRED))
		verify(api).twoFactor(any(), eq("123456"))
		verify(api).logoutQuietly(argThat { uid == "uid" })
		verify(api, never()).user(any())
	}

	@Test
	fun testTwoPasswordLoginWithTotpCodeAndMailboxPassword() {
		givenAuth(passwordMode = ProtonAuth.TWO_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.TOTP)

		val result = inTest.login(credentials(twoFactorCode = "123456", mailboxPassword = "mailbox"))

		assertThat(String(result.keyPassphrase), `is`("passphrase(mailbox,$KEY_SALT)"))
		verify(api).twoFactor(any(), eq("123456"))
		verify(api, never()).logoutQuietly(any())
	}

	@Test
	fun testSecurityKeyOnlyIsUnsupported() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = ProtonTwoFactorInfo.FIDO2)

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials(twoFactorCode = "123456")) }

		assertThat(e.reason(), `is`(Reason.SECURITY_KEY_UNSUPPORTED))
		verify(api).logoutQuietly(any())
	}

	@Test
	fun testHumanVerificationIsReported() {
		whenever(api.auth(any(), any(), any(), any())).thenThrow(ProtonApiException(422, ProtonApiException.HUMAN_VERIFICATION_REQUIRED, null))

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials()) }

		assertThat(e.reason(), `is`(Reason.HUMAN_VERIFICATION_REQUIRED))
	}

	@Test
	fun testHumanVerificationOfTheChallengeIsReported() {
		whenever(api.authInfo(any())).thenThrow(ProtonApiException(422, ProtonApiException.HUMAN_VERIFICATION_REQUIRED, null))

		val e = assertThrows(ProtonDriveLoginException::class.java) { inTest.login(credentials()) }

		assertThat(e.reason(), `is`(Reason.HUMAN_VERIFICATION_REQUIRED))
	}

	@Test
	fun testRejectedPasswordIsWrongCredentials() {
		whenever(api.auth(any(), any(), any(), any())).thenThrow(ProtonApiException(422, 8002, null))

		val e = assertThrows(WrongCredentialsException::class.java) { inTest.login(credentials()) }

		assertThat(e.cloud.type(), `is`(CloudType.PROTON_DRIVE))
		verify(api, never()).logoutQuietly(any())
	}

	@Test
	fun testServerProofMismatchEndsTheSession() {
		givenAuth(passwordMode = ProtonAuth.ONE_PASSWORD_MODE, twoFactor = 0, serverProof = base64("forged"))

		val e = assertThrows(FatalBackendException::class.java) { inTest.login(credentials()) }

		assertThat(e.message, `is`("Proton server proof mismatch"))
		verify(api).logoutQuietly(any())
		verify(api, never()).user(any())
	}

	@Test
	fun testKeysThatDoNotUnlockAreWrongCredentials() {
		unlocker.failing = true

		assertThrows(WrongCredentialsException::class.java) { inTest.login(credentials()) }

		verify(api).logoutQuietly(any())
	}

	@Test
	fun testNetworkFailureIsANetworkConnectionException() {
		whenever(api.authInfo(any())).thenThrow(IOException("offline"))

		assertThrows(NetworkConnectionException::class.java) { inTest.login(credentials()) }
	}

	@Test
	fun testPasswordsAreZeroedAfterTheLogin() {
		givenAuth(passwordMode = ProtonAuth.TWO_PASSWORD_MODE, twoFactor = 0)

		inTest.login(credentials(mailboxPassword = "mailbox"))

		assertThat(srp.passwordArrays.isNotEmpty(), `is`(true))
		srp.passwordArrays.forEach { password -> assertThat(password.all { it == 0.toByte() }, `is`(true)) }
	}

	@Test
	fun testPasswordsAreZeroedAfterAFailedLogin() {
		unlocker.failing = true

		assertThrows(WrongCredentialsException::class.java) { inTest.login(credentials()) }

		srp.passwordArrays.forEach { password -> assertThat(password.all { it == 0.toByte() }, `is`(true)) }
	}

	private fun givenAuth(passwordMode: Int, twoFactor: Int, serverProof: String = base64(SERVER_PROOF)) {
		whenever(api.auth(any(), any(), any(), any())).thenReturn(
			ProtonAuth("userId", "uid", "accessToken", "refreshToken", serverProof, "full", ProtonTwoFactorInfo(twoFactor), passwordMode)
		)
	}

	private fun credentials(twoFactorCode: String? = null, mailboxPassword: String? = null): ProtonDriveCredentials {
		return ProtonDriveCredentials("user@proton.me", "password", twoFactorCode, mailboxPassword)
	}

	private class FakeSrp : ProtonSrp {

		val passwordArrays = ArrayList<ByteArray>()
		val loginPasswords = ArrayList<String>()

		override fun generateProofs(version: Int, username: String, password: ByteArray, salt: String, signedModulus: String, serverEphemeral: String): ProtonSrpProofs {
			passwordArrays.add(password)
			loginPasswords.add(String(password))
			return ProtonSrpProofs("clientEphemeral".toByteArray(), "clientProof".toByteArray(), SERVER_PROOF.toByteArray())
		}

		override fun keyPassphrase(password: ByteArray, keySalt: ByteArray): ByteArray {
			passwordArrays.add(password)
			return "passphrase(${String(password)},${String(keySalt)})".toByteArray()
		}
	}

	private class FakeUnlocker : ProtonKeyUnlocker {

		var failing = false
		val unlockedWith = ArrayList<String>()

		override fun unlockUserKeys(keys: List<ProtonApiKey>, passphrase: ByteArray): ProtonUserKeyRing {
			if (failing) {
				throw ProtonKeyUnlockException("No user key could be unlocked")
			}
			unlockedWith.add(String(passphrase))
			return object : ProtonUserKeyRing {
				override fun close() {
				}
			}
		}

		override fun unlockAddressKeys(keys: List<ProtonApiKey>, userKeys: ProtonUserKeyRing, passphrase: ByteArray): List<ProtonUnlockedKey> {
			throw UnsupportedOperationException()
		}

		override fun publicKeyBytes(armored: String): ByteArray {
			throw UnsupportedOperationException()
		}
	}

	companion object {

		private const val SERVER_PROOF = "serverProof"
		private const val KEY_SALT = "keySalt"
		private val USER_KEY = ProtonApiKey("keyId", "armoredKey", null, null, 1, 1, 3)

		private fun base64(value: String): String {
			return Base64.getEncoder().encodeToString(value.toByteArray())
		}
	}
}
