package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.ProtonDriveCredentials
import org.cryptomator.domain.exception.ProtonDriveLoginException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.AuthenticateProtonDriveUseCase
import org.cryptomator.domain.usecases.cloud.ReauthenticateProtonDriveUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.ProtonDriveCloudModel
import org.cryptomator.presentation.ui.activity.view.ProtonDriveLoginView
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.Serializable

class ProtonDriveLoginPresenterTest {

	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("user@proton.me").build()
	private val authenticateProtonDriveUseCase = mock<AuthenticateProtonDriveUseCase>()
	private val authenticateLauncher = mock<AuthenticateProtonDriveUseCase.Launcher>()
	private val reauthenticateProtonDriveUseCase = mock<ReauthenticateProtonDriveUseCase>()
	private val reauthenticateLauncher = mock<ReauthenticateProtonDriveUseCase.Launcher>()
	private val exceptionHandlers = mock<ExceptionHandlers>()
	private val activity = mock<Activity>()
	private val view = mock<ProtonDriveLoginView>()
	private val context = mock<Context>()
	private val shownToast = mock<Toast>()
	private var shownToastText: CharSequence? = null

	private lateinit var inTest: ProtonDriveLoginPresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(context.getString(any())).thenAnswer { "message ${it.arguments[0]}" }
		whenever(authenticateProtonDriveUseCase.withCredentials(any())).thenReturn(authenticateLauncher)
		whenever(reauthenticateProtonDriveUseCase.withCloud(any())).thenReturn(reauthenticateLauncher)
		whenever(reauthenticateLauncher.andCredentials(any())).thenReturn(reauthenticateLauncher)
		inTest = ProtonDriveLoginPresenter(authenticateProtonDriveUseCase, reauthenticateProtonDriveUseCase, exceptionHandlers)
		inTest.view = view
	}

	@Test
	fun testEmptyUsernameIsRejected() {
		showingToasts { inTest.login(null, "", "password", "", "") }

		assertThat(shownToastText, `is`<CharSequence>("message ${R.string.screen_proton_drive_login_msg_username_not_empty}"))
		verify(shownToast).show()
		verify(authenticateProtonDriveUseCase, never()).withCredentials(any())
	}

	@Test
	fun testEmptyPasswordIsRejected() {
		showingToasts { inTest.login(null, "user@proton.me", "", "", "") }

		assertThat(shownToastText, `is`<CharSequence>("message ${R.string.screen_proton_drive_login_msg_password_not_empty}"))
		verify(authenticateProtonDriveUseCase, never()).withCredentials(any())
		verify(reauthenticateProtonDriveUseCase, never()).withCloud(any())
		verify(view, never()).clearTwoFactorCode()
	}

	@Test
	fun testNewLoginPassesBlankOptionalFieldsAsNull() {
		inTest.login(null, "user@proton.me", "password", " ", "")

		val credentials = argumentCaptor<ProtonDriveCredentials>()
		verify(authenticateProtonDriveUseCase).withCredentials(credentials.capture())
		assertThat(credentials.firstValue.username, `is`("user@proton.me"))
		assertThat(credentials.firstValue.password, `is`("password"))
		assertThat(credentials.firstValue.twoFactorCode, `is`(nullValue()))
		assertThat(credentials.firstValue.mailboxPassword, `is`(nullValue()))
		verify(authenticateLauncher).run(any())
		verify(view).showProgress(any())
	}

	@Test
	fun testLoginPassesTheOptionalFields() {
		inTest.login(null, "user@proton.me", "password", "123456", "mailbox")

		val credentials = argumentCaptor<ProtonDriveCredentials>()
		verify(authenticateProtonDriveUseCase).withCredentials(credentials.capture())
		assertThat(credentials.firstValue.twoFactorCode, `is`("123456"))
		assertThat(credentials.firstValue.mailboxPassword, `is`("mailbox"))
	}

	@Test
	fun testReauthenticationLogsInToTheGivenCloud() {
		inTest.login(ProtonDriveCloudModel(cloud), "user@proton.me", "password", "", "")

		verify(reauthenticateProtonDriveUseCase).withCloud(cloud)
		verify(reauthenticateLauncher).andCredentials(any())
		verify(reauthenticateLauncher).run(any())
		verify(authenticateProtonDriveUseCase, never()).withCredentials(any())
	}

	@ParameterizedTest
	@EnumSource(ProtonDriveLoginException.Reason::class)
	fun testEveryLoginProblemIsExplained(reason: ProtonDriveLoginException.Reason) {
		loginResultHandler().onError(ProtonDriveLoginException(reason))

		when (reason) {
			ProtonDriveLoginException.Reason.TWO_FACTOR_CODE_REQUIRED -> {
				verify(view).showTwoFactorCodeField()
				verify(view).showError(R.string.screen_proton_drive_login_msg_two_factor_required)
			}
			ProtonDriveLoginException.Reason.TWO_FACTOR_CODE_REJECTED -> {
				verify(view).showTwoFactorCodeField()
				verify(view).showError(R.string.screen_proton_drive_login_msg_two_factor_rejected)
			}
			ProtonDriveLoginException.Reason.MAILBOX_PASSWORD_REQUIRED -> {
				verify(view).showMailboxPasswordField()
				verify(view).showError(R.string.screen_proton_drive_login_msg_mailbox_password_required)
			}
			ProtonDriveLoginException.Reason.MAILBOX_PASSWORD_AND_NEW_TWO_FACTOR_CODE_REQUIRED -> {
				verify(view).showTwoFactorCodeField()
				verify(view).showMailboxPasswordField()
				verify(view).showError(R.string.screen_proton_drive_login_msg_mailbox_password_and_new_two_factor_code_required)
			}
			ProtonDriveLoginException.Reason.HUMAN_VERIFICATION_REQUIRED -> verify(view).showError(R.string.screen_proton_drive_login_msg_human_verification)
			ProtonDriveLoginException.Reason.SECURITY_KEY_UNSUPPORTED -> verify(view).showError(R.string.screen_proton_drive_login_msg_security_key_unsupported)
		}
		verify(view).clearTwoFactorCode()
		verify(exceptionHandlers, never()).handle(any(), any())
	}

	@Test
	fun testOtherErrorsAreHandledAsUsual() {
		val error = WrongCredentialsException(cloud)

		loginResultHandler().onError(error)

		verify(view).clearTwoFactorCode()
		verify(exceptionHandlers).handle(view, error)
		verify(view, never()).showTwoFactorCodeField()
		verify(view, never()).showMailboxPasswordField()
	}

	@Test
	fun testSuccessfulLoginReturnsTheCloudToTheCaller() {
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			loginResultHandler().onSuccess(cloud)

			val result = intents.constructed().single()
			verify(result).putExtra(CloudConnectionListPresenter.SELECTED_CLOUD, cloud as Serializable)
			verify(activity).setResult(Activity.RESULT_OK, result)
			verify(view).finish()
		}
	}

	private fun loginResultHandler(): ResultHandler<ProtonDriveCloud> {
		inTest.login(null, "user@proton.me", "password", "", "")
		val handler = argumentCaptor<ResultHandler<ProtonDriveCloud>>()
		verify(authenticateLauncher).run(handler.capture())
		return handler.firstValue
	}

	private fun showingToasts(action: () -> Unit) {
		Mockito.mockStatic(Toast::class.java).use { toast ->
			toast.`when`<Toast> { Toast.makeText(anyOrNull(), any<CharSequence>(), any()) }.thenAnswer {
				shownToastText = it.getArgument<CharSequence>(1)
				shownToast
			}
			action()
		}
	}
}
