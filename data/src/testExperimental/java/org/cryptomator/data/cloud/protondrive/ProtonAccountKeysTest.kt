package org.cryptomator.data.cloud.protondrive

import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonAddress
import org.cryptomator.data.cloud.protondrive.auth.ProtonApiKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlockException
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlocker
import org.cryptomator.data.cloud.protondrive.auth.ProtonPublicKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonUnlockedKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonUser
import org.cryptomator.data.cloud.protondrive.auth.ProtonUserKeyRing
import org.cryptomator.domain.exception.FatalBackendException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.proton.drive.sdk.entity.Address

class ProtonAccountKeysTest {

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
	private val passphrase = byteArrayOf(7, 7, 7)
	private var now = 1_000_000L

	private lateinit var inTest: ProtonAccountKeys

	@BeforeEach
	fun setup() {
		whenever(api.withSession<Any>(any(), any())).thenCallRealMethod()
		whenever(api.user(any())).thenReturn(ProtonUser("userId", "user", "user@proton.me", listOf(ProtonApiKey("userKey", "armored", null, null, 1, 1, 3))))
		whenever(api.addresses(any())).thenReturn(
			listOf(
				ProtonAddress("disabled", "old@proton.me", 0, 0, listOf(key("disabledKey", primary = true, flags = 3))),
				ProtonAddress("second", "second@proton.me", 1, 2, listOf(key("secondKey", primary = true, flags = 3))),
				ProtonAddress(
					"first", "first@proton.me", 1, 1, listOf(
						key("oldKey", primary = false, flags = 1, active = false),
						key("primaryKey", primary = true, flags = 3),
						key("verifyOnlyKey", primary = false, flags = 1)
					)
				),
				ProtonAddress("deleting", "gone@proton.me", 2, 3, emptyList())
			)
		)
		whenever(api.publicKeys(any(), eq("other@example.com"))).thenReturn(listOf(ProtonPublicKey(3, "armoredPublicKey")))
		inTest = ProtonAccountKeys(api, sessions, unlocker, passphrase) { now }
	}

	@Test
	fun testAddressesAreMappedWithTheirKeyFlags() {
		inTest.load()

		val address = runBlocking { inTest.getAddress("first") }
		assertThat(address.emailAddress, `is`("first@proton.me"))
		assertThat(address.order, `is`(1))
		assertThat(address.status, `is`(Address.Status.ENABLED))
		assertThat(address.primaryKeyIndex, `is`(1))
		assertThat(address.keys.map { it.keyId }, `is`(listOf("oldKey", "primaryKey", "verifyOnlyKey")))
		assertThat(address.keys.map { it.addressId }.toSet(), `is`(setOf("first")))
		assertThat(address.keys.map { it.active }, `is`(listOf(false, true, true)))
		assertThat(address.keys.map { it.allowedForEncryption }, `is`(listOf(false, true, false)))
		assertThat(address.keys.map { it.allowedForVerification }, `is`(listOf(true, true, true)))
		assertThat(runBlocking { inTest.getAddress("disabled") }.status, `is`(Address.Status.DISABLED))
		assertThat(runBlocking { inTest.getAddress("deleting") }.status, `is`(Address.Status.DELETING))
	}

	@Test
	fun testDefaultAddressIsTheEnabledOneWithTheLowestOrder() {
		inTest.load()

		assertThat(runBlocking { inTest.getDefaultAddress() }.addressId, `is`("first"))
	}

	@Test
	fun testPrimaryKeyReachesTheBlock() {
		inTest.load()

		val received = runBlocking { inTest.getAddressPrimaryPrivateKey("first") { String(it) } }

		assertThat(received, `is`("unlocked-primaryKey"))
	}

	@Test
	fun testPrimaryKeyRequestFailsIfOnlyASecondaryKeyUnlocked() {
		unlocker.locked = setOf("primaryKey")
		inTest.load()

		assertThrows(FatalBackendException::class.java) { runBlocking { inTest.getAddressPrimaryPrivateKey("first") { String(it) } } }
		assertThat(runBlocking { inTest.getAddressPrivateKeys("first") { keys -> keys.map { String(it) } } }, `is`(listOf("unlocked-verifyOnlyKey")))
	}

