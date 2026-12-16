package org.cryptomator.data.cloud.protondrive

import android.content.Context
import android.os.SystemClock
import org.cryptomator.data.cloud.InterceptingCloudContentRepository
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.authentication.AuthenticationException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.DataSource
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.util.ExceptionUtil
import java.io.IOException
import java.io.OutputStream

internal class ProtonDriveCloudContentRepository(cloud: ProtonDriveCloud, gateways: ProtonDriveGatewayProvider, context: Context, clock: () -> Long = SystemClock::elapsedRealtime) :
	InterceptingCloudContentRepository<ProtonDriveCloud, ProtonDriveNode, ProtonDriveFolder, ProtonDriveFile>(Intercepted(cloud, gateways, context, clock)) {

	@Throws(BackendException::class)
	override fun throwWrappedIfRequired(e: Exception) {
		val authenticationException = ExceptionUtil.extract(e, AuthenticationException::class.java)
		if (authenticationException.isPresent) {
			throw authenticationException.get()
		}
		if (e is BackendException || e is CancellationException) {
			return
		}
		ProtonDriveExceptionMapper.toBackendException(e)?.let { throw it }
	}

	private class Intercepted(cloud: ProtonDriveCloud, gateways: ProtonDriveGatewayProvider, context: Context, clock: () -> Long) :
		CloudContentRepository<ProtonDriveCloud, ProtonDriveNode, ProtonDriveFolder, ProtonDriveFile> {

		private val impl: ProtonDriveImpl = ProtonDriveImpl(cloud, gateways, ProtonDriveIdCache(), context, clock)

		override fun root(cloud: ProtonDriveCloud): ProtonDriveFolder {
			return impl.root()
		}

		override fun resolve(cloud: ProtonDriveCloud, path: String): ProtonDriveFolder {
			return impl.resolve(path)
		}

		override fun file(parent: ProtonDriveFolder, name: String): ProtonDriveFile {
			return impl.file(parent, name, null)
		}

		override fun file(parent: ProtonDriveFolder, name: String, size: Long?): ProtonDriveFile {
			return impl.file(parent, name, size)
		}

		override fun folder(parent: ProtonDriveFolder, name: String): ProtonDriveFolder {
			return impl.folder(parent, name)
		}

		@Throws(BackendException::class)
		override fun exists(node: ProtonDriveNode): Boolean {
			return try {
				impl.exists(node)
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun metadata(file: ProtonDriveFile): ProtonDriveFile? {
			return try {
				impl.metadata(file)
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun list(folder: ProtonDriveFolder): List<ProtonDriveNode> {
			return try {
				impl.list(folder)
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun create(folder: ProtonDriveFolder): ProtonDriveFolder {
			return nameOnConflict(folder.name) { impl.create(folder) }
		}

		@Throws(BackendException::class)
		override fun move(source: ProtonDriveFolder, target: ProtonDriveFolder): ProtonDriveFolder {
			return nameOnConflict(target.name) { impl.move(source, target) as ProtonDriveFolder }
		}

		@Throws(BackendException::class)
		override fun move(source: ProtonDriveFile, target: ProtonDriveFile): ProtonDriveFile {
			return nameOnConflict(target.name) { impl.move(source, target) as ProtonDriveFile }
		}

		@Throws(BackendException::class)
		override fun write(file: ProtonDriveFile, data: DataSource, progressAware: ProgressAware<UploadState>, replace: Boolean, size: Long): ProtonDriveFile {
			return nameOnConflict(file.name) { impl.write(file, data, progressAware, replace, size) }
		}

		/**
		 * Callers show the message of a [CloudNodeAlreadyExistsException] as the name of the existing node, so a name clash Proton reports
		 * carries the name of the node.
		 */
		@Throws(BackendException::class)
		private fun <T> nameOnConflict(name: String, action: () -> T): T {
			return try {
				action()
			} catch (e: RuntimeException) {
				if (e !is AuthenticationException && ProtonDriveExceptionMapper.isNameConflict(e)) {
					throw CloudNodeAlreadyExistsException(name)
				}
				throw e
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun read(file: ProtonDriveFile, data: OutputStream, progressAware: ProgressAware<DownloadState>) {
			try {
				impl.read(file, data, progressAware)
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun delete(node: ProtonDriveNode) {
			try {
				impl.delete(node)
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		@Throws(BackendException::class)
		override fun checkAuthenticationAndRetrieveCurrentAccount(cloud: ProtonDriveCloud): String {
			return try {
				impl.currentAccount()
			} catch (e: IOException) {
				throw NetworkConnectionException(e)
			}
		}

		override fun logout(cloud: ProtonDriveCloud) {
			impl.logout()
		}
	}
}
