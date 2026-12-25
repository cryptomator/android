package org.cryptomator.data.cloud.protondrive.auth

// Protocol reference: the MIT-licensed ProtonMail/go-proton-api (manager_auth.go, salt_types.go).
// License notice: presentation/src/experimental/assets/third_party_notices/go-proton-api-LICENSE.txt.

/**
 * The SRP computations of Proton's login. [GolibProtonSrp] implements them with Proton's native crypto library, which can't run in JVM
 * unit tests, so tests use a fake.
 */
internal interface ProtonSrp {

	/**
	 * Computes the client's answer to the server's SRP challenge from `auth/v4/info`. [salt], [signedModulus] and [serverEphemeral] are
	 * passed as Proton sent them.
	 *
	 * @throws Exception if the challenge is invalid, for example because the modulus is not signed by Proton
	 */
	fun generateProofs(version: Int, username: String, password: ByteArray, salt: String, signedModulus: String, serverEphemeral: String): ProtonSrpProofs

	/**
	 * Derives the passphrase of the user keys from the key password and the salt of the primary user key.
	 */
	fun keyPassphrase(password: ByteArray, keySalt: ByteArray): ByteArray
}

internal class ProtonSrpProofs(val clientEphemeral: ByteArray, val clientProof: ByteArray, val expectedServerProof: ByteArray) {

	override fun toString(): String {
		return "ProtonSrpProofs(<redacted>)"
	}
}
