package org.cryptomator.data.cloud.protondrive

import android.content.Context
import com.google.gson.annotations.SerializedName
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonApiException
import org.cryptomator.data.db.dao.CloudDao
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.authentication.NoAuthenticationProvidedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.util.crypto.CredentialCryptor
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What is kept of a Proton Drive login: the session and the passphrase of the user keys, which the app needs to unlock the keys again
 * after a restart. The account password and the unlocked keys are never stored.
 */
internal class ProtonDriveSessionData(
	@SerializedName("uid") val uid: String,
	@SerializedName("accessToken") val accessToken: String,
	@SerializedName("refreshToken") val refreshToken: String,
	@SerializedName("keyPassphrase") val keyPassphrase: String
) {

	val session: ProtonSession
		get() = ProtonSession(uid, accessToken, refreshToken)

	/**
	 * Returns a new copy of the passphrase, which the caller should zero once it is no longer needed.
	 */
	fun keyPassphraseBytes(): ByteArray {
		return Base64.getDecoder().decode(keyPassphrase)
	}

	override fun toString(): String {
		return "ProtonDriveSessionData(<redacted>)"
	}

	companion object {

		fun of(session: ProtonSession, keyPassphrase: ByteArray): ProtonDriveSessionData {
			return ProtonDriveSessionData(session.uid, session.accessToken, session.refreshToken, Base64.getEncoder().encodeToString(keyPassphrase))
		}
	}
}

/**
 * Owns the sessions of all Proton Drive connections. They live in the database only, as JSON encrypted with the Android Keystore key of
 * [CredentialCryptor]. Proton rotates refresh tokens, so refreshed sessions are stored right away and refreshing is serialized per
 * connection across all of its repositories.
 */
@Singleton
class ProtonDriveSessionStore @Inject constructor(private val context: Context, private val cloudDao: CloudDao) {

	private val locks = ConcurrentHashMap<Long, Any>()

	internal fun load(cloud: ProtonDriveCloud): ProtonDriveSessionData {
		val encrypted = cloud.id()?.let { cloudDao.load(it)?.accessToken } ?: throw NoAuthenticationProvidedException(cloud)
		return decrypt(encrypted)
	}

	internal fun store(cloud: ProtonDriveCloud, data: ProtonDriveSessionData) {
		val id = cloud.id() ?: throw IllegalArgumentException("Sessions can only be stored for a saved cloud")
		cloudDao.updateAccessToken(id, encrypt(data))
	}

	internal fun sessionProvider(cloud: ProtonDriveCloud, api: ProtonAccountApi): ProtonSessionProvider {
		return object : ProtonSessionProvider {
			override fun current(): ProtonSession {
				return load(cloud).session
			}

			override fun refresh(rejected: ProtonSession): ProtonSession {
				return refresh(cloud, rejected, api)
			}
		}
	}

	private fun refresh(cloud: ProtonDriveCloud, rejected: ProtonSession, api: ProtonAccountApi): ProtonSession {
		val id = cloud.id() ?: throw NoAuthenticationProvidedException(cloud)
		synchronized(locks.getOrPut(id) { Any() }) {
			val current = load(cloud)
			if (current.accessToken != rejected.accessToken) {
				return current.session // already refreshed by another repository of this connection
			}
			val renewed = try {
				api.refresh(current.session)
			} catch (e: ProtonApiException) {
				if (e.isInvalidSession) {
					throw WrongCredentialsException(cloud)
				}
				throw e
			}
			store(cloud, ProtonDriveSessionData(renewed.uid, renewed.accessToken, renewed.refreshToken, current.keyPassphrase))
			return renewed
		}
	}

	private fun encrypt(data: ProtonDriveSessionData): String {
		return CredentialCryptor.getInstance(context).encrypt(ProtonDriveHttpClient.gson.toJson(data))
	}

	private fun decrypt(encrypted: String): ProtonDriveSessionData {
		return ProtonDriveHttpClient.gson.fromJson(CredentialCryptor.getInstance(context).decrypt(encrypted), ProtonDriveSessionData::class.java)
	}
}
