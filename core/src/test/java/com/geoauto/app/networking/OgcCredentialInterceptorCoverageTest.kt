package com.geoauto.app.networking

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ProtocolException
import java.util.concurrent.atomic.AtomicBoolean

class OgcCredentialInterceptorCoverageTest {

    private val authProvider = object : OgcCredentialProvider {
        override fun apply(request: Request.Builder, url: HttpUrl) {
            if (url.host == "auth.example.test") {
                request.header("Authorization", "Bearer secret-token")
            }
        }
    }

    private fun trackableBody(closed: AtomicBoolean): ResponseBody = object : ResponseBody() {
        override fun contentType() = "text/plain".toMediaType()
        override fun contentLength() = 0L
        override fun source() = Buffer()
        override fun close() {
            closed.set(true)
            super.close()
        }
    }

    @Test
    fun refusesCredentialsAfterCrossOriginRedirectFromInitialOriginTag() {
        val downstreamReached = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                // Simulate a cross-origin redirect that preserves InitialRequestOrigin on the request.
                val redirected = chain.request().newBuilder()
                    .url("https://auth.example.test/target")
                    .build()
                chain.proceed(redirected)
            })
            .addInterceptor(OgcCredentialInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                downstreamReached.set(true)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val exception = assertThrows(ProtocolException::class.java) {
            client.newCall(Request.Builder().url("https://public.example.test/start").build())
                .execute()
                .close()
        }
        assertEquals("Refusing credentials on a cross-origin redirect", exception.message)
        assertFalse(downstreamReached.get())
    }

    @Test
    fun allowsRedirectWithoutLocationHeader() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(OgcCredentialInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://auth.example.test/collections").build())
            .execute()
            .use { response ->
                assertEquals(302, response.code)
                assertTrue(response.cacheControl.noStore)
            }
    }

    @Test
    fun allowsRedirectWithUnresolvableLocationHeader() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(OgcCredentialInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "://invalid")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://auth.example.test/collections").build())
            .execute()
            .use { response ->
                assertEquals(302, response.code)
            }
    }

    @Test
    fun cacheBypassInterceptorMarksRequestNoStoreWhenCredentialTagAlreadyPresent() {
        val seenNoStore = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(NoOgcCredentialProvider))
            .addInterceptor(Interceptor { chain ->
                seenNoStore.set(chain.request().cacheControl.noStore)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val request = Request.Builder()
            .url("https://public.example.test/resource")
            .tag(CredentialRequestTag::class.java, CredentialRequestTag())
            .build()
        client.newCall(request).execute().close()
        assertTrue(seenNoStore.get())
    }

    @Test
    fun cacheBypassInterceptorDoesNotMarkOrdinaryUnchangedHeadersNoStore() {
        val seenNoStore = AtomicBoolean(true)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(NoOgcCredentialProvider))
            .addInterceptor(Interceptor { chain ->
                seenNoStore.set(chain.request().cacheControl.noStore)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val request = Request.Builder()
            .url("https://public.example.test/resource")
            .header("X-Client-Flavor", "field")
            .build()
        client.newCall(request).execute().close()
        assertFalse(seenNoStore.get())
    }

    @Test
    fun cacheBypassInterceptorAllowsCrossOriginResponseWithoutCredentials() {
        val closed = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(Interceptor {
                Response.Builder()
                    .request(Request.Builder().url("https://other.example.test/public").build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(trackableBody(closed))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://public.example.test/start").build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
                assertFalse(closed.get())
            }
        assertTrue(closed.get())
    }

    @Test
    fun cacheBypassInterceptorClosesAndRefusesCrossOriginResponseToAuthenticatedOrigin() {
        val closed = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(Interceptor {
                Response.Builder()
                    .request(Request.Builder().url("https://auth.example.test/private").build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(trackableBody(closed))
                    .build()
            })
            .build()

        val exception = assertThrows(ProtocolException::class.java) {
            client.newCall(Request.Builder().url("https://public.example.test/start").build())
                .execute()
                .close()
        }
        assertEquals(
            "Refusing cached cross-origin redirect to an authenticated OGC origin",
            exception.message
        )
        assertTrue(closed.get())
    }
}
