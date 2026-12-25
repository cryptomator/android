package org.cryptomator.data.cloud.protondrive.auth

import com.proton.gopenpgp.crypto.Crypto
import com.proton.gopenpgp.crypto.Key
import com.proton.gopenpgp.crypto.KeyRing
import timber.log.Timber

// Ported from the MIT-licensed ProtonMail/go-proton-api (keyring.go: Key.Unlock and Keys.Unlock; keys.go).
// Copyright (c) 2020 James Houlahan, Copyright (c) 2022 Proton AG. The full license notice ships in the experimental APK as
// presentation/src/experimental/assets/third_party_notices/go-proton-api-LICENSE.txt.

/**
 * [ProtonKeyUnlocker] on top of the OpenPGP package of Proton's native crypto library (golib). Not unit tested, because the library can't
 * be loaded in JVM tests.
 *
 * The address keys are handed to the Proton Drive SDK as unlocked keys in binary OpenPGP form (`Key.serialize()`), which is what the SDK's
 * `UserAddressResolver.getAddressPrimaryPrivateKey` is assumed to expect. That assumption is not verified against the live service.
 */
internal class GolibProtonKeyUnlocker : ProtonKeyUnlocker {

	override fun unlockUserKeys(keys: List<ProtonApiKey>, passphrase: ByteArray): ProtonUserKeyRing {
		var keyRing: KeyRing? = null
		try {
			keys.filter { it.isActive }.forEach { key ->
				// the key ring keeps the unlocked key, so it is cleared with the key ring
				val unlocked = unlockOrNull(key, passphrase) ?: return@forEach
				val current = keyRing
				if (current == null) {
					keyRing = Crypto.newKeyRing(unlocked)
				} else {
					current.addKey(unlocked)
				}
			}
		} catch (e: Exception) {
			keyRing?.clearPrivateParams()
			throw e
		}
		return GolibUserKeyRing(keyRing ?: throw ProtonKeyUnlockException("No user key could be unlocked"))
	}

	override fun unlockAddressKeys(keys: List<ProtonApiKey>, userKeys: ProtonUserKeyRing, passphrase: ByteArray): List<ProtonUnlockedKey> {
		val userKeyRing = (userKeys as? GolibUserKeyRing)?.keyRing ?: throw IllegalArgumentException("User keys not unlocked by this unlocker")
		return keys.filter { it.isActive }.mapNotNull { key ->
			val secret = secretOf(key, userKeyRing, passphrase) ?: return@mapNotNull null
			try {
				unlockOrNull(key, secret)?.let { unlocked ->
					try {
						ProtonUnlockedKey(key.id ?: "", key.isPrimary, unlocked.serialize())
					} finally {
						unlocked.clearPrivateParams()
					}
				}
			} finally {
				secret.fill(0)
			}
		}
	}

	override fun publicKeyBytes(armored: String): ByteArray {
		return Crypto.newKeyFromArmored(armored).publicKey
	}

	/**
	 * Returns a new array with the secret that unlocks the address key, or `null` if its token can't be decrypted or verified.
	 */
	private fun secretOf(key: ProtonApiKey, userKeyRing: KeyRing, passphrase: ByteArray): ByteArray? {
		val token = key.token
		val signature = key.signature
		if (token.isNullOrEmpty() || signature.isNullOrEmpty()) {
			return passphrase.copyOf() // legacy address key, locked with the user key passphrase
		}
		return try {
			val decrypted = userKeyRing.decrypt(Crypto.newPGPMessageFromArmored(token), null, 0)
			userKeyRing.verifyDetached(decrypted, Crypto.newPGPSignatureFromArmored(signature), 0)
			decrypted.binary
		} catch (e: Exception) {
			Timber.tag(TAG).w("Token of key %s could not be decrypted or verified", key.id)
			null
		}
	}

	/**
	 * Returns the unlocked copy of the key, or `null` if [secret] doesn't unlock it. The locked key is cleared either way.
	 */
	private fun unlockOrNull(key: ProtonApiKey, secret: ByteArray): Key? {
		val armored = key.privateKey ?: return null
		var locked: Key? = null
		return try {
			locked = Crypto.newKeyFromArmored(armored)
			val unlocked = locked.unlock(secret)
			if (unlocked.check()) {
				unlocked
			} else {
				unlocked.clearPrivateParams()
				Timber.tag(TAG).w("Key %s does not match its public key", key.id)
				null
			}
		} catch (e: Exception) {
			Timber.tag(TAG).w("Key %s could not be unlocked", key.id)
			null
		} finally {
			locked?.clearPrivateParams()
		}
	}

	internal class GolibUserKeyRing(val keyRing: KeyRing) : ProtonUserKeyRing {

		override fun close() {
			keyRing.clearPrivateParams()
		}
	}

	companion object {

		private const val TAG = "ProtonKeys"
	}
}
