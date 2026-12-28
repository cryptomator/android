package org.cryptomator.presentation.presenter

import android.widget.Toast
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.di.PerView
import org.cryptomator.domain.exception.ProtonDriveLoginException
import org.cryptomator.domain.usecases.cloud.AuthenticateProtonDriveUseCase
import org.cryptomator.domain.usecases.cloud.ReauthenticateProtonDriveUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel
import org.cryptomator.presentation.model.ProtonDriveCloudModel
import org.cryptomator.presentation.ui.activity.view.ProtonDriveLoginView
import org.cryptomator.util.ExceptionUtil
import javax.inject.Inject

@PerView
class ProtonDriveLoginPresenter @Inject internal constructor( //
	private val authenticateProtonDriveUseCase: AuthenticateProtonDriveUseCase,  //
	private val reauthenticateProtonDriveUseCase: ReauthenticateProtonDriveUseCase,  //
	exceptionMappings: ExceptionHandlers
) : Presenter<ProtonDriveLoginView>(exceptionMappings) {

	/**
	 * Logs in with what was entered. [cloud] is the connection to log in again, or `null` for a new connection.
	 */
	fun login(cloud: ProtonDriveCloudModel?, username: String, password: String, twoFactorCode: String, mailboxPassword: String) {
		val statusMessage = when {
			username.isEmpty() -> getString(R.string.screen_proton_drive_login_msg_username_not_empty)
			password.isEmpty() -> getString(R.string.screen_proton_drive_login_msg_password_not_empty)
			else -> null
		}
		if (statusMessage != null) {
			Toast.makeText(context(), statusMessage, Toast.LENGTH_SHORT).show()
			return
		}
		val credentials = ProtonDriveCredentials(username, password, twoFactorCode.ifBlank { null }, mailboxPassword.ifBlank { null })
		view?.showProgress(ProgressModel(ProgressStateModel.AUTHENTICATION))
		if (cloud == null) {
			authenticateProtonDriveUseCase //
				.withCredentials(credentials) //
				.run(LoginResultHandler())
		} else {
			reauthenticateProtonDriveUseCase //
				.withCloud(cloud.toCloud() as ProtonDriveCloud) //
				.andCredentials(credentials) //
				.run(LoginResultHandler())
		}
	}

	private inner class LoginResultHandler : DefaultResultHandler<ProtonDriveCloud>() {

		override fun onSuccess(cloud: ProtonDriveCloud) {
			finishWithResult(CloudConnectionListPresenter.SELECTED_CLOUD, cloud)
		}

		override fun onError(e: Throwable) {
			view?.showProgress(ProgressModel.COMPLETED)
			// every attempt is a complete new login, so a code that was sent may be used up already
			view?.clearTwoFactorCode()
			val loginException = ExceptionUtil.extract(e, ProtonDriveLoginException::class.java)
			if (loginException.isPresent) {
				showLoginProblem(loginException.get().reason())
			} else {
				super.onError(e)
			}
		}
	}

	private fun showLoginProblem(reason: ProtonDriveLoginException.Reason) {
		when (reason) {
			ProtonDriveLoginException.Reason.TWO_FACTOR_CODE_REQUIRED -> {
				view?.showTwoFactorCodeField()
				view?.showError(R.string.screen_proton_drive_login_msg_two_factor_required)
			}
			ProtonDriveLoginException.Reason.TWO_FACTOR_CODE_REJECTED -> {
				view?.showTwoFactorCodeField()
				view?.showError(R.string.screen_proton_drive_login_msg_two_factor_rejected)
			}
			ProtonDriveLoginException.Reason.MAILBOX_PASSWORD_REQUIRED -> {
				view?.showMailboxPasswordField()
				view?.showError(R.string.screen_proton_drive_login_msg_mailbox_password_required)
			}
			ProtonDriveLoginException.Reason.MAILBOX_PASSWORD_AND_NEW_TWO_FACTOR_CODE_REQUIRED -> {
				view?.showTwoFactorCodeField()
				view?.showMailboxPasswordField()
				view?.showError(R.string.screen_proton_drive_login_msg_mailbox_password_and_new_two_factor_code_required)
			}
			ProtonDriveLoginException.Reason.HUMAN_VERIFICATION_REQUIRED -> view?.showError(R.string.screen_proton_drive_login_msg_human_verification)
			ProtonDriveLoginException.Reason.SECURITY_KEY_UNSUPPORTED -> view?.showError(R.string.screen_proton_drive_login_msg_security_key_unsupported)
		}
	}

	init {
		unsubscribeOnDestroy(authenticateProtonDriveUseCase, reauthenticateProtonDriveUseCase)
	}
}
