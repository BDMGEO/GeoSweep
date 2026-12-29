package com.geoauto.app.offline

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/** MapLibre's Android request parser accepts HTTP(S), not app-private file: URLs. */
internal object OfflineStyleFileServer {
    private val logger = java.util.logging.Logger.getLogger("OfflineStyleFileServer")
    const val PORT = 8765
    internal const val MAX_REQUEST_LINE_BYTES = 2048
    internal const val MAX_HEADER_LINE_BYTES = 2048
    internal const val MAX_HEADER_LINES = 32
    internal const val MAX_STYLE_FILE_BYTES = 5 * 1024 * 1024L
    internal const val MAX_CONCURRENT_CLIENTS = 2
    internal const val MAX_QUEUED_CLIENTS = 8
    private val clientLock = Any()
    @Volatile private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile private var clientExecutor: java.util.concurrent.ThreadPoolExecutor? = null
    private val activeClients = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile var lastStartError: String? = null
        private set

    val isRunning: Boolean get() = server?.isClosed == false
    val localPort: Int get() = server?.takeIf { !it.isClosed }?.localPort ?: -1
    val activePort: Int get() = localPort.takeIf { it > 0 } ?: PORT
    val activeClientCount: Int get() = synchronized(clientLock) { activeClients.size }

    @Synchronized fun stop() {
        synchronized(clientLock) {
            val active = server
            server = null
            active?.let { runCatching { it.close() } }
            clientExecutor?.shutdownNow()
            clientExecutor = null
            activeClients.forEach { runCatching { it.close() } }
            activeClients.clear()
        }
        // Wait for the closed listener's pending accept to unwind before rebinding.
        acceptThread?.join()
        acceptThread = null
    }

