package com.geoauto.app.networking

import com.geoauto.app.data.network.OgcCredentialProvider
import java.net.SocketTimeoutException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.ProtocolException
import java.security.KeyStore
import java.util.concurrent.FutureTask
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class AuthenticatedHttpsTest {
    @Test
    fun originCredentialIsSentOverTlsAndRedirectNeverReachesSecondOrigin() {
        // Static loopback-only unit-test fixture (CN=localhost, SAN=ip:127.0.0.1) stored under
        // app/src/test/resources so it is never packaged into production APKs.
        val store = KeyStore.getInstance("PKCS12")
        val fixtureStream = checkNotNull(
            javaClass.classLoader?.getResourceAsStream(FIXTURE_RESOURCE)
        ) { "Missing test TLS fixture: $FIXTURE_RESOURCE" }
        fixtureStream.use { store.load(it, FIXTURE_PASSWORD.toCharArray()) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, FIXTURE_PASSWORD.toCharArray())
        val trusts = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trusts.init(store)
        val tls = SSLContext.getInstance("TLS")
        tls.init(keys.keyManagers, trusts.trustManagers, null)
        fun server() = tls.serverSocketFactory.createServerSocket(
            0, 4, InetAddress.getByName("127.0.0.1")
        ).apply { soTimeout = 10000 }
        val source = server()
        val destination = server().apply { soTimeout = 250 }
        val serve = FutureTask<Unit> {
            repeat(4) {
                source.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine().split(" ")[1]
                    val headers = reader.lineSequence().takeWhile { it.isNotEmpty() }.toList()
                    val result = when {
                        headers.none { it.equals("X-Provider-Session: fixture", true) } -> "401 Unauthorized"
                        path == "/restricted" -> "403 Forbidden"
                        path == "/redirect" ->
                            "302 Found\r\nLocation: https://127.0.0.1:${destination.localPort}/"
                        else -> "200 OK"
                    }
                    socket.getOutputStream().write(
                        "HTTP/1.1 $result\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray()
                    )
                }
            }
        }
        val provider = object : OgcCredentialProvider {
            override fun apply(request: Request.Builder, url: HttpUrl) {
                if (url.port == source.localPort) request.header("X-Provider-Session", "fixture")
            }
        }
        val plain = OkHttpClient.Builder().dns(OriginDns())
            .sslSocketFactory(tls.socketFactory, trusts.trustManagers.single() as X509TrustManager)
            .build()
        val authenticated = plain.newBuilder()
            .addInterceptor(AuthenticatedRequestCacheBypassInterceptor(provider))
            .addNetworkInterceptor(SafeRedirectAndSizeInterceptor())
            .addNetworkInterceptor(OgcCredentialInterceptor(provider)).build()
        fun status(client: OkHttpClient, path: String): Int {
            val request = Request.Builder().url("https://127.0.0.1:${source.localPort}/$path").build()
            return client.newCall(request).execute().use { it.code }
        }
        try {
            Thread(serve).start()
            assertEquals(401, status(plain, "collections"))
            assertEquals(200, status(authenticated, "collections"))
            assertEquals(403, status(authenticated, "restricted"))
            assertThrows(ProtocolException::class.java) { status(authenticated, "redirect") }
            serve.get()
            assertThrows(SocketTimeoutException::class.java) { destination.accept().close() }
        } finally {
            plain.connectionPool.evictAll()
            source.close()
            destination.close()
        }
    }

    private companion object {
        const val FIXTURE_RESOURCE = "loopback-test-fixture.p12"
        // Password for the unit-test-only loopback certificate in app/src/test/resources.
        const val FIXTURE_PASSWORD = "geosweep-test-only"
    }
}
