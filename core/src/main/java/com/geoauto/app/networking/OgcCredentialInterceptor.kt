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
        val initialOrigin = original.tag(InitialRequestOrigin::class.java)?.url
        if (credentialsApplied && initialOrigin != null && !initialOrigin.hasSameOrigin(original.url)) {
            throw ProtocolException("Refusing credentials on a cross-origin redirect")
        }
        val response = chain.proceed(authenticated)

        if (response.isRedirect) {
            val redirectUrl = response.header("Location")?.let(original.url::resolve)
            if (redirectUrl != null && !original.url.hasSameOrigin(redirectUrl) &&
                (credentialsApplied || credentialProvider.hasCredentialFor(redirectUrl))
            ) {
                response.close()
                throw ProtocolException(
                    "Refusing cross-origin redirect for an authenticated OGC request"
                )
            }
        }
        return if (credentialsApplied || isIdentifyRequest(original)) {
            response.newBuilder().header("Cache-Control", "no-store").build()
        } else response
    }

}

class CredentialRequestTag
private data class InitialRequestOrigin(val url: HttpUrl)

fun HttpUrl.hasSameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

private fun OgcCredentialProvider.hasCredentialFor(url: HttpUrl): Boolean {
    val request = Request.Builder().url(url)
    apply(request, url)
    return request.build().headers.size > 0
}

fun isIdentifyRequest(request: Request): Boolean =
    request.header("X-GeoAuto-Layer-Id") == "edr-identify" ||
        request.url.encodedPath.endsWith("/position", ignoreCase = true) ||
        request.url.queryParameterNames.any { it.equals("coords", ignoreCase = true) }

object SensitiveRequestHeaders {
    private val sensitiveName = Regex("(?i).*(authorization|api[-_]?key|access[-_]?token|auth[-_]?token|credential|secret|password).*" )

    fun hasSensitiveHeader(request: Request): Boolean =
        request.header("Cookie") != null || request.headers.names().any(sensitiveName::matches)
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
        val hasAppliedCredential = authenticated.tag(CredentialRequestTag::class.java) != null ||
            SensitiveRequestHeaders.hasSensitiveHeader(authenticated) ||
            authenticated.headers.names().any { name -> original.header(name) != authenticated.header(name) }
        val builder = authenticated.newBuilder()
            .tag(InitialRequestOrigin::class.java, InitialRequestOrigin(original.url))
        if (hasAppliedCredential) {
            builder.tag(CredentialRequestTag::class.java, CredentialRequestTag())
        }
        if (hasAppliedCredential || isIdentifyRequest(original)) {
            builder.addHeader("Cache-Control", "no-store")
        }
        val response = chain.proceed(builder.build())
        if (!original.url.hasSameOrigin(response.request.url) && credentialProvider.hasCredentialFor(response.request.url)) {
            response.close()
            throw ProtocolException("Refusing cached cross-origin redirect to an authenticated OGC origin")
        }
        return response
    }
}