    @Synchronized fun start(directory: File, legacyDirectory: File? = null, port: Int = PORT): Boolean {
        if (server?.isClosed == false) return true
        stop()
        val socket = try {
            bindLoopbackSocket(port)
        } catch (error: Exception) {
            if (port != PORT) {
                lastStartError = "Offline style server could not bind 127.0.0.1:$port; saved regions remain available for management."
                logger.log(java.util.logging.Level.WARNING, lastStartError, error)
                return false
            }
            try {
                logger.warning("Offline style server port $PORT unavailable; falling back to ephemeral loopback port.")
                bindLoopbackSocket(0)
            } catch (fallbackError: Exception) {
                lastStartError = "Offline style server could not bind 127.0.0.1:$port or fallback port; saved regions remain available for management."
                logger.log(java.util.logging.Level.WARNING, lastStartError, fallbackError)
                return false
            }
        }
        val maxTotalClients = MAX_CONCURRENT_CLIENTS + MAX_QUEUED_CLIENTS
        val executor = java.util.concurrent.ThreadPoolExecutor(
            MAX_CONCURRENT_CLIENTS,
            MAX_CONCURRENT_CLIENTS,
            0L,
            java.util.concurrent.TimeUnit.MILLISECONDS,
            java.util.concurrent.ArrayBlockingQueue(maxTotalClients),
            { runnable -> Thread(runnable, "offline-style-client").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        )
        server = socket
        clientExecutor = executor
        lastStartError = null
        acceptThread = Thread({
            try {
                while (true) {
                    val client = socket.accept()
                    synchronized(clientLock) {
                        if (server !== socket || socket.isClosed || activeClients.size >= maxTotalClients) {
                            runCatching { client.close() }
                        } else {
                            activeClients.add(client)
                            try {
                                executor.execute { serveClient(client, directory, legacyDirectory) }
                            } catch (_: java.util.concurrent.RejectedExecutionException) {
                                activeClients.remove(client)
                                runCatching { client.close() }
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                if (!socket.isClosed) {
                    logger.severe("Loopback style server stopped (${error.javaClass.simpleName})")
                }
            } finally {
                synchronized(clientLock) {
                    if (server === socket) {
                        runCatching { socket.close() }
                        server = null
                        clientExecutor = null
                        executor.shutdownNow()
                        activeClients.forEach { runCatching { it.close() } }
                        activeClients.clear()
                    }
                }
            }
        }, "offline-style-http").apply { isDaemon = true }
        acceptThread?.start()
        return true
    }

    private fun serveClient(client: Socket, directory: File, legacyDirectory: File?) {
        try {
            client.use {
                val parsedRequest = readBoundedHttpRequest(it)
                val output = it.getOutputStream()
                if (parsedRequest == null) {
                    logger.warning("Rejected malformed or oversized style request")
                    output.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    return
                }
                val (method, rawTarget) = parsedRequest
                val fileName = rawTarget
                    .substringBefore('?')
                    .substringAfterLast('/')
                    .let { requested ->
                        runCatching { URLDecoder.decode(requested, Charsets.UTF_8.name()) }.getOrNull()
                    }
                val validName = fileName?.takeIf { it.matches(Regex("[a-fA-F0-9-]+\\.json")) }
                val file = validName?.let { name ->
                    listOfNotNull(directory, legacyDirectory)
                        .asSequence()
                        .map { dir -> File(dir, name) to dir }
                        .firstOrNull { (candidate, dir) ->
                            runCatching {
                                candidate.isFile && candidate.canonicalFile.parentFile == dir.canonicalFile
                            }.getOrDefault(false)
                        }
                        ?.first
                }
                val bytes = file
                    ?.takeIf { it.length() in 0L..MAX_STYLE_FILE_BYTES }
                    ?.readBytes()
                if (bytes == null) {
                    logger.warning("Style request was not found or exceeded size limit")
                } else {
                    logger.fine("Served offline style (${bytes.size} bytes)")
                }
                val isOk = method == "GET" && bytes != null
                val status = when {
                    method != "GET" -> "405 Method Not Allowed"
                    isOk -> "200 OK"
                    else -> "404 Not Found"
                }
                val body = if (isOk) bytes else ByteArray(0)
                output.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.write(body)
                output.flush()
            }
        } catch (error: Exception) {
            logger.warning("Ignoring failed style client request (${error.javaClass.simpleName})")
        } finally {
            activeClients.remove(client)
        }
    }

    internal fun readBoundedHttpRequest(input: InputStream): Pair<String, String>? {
        val requestLine = readBoundedLine(input, MAX_REQUEST_LINE_BYTES) ?: return null
        if (requestLine.isEmpty()) return null
        var headerCount = 0
        while (true) {
            val headerLine = readBoundedLine(input, MAX_HEADER_LINE_BYTES) ?: return null
            if (headerLine.isEmpty()) break
            headerCount++
            if (headerCount > MAX_HEADER_LINES) return null
        }
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        return parts[0] to parts[1]
    }

    private fun bindLoopbackSocket(port: Int): ServerSocket =
        ServerSocket().apply {
            try {
                // Permit restart while closed HTTP connections are still in TIME_WAIT.
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 16)
            } catch (error: Exception) {
                runCatching { close() }
                throw error
            }
        }

    private fun readBoundedHttpRequest(client: Socket): Pair<String, String>? {
        val rawInput = client.getInputStream()
        val deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(CLIENT_READ_TIMEOUT_MS.toLong())
        val deadlineInput = object : InputStream() {
            private fun updateTimeout() {
                val remainingNanos = deadlineNanos - System.nanoTime()
                if (remainingNanos <= 0L) throw SocketTimeoutException("Offline style request timed out.")
                client.soTimeout = java.util.concurrent.TimeUnit.NANOSECONDS
                    .toMillis(remainingNanos)
                    .coerceIn(1L, Int.MAX_VALUE.toLong())
                    .toInt()
            }

            override fun read(): Int {
                updateTimeout()
                return rawInput.read()
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                updateTimeout()
                return rawInput.read(b, off, len)
            }
        }
        return readBoundedHttpRequest(BufferedInputStream(deadlineInput))
    }

    private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
        val buffer = ByteArrayOutputStream(minOf(256, maxBytes))
        var count = 0
        while (true) {
            val next = input.read()
            if (next == -1) {
                return if (count == 0) null else String(buffer.toByteArray(), Charsets.US_ASCII)
            }
            if (next == '\n'.code) {
                return String(buffer.toByteArray(), Charsets.US_ASCII).removeSuffix("\r")
            }
            count++
            if (count > maxBytes) {
                return null
            }
            buffer.write(next)
        }
    }

    private const val CLIENT_READ_TIMEOUT_MS = 5_000
}

/**
 * Tracks a monotonic per-region control epoch so a synchronous pause/stop from
 * JobScheduler prevents an in-flight resume coroutine from reactivating the region.
 */
internal class RegionControlEpochGuard {
    private val epochs = ConcurrentHashMap<Long, Long>()

    fun currentEpoch(regionId: Long): Long = epochs[regionId] ?: 0L

    fun advance(regionId: Long): Long =
        epochs.compute(regionId) { _, current -> (current ?: 0L) + 1L } ?: 1L

    fun shouldActivate(regionId: Long, expectedEpoch: Long): Boolean =
        currentEpoch(regionId) == expectedEpoch

    fun clear() {
        epochs.clear()
    }
}
