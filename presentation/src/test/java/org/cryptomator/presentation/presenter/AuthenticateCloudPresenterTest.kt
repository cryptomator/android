package org.cryptomator.presentation.presenter

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.S3Cloud
import org.cryptomator.domain.S3Provider
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.WebDavProvider
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.exception.authentication.WebDavServerNotFoundException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.GetCloudsUseCase
import org.cryptomator.domain.usecases.cloud.GetUsernameUseCase
import org.cryptomator.domain.usecases.cloud.ReauthenticateBoxUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.intent.AuthenticateCloudIntent
import org.cryptomator.presentation.model.ProtonDriveCloudModel
import org.cryptomator.presentation.model.S3CloudModel
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.model.mappers.CloudModelMapper
import org.cryptomator.presentation.ui.activity.view.AuthenticateCloudView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AddExistingVaultWorkflow
import org.cryptomator.presentation.workflow.CreateNewVaultWorkflow
import org.cryptomator.presentation.workflow.PermissionsResult
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.anyVararg
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.Serializable

class AuthenticateCloudPresenterTest {

	private val cloud = WebDavCloud.aWebDavCloudCloud().withId(1L).withUrl("http://192.168.178.20/webdav").withUsername("alice").withPassword("encryptedSecret").build()
	private val addOrChangeCloudConnectionUseCase = mock<AddOrChangeCloudConnectionUseCase>()
	private val addOrChangeCloudConnectionLauncher = mock<AddOrChangeCloudConnectionUseCase.Launcher>()
	private val activity = mock<Activity>()
	private val view = mock<AuthenticateCloudView>()
	private val intent = mock<AuthenticateCloudIntent>()

	private lateinit var inTest: AuthenticateCloudPresenter

	@BeforeEach
	fun setup() {
		val context = mock<Context>()
		whenever(context.getString(any())).thenReturn("%s")
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(view.intent()).thenReturn(intent)
		whenever(intent.cloud()).thenReturn(WebDavCloudModel(cloud))
		whenever(intent.error()).thenReturn(LocalNetworkPermissionMissingException(cloud))
		whenever(addOrChangeCloudConnectionUseCase.withCloud(any())).thenReturn(addOrChangeCloudConnectionLauncher)
		inTest = presenter()
	}

	@Test
	fun testLocalNetworkPermissionIsRequestedOnlyOnce() {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)

				inTest.resumed()
				// once more after the permission dialog closed
				inTest.resumed()

