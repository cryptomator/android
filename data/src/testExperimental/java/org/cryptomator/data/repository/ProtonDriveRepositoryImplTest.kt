package org.cryptomator.data.repository

import org.cryptomator.data.cloud.protondrive.ProtonDriveClientProvider
import org.cryptomator.data.cloud.protondrive.ProtonDriveSessionData
import org.cryptomator.data.cloud.protondrive.ProtonDriveSessionStore
import org.cryptomator.data.cloud.protondrive.ProtonSession
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonAuthenticator
import org.cryptomator.data.cloud.protondrive.auth.ProtonLoginResult
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.repository.CloudRepository
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class ProtonDriveRepositoryImplTest {

	private val cloudRepository = mock<CloudRepository>()
	private val sessionStore = mock<ProtonDriveSessionStore>()
	private val clientProvider = mock<ProtonDriveClientProvider>()
	private val api = mock<ProtonAccountApi>()
	private val authenticator = mock<ProtonAuthenticator>()
	private val credentials = ProtonDriveCredentials("user@proton.me", "password", null, null)
	private val session = ProtonSession("uid", "accessToken", "refreshToken")
	private val passphrase = byteArrayOf(1, 2, 3)

	private lateinit var inTest: ProtonDriveRepositoryImpl

	@BeforeEach
	fun setup() {
		whenever(authenticator.login(any())).thenReturn(ProtonLoginResult(session, "userId", "user@proton.me", passphrase))
		whenever(cloudRepository.store(any())).thenAnswer { invocation ->
			val cloud = invocation.getArgument<ProtonDriveCloud>(0)
			ProtonDriveCloud.aCopyOf(cloud).withId(cloud.id() ?: 5L).build()
		}
		inTest = ProtonDriveRepositoryImpl(cloudRepository, sessionStore, clientProvider, api, authenticator)
	}

	@Test
	fun testNewAccountStoresANewCloudAndItsSession() {
		whenever(cloudRepository.clouds(CloudType.PROTON_DRIVE)).thenReturn(emptyList())

		val cloud = inTest.authenticate(credentials)

		val stored = argumentCaptor<Cloud>()
		verify(cloudRepository).store(stored.capture())
		val storedCloud = stored.firstValue as ProtonDriveCloud
		assertThat(storedCloud.id(), `is`(nullValue()))
		assertThat(storedCloud.userId(), `is`("userId"))
		assertThat(storedCloud.username(), `is`("user@proton.me"))
		assertThat(cloud.id(), `is`(5L))
		val data = argumentCaptor<ProtonDriveSessionData>()
		verify(sessionStore).store(eq(cloud), data.capture())
		assertThat(data.firstValue.accessToken, `is`("accessToken"))
		assertThat(data.firstValue.keyPassphraseBytes(), `is`(byteArrayOf(1, 2, 3)))
		verify(clientProvider).invalidate(cloud)
		assertThat(passphrase.all { it == 0.toByte() }, `is`(true))
	}

	@Test
	fun testExistingAccountReusesItsCloud() {
		val existing = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("old@proton.me").build()
		val other = ProtonDriveCloud.aProtonDriveCloud().withId(4L).withUserId("otherUserId").withUsername("other@proton.me").build()
		whenever(cloudRepository.clouds(CloudType.PROTON_DRIVE)).thenReturn(listOf(other, existing))

		val cloud = inTest.authenticate(credentials)

		assertThat(cloud.id(), `is`(3L))
		assertThat(cloud.username(), `is`("user@proton.me"))
	}

	@Test
	fun testReauthenticationWithAnotherAccountStoresNothing() {
		val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("otherUserId").withUsername("other@proton.me").build()

		val e = assertThrows(WrongCredentialsException::class.java) { inTest.reauthenticate(cloud, credentials) }

		assertThat(e.cloud, `is`(cloud))
		verify(api).logoutQuietly(session)
		verify(cloudRepository, never()).store(any())
		verify(sessionStore, never()).store(any(), any())
		verify(clientProvider, never()).invalidate(any())
	}

	@Test
	fun testReauthenticationWithTheSameAccountStoresAndInvalidates() {
		val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("user@proton.me").build()

		val reauthenticated = inTest.reauthenticate(cloud, credentials)

		assertThat(reauthenticated.id(), `is`(3L))
		verify(sessionStore).store(eq(reauthenticated), any())
		verify(clientProvider).invalidate(reauthenticated)
		verify(api, never()).logoutQuietly(any())
	}

	@Test
	fun testRejectedReauthenticationNamesTheCloud() {
		val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("user@proton.me").build()
		whenever(authenticator.login(any())).thenThrow(WrongCredentialsException(ProtonDriveCloud.aProtonDriveCloud().withUsername("user@proton.me").build()))

		val e = assertThrows(WrongCredentialsException::class.java) { inTest.reauthenticate(cloud, credentials) }

		assertThat(e.cloud, `is`(cloud))
	}
}
