package com.geoauto.app.networking

import com.geoauto.app.data.network.OgcCredentialProvider
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.net.ProtocolException

class OgcCredentialInterceptor(
    private val credentialProvider: OgcCredentialProvider
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val authenticated = original.newBuilder().also {
            credentialProvider.apply(it, original.url)
        }.build()
        val credentialsApplied = authenticated.headers.names().any { name ->
            original.header(name) != authenticated.header(name)
        }
        val response = chain.proceed(authenticated)

        if (credentialsApplied && response.isRedirect) {
            val redirectUrl = response.header("Location")?.let(original.url::resolve)
            if (redirectUrl != null && !original.url.hasSameOrigin(redirectUrl)) {
                response.close()
                throw ProtocolException(
                    "Refusing cross-origin redirect for an authenticated OGC request"
                )
            }
        }
        return response
    }

    private fun HttpUrl.hasSameOrigin(other: HttpUrl): Boolean =
        scheme == other.scheme && host == other.host && port == other.port
}
