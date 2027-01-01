package com.geoauto.app.offline

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OfflineStyleFileServerCoverageTest {

    @After
    fun tearDown() {
        OfflineStyleFileServer.stop()
    }

    @Test
    fun testCustomPortBindFailureReturnsFalseAndSetsError() {
        val dir = Files.createTempDirectory("offline_style_cov_port").toFile()
        try {
            val started = OfflineStyleFileServer.start(dir, null, port = -1)
            assertFalse(started)
            assertNotNull(OfflineStyleFileServer.lastStartError)
            assertTrue(OfflineStyleFileServer.lastStartError!!.contains("could not bind"))
        } finally {
            OfflineStyleFileServer.stop()
            dir.deleteRecursively()
        }
    }

    @Test
    fun testAcceptThreadExceptionAndStopCleanupFinally() {
        val dir = Files.createTempDirectory("offline_style_cov_stop").toFile()
        val styleFile = File(dir, "11111111-1111-1111-1111-111111111111.json")
        styleFile.writeText("""{"version":8}""")
        try {
            assertTrue(OfflineStyleFileServer.start(dir, null, port = 0))
            assertTrue(OfflineStyleFileServer.isRunning)
            val port = OfflineStyleFileServer.localPort
            assertTrue(port > 0)

            // Make a request using Socket so readBoundedHttpRequest(Socket) and deadlineInput.read(b, off, len) are exercised
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            Socket(loopback, port).use { socket ->
                socket.soTimeout = 5000
                val request = "GET /offline_styles/${styleFile.name} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
                socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val response = socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
                assertTrue(response.contains("200 OK"))
            }

            // Stop server while threads might be interacting, exercising catch (error: Exception) in acceptThread and finally cleanup
            OfflineStyleFileServer.stop()
            assertFalse(OfflineStyleFileServer.isRunning)
        } finally {
            OfflineStyleFileServer.stop()
            dir.deleteRecursively()
        }
    }
}
