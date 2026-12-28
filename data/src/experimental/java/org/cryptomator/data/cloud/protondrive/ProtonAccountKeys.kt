package org.cryptomator.data.cloud.protondrive

import android.os.SystemClock
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonAddress
import org.cryptomator.data.cloud.protondrive.auth.ProtonApiKey
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlockException
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlocker
import org.cryptomator.data.cloud.protondrive.auth.ProtonUnlockedKey
import org.cryptomator.domain.exception.FatalBackendException
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.proton.drive.sdk.PublicAddressResolver
import me.proton.drive.sdk.UserAddressResolver
import me.proton.drive.sdk.entity.Address

/**
 * The account's addresses and their unlocked private keys, which the SDK asks for to decrypt and sign Drive content. The keys are kept in
 * memory only and zeroed by [close]; they are unlocked again from the stored key passphrase when a connection is opened.
 *
 * Takes ownership of [keyPassphrase] and zeroes it on [close].
 */
internal class ProtonAccountKeys(
	private val api: ProtonAccountApi,
	private val sessions: ProtonSessionProvider,
	private val unlocker: ProtonKeyUnlocker,
	private val keyPassphrase: ByteArray,
	private val clock: () -> Long = SystemClock::elapsedRealtime
) : UserAddressResolver, PublicAddressResolver, AutoCloseable {

	@Volatile
	private var addresses: List<UnlockedAddress> = emptyList()

	// guarded by itself; keyed by the lower-cased email address
	private val publicKeyCache = HashMap<String, CachedPublicKeys>()

	// guarded by publicKeyCache
	private var closed = false

	private val publicKeyFetchLocks = ConcurrentHashMap<String, Mutex>()

	/**
	 * Fetches the addresses and unlocks their keys. Blocking.
	 *
	 * @throws ProtonKeyUnlockException if the stored passphrase doesn't unlock any user key, for example after a password change
	 */
	@Throws(IOException::class, ProtonKeyUnlockException::class)
	fun load(): ProtonAccountKeys {
		val user = api.withSession(sessions) { api.user(it) }
		val apiAddresses = api.withSession(sessions) { api.addresses(it) }
		val loaded = ArrayList<UnlockedAddress>(apiAddresses.size)
		try {
			unlocker.unlockUserKeys(user.keys.orEmpty(), keyPassphrase).use { userKeys ->
				apiAddresses.forEach { address ->
					val apiKeys = address.keys.orEmpty()
					loaded.add(UnlockedAddress(toAddress(address, apiKeys), unlocker.unlockAddressKeys(apiKeys, userKeys, keyPassphrase)))
				}
			}
		} catch (e: Exception) {
			loaded.forEach { it.clear() }
			throw e
		}
		addresses = loaded
		return this
	}

	override suspend fun getAddress(addressId: String): Address {
		return unlockedAddress(addressId).address
	}

	override suspend fun getDefaultAddress(): Address {
		return addresses //
			.map { it.address } //
			.filter { it.status == Address.Status.ENABLED } //
			.minByOrNull { it.order } //
			?: throw FatalBackendException("Proton account has no enabled address")
	}

	/**
	 * Hands a copy of the unlocked primary key to [block] and zeroes the copy afterwards, so the SDK can't change the kept key.
	 *
	 * Fails if the key that [Address.primaryKeyIndex] declares as primary could not be unlocked, instead of handing out another key, so the
	 * SDK never signs with a key other than the declared primary.
	 */
	override suspend fun <T> getAddressPrimaryPrivateKey(addressId: String, block: (ByteArray) -> T): T {
		val unlocked = unlockedAddress(addressId)
		val primaryKeyId = unlocked.address.keys.getOrNull(unlocked.address.primaryKeyIndex)?.keyId
		val primary = unlocked.keys.firstOrNull { it.isPrimary && it.id == primaryKeyId } //
			?: throw FatalBackendException("Primary key of Proton address could not be unlocked")
		val copy = primary.bytes.copyOf()
		return try {
			block(copy)
		} finally {
			copy.fill(0)
		}
	}

	override suspend fun <T> getAddressPrivateKeys(addressId: String, block: (List<ByteArray>) -> T): T {
		val copies = unlockedAddress(addressId).keys.map { it.bytes.copyOf() }
		return try {
			block(copies)
		} finally {
			copies.forEach { it.fill(0) }
		}
	}

	/**
	 * Returns copies of the address's public keys, so the SDK can't change the cached ones. The keys are cached per case-insensitive address
	 * for [PUBLIC_KEYS_TTL_MILLIS], so that a rotated key is picked up; concurrent callers for the same address wait for a single fetch.
	 * Failed fetches are not cached.
	 */
	override suspend fun getAddressPublicKeys(emailAddress: String): List<ByteArray> {
		val cacheKey = emailAddress.lowercase(Locale.ROOT)
		cachedPublicKeys(cacheKey)?.let { return it }
		val lock = publicKeyFetchLocks.computeIfAbsent(cacheKey) { Mutex() }
		return lock.withLock {
			cachedPublicKeys(cacheKey) ?: fetchPublicKeys(cacheKey, emailAddress)
		}
	}

	private suspend fun fetchPublicKeys(cacheKey: String, emailAddress: String): List<ByteArray> {
		val keys = withContext(Dispatchers.IO) {
			api.withSession(sessions) { api.publicKeys(it, emailAddress) } //
				.mapNotNull { it.publicKey } //
				.map { unlocker.publicKeyBytes(it) }
		}
		// copy under the same lock as close(), so close() can't zero the keys before they are copied
		synchronized(publicKeyCache) {
			val copies = keys.map { it.copyOf() }
			if (closed) {
				keys.forEach { it.fill(0) }
			} else {
				publicKeyCache.put(cacheKey, CachedPublicKeys(keys, clock()))?.clear()
			}
			return copies
		}
	}

	private fun cachedPublicKeys(cacheKey: String): List<ByteArray>? {
		synchronized(publicKeyCache) {
			val cached = publicKeyCache[cacheKey] ?: return null
			// a clock that went back doesn't keep the keys trusted for longer
			if (clock() - cached.fetchedAt !in 0 until PUBLIC_KEYS_TTL_MILLIS) {
				return null
			}
			return cached.keys.map { it.copyOf() }
		}
	}

	override fun close() {
		val unlocked = addresses
		addresses = emptyList()
		unlocked.forEach { it.clear() }
		synchronized(publicKeyCache) {
			closed = true
			publicKeyCache.values.forEach { it.clear() }
			publicKeyCache.clear()
		}
		publicKeyFetchLocks.clear()
		keyPassphrase.fill(0)
	}

	private fun unlockedAddress(addressId: String): UnlockedAddress {
		return addresses.firstOrNull { it.address.addressId == addressId } ?: throw FatalBackendException("Unknown Proton address")
	}

	private fun toAddress(address: ProtonAddress, keys: List<ProtonApiKey>): Address {
		val addressId = address.id ?: throw FatalBackendException("Proton address has no id")
		return Address( //
			addressId = addressId, //
			order = address.order ?: Int.MAX_VALUE, //
			emailAddress = address.email ?: "", //
			status = when (address.status) {
				1 -> Address.Status.ENABLED
				0 -> Address.Status.DISABLED
				else -> Address.Status.DELETING
			}, //
			keys = keys.map { key ->
				Address.Key( //
					addressId = addressId, //
					keyId = key.id ?: "", //
					active = key.isActive, //
					allowedForEncryption = (key.flags ?: 0) and ProtonApiKey.FLAG_ENCRYPT != 0, //
					allowedForVerification = (key.flags ?: 0) and ProtonApiKey.FLAG_VERIFY != 0
				)
			}, //
			primaryKeyIndex = keys.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
		)
	}

	private class UnlockedAddress(val address: Address, val keys: List<ProtonUnlockedKey>) {

		fun clear() {
			keys.forEach { it.bytes.fill(0) }
		}
	}

	private class CachedPublicKeys(val keys: List<ByteArray>, val fetchedAt: Long) {

		fun clear() {
			keys.forEach { it.fill(0) }
		}
	}

	companion object {

		const val PUBLIC_KEYS_TTL_MILLIS = 10 * 60 * 1000L
	}
}
