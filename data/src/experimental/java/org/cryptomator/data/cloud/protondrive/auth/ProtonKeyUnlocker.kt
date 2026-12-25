package org.cryptomator.data.cloud.protondrive.auth

// Protocol reference: the MIT-licensed ProtonMail/go-proton-api (keyring.go, keys.go).
// License notice: presentation/src/experimental/assets/third_party_notices/go-proton-api-LICENSE.txt.

/**
 * Unlocks the user's OpenPGP keys. [GolibProtonKeyUnlocker] implements it with Proton's native crypto library, which can't run in JVM
 * unit tests, so tests use a fake.
 */
internal interface ProtonKeyUnlocker {

	/**
	 * Unlocks the active user keys with [passphrase]. Keys that can't be unlocked are skipped.
	 *
	 * @throws ProtonKeyUnlockException if no active key could be unlocked
	 */
	fun unlockUserKeys(keys: List<ProtonApiKey>, passphrase: ByteArray): ProtonUserKeyRing

	/**
	 * Unlocks the active address keys. A key with a token is unlocked with the token, which [userKeys] decrypt and verify; a legacy key
	 * without one with [passphrase]. Keys that can't be unlocked are skipped.
	 */
	fun unlockAddressKeys(keys: List<ProtonApiKey>, userKeys: ProtonUserKeyRing, passphrase: ByteArray): List<ProtonUnlockedKey>

	/**
	 * Returns the binary form of an armored public key.
	 */
	fun publicKeyBytes(armored: String): ByteArray
}

/**
 * The unlocked user keys. Closing it clears the secret key material.
 */
internal interface ProtonUserKeyRing : AutoCloseable {

	override fun close()
}

/**
 * An unlocked private key in binary form. The owner zeroes [bytes] once the key is no longer needed.
 */
internal class ProtonUnlockedKey(val id: String, val isPrimary: Boolean, val bytes: ByteArray) {

	override fun toString(): String {
		return "ProtonUnlockedKey(id=$id)"
	}
}

internal class ProtonKeyUnlockException(message: String) : Exception(message)
