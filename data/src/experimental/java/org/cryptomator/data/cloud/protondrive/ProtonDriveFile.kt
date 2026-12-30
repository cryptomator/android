package org.cryptomator.data.cloud.protondrive

import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import java.util.Date

internal class ProtonDriveFile(override val parent: ProtonDriveFolder, override val name: String, override val path: String, override val size: Long?, override val modified: Date?) : CloudFile, ProtonDriveNode {

	override val isFolder: Boolean = false
	override val cloud: Cloud?
		get() = parent.cloud
}
