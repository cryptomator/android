package org.cryptomator.data.cloud.protondrive

internal object ProtonDriveCloudNodeFactory {

	fun from(parent: ProtonDriveFolder, info: ProtonNodeInfo): ProtonDriveNode {
		return if (info.isFolder) {
			folder(parent, info.name)
		} else {
			file(parent, info)
		}
	}

	fun file(parent: ProtonDriveFolder, info: ProtonNodeInfo): ProtonDriveFile {
		return ProtonDriveFile(parent, info.name, getNodePath(parent, info.name), info.size, info.modified)
	}

	fun file(parent: ProtonDriveFolder, name: String, size: Long?): ProtonDriveFile {
		return ProtonDriveFile(parent, name, getNodePath(parent, name), size, null)
	}

	fun folder(parent: ProtonDriveFolder, name: String): ProtonDriveFolder {
		return ProtonDriveFolder(parent, name, getNodePath(parent, name))
	}

	private fun getNodePath(parent: ProtonDriveFolder, name: String): String {
		return parent.path + "/" + name
	}
}
