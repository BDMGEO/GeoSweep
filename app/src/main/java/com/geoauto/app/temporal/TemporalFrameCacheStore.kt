package com.geoauto.app.temporal

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Persistent index of recently verified temporal raster frame timestamps so app reopen can
 * skip redundant preloads for frames still retained in the backing HTTP disk cache.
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
 * `"$layerId|$tileUrlTemplate"` key with atomic sibling-tmp persistence and 6-hour pruning.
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
        if (!normalized.isBefore(cutoff)) {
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
        while (keys.hasNext()) {
            val key = keys.next()
            val array = parsed.optJSONArray(key) ?: continue
            val valid = ArrayList<Long>(array.length())
            for (i in 0 until array.length()) {
                val epochSec = array.optLong(i, Long.MIN_VALUE)
                if (epochSec == Long.MIN_VALUE) continue
                if (Instant.ofEpochSecond(epochSec).isBefore(cutoff)) {
                    pruned += 1
                } else {
                    valid.add(epochSec)
                }
            }
            val deduped = valid.distinct().sorted().takeLast(MAX_TIMESTAMPS_PER_KEY)
            if (deduped.isNotEmpty()) {
                result[key] = deduped
            } else if (array.length() > 0) {
                pruned += 0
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
        tmpFile.writeText(json, Charsets.UTF_8)
        if (!tmpFile.renameTo(indexFile)) {
            if (indexFile.exists()) {
                indexFile.delete()
            }
            if (!tmpFile.renameTo(indexFile)) {
                indexFile.writeText(json, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    private fun siblingTempFile(): File = File(indexFile.parentFile, "${indexFile.name}.tmp")

    private fun entryKey(layerId: String, tileUrlTemplate: String): String =
        "$layerId|$tileUrlTemplate"

    private companion object {
        const val MAX_TIMESTAMPS_PER_KEY = 256
        const val MAX_KEYS = 16
        private val FILE_LOCKS = java.util.concurrent.ConcurrentHashMap<String, Any>()

        fun lockFor(file: File): Any {
            val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            return FILE_LOCKS.computeIfAbsent(key) { Any() }
        }
    }
}
