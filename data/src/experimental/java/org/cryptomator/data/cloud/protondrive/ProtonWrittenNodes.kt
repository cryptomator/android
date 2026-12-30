package org.cryptomator.data.cloud.protondrive

import java.util.Date

/**
 * Describes a node after Proton accepted a write, from what was sent and what the SDK returned, so that it needn't be read again.
 *
 * The SDK rejects an upload whose content doesn't match [size], and the event sync corrects anything that changed on Proton's side.
 */
internal object ProtonWrittenNodes {

	/**
	 * A new file uploaded into [parent]. It shares the parent's event scope.
	 */
	fun uploaded(parent: ProtonNodeInfo, name: String, size: Long, modified: Date, nodeUid: String, revisionUid: String): ProtonNodeInfo {
		return ProtonNodeInfo( //
			uid = nodeUid, //
			parentUid = parent.uid, //
			name = name, //
			isFolder = false, //
			size = size, //
			modified = modified, //
			activeRevisionUid = revisionUid, //
			isTrashed = false, //
			eventScopeId = parent.eventScopeId
		)
	}

	/**
	 * [file] with the new revision as its active one.
	 */
	fun revisionUploaded(file: ProtonNodeInfo, size: Long, modified: Date, revisionUid: String): ProtonNodeInfo {
		return ProtonNodeInfo( //
			uid = file.uid, //
			parentUid = file.parentUid, //
			name = file.name, //
			isFolder = false, //
			size = size, //
			modified = modified, //
			activeRevisionUid = revisionUid, //
			isTrashed = false, //
			eventScopeId = file.eventScopeId
		)
	}

	/**
	 * [item] in its new folder under its new name. Moving keeps the revision, the size and the event scope.
	 */
	fun moved(item: ProtonNodeInfo, targetParentUid: String, targetName: String): ProtonNodeInfo {
		return ProtonNodeInfo( //
			uid = item.uid, //
			parentUid = targetParentUid, //
			name = targetName, //
			isFolder = item.isFolder, //
			size = item.size, //
			modified = item.modified, //
			activeRevisionUid = item.activeRevisionUid, //
			isTrashed = item.isTrashed, //
			eventScopeId = item.eventScopeId
		)
	}
}
