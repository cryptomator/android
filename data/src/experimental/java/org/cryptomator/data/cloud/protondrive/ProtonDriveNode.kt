package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.CloudNode

interface ProtonDriveNode : CloudNode {

	val isFolder: Boolean
	override val name: String
	override val path: String
	override val parent: ProtonDriveFolder?
}
