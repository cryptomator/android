package org.cryptomator.presentation.presenter

import android.app.Activity
import org.cryptomator.domain.usecases.cloud.GetCloudsUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudTypeModel
import org.cryptomator.presentation.model.mappers.CloudModelMapper
import org.cryptomator.presentation.ui.activity.view.ChooseCloudServiceView
import org.cryptomator.presentation.workflow.AddExistingVaultWorkflow
import org.cryptomator.presentation.workflow.CreateNewVaultWorkflow
import org.cryptomator.util.FlavorConfig
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class ChooseCloudServicePresenterTest {

	private val view = mock<ChooseCloudServiceView> {
		on { activity() } doReturn mock<Activity>()
	}
	private val inTest = ChooseCloudServicePresenter( //
		mock<GetCloudsUseCase>(), //
		mock<CloudModelMapper>(), //
		mock<AddExistingVaultWorkflow>(), //
		mock<CreateNewVaultWorkflow>(), //
		mock<ExceptionHandlers>()
	).also { it.view = view }

	@Test
	fun testProtonDriveIsOfferedOnlyInTheExperimentalFlavor() {
		inTest.resumed()

		val rendered = argumentCaptor<List<CloudTypeModel>>()
		verify(view).render(rendered.capture())
		assertThat(rendered.firstValue.contains(CloudTypeModel.PROTON_DRIVE), `is`(FlavorConfig.isExperimentalFlavor))
	}
}
