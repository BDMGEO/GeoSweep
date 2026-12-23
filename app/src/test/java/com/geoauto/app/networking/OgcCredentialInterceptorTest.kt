package com.geoauto.app.networking

import com.geoauto.app.data.network.OgcCredentialProvider
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ProtocolException
import java.util.concurrent.atomic.AtomicBoolean

class OgcCredentialInterceptorTest {

    private val authProvider = object : OgcCredentialProvider {
        override fun apply(request: Request.Builder, url: HttpUrl) {
            if (url.host == "auth.example.test") {
                request.header("Authorization", "Bearer secret-token")
            }
        }
    }

    private fun buildClient(
        redirectLocation: String?,
        closedFlag: AtomicBoolean = AtomicBoolean(false),
    ): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(OgcCredentialInterceptor(authProvider))
        .addInterceptor(Interceptor { chain ->
            val body = object : okhttp3.ResponseBody() {
                override fun contentType() = "text/plain".toMediaType()
                override fun contentLength() = 0L
                override fun source() = okio.Buffer()
                override fun close() {
                    closedFlag.set(true)
                    super.close()
                }
            }
            val builder = Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (redirectLocation != null) 302 else 200)
                .message(if (redirectLocation != null) "Found" else "OK")
                .body(body)
            if (redirectLocation != null) {
                builder.header("Location", redirectLocation)
            }
            builder.build()
        })
        .build()

    @Test(expected = ProtocolException::class)
    fun blocksCrossOriginHostRedirectAndClosesResponse() {
        val closed = AtomicBoolean(false)
        val client = buildClient("https://evil.example.test/steal", closed)
        try {
            client.newCall(
                Request.Builder().url("https://auth.example.test/collections").build()
            ).execute()
        } finally {
            assertTrue("Redirect response must be closed before throwing", closed.get())
        }
    }

    @Test(expected = ProtocolException::class)
    fun blocksHttpsDowngradeRedirectWhenCredentialsApplied() {
        val client = buildClient("http://auth.example.test/collections")
        client.newCall(
            Request.Builder().url("https://auth.example.test/collections").build()
        ).execute()
    }

    @Test(expected = ProtocolException::class)
    fun blocksCrossPortRedirectWhenCredentialsApplied() {
        val client = buildClient("https://auth.example.test:8443/collections")
        client.newCall(
            Request.Builder().url("https://auth.example.test/collections").build()
        ).execute()
    }

    @Test
    fun allowsSameOriginAndRelativeRedirectsWhenCredentialsApplied() {
        val sameOrigin = buildClient("https://auth.example.test/v2/collections")
        sameOrigin.newCall(
            Request.Builder().url("https://auth.example.test/collections").build()
        ).execute().use { assertEquals(302, it.code) }

        val relative = buildClient("/v2/collections")
        relative.newCall(
            Request.Builder().url("https://auth.example.test/collections").build()
        ).execute().use { assertEquals(302, it.code) }
    }

    @Test
    fun allowsCrossOriginRedirectWhenNoCredentialsApplied() {
        val closed = AtomicBoolean(false)
        val client = buildClient("https://other.example.test/public", closed)
        client.newCall(
            Request.Builder().url("https://public.example.test/collections").build()
        ).execute().use { response ->
            assertEquals(302, response.code)
            assertFalse(closed.get())
        }
    }
}
