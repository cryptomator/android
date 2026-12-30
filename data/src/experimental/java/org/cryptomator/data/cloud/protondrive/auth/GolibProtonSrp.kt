package org.cryptomator.data.cloud.protondrive.auth

import com.proton.gopenpgp.srp.Srp

// Protocol reference: the MIT-licensed ProtonMail/go-proton-api (manager_auth.go for the proofs, salt_types.go for the key passphrase).
// License notice: presentation/src/experimental/assets/third_party_notices/go-proton-api-LICENSE.txt.

/**
 * [ProtonSrp] on top of the SRP package of Proton's native crypto library (golib). Not unit tested, because the library can't be loaded
 * in JVM tests.
 */
internal class GolibProtonSrp : ProtonSrp {

	override fun generateProofs(version: Int, username: String, password: ByteArray, salt: String, signedModulus: String, serverEphemeral: String): ProtonSrpProofs {
		// golib verifies the modulus signature against Proton's modulus key and fails otherwise
		val proofs = Srp.newAuth(version.toLong(), username, password, salt, signedModulus, serverEphemeral).generateProofs(SRP_BIT_LENGTH)
		return ProtonSrpProofs(proofs.clientEphemeral, proofs.clientProof, proofs.expectedServerProof)
	}

	override fun keyPassphrase(password: ByteArray, keySalt: ByteArray): ByteArray {
		val hash = Srp.mailboxPassword(password, keySalt)
		return try {
			// the bcrypt hash without its prefix and salt, as in salt_types.go
			hash.copyOfRange(hash.size - PASSPHRASE_LENGTH, hash.size)
		} finally {
			hash.fill(0)
		}
	}

	companion object {

		private const val SRP_BIT_LENGTH = 2048L
		private const val PASSPHRASE_LENGTH = 31
	}
}
