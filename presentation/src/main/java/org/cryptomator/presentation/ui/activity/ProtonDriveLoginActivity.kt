package org.cryptomator.presentation.ui.activity

import androidx.fragment.app.Fragment
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityLayoutBinding
import org.cryptomator.presentation.intent.ProtonDriveLoginIntent
import org.cryptomator.presentation.presenter.ProtonDriveLoginPresenter
import org.cryptomator.presentation.ui.activity.view.ProtonDriveLoginView
import org.cryptomator.presentation.ui.fragment.ProtonDriveLoginFragment
import javax.inject.Inject

@Activity
class ProtonDriveLoginActivity : BaseActivity<ActivityLayoutBinding>(ActivityLayoutBinding::inflate), ProtonDriveLoginView {

	@Inject
	lateinit var protonDriveLoginPresenter: ProtonDriveLoginPresenter

	@InjectIntent
	lateinit var protonDriveLoginIntent: ProtonDriveLoginIntent

	override fun setupView() {
		binding.mtToolbar.toolbar.setTitle(R.string.screen_proton_drive_login_title)
		setSupportActionBar(binding.mtToolbar.toolbar)
	}

	override fun createFragment(): Fragment = ProtonDriveLoginFragment.newInstance(protonDriveLoginIntent.protonDriveCloud())

	override fun showTwoFactorCodeField() {
		protonDriveLoginFragment().showTwoFactorCodeField()
	}

	override fun showMailboxPasswordField() {
		protonDriveLoginFragment().showMailboxPasswordField()
	}

	override fun clearTwoFactorCode() {
		protonDriveLoginFragment().clearTwoFactorCode()
	}

	private fun protonDriveLoginFragment(): ProtonDriveLoginFragment = getCurrentFragment(R.id.fragment_container) as ProtonDriveLoginFragment

}
