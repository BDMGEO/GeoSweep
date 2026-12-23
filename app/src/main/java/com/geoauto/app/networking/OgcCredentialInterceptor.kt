package com.geoauto.app.networking

import com.geoauto.app.data.network.OgcCredentialProvider
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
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
        val credentialsApplied = authenticated.tag(CredentialRequestTag::class.java) != null ||
            SensitiveRequestHeaders.hasSensitiveHeader(original) || authenticated.headers.names().any { name ->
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

internal class CredentialRequestTag

internal object SensitiveRequestHeaders {
    private val sensitiveName = Regex("(?i).*(authorization|api[-_]?key|access[-_]?token|auth[-_]?token|credential|secret|password).*" )

    fun hasSensitiveHeader(request: Request): Boolean =
        request.headers.names().any(sensitiveName::matches)
}

/** Applies credentials before OkHttp's cache lookup and prevents shared-disk reuse. */
class AuthenticatedRequestCacheBypassInterceptor(
    private val credentialProvider: OgcCredentialProvider
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val authenticated = original.newBuilder().also {
            credentialProvider.apply(it, original.url)
        }.build()
        val hasAppliedCredential = SensitiveRequestHeaders.hasSensitiveHeader(authenticated) ||
            authenticated.headers.names().any { name -> original.header(name) != authenticated.header(name) }
        return chain.proceed(if (hasAppliedCredential) {
            authenticated.newBuilder()
                .tag(CredentialRequestTag::class.java, CredentialRequestTag())
                .addHeader("Cache-Control", "no-store")
                .build()
        } else authenticated)
    }
}
