package org.cryptomator.presentation.ui.fragment

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Android saves the text of an EditText with an id in the saved instance state unless the view's state saving is disabled. The login
 * fields must not keep what was typed into them across recreation.
 */
class ProtonDriveLoginLayoutTest {

	@Test
	fun testNoLoginInputSavesItsText() {
		val factory = DocumentBuilderFactory.newInstance()
		factory.isNamespaceAware = true
		val layout = factory.newDocumentBuilder().parse(File(LAYOUT))
		val elements = layout.getElementsByTagName("*")
		val inputs = (0 until elements.length) //
			.map { elements.item(it) as Element } //
			.filter { it.tagName.endsWith("EditText") }

		assertThat(inputs.map { it.getAttributeNS(ANDROID_NAMESPACE, "id") }, `is`(listOf(
			"@+id/user_name_edit_text", //
			"@+id/password_edit_text", //
			"@+id/two_factor_code_edit_text", //
			"@+id/mailbox_password_edit_text"
		)))
		inputs.forEach { assertThat(it.getAttributeNS(ANDROID_NAMESPACE, "saveEnabled"), `is`("false")) }
	}

	companion object {

		private const val LAYOUT = "src/main/res/layout/fragment_setup_proton_drive.xml"
		private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
	}
}
