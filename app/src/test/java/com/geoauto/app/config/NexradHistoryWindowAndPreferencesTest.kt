package com.geoauto.app.config

import android.content.SharedPreferences
import com.geoauto.app.temporal.IemRadarTimeline
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class NexradHistoryWindowAndPreferencesTest {

    @Test
    fun entriesMatchExpectedOrderLabelsDurationsAndFrameCounts() {
        assertEquals(
            listOf("-6hr", "-5hr", "-4hr", "-3hr", "-2hr", "-1hr", "-30 min"),
            NexradHistoryWindow.entries.map { it.label }
        )
        assertEquals(
            listOf(
                Duration.ofHours(6),
                Duration.ofHours(5),
                Duration.ofHours(4),
                Duration.ofHours(3),
                Duration.ofHours(2),
                Duration.ofHours(1),
                Duration.ofMinutes(30)
            ),
            NexradHistoryWindow.entries.map { it.duration }
        )

        assertEquals(NexradHistoryWindow.THIRTY_MINUTES, NexradHistoryWindow.DEFAULT)
        assertEquals(IemRadarTimeline.LIVE_WINDOW, NexradHistoryWindow.DEFAULT.duration)

        val end = Instant.parse("2026-12-05T18:00:00Z")
        assertEquals(
            listOf(72, 60, 48, 36, 24, 12, 6),
            NexradHistoryWindow.entries.map { IemRadarTimeline.range(end, it.duration).size }
        )
    }

    @Test
    fun timelineTicksAreConsistentAcrossAllSevenWindows() {
        val expectedTicks = mapOf(
            NexradHistoryWindow.SIX_HOURS to listOf("-6h", "-4h", "-2h", "Now"),
            NexradHistoryWindow.FIVE_HOURS to listOf("-5h", "-2.5h", "Now"),
            NexradHistoryWindow.FOUR_HOURS to listOf("-4h", "-2h", "Now"),
            NexradHistoryWindow.THREE_HOURS to listOf("-3h", "-2h", "-1h", "Now"),
            NexradHistoryWindow.TWO_HOURS to listOf("-2h", "-1h", "Now"),
            NexradHistoryWindow.ONE_HOUR to listOf("-1h", "-40m", "-20m", "Now"),
            NexradHistoryWindow.THIRTY_MINUTES to listOf("-30m", "-20m", "-10m", "Now")
        )

        assertEquals(NexradHistoryWindow.entries.toSet(), expectedTicks.keys)
        for (window in NexradHistoryWindow.entries) {
            val ticks = window.timelineTicks()
            assertEquals(expectedTicks.getValue(window), ticks)
            assertEquals("-${window.summaryLabel}", ticks.first())
            assertEquals("Now", ticks.last())
        }
    }

    @Test
    fun fromNameHandlesNullUnknownAndAllValidEntries() {
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName(null))
        assertEquals(NexradHistoryWindow.DEFAULT, NexradHistoryWindow.fromName("UNKNOWN"))
        for (window in NexradHistoryWindow.entries) {
            assertEquals(window, NexradHistoryWindow.fromName(window.name))
        }
    }

    @Test
    fun preferencesStorePersistsAndEmitsStateFlows() {
        val prefs = InMemorySharedPreferences()
        val store = GeoSweepPreferencesStore(prefs)

        assertEquals(ThemeMode.AUTO, store.themeMode.value)
        assertEquals(MeasurementSystem.IMPERIAL, store.unitSystem.value)
        assertEquals(NexradHistoryWindow.DEFAULT, store.nexradHistoryWindow.value)

        store.setNexradHistoryWindow(NexradHistoryWindow.SIX_HOURS)
        store.setThemeMode(ThemeMode.NIGHT_HUD)
        store.setUnitSystem(MeasurementSystem.METRIC)

        assertEquals(NexradHistoryWindow.SIX_HOURS, store.nexradHistoryWindow.value)
        assertEquals(ThemeMode.NIGHT_HUD, store.themeMode.value)
        assertEquals(MeasurementSystem.METRIC, store.unitSystem.value)
        assertEquals(
            NexradHistoryWindow.SIX_HOURS.name,
            prefs.getString(GeoSweepPreferencesStore.KEY_NEXRAD_HISTORY_WINDOW, null)
        )
        assertEquals(
            ThemeMode.NIGHT_HUD.name,
            prefs.getString(GeoSweepPreferencesStore.KEY_THEME_MODE, null)
        )
        assertEquals(
            MeasurementSystem.METRIC.name,
            prefs.getString(GeoSweepPreferencesStore.KEY_UNIT_SYSTEM, null)
        )

        val reloaded = GeoSweepPreferencesStore(prefs)
        assertEquals(NexradHistoryWindow.SIX_HOURS, reloaded.nexradHistoryWindow.value)
        assertEquals(ThemeMode.NIGHT_HUD, reloaded.themeMode.value)
        assertEquals(MeasurementSystem.METRIC, reloaded.unitSystem.value)
    }

    @Test
    fun preferencesStorePersistsRadarAndImageryLayerSettingsAcrossReload() {
        val prefs = InMemorySharedPreferences()
        val store = GeoSweepPreferencesStore(prefs)

        assertEquals(true, store.nexradEnabled.value)
        assertEquals(0.72f, store.nexradOpacity.value, 0.0001f)
        assertEquals(true, store.basemapEnabled.value)
        assertEquals(1.0f, store.basemapOpacity.value, 0.0001f)
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_RADAR_LIVE, store.activePlaybackLayerName.value)

        store.setNexradEnabled(false)
        store.setNexradOpacity(1.4f) // clamped to 1.0
        store.setBasemapEnabled(false)
        store.setBasemapOpacity(-0.25f) // clamped to 0.0
        store.setActivePlaybackLayerName(GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS)

        assertEquals(false, store.nexradEnabled.value)
        assertEquals(1.0f, store.nexradOpacity.value, 0.0001f)
        assertEquals(false, store.basemapEnabled.value)
        assertEquals(0.0f, store.basemapOpacity.value, 0.0001f)
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS, store.activePlaybackLayerName.value)

        // Reload on a new store instance and verify persistence
        val reloaded = GeoSweepPreferencesStore(prefs)
        assertEquals(false, reloaded.nexradEnabled.value)
        assertEquals(1.0f, reloaded.nexradOpacity.value, 0.0001f)
        assertEquals(false, reloaded.basemapEnabled.value)
        assertEquals(0.0f, reloaded.basemapOpacity.value, 0.0001f)
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS, reloaded.activePlaybackLayerName.value)

        // Session-only or unknown playback layer names normalize back to RADAR_LIVE
        reloaded.setActivePlaybackLayerName("RADAR_HISTORICAL")
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_RADAR_LIVE, reloaded.activePlaybackLayerName.value)
    }

    @Test
    fun preferencesStoreKeepsNexradAndTemporalOverlayMutuallyExclusive() {
        val prefs = InMemorySharedPreferences()
        val store = GeoSweepPreferencesStore(prefs)

        assertEquals(true, store.nexradEnabled.value)
        assertEquals(emptySet<String>(), store.activeTemporalOverlayIds.value)

        // Enabling a temporal overlay disables NEXRAD
        store.setActiveTemporalOverlayIds(setOf("iem-goes-east-ir"))
        assertEquals(false, store.nexradEnabled.value)
        assertEquals(setOf("iem-goes-east-ir"), store.activeTemporalOverlayIds.value)

        // Re-enabling NEXRAD clears active temporal overlays
        store.setNexradEnabled(true)
        assertEquals(true, store.nexradEnabled.value)
        assertEquals(emptySet<String>(), store.activeTemporalOverlayIds.value)

        // Reloading a pre-existing conflicting state heals it by disabling NEXRAD
        prefs.edit()
            .putBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, true)
            .putStringSet(
                GeoSweepPreferencesStore.KEY_ACTIVE_TEMPORAL_OVERLAY_IDS,
                mutableSetOf("iem-goes-east-ir"),
            )
            .apply()
        val healed = GeoSweepPreferencesStore(prefs)
        assertEquals(false, healed.nexradEnabled.value)
        assertEquals(setOf("iem-goes-east-ir"), healed.activeTemporalOverlayIds.value)
        assertEquals(false, prefs.getBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, true))
    }

    @Test
    fun mutualExclusionTogglingPreservesStateFlowsAndSharedPreferences() {
        val prefs = InMemorySharedPreferences()
        val store = GeoSweepPreferencesStore(prefs)

        store.setActiveTemporalOverlayIds(setOf("goes-east"))
        assertEquals(false, store.nexradEnabled.value)
        assertEquals(setOf("goes-east"), store.activeTemporalOverlayIds.value)
        assertEquals(false, prefs.getBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, true))
        assertEquals(
            setOf("goes-east"),
            prefs.getStringSet(GeoSweepPreferencesStore.KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, mutableSetOf()),
        )

        store.setNexradEnabled(true)
        assertEquals(true, store.nexradEnabled.value)
        assertEquals(emptySet<String>(), store.activeTemporalOverlayIds.value)
        assertEquals(true, prefs.getBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, false))
        assertEquals(
            emptySet<String>(),
            prefs.getStringSet(GeoSweepPreferencesStore.KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, mutableSetOf("stale")),
        )

        store.setActiveTemporalOverlayIds(setOf("goes-east"))
        assertEquals(false, store.nexradEnabled.value)
        assertEquals(setOf("goes-east"), store.activeTemporalOverlayIds.value)
        assertEquals(false, prefs.getBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, true))
        assertEquals(
            setOf("goes-east"),
            prefs.getStringSet(GeoSweepPreferencesStore.KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, mutableSetOf()),
        )
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = linkedMapOf<String, Any?>()
        private val listeners = linkedSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getString(key: String?, defValue: String?): String? =
            (values[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int =
            (values[key] as? Int) ?: defValue

        override fun getLong(key: String?, defValue: Long): Long =
            (values[key] as? Long) ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            (values[key] as? Float) ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (values[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = EditorImpl()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {
            if (listener != null) listeners += listener
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {
            if (listener != null) listeners -= listener
        }

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = REMOVE_SENTINEL
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                val changedKeys = linkedSetOf<String>()
                if (clearAll) {
                    changedKeys += values.keys
                    values.clear()
                }
                for ((key, value) in pending) {
                    if (value === REMOVE_SENTINEL || value == null) {
                        values.remove(key)
                    } else {
                        values[key] = value
                    }
                    changedKeys += key
                }
                pending.clear()
                clearAll = false
                for (key in changedKeys) {
                    for (listener in listeners.toList()) {
                        listener.onSharedPreferenceChanged(this@InMemorySharedPreferences, key)
                    }
                }
            }
        }

        private companion object {
            val REMOVE_SENTINEL = Any()
        }
    }
}
