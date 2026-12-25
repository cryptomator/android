package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.NoSuchCloudFileException
import java.io.IOException
import me.proton.drive.sdk.OperationAbortedException
import me.proton.drive.sdk.ProtonDriveSdkException
import me.proton.drive.sdk.ProtonSdkError

/**
 * Maps the SDK's errors to the domain exceptions, looking at the exception and its causes.
 */
internal object ProtonDriveExceptionMapper {

	private const val MAX_CAUSES = 16

	/**
	 * Proton reports a name clash without the name, so the repository passes the name of the node it tried to create.
	 */
	fun isNameConflict(e: Throwable): Boolean {
		return sdkErrors(e).any { it.additionalData is ProtonSdkError.Data.NodeNameConflict }
	}

	fun isNodeNotFound(e: Throwable): Boolean {
		return sdkErrors(e).any { it.additionalData is ProtonSdkError.Data.NodeNotFound }
	}

	/**
	 * Returns the domain exception for [e] or `null` if there is none. Name clashes are left to [isNameConflict].
	 */
	fun toBackendException(e: Throwable): Exception? {
		for (cause in causes(e)) {
			when (cause) {
				is ProtonDriveSdkException -> {
					val error = cause.error ?: continue
					when {
						error.additionalData is ProtonSdkError.Data.NodeNotFound -> return NoSuchCloudFileException()
						error.domain == ProtonSdkError.ErrorDomain.Network || error.domain == ProtonSdkError.ErrorDomain.Transport -> return NetworkConnectionException(e)
						error.domain == ProtonSdkError.ErrorDomain.SuccessfulCancellation -> return CancellationException(e)
					}
				}
				is OperationAbortedException -> return CancellationException(e)
				is IOException -> return NetworkConnectionException(e)
			}
		}
		return null
	}

	private fun sdkErrors(e: Throwable): Sequence<ProtonSdkError> {
		return causes(e).filterIsInstance<ProtonDriveSdkException>().mapNotNull { it.error }
	}

	private fun causes(e: Throwable): Sequence<Throwable> {
		return generateSequence(e) { cause -> cause.cause?.takeIf { it !== cause } }.take(MAX_CAUSES)
	}
}
