package com.geoauto.app.networking

import com.geoauto.app.data.network.OgcCredentialProvider
import java.net.SocketTimeoutException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ProtocolException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.FutureTask
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class AuthenticatedHttpsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun originCredentialIsSentOverTlsAndRedirectNeverReachesSecondOrigin() {
        val storeFile = File(temp.root, "fixture.p12")
        val password = UUID.randomUUID().toString()
        val tool = if (File.separatorChar == '\\') "keytool.exe" else "keytool"
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/$tool").path,
            "-genkeypair", "-alias", "fixture", "-keyalg", "EC", "-validity", "1",
            "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1", "-storetype", "PKCS12",
            "-keystore", storeFile.path, "-storepass:env", "FIXTURE_PASSWORD"
        ).apply { environment()["FIXTURE_PASSWORD"] = password }.start()
        check(process.waitFor() == 0) { process.errorStream.bufferedReader().readText() }
        val store = KeyStore.getInstance("PKCS12")
        storeFile.inputStream().use { store.load(it, password.toCharArray()) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, password.toCharArray())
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
}
