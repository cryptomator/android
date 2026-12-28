package org.cryptomator.data.cloud.protondrive

import org.cryptomator.data.cloud.protondrive.auth.GolibProtonKeyUnlocker
import org.cryptomator.data.cloud.protondrive.auth.ProtonAccountApi
import org.cryptomator.data.cloud.protondrive.auth.ProtonKeyUnlockException
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.authentication.NoAuthenticationProvidedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.proton.drive.sdk.ClientHost
import me.proton.drive.sdk.LoggerProvider
import me.proton.drive.sdk.ProtonDriveSdk
import me.proton.drive.sdk.entity.ClientCreateRequest
import timber.log.Timber

/**
 * Keeps one SDK client per Proton Drive connection, shared by all of its repositories. A client is created on first use, never when a
 * repository is created, because creating it fetches and unlocks the account keys.
 */
@Singleton
class ProtonDriveClientProvider internal constructor(private val connect: (ProtonDriveCloud) -> Client) {

	@Inject
	constructor(sessionStore: ProtonDriveSessionStore) : this({ cloud -> create(sessionStore, cloud) })

	private val clients = ConcurrentHashMap<Long, Client>()
	private val locks = ConcurrentHashMap<Long, Any>()

	internal fun gatewayFor(cloud: ProtonDriveCloud): ProtonDriveGateway {
		val id = cloud.id() ?: throw NoAuthenticationProvidedException(cloud)
		clients[id]?.let { return it.gateway }
		synchronized(lock(id)) {
			clients[id]?.let { return it.gateway }
			val client = connect(cloud)
			clients[id] = client
			return client.gateway
		}
	}

	/**
	 * Closes the client of the connection, so that the next use logs in with the stored session again. Called after a new login and
	 * when the connection is removed.
	 */
	fun invalidate(cloud: ProtonDriveCloud) {
		val id = cloud.id() ?: return
		synchronized(lock(id)) {
			clients.remove(id)?.close()
		}
	}

	private fun lock(id: Long): Any {
		return locks.getOrPut(id) { Any() }
	}

	/**
	 * Closes in reverse order of creation: the client first, as the SDK requires, then the keys it used, then the scope it ran in.
	 */
	internal class Client(val gateway: ProtonDriveGateway, private val keys: ProtonAccountKeys, private val scope: CoroutineScope) {

		fun close() {
			try {
				gateway.close()
			} finally {
				keys.close()
				scope.cancel()
			}
		}
	}

	companion object {

		private const val SDK_TAG = "ProtonDriveSdk"

		private fun create(sessionStore: ProtonDriveSessionStore, cloud: ProtonDriveCloud): Client {
			val httpClient = ProtonDriveHttpClient.create()
			val api = ProtonAccountApi(httpClient)
			val sessionData = sessionStore.load(cloud)
			val sessions = sessionStore.sessionProvider(cloud, api)
			val keys = ProtonAccountKeys(api, sessions, GolibProtonKeyUnlocker(), sessionData.keyPassphraseBytes())
			var scope: CoroutineScope? = null
			try {
				keys.load()
				val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
				scope = clientScope
				val sdkHttpClient = ProtonSdkHttpClient(httpClient, sessions)
				val client = ProtonBlocking.run {
					ProtonDriveSdk.protonDriveClientCreate(
						clientScope, //
						ClientHost(cloud.userId(), sdkHttpClient, keys, keys), //
						ClientCreateRequest( //
							baseUrl = ProtonDriveHttpClient.BASE_URL, //
							loggerProvider = ProtonDriveSdk.loggerProvider(::log), //
							blockTransferParallelism = ProtonDriveLimits.BLOCK_TRANSFER_PARALLELISM
						)
					)
				}
				return Client(TimingProtonDriveGateway(SdkProtonDriveGateway(client, sdkHttpClient)), keys, clientScope)
			} catch (e: ProtonKeyUnlockException) {
				close(keys, scope)
				throw WrongCredentialsException(cloud) // the stored passphrase no longer fits, for example after a password change
			} catch (e: UnsatisfiedLinkError) {
				close(keys, scope)
				throw FatalBackendException("Proton Drive native libraries are not available on this device", e)
			} catch (e: Throwable) {
				close(keys, scope)
				throw e
			}
		}

		private fun close(keys: ProtonAccountKeys, scope: CoroutineScope?) {
			keys.close()
			scope?.cancel()
		}

		/**
		 * Only warnings and errors are forwarded, so that the SDK's request traces stay out of the log.
		 */
		@Suppress("UNUSED_PARAMETER")
		private fun log(level: LoggerProvider.Level?, category: String?, message: String?) {
			when (level) {
				LoggerProvider.Level.WARN -> Timber.tag(SDK_TAG).w("%s", message)
				LoggerProvider.Level.ERROR -> Timber.tag(SDK_TAG).e("%s", message)
				else -> Unit
			}
		}
	}
}