	@Test
	fun testAllUnlockedKeysReachTheBlock() {
		inTest.load()

		val received = runBlocking { inTest.getAddressPrivateKeys("first") { keys -> keys.map { String(it) } } }

		assertThat(received, `is`(listOf("unlocked-primaryKey", "unlocked-verifyOnlyKey")))
	}

	@Test
	fun testPublicKeysAreConverted() {
		inTest.load()

		val keys = runBlocking { inTest.getAddressPublicKeys("other@example.com") }

		assertThat(keys.map { String(it) }, `is`(listOf("public-armoredPublicKey")))
	}

	@Test
	fun testRepeatedPublicKeyRequestsFetchOnce() {
		inTest.load()

		repeat(3) { assertThat(publicKeys("other@example.com"), `is`(listOf("public-armoredPublicKey"))) }

		verify(api, times(1)).publicKeys(any(), any())
	}

	@Test
	fun testCachedPublicKeysAreHandedOutAsCopies() {
		inTest.load()

		runBlocking { inTest.getAddressPublicKeys("other@example.com") }.forEach { it.fill(0) }

		assertThat(publicKeys("other@example.com"), `is`(listOf("public-armoredPublicKey")))
		verify(api, times(1)).publicKeys(any(), any())
	}

	@Test
	fun testPublicKeysAreFetchedAgainAfterTenMinutes() {
		inTest.load()
		publicKeys("other@example.com")

		now += ProtonAccountKeys.PUBLIC_KEYS_TTL_MILLIS - 1
		publicKeys("other@example.com")
		verify(api, times(1)).publicKeys(any(), any())

		now += 1
		publicKeys("other@example.com")
		verify(api, times(2)).publicKeys(any(), any())
	}

	@Test
	fun testPublicKeysAreFetchedAgainIfTheClockWentBack() {
		inTest.load()
		publicKeys("other@example.com")

		now -= 1
		publicKeys("other@example.com")

		verify(api, times(2)).publicKeys(any(), any())
	}

	@Test
	fun testPublicKeyCacheIgnoresTheCaseOfTheAddress() {
		whenever(api.publicKeys(any(), eq("Other@Example.COM"))).thenReturn(listOf(ProtonPublicKey(3, "armoredPublicKey")))
		inTest.load()

		publicKeys("Other@Example.COM")
		publicKeys("other@example.com")

		verify(api, times(1)).publicKeys(any(), any())
	}

	@Test
	fun testFailedPublicKeyFetchIsNotCached() {
		whenever(api.publicKeys(any(), eq("other@example.com"))) //
			.thenThrow(IOException("offline")) //
			.thenReturn(listOf(ProtonPublicKey(3, "armoredPublicKey")))
		inTest.load()

		assertThrows(IOException::class.java) { publicKeys("other@example.com") }

		assertThat(publicKeys("other@example.com"), `is`(listOf("public-armoredPublicKey")))
		verify(api, times(2)).publicKeys(any(), any())
	}

	@Test
	fun testConcurrentPublicKeyRequestsForTheSameAddressFetchOnce() {
		whenever(api.publicKeys(any(), eq("other@example.com"))).thenAnswer {
			Thread.sleep(200)
			listOf(ProtonPublicKey(3, "armoredPublicKey"))
		}
		inTest.load()

		val results = runBlocking { (1..8).map { async(Dispatchers.Default) { inTest.getAddressPublicKeys("other@example.com") } }.awaitAll() }

		results.forEach { keys -> assertThat(keys.map { String(it) }, `is`(listOf("public-armoredPublicKey"))) }
		verify(api, times(1)).publicKeys(any(), any())
	}

