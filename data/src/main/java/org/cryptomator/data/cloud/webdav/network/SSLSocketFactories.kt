package org.cryptomator.data.cloud.webdav.network

import org.cryptomator.domain.exception.FatalBackendException
import java.security.GeneralSecurityException
import java.security.NoSuchAlgorithmException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

internal object SSLSocketFactories {

	fun from(trustManager: X509TrustManager): SSLSocketFactory {
		return try {
			val sslContext = sslContext()
			sslContext.init(null, arrayOf<TrustManager>(trustManager), null)
			sslContext.socketFactory
		} catch (e: GeneralSecurityException) {
			throw FatalBackendException(e)
		}
	}

	private fun sslContext(): SSLContext {
		return try {
			SSLContext.getInstance("TLSv1.3")
		} catch (e: NoSuchAlgorithmException) {
			// Android 8 and 9 without the bundled Conscrypt, their platform TLS stack ends at TLS 1.2
			SSLContext.getInstance("TLSv1.2")
		}
	}
}
