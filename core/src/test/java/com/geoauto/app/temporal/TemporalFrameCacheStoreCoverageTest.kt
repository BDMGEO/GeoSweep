package com.geoauto.app.temporal

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

class TemporalFrameCacheStoreCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun interfaceDefaultNowArgumentsAndClearWorkThroughTemporalFrameCacheIndex() {
        val indexFile = File(tempFolder.newFolder("iface_defaults"), "index.json")
        val index: TemporalFrameCacheIndex = FileTemporalFrameCacheIndex(indexFile)
        val url = "https://example.test/tiles/{z}/{y}/{x}"
        val recent = Instant.now().minusSeconds(30)

        index.recordAvailable("radar", url, recent)
        val expected = setOf(Instant.ofEpochSecond(recent.epochSecond))
        assertEquals(expected, index.loadValidTimestamps("radar", url))
        assertEquals(1, index.cachedFrameCount())
        assertEquals(0, index.pruneExpired())
        assertTrue(indexFile.isFile)

        index.clear()
        assertFalse(indexFile.exists())
        assertEquals(0, index.cachedFrameCount())
    }

    @Test
    fun loadValidTimestampsRecordAvailableAndCachedFrameCountPersistPrunedEntries() {
        val indexFile = File(tempFolder.newFolder("prune_persist"), "index.json")
        val url = "https://example.test/radar/{z}/{y}/{x}"
        val cache = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        val t0 = Instant.parse("2026-12-05T12:00:00Z")
        val tOld = t0.minus(Duration.ofHours(5))
        val tMid = t0.minus(Duration.ofHours(2))
        val tNew = t0.minus(Duration.ofMinutes(15))

        cache.recordAvailable("radar", url, tOld, t0)
        cache.recordAvailable("radar", url, tMid, t0)
        cache.recordAvailable("radar", url, tNew, t0)

        // loadValidTimestamps prunes tOld and persists remaining timestamps
        val t1 = t0.plus(Duration.ofHours(2))
        assertEquals(setOf(tMid, tNew), cache.loadValidTimestamps("radar", url, t1))
        val afterLoadFresh = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        assertEquals(setOf(tMid, tNew), afterLoadFresh.loadValidTimestamps("radar", url, t0))

        // cachedFrameCount prunes tMid and persists remaining timestamp
        val t2 = t0.plus(Duration.ofHours(5))
        assertEquals(1, cache.cachedFrameCount(t2))
        val afterCountFresh = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        assertEquals(setOf(tNew), afterCountFresh.loadValidTimestamps("radar", url, t0))

        // recordAvailable with an expired timestamp still persists pruning of tNew and removes empty file
        val t3 = t0.plus(Duration.ofHours(7))
        cache.recordAvailable("radar", url, tOld, t3)
        assertFalse(indexFile.exists())

        // clear deletes both persisted file and sibling temp file
        cache.recordAvailable("radar", url, tNew, t0)
        assertTrue(indexFile.isFile)
        cache.clear()
        assertFalse(indexFile.exists())
    }

    @Test
    fun inMemoryCacheInvalidatesOnLengthOrTimestampChangeAndPrunesFutureEntries() {
        val indexFile = File(tempFolder.newFolder("cache_invalidation"), "index.json")
        val url = "https://example.test/layer/{z}/{y}/{x}"
        val cache = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val t1 = now.minus(Duration.ofHours(1))
        val t2 = now

        cache.recordAvailable("radar", url, t1, now)
        cache.recordAvailable("radar", url, t2, now)

        // Same lastModified, different file length -> invalidates cached snapshot and reloads disk
        val savedMtime = indexFile.lastModified()
        val shorterJson = JSONObject()
            .put(entryKey("radar", url), JSONArray().put(t1.epochSecond))
            .toString()
        assertTrue(shorterJson.toByteArray(Charsets.UTF_8).size.toLong() != indexFile.length())
        indexFile.writeText(shorterJson, Charsets.UTF_8)
        indexFile.setLastModified(savedMtime)
        assertEquals(savedMtime, indexFile.lastModified())
        assertEquals(setOf(t1), cache.loadValidTimestamps("radar", url, now))

        // Different lastModified, identical file length -> invalidates cached snapshot and reloads disk
        val currentMtime = indexFile.lastModified()
        val currentLen = indexFile.length()
        val sameLengthOtherLayerJson = JSONObject()
            .put(entryKey("other", url), JSONArray().put(t1.epochSecond))
            .toString()
        assertEquals(currentLen, sameLengthOtherLayerJson.toByteArray(Charsets.UTF_8).size.toLong())
        indexFile.writeText(sameLengthOtherLayerJson, Charsets.UTF_8)
        indexFile.setLastModified(currentMtime + 5_000L)
        assertTrue(cache.loadValidTimestamps("radar", url, now).isEmpty())
        assertEquals(setOf(t1), cache.loadValidTimestamps("other", url, now))

        // Record a timestamp at `now`, then prune with an earlier `now` while snapshot is warm in memory
        cache.recordAvailable("other", url, t2, now)
        assertEquals(1, cache.pruneExpired(now.minusSeconds(120)))
        assertEquals(setOf(t1), cache.loadValidTimestamps("other", url, now))
    }

    @Test
    fun diskReadHandlesExpiredTimestampsEmptyArraysEmptyFileAndReadErrors() {
        val dir = tempFolder.newFolder("disk_read")
        val url = "https://example.test/disk/{z}/{y}/{x}"
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val expired = now.minus(Duration.ofHours(7)).epochSecond
        val valid = now.minus(Duration.ofMinutes(10)).epochSecond

        // Empty (0-byte) file returns empty without failing
        val emptyFile = File(dir, "empty.json").apply { writeText("", Charsets.UTF_8) }
        val emptyCache = FileTemporalFrameCacheIndex(emptyFile, Duration.ofHours(6))
        assertTrue(emptyCache.loadValidTimestamps("radar", url, now).isEmpty())

        // Disk file with expired timestamp (< cutoff) and empty JSONArray ([])
        val mixedFile = File(dir, "mixed.json")
        mixedFile.writeText(
            JSONObject()
                .put("emptyArray", JSONArray())
                .put(entryKey("radar", url), JSONArray().put(expired).put(valid))
                .toString(),
            Charsets.UTF_8
        )
        val mixedCache = FileTemporalFrameCacheIndex(mixedFile, Duration.ofHours(6))
        assertEquals(1, mixedCache.pruneExpired(now))
        assertEquals(setOf(Instant.ofEpochSecond(valid)), mixedCache.loadValidTimestamps("radar", url, now))

        // Windows mandatory file lock causes readText() failure -> runCatching returns null -> emptySet
        val lockedFile = tempFolder.newFile("locked-index.json")
        lockedFile.writeText(
            JSONObject().put(entryKey("radar", url), JSONArray().put(valid)).toString(),
            Charsets.UTF_8
        )
        RandomAccessFile(lockedFile, "rw").use { raf ->
            raf.channel.lock().use {
                val lockedCache = FileTemporalFrameCacheIndex(lockedFile, Duration.ofHours(6))
                assertTrue(lockedCache.loadValidTimestamps("radar", url, now).isEmpty())
            }
        }

        // POSIX unreadable file causes readText() failure -> runCatching returns null -> emptySet
        val unreadableFile = tempFolder.newFile("unreadable-index.json")
        unreadableFile.writeText(
            JSONObject().put("unmatched", JSONArray().put(valid)).toString(),
            Charsets.UTF_8
        )
        try {
            unreadableFile.setReadable(false)
            val unreadableCache = FileTemporalFrameCacheIndex(unreadableFile, Duration.ofHours(6))
            assertTrue(unreadableCache.loadValidTimestamps("radar", url, now).isEmpty())
        } finally {
            unreadableFile.setReadable(true)
        }
    }

    @Test
    fun writeFailureNullParentFileAndCanonicalPathFallbackAreHandled() {
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val url = "https://example.test/write/{z}/{y}/{x}"

        // Non-empty directory at indexFile path forces Files.move failure -> .onFailure cleans tmpFile
        val failParent = tempFolder.newFolder("write_fail")
        val dirAsIndex = File(failParent, "index.json").apply { mkdirs() }
        File(dirAsIndex, "keep.txt").writeText("blocker", Charsets.UTF_8)
        val failCache = FileTemporalFrameCacheIndex(dirAsIndex)
        failCache.recordAvailable("radar", url, now, now)
        assertFalse(File(failParent, "index.json.tmp").exists())
        assertTrue(dirAsIndex.isDirectory)

        // Relative filename with parentFile == null exercises null-parent branch in writeMapLocked
        val relativeIndex = File("geosweep-null-parent-${System.nanoTime()}.json")
        val relativeCache = FileTemporalFrameCacheIndex(relativeIndex)
        try {
            relativeCache.recordAvailable("radar", url, now, now)
            assertEquals(1, relativeCache.cachedFrameCount(now))
            assertTrue(relativeIndex.isFile)
        } finally {
            relativeCache.clear()
            relativeIndex.delete()
            File("${relativeIndex.name}.tmp").delete()
        }

        // File whose getCanonicalPath() throws IOException falls back to absolutePath in lockFor
        val target = File(tempFolder.newFolder("canon_fail"), "index.json")
        val uncanonicalFile = object : File(target.absolutePath) {
            override fun getCanonicalPath(): String = throw IOException("forced canonical failure")
        }
        val canonCache = FileTemporalFrameCacheIndex(uncanonicalFile)
        canonCache.recordAvailable("radar", url, now, now)
        assertEquals(setOf(now), canonCache.loadValidTimestamps("radar", url, now))
    }

    @Test
    fun snapshotConversionAndEnforceMaxKeysDefensiveBranches() {
        val indexFile = File(tempFolder.newFolder("reflection_branches"), "index.json")
        val url = "https://example.test/reflect/{z}/{y}/{x}"
        val cache = FileTemporalFrameCacheIndex(indexFile, Duration.ofHours(6))
        val now = Instant.parse("2026-12-05T18:00:00Z")
        val t1 = now.minusSeconds(60)
        val t2 = now

        cache.recordAvailable("radar", url, t1, now)

        // Replace cachedMap with a non-LinkedHashMap HashMap so updateCacheSnapshotLocked copies it
        val cachedMapField = FileTemporalFrameCacheIndex::class.java.getDeclaredField("cachedMap").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val existingMap = cachedMapField.get(cache) as Map<String, List<Long>>
        cachedMapField.set(cache, HashMap(existingMap))

        cache.recordAvailable("radar", url, t2, now)
        assertTrue(cachedMapField.get(cache) is LinkedHashMap<*, *>)
        assertEquals(setOf(t1, t2), cache.loadValidTimestamps("radar", url, now))

        // Exercise enforceMaxKeysLocked with an empty-list entry (lastOrNull() ?: Long.MIN_VALUE)
        // and with a map whose size > MAX_KEYS but entries is empty (?: break)
        val enforceMethod = FileTemporalFrameCacheIndex::class.java.getDeclaredMethod(
            "enforceMaxKeysLocked",
            MutableMap::class.java,
            String::class.java
        ).apply {
            isAccessible = true
        }

        val mapWithEmptyVictim = LinkedHashMap<String, List<Long>>().apply {
            put("empty-victim", emptyList())
            repeat(16) { idx ->
                put("key-$idx", listOf(now.minusSeconds(idx.toLong()).epochSecond))
            }
        }
        enforceMethod.invoke(cache, mapWithEmptyVictim, null)
        assertEquals(16, mapWithEmptyVictim.size)
        assertFalse(mapWithEmptyVictim.containsKey("empty-victim"))

        val oversizedEmptyEntriesMap = object : AbstractMutableMap<String, List<Long>>() {
            override val size: Int get() = 17
            override val entries: MutableSet<MutableMap.MutableEntry<String, List<Long>>> = LinkedHashSet()
            override fun put(key: String, value: List<Long>): List<Long>? = null
        }
        enforceMethod.invoke(cache, oversizedEmptyEntriesMap, null)
    }

    private fun entryKey(layerId: String, tileUrlTemplate: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(tileUrlTemplate.encodeToByteArray())
        return "$layerId|${digest.joinToString("") { "%02x".format(it) }}"
    }
}
