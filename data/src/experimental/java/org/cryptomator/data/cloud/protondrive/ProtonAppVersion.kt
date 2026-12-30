package org.cryptomator.data.cloud.protondrive

import org.cryptomator.data.BuildConfig

/**
 * Proton requires third-party clients to identify themselves in every request, the login included.
 */
internal object ProtonAppVersion {

	const val HEADER = "x-pm-appversion"

	private const val APP_NAME = "external-drive-cryptomator_android"
	private val VERSION = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)")

	val current: String by lazy { of(BuildConfig.VERSION_NAME) }

	/**
	 * Maps a version name like `3.2.0-SNAPSHOT` to `external-drive-cryptomator_android@3.2.0-alpha`.
	 */
	fun of(versionName: String): String {
		val version = VERSION.find(versionName)?.value ?: throw IllegalArgumentException("Version name has no major.minor.patch: $versionName")
		return "$APP_NAME@$version-alpha"
	}
}
