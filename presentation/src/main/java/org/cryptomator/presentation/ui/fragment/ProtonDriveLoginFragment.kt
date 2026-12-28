package org.cryptomator.presentation.ui.fragment

import android.os.Bundle
import android.view.View
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.databinding.FragmentSetupProtonDriveBinding
import org.cryptomator.presentation.model.ProtonDriveCloudModel
import org.cryptomator.presentation.presenter.ProtonDriveLoginPresenter
import javax.inject.Inject

@Fragment
class ProtonDriveLoginFragment : BaseFragment<FragmentSetupProtonDriveBinding>(FragmentSetupProtonDriveBinding::inflate) {

	@Inject
	lateinit var protonDriveLoginPresenter: ProtonDriveLoginPresenter

	private var twoFactorCodeShown = false
	private var mailboxPasswordShown = false

	private val protonDriveCloudModel: ProtonDriveCloudModel?
		get() = arguments?.getSerializable(ARG_PROTON_DRIVE_CLOUD) as? ProtonDriveCloudModel

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		// only which fields are shown is kept, never what was typed into them
		twoFactorCodeShown = savedInstanceState?.getBoolean(STATE_TWO_FACTOR_CODE_SHOWN) ?: false
		mailboxPasswordShown = savedInstanceState?.getBoolean(STATE_MAILBOX_PASSWORD_SHOWN) ?: false
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(STATE_TWO_FACTOR_CODE_SHOWN, twoFactorCodeShown)
		outState.putBoolean(STATE_MAILBOX_PASSWORD_SHOWN, mailboxPasswordShown)
	}

	override fun setupView() {
		binding.loginButton.setOnClickListener { login() }
		protonDriveCloudModel?.let {
			binding.userNameEditText.setText(it.username())
			binding.userNameEditText.isEnabled = false
		}
		updateOptionalFields()
	}

	fun showTwoFactorCodeField() {
		twoFactorCodeShown = true
		updateOptionalFields()
		binding.twoFactorCodeEditText.requestFocus()
	}

	fun showMailboxPasswordField() {
		mailboxPasswordShown = true
		updateOptionalFields()
		binding.mailboxPasswordEditText.requestFocus()
	}

	fun clearTwoFactorCode() {
		binding.twoFactorCodeEditText.text?.clear()
	}

	private fun updateOptionalFields() {
		binding.twoFactorCodeLayout.visibility = if (twoFactorCodeShown) View.VISIBLE else View.GONE
		binding.mailboxPasswordLayout.visibility = if (mailboxPasswordShown) View.VISIBLE else View.GONE
	}

	private fun login() {
		hideKeyboard(binding.passwordEditText)
		protonDriveLoginPresenter.login( //
			protonDriveCloudModel, //
			binding.userNameEditText.text.toString().trim(), //
			binding.passwordEditText.text.toString(), //
			binding.twoFactorCodeEditText.text.toString().trim(), //
			binding.mailboxPasswordEditText.text.toString()
		)
	}

	companion object {

		private const val ARG_PROTON_DRIVE_CLOUD = "PROTON_DRIVE_CLOUD"
		private const val STATE_TWO_FACTOR_CODE_SHOWN = "TWO_FACTOR_CODE_SHOWN"
		private const val STATE_MAILBOX_PASSWORD_SHOWN = "MAILBOX_PASSWORD_SHOWN"

		fun newInstance(cloudModel: ProtonDriveCloudModel?): ProtonDriveLoginFragment {
			val result = ProtonDriveLoginFragment()
			val args = Bundle()
			args.putSerializable(ARG_PROTON_DRIVE_CLOUD, cloudModel)
			result.arguments = args
			return result
		}
	}
}
