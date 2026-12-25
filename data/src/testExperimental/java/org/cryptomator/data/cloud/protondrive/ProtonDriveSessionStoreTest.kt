package org.cryptomator.data.cloud.protondrive

import android.content.Context
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonApiException
import org.cryptomator.data.db.dao.CloudDao
import org.cryptomator.data.db.entities.CloudEntity
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.authentication.NoAuthenticationProvidedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.util.crypto.CredentialCryptor
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.Base64

class ProtonDriveSessionStoreTest {

	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()
	private val context = mock<Context>()
	private val cloudDao = mock<CloudDao>()
	private val api = mock<ProtonAccountApi>()
	private val entity = CloudEntity()
	private val passphrase = byteArrayOf(1, 2, 3, 4)

	private lateinit var cryptors: MockedStatic<CredentialCryptor>
	private lateinit var inTest: ProtonDriveSessionStore

	@BeforeEach
	fun setup() {
		val cryptor = mock<CredentialCryptor> {
			on { encrypt(any<String>()) } doAnswer { reversibleScramble(it.getArgument(0)) }
			on { decrypt(any<String>()) } doAnswer { reversibleScramble(it.getArgument(0)) }
		}
		cryptors = Mockito.mockStatic(CredentialCryptor::class.java)
		cryptors.`when`<CredentialCryptor> { CredentialCryptor.getInstance(any()) }.thenReturn(cryptor)
		entity.id = 1L
		whenever(cloudDao.load(1L)).thenReturn(entity)
		doAnswer { entity.accessToken = it.getArgument(1) }.whenever(cloudDao).updateAccessToken(eq(1L), anyOrNull())
		inTest = ProtonDriveSessionStore(context, cloudDao)
	}

	@AfterEach
	fun tearDown() {
		cryptors.close()
	}

	@Test
	fun testStoredSessionCanBeLoaded() {
		inTest.store(cloud, ProtonDriveSessionData.of(SESSION, passphrase))

		val loaded = inTest.load(cloud)

		assertThat(loaded.uid, `is`("uid"))
		assertThat(loaded.accessToken, `is`(ACCESS_TOKEN))
		assertThat(loaded.refreshToken, `is`(REFRESH_TOKEN))
		assertThat(loaded.keyPassphraseBytes(), `is`(passphrase))
	}

	@Test
	fun testStoredValueContainsNoSecretInTheClear() {
		inTest.store(cloud, ProtonDriveSessionData.of(SESSION, passphrase))

		val stored = entity.accessToken
		assertThat(stored, not(containsString(ACCESS_TOKEN)))
		assertThat(stored, not(containsString(REFRESH_TOKEN)))
		assertThat(stored, not(containsString(Base64.getEncoder().encodeToString(passphrase))))
	}

	@Test
	fun testMissingSessionIsNoAuthentication() {
		assertThrows(NoAuthenticationProvidedException::class.java) { inTest.load(cloud) }
	}

	@Test
	fun testMissingRowIsNoAuthentication() {
		whenever(cloudDao.load(1L)).thenReturn(null)

		assertThrows(NoAuthenticationProvidedException::class.java) { inTest.load(cloud) }
	}

	@Test
	fun testCloudWithoutIdCannotBeStored() {
		val unsaved = ProtonDriveCloud.aProtonDriveCloud().withUserId("userId").build()

		assertThrows(IllegalArgumentException::class.java) { inTest.store(unsaved, ProtonDriveSessionData.of(SESSION, passphrase)) }
	}

	@Test
	fun testRefreshOfASessionRefreshedElsewhereReturnsTheStoredOne() {
		inTest.store(cloud, ProtonDriveSessionData.of(ProtonSession("uid", "newerAccessToken", "newerRefreshToken"), passphrase))

		val session = inTest.sessionProvider(cloud, api).refresh(SESSION)

		assertThat(session.accessToken, `is`("newerAccessToken"))
		verify(api, never()).refresh(any())
	}

	@Test
	fun testRefreshStoresTheRotatedTokensAndKeepsThePassphrase() {
		inTest.store(cloud, ProtonDriveSessionData.of(SESSION, passphrase))
		whenever(api.refresh(any())).thenReturn(ProtonSession("uid", "newAccessToken", "newRefreshToken"))

		val session = inTest.sessionProvider(cloud, api).refresh(SESSION)

		assertThat(session.accessToken, `is`("newAccessToken"))
		val stored = inTest.load(cloud)
		assertThat(stored.accessToken, `is`("newAccessToken"))
		assertThat(stored.refreshToken, `is`("newRefreshToken"))
		assertThat(stored.keyPassphraseBytes(), `is`(passphrase))
	}

	@Test
	fun testInvalidRefreshIsWrongCredentials() {
		inTest.store(cloud, ProtonDriveSessionData.of(SESSION, passphrase))
		whenever(api.refresh(any())).thenThrow(ProtonApiException(422, 10013, null))

		val e = assertThrows(WrongCredentialsException::class.java) { inTest.sessionProvider(cloud, api).refresh(SESSION) }

		assertThat(e.cloud, `is`(cloud))
	}

	@Test
	fun testToStringContainsNoSecret() {
		val data = ProtonDriveSessionData.of(SESSION, passphrase)

		assertThat(data.toString(), not(containsString(ACCESS_TOKEN)))
		assertThat(data.toString(), not(containsString(REFRESH_TOKEN)))
		assertThat(data.toString(), not(containsString("uid")))
		assertThat(SESSION.toString(), not(containsString(ACCESS_TOKEN)))
	}

	private fun reversibleScramble(value: String): String {
		return value.map { (it.code xor 0x5A).toChar() }.joinToString("")
	}

	companion object {

		private const val ACCESS_TOKEN = "secretAccessToken"
		private const val REFRESH_TOKEN = "secretRefreshToken"
		private val SESSION = ProtonSession("uid", ACCESS_TOKEN, REFRESH_TOKEN)
	}
}
