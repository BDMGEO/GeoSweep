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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import okhttp3.Dns
import okhttp3.Cache
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean

class OgcCredentialInterceptorTest {

    @get:Rule val temp = TemporaryFolder()

    @Test
    fun anonymousRedirectCannotPopulateAuthenticatedCache() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 10_000 }
        val port = server.localPort
        val requests = AtomicInteger()
        val enabled = AtomicBoolean(true)
        val serve = FutureTask {
            repeat(3) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine().split(" ")[1]
                    val headers = reader.lineSequence().takeWhile { it.isNotEmpty() }.toList()
                    val body: ByteArray
                    val status: String
                    if (path == "/redirect") {
                        body = ByteArray(0)
                        status = "302 Found\r\nLocation: http://auth.example.test:$port/data"
                    } else {
                        requests.incrementAndGet()
                        body = (if (headers.any { it.startsWith("X-API-Key:", true) }) "private" else "public").toByteArray()
                        status = "200 OK"
                    }
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 $status\r\nCache-Control: max-age=600\r\nConnection: close\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                    out.write(body)
                    out.flush()
                }
            }
        }
        Thread(serve).apply { isDaemon = true; start() }
        val provider = object : OgcCredentialProvider {
            override fun apply(request: Request.Builder, url: HttpUrl) {
                if (enabled.get() && url.host == "auth.example.test") request.header("X-API-Key", "fixture")
            }
        }
        val cache = Cache(temp.newFolder(), 1_000_000)
        val client = OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getByName("127.0.0.1"))
            })
            .cache(cache)
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(provider))
            .addNetworkInterceptor(OgcCredentialInterceptor(provider))
            .build()
        try {
            val redirect = Request.Builder().url("http://public.example.test:$port/redirect").build()
            assertThrows(ProtocolException::class.java) { client.newCall(redirect).execute().close() }
            assertEquals(0, requests.get())
            val direct = Request.Builder().url("http://auth.example.test:$port/data").build()
            client.newCall(direct).execute().use { assertEquals("private", it.body!!.string()) }
            enabled.set(false)
            client.newCall(direct).execute().use {
                assertEquals("public", it.body!!.string())
                assertEquals(null, it.cacheResponse)
            }
            assertEquals(2, requests.get())
            serve.get()
        } finally {
            cache.close()
            client.connectionPool.evictAll()
            server.close()
        }
    }

    @Test
    fun identifyRequestsDisableCacheWithoutCredentials() {
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(OgcCredentialInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                assertTrue(chain.request().cacheControl.noStore)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").header("Cache-Control", "public, max-age=600")
                    .body("ok".toResponseBody()).build()
            }).build()
        client.newCall(Request.Builder().url("https://public.example.test/position?coords=POINT(1%202)").build())
            .execute().use { assertTrue(it.cacheControl.noStore) }
    }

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

    @Test
    fun credentialApplicationInterceptorMarksRequestNoStoreBeforeCacheLookup() {
        val seenCacheControl = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                seenCacheControl.set(chain.request().header("Cache-Control") == "no-store")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType())).build()
            }).build()

        client.newCall(Request.Builder().url("https://auth.example.test/tiles/1/2/3.png").build())
            .execute().close()
        assertTrue(seenCacheControl.get())
    }

    @Test(expected = ProtocolException::class)
    fun preappliedCustomCredentialStillBlocksCrossOriginRedirect() {
        val provider = object : OgcCredentialProvider {
            override fun apply(request: Request.Builder, url: HttpUrl) {
                request.header("X-Provider-Session", "test-session")
            }
        }
        // Keep the synthetic redirect before connection setup so this test never resolves DNS.
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(provider))
            .addInterceptor(OgcCredentialInterceptor(provider))
            .addInterceptor(Interceptor { chain ->
                assertEquals("test-session", chain.request().header("X-Provider-Session"))
                assertTrue(chain.request().cacheControl.noStore)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(302).message("Found").header("Location", "https://evil.example.test/tile")
                    .body("".toResponseBody("text/plain".toMediaType())).build()
            }).build()
        client.newCall(Request.Builder().url("https://auth.example.test/tiles/1/2/3.png").build())
            .execute().close()
    }

    @Test(expected = ProtocolException::class)
    fun callerSuppliedApiKeyStillBlocksCrossOriginRedirect() {
        buildClient("https://evil.example.test/steal").newCall(
            Request.Builder().url("https://public.example.test/collections")
                .header("X-API-Key", "caller-secret").build()
        ).execute().close()
    }

    @Test
    fun ordinaryCallerHeaderDoesNotTriggerCredentialRedirectBlock() {
        buildClient("https://other.example.test/public").newCall(
            Request.Builder().url("https://public.example.test/collections")
                .header("X-Client-Flavor", "field").build()
        ).execute().use { assertEquals(302, it.code) }
    }

    @Test
    fun callerSuppliedApiKeyIsMarkedNoStoreBeforeCacheLookup() {
        val seen = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(authProvider))
            .addInterceptor(Interceptor { chain ->
                seen.set(chain.request().header("Cache-Control") == "no-store")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType())).build()
            }).build()
        client.newCall(Request.Builder().url("https://public.example.test/resource")
            .header("X-API-Key", "caller-secret").build()).execute().close()
        assertTrue(seen.get())
    }
}