				activityCompat.verify({ ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }, times(1))
				// the cloud's own strategy would fail the authentication and close the screen
				verify(view, never()).finish()
			}
		}
	}

	@Test
	fun testLocalNetworkPermissionIsNotRequestedAgainAfterTheScreenWasRecreated() {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				inTest.resumed()
				activityCompat.verify({ ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }, times(1))

				val state = instanceStateBundle()
				InstanceStates.save(inTest, state)
				val recreated = presenter()
				InstanceStates.restore(recreated, state)
				recreated.resumed()

				activityCompat.verify({ ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }, times(1))
				verify(view, never()).finish()
			}
		}
	}

	@Test
	fun testOtherErrorsAreHandledByTheCloudsStrategy() {
		whenever(intent.error()).thenReturn(WebDavServerNotFoundException(cloud))

		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)

				inTest.resumed()

				verify(view).showMessage(eq(R.string.error_server_not_found), anyVararg())
				verify(view).finish()
				activityCompat.verify({ ActivityCompat.requestPermissions(any(), any(), any()) }, never())
			}
		}
	}

	@Test
	fun testErrorsOfAProviderCloudAreHandledByTheWebDavStrategy() {
		val providerCloud = WebDavCloud.aCopyOf(cloud).withProvider(WebDavProvider.NEXTCLOUD).build()
		whenever(intent.cloud()).thenReturn(WebDavCloudModel(providerCloud))
		whenever(intent.error()).thenReturn(WebDavServerNotFoundException(providerCloud))

		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)

			inTest.resumed()

			verify(view).showMessage(eq(R.string.error_server_not_found), anyVararg())
			verify(view).finish()
		}
	}

	@Test
	fun testWrongCredentialsOfAProviderCloudAreHandledByTheS3Strategy() {
		val providerCloud = S3Cloud.aS3Cloud() //
			.withId(2L) //
			.withS3Endpoint("https://s3.eu-central-1.wasabisys.com") //
			.withS3Region("eu-central-1") //
			.withS3Bucket("vaults") //
			.withDisplayName("Wasabi") //
			.withProvider(S3Provider.WASABI) //
			.build()
		val providerCloudModel = S3CloudModel(providerCloud)
		whenever(intent.cloud()).thenReturn(providerCloudModel)
		whenever(intent.error()).thenReturn(WrongCredentialsException(providerCloud))

		Mockito.mockStatic(Toast::class.java).use { toast ->
			toast.`when`<Toast> { Toast.makeText(anyOrNull(), any<CharSequence>(), any()) }.thenReturn(mock<Toast>())
			Mockito.mockConstruction(Intent::class.java).use { intents ->
				inTest.resumed()

				val s3Setup = intents.constructed().single()
				verify(s3Setup).putExtra("s3Cloud", providerCloudModel as Serializable)
				verify(activity).startActivity(s3Setup)
				verify(view, never()).finish()
			}
		}
	}

	@Test
	fun testWrongCredentialsOfAProtonDriveCloudOpenTheLoginScreen() {
		val protonDriveCloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("user@proton.me").build()
		val protonDriveCloudModel = ProtonDriveCloudModel(protonDriveCloud)
		whenever(intent.cloud()).thenReturn(protonDriveCloudModel)
		whenever(intent.error()).thenReturn(WrongCredentialsException(protonDriveCloud))

		Mockito.mockStatic(Toast::class.java).use { toast ->
			toast.`when`<Toast> { Toast.makeText(anyOrNull(), any<CharSequence>(), any()) }.thenReturn(mock<Toast>())
			Mockito.mockConstruction(Intent::class.java).use { intents ->
				inTest.resumed()

				val login = intents.constructed().single()
				verify(login).putExtra("protonDriveCloud", protonDriveCloudModel as Serializable)
				verify(view, never()).finish()
			}
		}
	}

	@Test
	fun testCanceledProtonDriveLoginFailsTheAuthentication() {
		val protonDriveCloud = ProtonDriveCloud.aProtonDriveCloud().withId(3L).withUserId("userId").withUsername("user@proton.me").build()

		inTest.protonDriveReAuthenticationFinished(mock<ActivityResult>(), ProtonDriveCloudModel(protonDriveCloud))

		verify(view).finish()
	}

	@Test
	fun testGrantedPermissionSavesCloudSoTheCallerRetries() {
		inTest.authenticateCloudLocalNetworkPermissionResult(PermissionsResult(mock(), true), WebDavCloudModel(cloud))

		verify(addOrChangeCloudConnectionUseCase).withCloud(cloud)
		verify(addOrChangeCloudConnectionLauncher).run(any())
		verify(view, never()).finish()
	}

	@Test
	fun testDeniedPermissionExplainsAndFinishes() {
		inTest.authenticateCloudLocalNetworkPermissionResult(PermissionsResult(mock(), false), WebDavCloudModel(cloud))

		verify(view).showMessage(eq(R.string.permission_snackbar_local_network), anyVararg())
		verify(view).finish()
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
	}

	private fun presenter(): AuthenticateCloudPresenter {
		return AuthenticateCloudPresenter(
			mock<ExceptionHandlers>(),
			mock<CloudModelMapper>(),
			addOrChangeCloudConnectionUseCase,
			mock<GetCloudsUseCase>(),
			mock<GetUsernameUseCase>(),
			mock<ReauthenticateBoxUseCase>(),
			mock<AddExistingVaultWorkflow>(),
			mock<CreateNewVaultWorkflow>()
		).also { it.view = view }
	}
}
