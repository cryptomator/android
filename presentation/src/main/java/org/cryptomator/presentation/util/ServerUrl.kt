package org.cryptomator.presentation.util

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.cryptomator.domain.WebDavProvider

class ServerUrl {

	companion object {

		// Segments that never belong to the server's base path
		private val PATH_MARKERS = setOf("remote.php", "index.php", "seafdav")

		// Browser paths whose segments may also be folders in the server's base path, e.g. /apps/nextcloud
		private val APP_PATHS = listOf(listOf("apps", "files"), listOf("apps", "dashboard"))
		private val LOGIN_PATH = listOf("login")
		private val SEAFILE_LOGIN_PATH = listOf("accounts", "login")

		fun parse(server: String): String? {
			return toHttpUrl(server)?.let { validServerUrl(it) }
		}

		/**
		 * Like [parse], but cuts a pasted WebDAV or browser path of the provider, along with the query and fragment.
		 */
		fun parseWebDavServer(server: String, provider: WebDavProvider): String? {
			return toHttpUrl(server)?.let { validServerUrl(withoutPastedPath(it, provider)) }
		}

		private fun toHttpUrl(server: String): HttpUrl? {
			val serverWithScheme = if (server.contains("://") && !server.substringBefore("://").contains('/')) server else "https://$server"
			return serverWithScheme.toHttpUrlOrNull()
		}

		private fun validServerUrl(url: HttpUrl): String? {
			return url.takeIf { it.query == null && it.fragment == null && it.username.isEmpty() && it.password.isEmpty() }?.toString()
		}

		private fun withoutPastedPath(url: HttpUrl, provider: WebDavProvider): HttpUrl {
			val pastedPathIndex = pastedPathIndex(url.pathSegments.dropLastWhile { it.isEmpty() }, provider)
			if (pastedPathIndex == -1) {
				return url
			}
			val builder = url.newBuilder().query(null).fragment(null)
			for (index in url.pathSize - 1 downTo pastedPathIndex) {
				builder.removePathSegment(index)
			}
			return builder.build()
		}

		private fun pastedPathIndex(segments: List<String>, provider: WebDavProvider): Int {
			val markerIndex = segments.indexOfFirst { it in PATH_MARKERS }
			if (markerIndex != -1) {
				return markerIndex
			}
			val loginPath = if (provider == WebDavProvider.SEAFILE) SEAFILE_LOGIN_PATH else LOGIN_PATH
			if (segments.takeLast(loginPath.size) == loginPath) {
				return segments.size - loginPath.size
			}
			return segments.windowed(2).indexOfFirst { it in APP_PATHS }
		}
	}
}
