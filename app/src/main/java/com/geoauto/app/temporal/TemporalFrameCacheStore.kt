package com.geoauto.app.temporal

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
        runCatching { indexFile.delete() }
        runCatching { siblingTempFile().delete() }
    }

    private fun readAndPruneLocked(now: Instant): Pair<MutableMap<String, List<Long>>, Int> {
        if (!indexFile.isFile) {
            return LinkedHashMap<String, List<Long>>() to 0
        }
        if (indexFile.length() > MAX_INDEX_FILE_BYTES) {
            clearLocked()
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val raw = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrNull()
        if (raw.isNullOrBlank()) {
            return LinkedHashMap<String, List<Long>>() to 0
        }
        val cutoff = now.minus(window)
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
        return result to pruned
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
            if (!tmpFile.renameTo(indexFile)) {
                LOGGER.warning("Temporal frame cache temp rename failed; retrying after removing existing index")
                if (indexFile.exists()) {
                    indexFile.delete()
                }
                if (!tmpFile.renameTo(indexFile)) {
                    LOGGER.warning("Temporal frame cache atomic rename failed; discarding temp file")
                    // Do not fall back to non-atomic direct writes; discard temp file gracefully.
                    tmpFile.delete()
                }
            }
        }.onFailure {
            runCatching { tmpFile.delete() }
        }
    }

    private fun siblingTempFile(): File = File(indexFile.parentFile, "${indexFile.name}.tmp")

    private fun entryKey(layerId: String, tileUrlTemplate: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(tileUrlTemplate.toByteArray(Charsets.UTF_8))
        val templateHash = digest.joinToString("") { "%02x".format(it) }
        return "$layerId|$templateHash"
    }

    private companion object {
        const val MAX_INDEX_FILE_BYTES = 256L * 1024L
        const val MAX_TIMESTAMPS_PER_KEY = 256
        const val MAX_KEYS = 16
        const val MAX_PARSED_KEYS = 64
        private val LOGGER: Logger = Logger.getLogger(FileTemporalFrameCacheIndex::class.java.name)
        private val FILE_LOCKS = java.util.concurrent.ConcurrentHashMap<String, Any>()

        fun lockFor(file: File): Any {
            val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            return FILE_LOCKS.computeIfAbsent(key) { Any() }
        }
    }
}
