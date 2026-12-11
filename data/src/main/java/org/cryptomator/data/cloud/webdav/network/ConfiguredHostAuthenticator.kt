package org.cryptomator.data.cloud.webdav.network

import java.io.IOException
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Answers authentication challenges of the configured server only. Redirects are followed to any location, so without
 * this restriction a redirect target would receive the credentials by responding with 401, in cleartext if it is
 * reached using http.
 *
 * The port is not compared, as it changes when a server redirects from http to https.
 */
internal class ConfiguredHostAuthenticator(private val configuredUrl: HttpUrl, private val delegate: Authenticator) : Authenticator {

	@Throws(IOException::class)
	override fun authenticate(route: Route?, response: Response): Request? {
		return if (mayReceiveCredentials(response.request.url)) {
			delegate.authenticate(route, response)
		} else {
			null
		}
	}

	private fun mayReceiveCredentials(url: HttpUrl): Boolean {
		val downgraded = configuredUrl.isHttps && !url.isHttps
		return url.host == configuredUrl.host && !downgraded
	}
}
