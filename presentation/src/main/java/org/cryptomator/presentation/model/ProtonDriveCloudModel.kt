package org.cryptomator.presentation.model

import org.cryptomator.domain.Cloud
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.presentation.R

class ProtonDriveCloudModel(cloud: Cloud) : CloudModel(cloud) {

	override fun name(): Int {
		return R.string.cloud_names_proton_drive
	}

	override fun username(): String? {
		return cloud().username()
	}

	private fun cloud(): ProtonDriveCloud {
		return toCloud() as ProtonDriveCloud
	}

	override fun cloudType(): CloudTypeModel {
		return CloudTypeModel.PROTON_DRIVE
	}
}
