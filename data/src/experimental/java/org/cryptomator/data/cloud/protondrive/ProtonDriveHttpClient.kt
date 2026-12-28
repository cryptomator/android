package org.cryptomator.data.cloud.protondrive

import com.google.gson.Gson
import org.cryptomator.data.util.NetworkTimeout
import org.cryptomator.data.util.UserAgentInterceptor
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Creates the OkHttp client for Proton's API and storage.
 *
 * Unlike the other providers it has no `HttpLoggingInterceptor`: in debug builds that one logs the request headers, which here carry the
 * session UID (`x-pm-uid`) and the access token.
 */
internal object ProtonDriveHttpClient {

	const val BASE_URL = "https://drive-api.proton.me/"

	private const val API_HOST = "drive-api.proton.me"

	val gson = Gson()

	/**
	 * Only requests to Proton's API get the session headers, never the storage URLs the SDK passes in.
	 */
	fun isApiUrl(url: HttpUrl): Boolean {
		return url.isHttps && url.host == API_HOST
	}

	/**
	 * @param isApiUrl decides which requests may carry the session headers; tests replace it to use a local server
	 */
	fun create(isApiUrl: (HttpUrl) -> Boolean = ProtonDriveHttpClient::isApiUrl): OkHttpClient {
		return OkHttpClient() //
			.newBuilder() //
			.connectTimeout(NetworkTimeout.CONNECTION.timeout, NetworkTimeout.CONNECTION.unit) //
			.readTimeout(NetworkTimeout.READ.timeout, NetworkTimeout.READ.unit) //
			.writeTimeout(NetworkTimeout.WRITE.timeout, NetworkTimeout.WRITE.unit) //
			.addInterceptor(ProtonPerformanceLog.httpInterceptor(isApiUrl)) //
			.addInterceptor(UserAgentInterceptor()) //
			.addInterceptor(appVersionInterceptor()) //
			.addNetworkInterceptor(sessionHeaderBoundary(isApiUrl)) //
			.build()
	}

	private fun appVersionInterceptor(): Interceptor {
		return Interceptor { chain ->
			chain.proceed(chain.request().newBuilder().header(ProtonAppVersion.HEADER, ProtonAppVersion.current).build())
		}
	}

	/**
	 * Removes the session headers from every request that doesn't go to the API host. As a network interceptor it sees each redirect hop:
	 * OkHttp drops `Authorization` when a redirect leaves the host, but keeps `x-pm-uid`.
	 */
	private fun sessionHeaderBoundary(isApiUrl: (HttpUrl) -> Boolean): Interceptor {
		return Interceptor { chain ->
			val request = chain.request()
			if (isApiUrl(request.url)) {
				chain.proceed(request)
			} else {
				chain.proceed(request.newBuilder().removeHeader(ProtonSdkHttpClient.UID_HEADER).removeHeader("Authorization").build())
			}
		}
	}
}