	@Test
	fun testCloseClearsThePublicKeyCache() {
		inTest.load()
		publicKeys("other@example.com")

		inTest.close()

		assertThat(unlocker.publicKeysHandedOut.isNotEmpty(), `is`(true))
		unlocker.publicKeysHandedOut.forEach { key -> assertThat(key.all { it == 0.toByte() }, `is`(true)) }
		publicKeys("other@example.com")
		verify(api, times(2)).publicKeys(any(), any())
	}

	@Test
	fun testPublicKeyFetchThatEndsAfterCloseReturnsValidKeysAndZeroesItsOwn() {
		val fetchStarted = CountDownLatch(1)
		val releaseFetch = CountDownLatch(1)
		whenever(api.publicKeys(any(), eq("other@example.com"))).thenAnswer {
			fetchStarted.countDown()
			releaseFetch.await(5, TimeUnit.SECONDS)
			listOf(ProtonPublicKey(3, "armoredPublicKey"))
		}
		inTest.load()

		val keys = runBlocking {
			val fetch = async(Dispatchers.Default) { inTest.getAddressPublicKeys("other@example.com") }
			assertThat(fetchStarted.await(5, TimeUnit.SECONDS), `is`(true))
			inTest.close()
			releaseFetch.countDown()
			fetch.await()
		}

		assertThat(keys.map { String(it) }, `is`(listOf("public-armoredPublicKey")))
		assertThat(unlocker.publicKeysHandedOut.isNotEmpty(), `is`(true))
		unlocker.publicKeysHandedOut.forEach { key -> assertThat(key.all { it == 0.toByte() }, `is`(true)) }
		publicKeys("other@example.com")
		verify(api, times(2)).publicKeys(any(), any())
	}

	@Test
	fun testUserKeysAreClosedAfterLoading() {
		inTest.load()

		assertThat(unlocker.userKeyRingClosed, `is`(true))
	}

	@Test
	fun testLoadFailsIfNoUserKeyUnlocks() {
		unlocker.failing = true

		assertThrows(ProtonKeyUnlockException::class.java) { inTest.load() }
	}

	@Test
	fun testCloseZeroesTheKeysAndThePassphrase() {
		inTest.load()

		inTest.close()

		assertThat(unlocker.handedOut.isNotEmpty(), `is`(true))
		unlocker.handedOut.forEach { key -> assertThat(key.all { it == 0.toByte() }, `is`(true)) }
		assertThat(passphrase.all { it == 0.toByte() }, `is`(true))
	}

	private fun publicKeys(emailAddress: String): List<String> {
		return runBlocking { inTest.getAddressPublicKeys(emailAddress) }.map { String(it) }
	}

	private fun key(id: String, primary: Boolean, flags: Int, active: Boolean = true): ProtonApiKey {
		return ProtonApiKey(id, "armored-$id", "token", "signature", if (primary) 1 else 0, if (active) 1 else 0, flags)
	}

	private class FakeUnlocker : ProtonKeyUnlocker {

		var failing = false
		var locked = emptySet<String>()
		var userKeyRingClosed = false
		val handedOut = ArrayList<ByteArray>()
		val publicKeysHandedOut = ArrayList<ByteArray>()

		override fun unlockUserKeys(keys: List<ProtonApiKey>, passphrase: ByteArray): ProtonUserKeyRing {
			if (failing) {
				throw ProtonKeyUnlockException("No user key could be unlocked")
			}
			return object : ProtonUserKeyRing {
				override fun close() {
					userKeyRingClosed = true
				}
			}
		}

		override fun unlockAddressKeys(keys: List<ProtonApiKey>, userKeys: ProtonUserKeyRing, passphrase: ByteArray): List<ProtonUnlockedKey> {
			return keys.filter { it.isActive && it.id !in locked }.map { key ->
				ProtonUnlockedKey(key.id!!, key.isPrimary, "unlocked-${key.id}".toByteArray()).also { handedOut.add(it.bytes) }
			}
		}

		override fun publicKeyBytes(armored: String): ByteArray {
			return "public-$armored".toByteArray().also { publicKeysHandedOut.add(it) }
		}
	}
}
