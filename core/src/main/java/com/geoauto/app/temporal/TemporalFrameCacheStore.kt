package com.geoauto.app.temporal

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.logging.Logger

/**
 * Persistent history of successful temporal raster endpoint probes. A recorded timestamp
 * does not establish viewport tile availability or complete cache coverage.
 */
interface TemporalFrameCacheIndex {
    fun loadValidTimestamps(
        layerId: String,
        tileUrlTemplate: String,
        now: Instant = Instant.now()
    ): Set<Instant>

    fun recordAvailable(
        layerId: String,
        tileUrlTemplate: String,
        timestamp: Instant,
        now: Instant = Instant.now()
    )

    fun pruneExpired(now: Instant = Instant.now()): Int

    fun cachedFrameCount(now: Instant = Instant.now()): Int

    fun clear()
}

/**
 * File-backed [TemporalFrameCacheIndex] storing sorted unique epoch-second lists per
 * `"$layerId|<sha256(tileUrlTemplate)>"` key with atomic sibling-tmp persistence and 6-hour pruning.
 */
class FileTemporalFrameCacheIndex(
    private val indexFile: File,
    private val window: Duration = Duration.ofHours(6),
    private val hasBackingCache: () -> Boolean = { true }
) : TemporalFrameCacheIndex {
    private val lock: Any = lockFor(indexFile)
    private var cachedMap: MutableMap<String, List<Long>>? = null
    private var cachedLastModified: Long = Long.MIN_VALUE
    private var cachedLength: Long = -1L
    private val entryKeyCache = HashMap<Pair<String, String>, String>()

    override fun loadValidTimestamps(
        layerId: String,
        tileUrlTemplate: String,
        now: Instant
    ): Set<Instant> = synchronized(lock) {
        if (!hasBackingCache()) {
            clearLocked()
            return emptySet()
        }
        val (map, prunedCount) = readAndPruneLocked(now)
        if (prunedCount > 0) {
            writeMapLocked(map)
        }
        val key = entryKey(layerId, tileUrlTemplate)
        map[key]?.mapTo(LinkedHashSet()) { Instant.ofEpochSecond(it) }.orEmpty()
    }

    override fun recordAvailable(
        layerId: String,
        tileUrlTemplate: String,
        timestamp: Instant,
        now: Instant
    ) = synchronized(lock) {
        val cutoff = now.minus(window)
        val (map, prunedCount) = readAndPruneLocked(now)
        val normalized = Instant.ofEpochSecond(timestamp.epochSecond)
        var modified = prunedCount > 0
        if (!normalized.isBefore(cutoff) && !normalized.isAfter(now)) {
            val key = entryKey(layerId, tileUrlTemplate)
            val existing = map[key].orEmpty()
            if (normalized.epochSecond !in existing) {
                val updated = (existing + normalized.epochSecond)
                    .distinct()
                    .sorted()
                    .takeLast(MAX_TIMESTAMPS_PER_KEY)
                map[key] = updated
                enforceMaxKeysLocked(map, protectedKey = key)
                modified = true
            }
        }
        if (modified) {
            writeMapLocked(map)
        }
    }

    override fun pruneExpired(now: Instant): Int = synchronized(lock) {
        val (map, prunedCount) = readAndPruneLocked(now)
        if (prunedCount > 0) {
            writeMapLocked(map)
        }
        prunedCount
    }

    override fun cachedFrameCount(now: Instant): Int = synchronized(lock) {
        if (!hasBackingCache()) {
            clearLocked()
            return 0
        }
        val (map, prunedCount) = readAndPruneLocked(now)
        if (prunedCount > 0) {
            writeMapLocked(map)
        }
        map.values.sumOf { it.size }
    }

    override fun clear() = synchronized(lock) {
        clearLocked()
    }

    private fun clearLocked() {
        cachedMap = null
        cachedLastModified = Long.MIN_VALUE
        cachedLength = -1L
        runCatching { indexFile.delete() }
        runCatching { siblingTempFile().delete() }
    }

    private fun readAndPruneLocked(now: Instant): Pair<MutableMap<String, List<Long>>, Int> {
        if (!indexFile.isFile) {
            cachedMap = null
            cachedLastModified = Long.MIN_VALUE
            cachedLength = -1L
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val currentLength = indexFile.length()
        if (currentLength > MAX_INDEX_FILE_BYTES) {
            clearLocked()
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val currentLastModified = indexFile.lastModified()
        val cutoff = now.minus(window)
        val cached = cachedMap
        if (cached != null && currentLastModified == cachedLastModified && currentLength == cachedLength) {
            val pruned = pruneInPlaceLocked(cached, cutoff, now)
            return cached to pruned
        }
        val raw = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrNull()
        if (raw.isNullOrBlank()) {
            cachedMap = null
            cachedLastModified = Long.MIN_VALUE
            cachedLength = -1L
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val result = LinkedHashMap<String, List<Long>>()
        var pruned = 0
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        if (parsed == null) {
            clearLocked()
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val keys = parsed.keys()
        var parsedKeyCount = 0
        while (keys.hasNext() && parsedKeyCount < MAX_PARSED_KEYS) {
            parsedKeyCount++
            val key = keys.next()
            val array = parsed.optJSONArray(key) ?: continue
            val entryLimit = minOf(array.length(), MAX_TIMESTAMPS_PER_KEY)
            val valid = ArrayList<Long>(entryLimit)
            for (i in 0 until entryLimit) {
                val epochSec = array.optLong(i, Long.MIN_VALUE)
                if (epochSec == Long.MIN_VALUE) {
                    pruned += 1
                    continue
                }
                val candidate = Instant.ofEpochSecond(epochSec)
                if (candidate.isBefore(cutoff) || candidate.isAfter(now)) {
                    pruned += 1
                } else {
                    valid.add(epochSec)
                }
            }
            val deduped = valid.distinct().sorted().takeLast(MAX_TIMESTAMPS_PER_KEY)
            if (deduped.isNotEmpty()) {
                result[key] = deduped
            } else if (array.length() > 0 && pruned == 0) {
                pruned += array.length()
            }
        }
        enforceMaxKeysLocked(result, protectedKey = null)
        cachedMap = result
        cachedLastModified = currentLastModified
        cachedLength = currentLength
        return result to pruned
    }

    private fun pruneInPlaceLocked(
        map: MutableMap<String, List<Long>>,
        cutoff: Instant,
        now: Instant
    ): Int {
        val cutoffSec = cutoff.epochSecond
        val nowSec = now.epochSecond
        var pruned = 0
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val list = entry.value
            val needsPrune = list.any { it < cutoffSec || it > nowSec }
            if (needsPrune) {
                val kept = list.filter { it in cutoffSec..nowSec }
                pruned += list.size - kept.size
                if (kept.isEmpty()) {
                    iterator.remove()
                } else {
                    entry.setValue(kept)
                }
            }
        }
        return pruned
    }

    private fun enforceMaxKeysLocked(
        map: MutableMap<String, List<Long>>,
        protectedKey: String?
    ) {
        while (map.size > MAX_KEYS) {
            val victim = map.entries
                .asSequence()
                .filter { it.key != protectedKey }
                .minByOrNull { it.value.lastOrNull() ?: Long.MIN_VALUE }
                ?.key
                ?: break
            map.remove(victim)
        }
    }

    private fun writeMapLocked(map: Map<String, List<Long>>) {
        if (map.isEmpty()) {
            clearLocked()
            return
        }
        val root = JSONObject()
        for ((key, epochs) in map) {
            val array = JSONArray()
            epochs.forEach { array.put(it) }
            root.put(key, array)
        }
        val json = root.toString()
        val parent = indexFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = siblingTempFile()
        runCatching {
            tmpFile.writeText(json, Charsets.UTF_8)
            try {
                Files.move(
                    tmpFile.toPath(),
                    indexFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpFile.toPath(),
                    indexFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            updateCacheSnapshotLocked(map)
        }.onFailure {
            LOGGER.warning("Temporal frame cache atomic write failed; discarding temp file")
            cachedMap = null
            runCatching { tmpFile.delete() }
        }
    }

    private fun updateCacheSnapshotLocked(map: Map<String, List<Long>>) {
        val snapshot = if (map is LinkedHashMap<String, List<Long>>) {
            map
        } else {
            LinkedHashMap(map)
        }
        cachedMap = snapshot
        cachedLastModified = indexFile.lastModified()
        cachedLength = indexFile.length()
    }

    private fun siblingTempFile(): File = File(indexFile.parentFile, "${indexFile.name}.tmp")

    private fun entryKey(layerId: String, tileUrlTemplate: String): String {
        val cacheKey = layerId to tileUrlTemplate
        entryKeyCache[cacheKey]?.let { return it }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(tileUrlTemplate.encodeToByteArray())
        val computed = "$layerId|${digest.toLowerHex()}"
        if (entryKeyCache.size >= MAX_ENTRY_KEY_CACHE) {
            entryKeyCache.clear()
        }
        entryKeyCache[cacheKey] = computed
        return computed
    }

    private fun ByteArray.toLowerHex(): String {
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    private companion object {
        const val MAX_INDEX_FILE_BYTES = 256L * 1024L
        const val MAX_TIMESTAMPS_PER_KEY = 256
        const val MAX_KEYS = 16
        const val MAX_PARSED_KEYS = 64
        const val MAX_ENTRY_KEY_CACHE = 64
        val HEX_CHARS = "0123456789abcdef".toCharArray()
        private val LOGGER: Logger = Logger.getLogger(FileTemporalFrameCacheIndex::class.java.name)
        private val FILE_LOCKS = java.util.concurrent.ConcurrentHashMap<String, Any>()

        fun lockFor(file: File): Any {
            val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            return FILE_LOCKS.computeIfAbsent(key) { Any() }
        }
    }
}
