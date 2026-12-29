package com.geoauto.app.data

import org.json.JSONArray
import org.json.JSONObject

sealed interface EdrResult {
    data class Success(
        val summary: String,
        val timestampIso: String?,
        val rawJson: String,
        val coverage: CoverageJson? = null
    ) : EdrResult

    data class RateLimited(
        val retryAfterSeconds: Long,
        val message: String
    ) : EdrResult

    data class UpstreamError(
        val httpCode: Int,
        val message: String,
        val retryable: Boolean
    ) : EdrResult

    data class Offline(
        val message: String
    ) : EdrResult
}

data class EdrIdentifyResult(
    val lon: Double,
    val lat: Double,
    val valuesSummary: String,
    val rawJson: String,
    val coverage: CoverageJson? = null
)

data class CoverageJson(
    val domainType: String?,
    val axes: Map<String, CoverageAxis>,
    val parameters: Map<String, CoverageParameter>,
    val ranges: Map<String, CoverageRange>
)

data class CoverageAxis(
    val name: String,
    val values: List<CoverageValue>
)

data class CoverageParameter(
    val id: String,
    val description: String?,
    val unitSymbol: String?,
    val unitLabel: String?
)

data class CoverageRange(
    val parameterId: String,
    val axisNames: List<String>,
    val shape: List<Int>,
    val values: List<CoverageValue>
)

sealed class CoverageValue {
    data class NumberValue(val value: Double) : CoverageValue()
    data class TextValue(val value: String) : CoverageValue()
    data class BooleanValue(val value: Boolean) : CoverageValue()
    object Missing : CoverageValue()
}

object CoverageJsonParser {
    const val MAX_AXES = 16
    const val MAX_PARAMETERS = 64
    const val MAX_RANGES = 64
    const val MAX_VALUES_PER_RANGE = 256
    const val MAX_SUMMARY_CHARS = 2000

    fun parse(raw: String): CoverageJson {
        val root = JSONObject(raw)
        val domain = root.optJSONObject("domain")
        val axesObject = domain?.optJSONObject("axes")
        val axes = linkedMapOf<String, CoverageAxis>()
        axesObject?.let { objectValue ->
            val names = objectValue.keys()
            while (names.hasNext() && axes.size < MAX_AXES) {
                val name = names.next()
                val axis = objectValue.optJSONObject(name) ?: continue
                axes[name] = CoverageAxis(name, axis.optJSONArray("values").asCoverageValues())
            }
        }

        val parametersObject = root.optJSONObject("parameters")
        val parameters = linkedMapOf<String, CoverageParameter>()
        parametersObject?.let { objectValue ->
            val ids = objectValue.keys()
            while (ids.hasNext() && parameters.size < MAX_PARAMETERS) {
                val id = ids.next()
                val parameter = objectValue.optJSONObject(id) ?: continue
                val unit = parameter.optJSONObject("unit")
                parameters[id] = CoverageParameter(
                    id = id,
                    description = parameter.optStringOrNull("description"),
                    unitSymbol = unit?.unitText("symbol", "value"),
                    unitLabel = unit?.unitText("label", "en")
                )
            }
        }

        val rangesObject = root.optJSONObject("ranges")
        val ranges = linkedMapOf<String, CoverageRange>()
        rangesObject?.let { objectValue ->
            val ids = objectValue.keys()
            while (ids.hasNext() && ranges.size < MAX_RANGES) {
                val id = ids.next()
                val range = objectValue.optJSONObject(id) ?: continue
                ranges[id] = CoverageRange(
                    parameterId = id,
                    axisNames = range.optJSONArray("axisNames").asStrings(),
                    shape = range.optJSONArray("shape").asInts(),
                    values = range.optJSONArray("values").asCoverageValues()
                )
            }
        }

        return CoverageJson(
            domainType = domain?.optStringOrNull("type"),
            axes = axes,
            parameters = parameters,
            ranges = ranges
        )
    }

    private fun Double.isMissingSentinel(): Boolean =
        !isFinite() || this == -999.0 || this == -9999.0 || this == 9999.0

    private fun JSONArray?.asCoverageValues(maxCount: Int = MAX_VALUES_PER_RANGE): List<CoverageValue> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).map { index ->
            when (val value = opt(index)) {
                null, JSONObject.NULL -> CoverageValue.Missing
                is Number -> {
                    val number = value.toDouble()
                    if (number.isMissingSentinel()) CoverageValue.Missing else CoverageValue.NumberValue(number)
                }
                is Boolean -> CoverageValue.BooleanValue(value)
                is String -> if (value.equals("NaN", ignoreCase = true) ||
                    value.equals("null", ignoreCase = true)
                ) {
                    CoverageValue.Missing
                } else {
                    value.toDoubleOrNull()?.let {
                        if (it.isMissingSentinel()) CoverageValue.Missing else CoverageValue.NumberValue(it)
                    } ?: CoverageValue.TextValue(value)
                }
                else -> CoverageValue.TextValue(value.toString())
            }
        }
    }

    private fun JSONArray?.asStrings(maxCount: Int = MAX_AXES): List<String> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).mapNotNull { index ->
            optString(index).takeIf { it.isNotBlank() }
        }
    }

    private fun JSONArray?.asInts(maxCount: Int = MAX_AXES): List<Int> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).mapNotNull { index ->
            opt(index)?.toString()?.toIntOrNull()
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.takeIf { it.isNotBlank() }

    private fun JSONObject.unitText(key: String, objectValueKey: String): String? {
        val value = opt(key)?.takeUnless { it == JSONObject.NULL } ?: return null
        return if (value is JSONObject) {
            value.optStringOrNull(objectValueKey)
        } else {
            value.toString().takeIf { it.isNotBlank() }
        }
    }
}
