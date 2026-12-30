package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.NoSuchCloudFileException
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.instanceOf
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.IOException
import me.proton.drive.sdk.OperationAbortedException
import me.proton.drive.sdk.ProtonDriveSdkException
import me.proton.drive.sdk.ProtonSdkError
import me.proton.drive.sdk.entity.NodeUid

class ProtonDriveExceptionMapperTest {

	@Test
	fun testNameConflictIsRecognized() {
		val e = sdkException(ProtonSdkError.ErrorDomain.BusinessLogic, ProtonSdkError.Data.NodeNameConflict(false, NodeUid("volume~node"), null))

		assertThat(ProtonDriveExceptionMapper.isNameConflict(e), `is`(true))
		assertThat(ProtonDriveExceptionMapper.isNameConflict(FatalBackendException(e)), `is`(true))
		assertThat(ProtonDriveExceptionMapper.toBackendException(e), `is`(nullValue()))
	}

	@Test
	fun testNodeNotFoundIsNoSuchCloudFile() {
		val e = sdkException(ProtonSdkError.ErrorDomain.BusinessLogic, ProtonSdkError.Data.NodeNotFound(NodeUid("volume~node")))

		assertThat(ProtonDriveExceptionMapper.isNodeNotFound(e), `is`(true))
		assertThat(ProtonDriveExceptionMapper.isNameConflict(e), `is`(false))
		assertThat(ProtonDriveExceptionMapper.toBackendException(e), instanceOf(NoSuchCloudFileException::class.java))
	}

	@ParameterizedTest
	@EnumSource(value = ProtonSdkError.ErrorDomain::class, names = ["Network", "Transport"])
	fun testNetworkErrorsAreNetworkConnectionExceptions(domain: ProtonSdkError.ErrorDomain) {
		assertThat(ProtonDriveExceptionMapper.toBackendException(sdkException(domain)), instanceOf(NetworkConnectionException::class.java))
	}

	@Test
	fun testIoExceptionIsANetworkConnectionException() {
		assertThat(ProtonDriveExceptionMapper.toBackendException(FatalBackendException(IOException("connection reset"))), instanceOf(NetworkConnectionException::class.java))
	}

	@Test
	fun testCancellationsAreCancellations() {
		assertThat(ProtonDriveExceptionMapper.toBackendException(sdkException(ProtonSdkError.ErrorDomain.SuccessfulCancellation)), instanceOf(CancellationException::class.java))
		assertThat(ProtonDriveExceptionMapper.toBackendException(OperationAbortedException("aborted", RuntimeException("cause"))), instanceOf(CancellationException::class.java))
	}

	@ParameterizedTest
	@EnumSource(value = ProtonSdkError.ErrorDomain::class, names = ["Api", "Cryptography", "DataIntegrity", "BusinessLogic", "Undefined"])
	fun testOtherErrorsAreNotMapped(domain: ProtonSdkError.ErrorDomain) {
		assertThat(ProtonDriveExceptionMapper.toBackendException(sdkException(domain)), `is`(nullValue()))
	}

	@Test
	fun testSdkExceptionWithoutErrorIsNotMapped() {
		assertThat(ProtonDriveExceptionMapper.toBackendException(ProtonDriveSdkException("failed", null, null)), `is`(nullValue()))
	}

	private fun sdkException(domain: ProtonSdkError.ErrorDomain, data: ProtonSdkError.Data<Any>? = null): ProtonDriveSdkException {
		val error = ProtonSdkError(message = "error", type = "type", domain = domain, primaryCode = null, secondaryCode = null, context = null, innerError = null, additionalData = data)
		return ProtonDriveSdkException("error", null, error)
	}
}
