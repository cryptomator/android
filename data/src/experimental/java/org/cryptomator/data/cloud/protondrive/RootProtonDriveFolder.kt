package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.Cloud
import org.cryptomator.domain.ProtonDriveCloud

internal class RootProtonDriveFolder(override val cloud: ProtonDriveCloud) : ProtonDriveFolder(null, "", "") {

	override fun withCloud(cloud: Cloud?): RootProtonDriveFolder {
		return RootProtonDriveFolder(cloud as ProtonDriveCloud)
	}
}
