package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFolder

open class ProtonDriveFolder(override val parent: ProtonDriveFolder?, override val name: String, override val path: String) : CloudFolder, ProtonDriveNode {

	override val isFolder: Boolean = true
	override val cloud: Cloud?
		get() = parent?.cloud

	override fun withCloud(cloud: Cloud?): ProtonDriveFolder? {
		return ProtonDriveFolder(parent?.withCloud(cloud), name, path)
	}
}
