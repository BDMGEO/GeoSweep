package com.geoauto.app.diagnostics

import org.json.JSONArray
import org.json.JSONObject

data class TrackSample(
    val timestampMillis: Long,
    val longitude: Double,
    val latitude: Double,
    val edrValues: Map<String, Double> = emptyMap()
)

/**
 * Holds sampled drive data in memory and returns GeoJSON only on explicit export.
 * Numeric EDR values prevent arbitrary credential or response-text fields being stored.
 */
class TrackRecorder {
    private val samples = mutableListOf<TrackSample>()

    @Synchronized
    fun record(sample: TrackSample) {
        require(sample.longitude.isFinite() && sample.longitude in -180.0..180.0)
        require(sample.latitude.isFinite() && sample.latitude in -90.0..90.0)
        require(sample.edrValues.values.all { it.isFinite() })
        require(sample.edrValues.keys.all(::isSafeParameterName)) {
            "EDR sample names must be safe identifiers"
        }
        samples += sample.copy(edrValues = sample.edrValues.toMap())
    }

    @Synchronized
    fun exportGeoJson(): String {
        val features = JSONArray()
        samples.forEach { sample ->
            val properties = JSONObject().put("timestampMillis", sample.timestampMillis)
            sample.edrValues.forEach { (name, value) ->
                properties.put(name, value)
            }
            features.put(JSONObject()
                .put("type", "Feature")
                .put("properties", properties)
                .put(
                    "geometry",
                    JSONObject()
                        .put("type", "Point")
                        .put("coordinates", JSONArray().put(sample.longitude).put(sample.latitude))
                ))
        }
        return JSONObject()
            .put("type", "FeatureCollection")
            .put("features", features)
            .toString()
    }

    @Synchronized
    fun clear() = samples.clear()

    private fun isSafeParameterName(name: String): Boolean =
        name.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}")) &&
            listOf("token", "secret", "password", "credential", "auth", "api_key", "apikey")
                .none { name.contains(it, ignoreCase = true) }
}
