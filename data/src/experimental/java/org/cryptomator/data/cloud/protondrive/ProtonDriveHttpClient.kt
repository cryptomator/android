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

	fun create(): OkHttpClient {
		return OkHttpClient() //
			.newBuilder() //
			.connectTimeout(NetworkTimeout.CONNECTION.timeout, NetworkTimeout.CONNECTION.unit) //
			.readTimeout(NetworkTimeout.READ.timeout, NetworkTimeout.READ.unit) //
			.writeTimeout(NetworkTimeout.WRITE.timeout, NetworkTimeout.WRITE.unit) //
			.addInterceptor(UserAgentInterceptor()) //
			.addInterceptor(appVersionInterceptor()) //
			.build()
	}

	private fun appVersionInterceptor(): Interceptor {
		return Interceptor { chain ->
			chain.proceed(chain.request().newBuilder().header(ProtonAppVersion.HEADER, ProtonAppVersion.current).build())
		}
	}
}
