package org.cryptomator.presentation.ui.activity.view

interface ProtonDriveLoginView : View {

	fun showTwoFactorCodeField()

	fun showMailboxPasswordField()

	fun clearTwoFactorCode()
}
