package org.cryptomator.data.cloud.protondrive.auth

import com.google.gson.annotations.SerializedName

// Request and response shapes of Proton's account API, following the MIT-licensed ProtonMail/go-proton-api
// (manager_auth_types.go, keyring.go, salt_types.go, keys.go). Every response field is nullable, because Gson doesn't enforce Kotlin types.

internal open class ProtonResponse(
	@SerializedName("Code") val code: Int?,
	@SerializedName("Error") val error: String?
)

internal class ProtonAuthInfoRequest(
	@SerializedName("Username") val username: String
)

internal class ProtonAuthInfo(
	@SerializedName("Version") val version: Int?,
	@SerializedName("Modulus") val modulus: String?,
	@SerializedName("ServerEphemeral") val serverEphemeral: String?,
	@SerializedName("Salt") val salt: String?,
	@SerializedName("SRPSession") val srpSession: String?,
	@SerializedName("2FA") val twoFactor: ProtonTwoFactorInfo?
) {

	override fun toString(): String {
		return "ProtonAuthInfo(<redacted>)"
	}
}

internal class ProtonAuthRequest(
	@SerializedName("Username") val username: String,
	@SerializedName("ClientEphemeral") val clientEphemeral: String,
	@SerializedName("ClientProof") val clientProof: String,
	@SerializedName("SRPSession") val srpSession: String
) {

	override fun toString(): String {
		return "ProtonAuthRequest(<redacted>)"
	}
}

internal class ProtonAuth(
	@SerializedName("UserID") val userId: String?,
	@SerializedName("UID") val uid: String?,
	@SerializedName("AccessToken") val accessToken: String?,
	@SerializedName("RefreshToken") val refreshToken: String?,
	@SerializedName("ServerProof") val serverProof: String?,
	@SerializedName("Scope") val scope: String?,
	@SerializedName("2FA") val twoFactor: ProtonTwoFactorInfo?,
	@SerializedName("PasswordMode") val passwordMode: Int?
) {

	override fun toString(): String {
		return "ProtonAuth(<redacted>)"
	}

	companion object {

		const val ONE_PASSWORD_MODE = 1
		const val TWO_PASSWORD_MODE = 2
	}
}

/**
 * [enabled] is a bit field: [TOTP] and [FIDO2].
 */
internal class ProtonTwoFactorInfo(
	@SerializedName("Enabled") val enabled: Int?
) {

	companion object {

		const val TOTP = 1
		const val FIDO2 = 2
	}
}

internal class ProtonTwoFactorRequest(
	@SerializedName("TwoFactorCode") val twoFactorCode: String
) {

	override fun toString(): String {
		return "ProtonTwoFactorRequest(<redacted>)"
	}
}

internal class ProtonRefreshRequest(
	@SerializedName("UID") val uid: String,
	@SerializedName("RefreshToken") val refreshToken: String,
	@SerializedName("ResponseType") val responseType: String,
	@SerializedName("GrantType") val grantType: String,
	@SerializedName("RedirectURI") val redirectUri: String,
	@SerializedName("State") val state: String
) {

	override fun toString(): String {
		return "ProtonRefreshRequest(<redacted>)"
	}
}

internal class ProtonRefresh(
	@SerializedName("UID") val uid: String?,
	@SerializedName("AccessToken") val accessToken: String?,
	@SerializedName("RefreshToken") val refreshToken: String?
) {

	override fun toString(): String {
		return "ProtonRefresh(<redacted>)"
	}
}

internal class ProtonUserResponse(
	@SerializedName("User") val user: ProtonUser?
)

internal class ProtonUser(
	@SerializedName("ID") val id: String?,
	@SerializedName("Name") val name: String?,
	@SerializedName("Email") val email: String?,
	@SerializedName("Keys") val keys: List<ProtonApiKey>?
)

/**
 * A user or address key. The private key is locked; [token] and [signature] are set for address keys whose passphrase is encrypted to
 * the user key.
 */
internal class ProtonApiKey(
	@SerializedName("ID") val id: String?,
	@SerializedName("PrivateKey") val privateKey: String?,
	@SerializedName("Token") val token: String?,
	@SerializedName("Signature") val signature: String?,
	@SerializedName("Primary") val primary: Int?,
	@SerializedName("Active") val active: Int?,
	@SerializedName("Flags") val flags: Int?
) {

	val isPrimary: Boolean
		get() = primary == 1

	val isActive: Boolean
		get() = active == 1

	override fun toString(): String {
		return "ProtonApiKey(id=$id)"
	}

	companion object {

		const val FLAG_VERIFY = 1
		const val FLAG_ENCRYPT = 2
	}
}

internal class ProtonKeySaltsResponse(
	@SerializedName("KeySalts") val keySalts: List<ProtonKeySalt>?
)

internal class ProtonKeySalt(
	@SerializedName("ID") val id: String?,
	@SerializedName("KeySalt") val keySalt: String?
) {

	override fun toString(): String {
		return "ProtonKeySalt(id=$id)"
	}
}

internal class ProtonAddressesResponse(
	@SerializedName("Addresses") val addresses: List<ProtonAddress>?
)

internal class ProtonAddress(
	@SerializedName("ID") val id: String?,
	@SerializedName("Email") val email: String?,
	@SerializedName("Status") val status: Int?,
	@SerializedName("Order") val order: Int?,
	@SerializedName("Keys") val keys: List<ProtonApiKey>?
)

internal class ProtonPublicKeysResponse(
	@SerializedName("Keys") val keys: List<ProtonPublicKey>?,
	@SerializedName("RecipientType") val recipientType: Int?
)

internal class ProtonPublicKey(
	@SerializedName("Flags") val flags: Int?,
	@SerializedName("PublicKey") val publicKey: String?
)
