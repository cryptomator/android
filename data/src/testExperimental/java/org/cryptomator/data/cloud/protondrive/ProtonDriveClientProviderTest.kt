package org.cryptomator.data.cloud.protondrive

import android.content.Context
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonAddress
import org.cryptomator.data.cloud.protondrive.auth.ProtonApiKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlocker
import org.cryptomator.data.cloud.protondrive.auth.ProtonUnlockedKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonUser
import org.cryptomator.data.cloud.protondrive.auth.ProtonUserKeyRing
import org.cryptomator.domain.ProtonDriveCloud
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive

class ProtonDriveClientProviderTest {

	private val session = ProtonSession("uid", "accessToken", "refreshToken")
	private val sessions = object : ProtonSessionProvider {
		override fun current(): ProtonSession {
			return session
		}

		override fun refresh(rejected: ProtonSession): ProtonSession {
			return session
		}
	}
	private val api = mock<ProtonAccountApi>()
	private val unlocker = FakeUnlocker()
	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()

	private val gateways = ArrayList<ProtonDriveGateway>()
	private val passphrases = ArrayList<ByteArray>()
	private val scopes = ArrayList<CoroutineScope>()

	private val inTest = ProtonDriveClientProvider { connect() }
	private val factory = ProtonDriveCloudContentRepositoryFactory(mock<Context>(), inTest)

	@BeforeEach
	fun setup() {
		whenever(api.withSession<Any>(any(), any())).thenCallRealMethod()
		whenever(api.user(any())).thenReturn(ProtonUser("userId", "user", "user@proton.me", listOf(ProtonApiKey("userKey", "armored", null, null, 1, 1, 3))))
		whenever(api.addresses(any())).thenReturn(listOf(ProtonAddress("address", "user@proton.me", 1, 1, listOf(ProtonApiKey("addressKey", "armored", "token", "signature", 1, 1, 3)))))
	}

	@Test
	fun testRemovedConnectionClosesItsClient() {
		inTest.gatewayFor(cloud)

		factory.cloudDeleted(cloud)

		verify(gateways.single()).close()
		assertThat(unlocker.handedOut.isNotEmpty(), `is`(true))
		unlocker.handedOut.forEach { key -> assertThat(key.all { it == 0.toByte() }, `is`(true)) }
		assertThat(passphrases.single().all { it == 0.toByte() }, `is`(true))
		assertThat(scopes.single().isActive, `is`(false))
	}

	@Test
	fun testRemovedConnectionIsEvicted() {
		val first = inTest.gatewayFor(cloud)

		factory.cloudDeleted(cloud)
		val second = inTest.gatewayFor(cloud)

		assertThat(gateways.size, `is`(2))
		assertThat(second, sameInstance(gateways[1]))
		assertThat(first, sameInstance(gateways[0]))
	}

	@Test
	fun testOpenClientIsShared() {
		val first = inTest.gatewayFor(cloud)
		val second = inTest.gatewayFor(cloud)

		assertThat(second, sameInstance(first))
		assertThat(gateways.size, `is`(1))
	}

	@Test
	fun testRemovingAConnectionWithoutClientConnectsNothing() {
		factory.cloudDeleted(cloud)

		assertThat(gateways.isEmpty(), `is`(true))
	}

	private fun connect(): ProtonDriveClientProvider.Client {
		val gateway = mock<ProtonDriveGateway>()
		val passphrase = byteArrayOf(7, 7, 7)
		val scope = CoroutineScope(SupervisorJob())
		gateways.add(gateway)
		passphrases.add(passphrase)
		scopes.add(scope)
		return ProtonDriveClientProvider.Client(gateway, ProtonAccountKeys(api, sessions, unlocker, passphrase).load(), scope)
	}

	private class FakeUnlocker : ProtonKeyUnlocker {

		val handedOut = ArrayList<ByteArray>()

		override fun unlockUserKeys(keys: List<ProtonApiKey>, passphrase: ByteArray): ProtonUserKeyRing {
			return object : ProtonUserKeyRing {
				override fun close() {
				}
			}
		}

		override fun unlockAddressKeys(keys: List<ProtonApiKey>, userKeys: ProtonUserKeyRing, passphrase: ByteArray): List<ProtonUnlockedKey> {
			return keys.map { key ->
				ProtonUnlockedKey(key.id!!, key.isPrimary, "unlocked-${key.id}".toByteArray()).also { handedOut.add(it.bytes) }
			}
		}

		override fun publicKeyBytes(armored: String): ByteArray {
			return "public-$armored".toByteArray()
		}
	}
}
