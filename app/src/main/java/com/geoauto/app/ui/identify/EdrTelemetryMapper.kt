package com.geoauto.app.ui.identify

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.config.UnitConverter
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageRange
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.data.EdrResult
import com.geoauto.app.data.OgcCoordinateFormatter
import java.util.Locale
import java.time.Instant
import java.time.OffsetDateTime
import com.geoauto.app.temporal.StaleDataPolicy
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Maps raw OGC API - EDR responses, [CoverageJson] payloads, and fallback HUD summaries into
 * bounded [PointIdentifyUiState] values for [OgcPointIdentifySheet].
 */
object EdrTelemetryMapper {

    private const val MAX_CARDS = 4
    private const val DEFAULT_ATTRIBUTION = "NOAA / NWS OGC API - EDR"
    private const val METERS_PER_SECOND_TO_KNOTS = 1.9438444924406

    fun map(
        lat: Double,
        lon: Double,
        isLoading: Boolean,
        edrResult: EdrResult?,
        coverage: CoverageJson?,
        fallbackSummary: String?,
        attribution: String = DEFAULT_ATTRIBUTION,
        unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL,
        now: Instant = Instant.now(),
        serverClockOffsetMs: Long = 0L,
    ): PointIdentifyUiState {
        val crs84Point = formatSafePoint(lon = lon, lat = lat)
        val cleanAttribution = attribution.trim().ifBlank { DEFAULT_ATTRIBUTION }

        if (isLoading || (edrResult == null && fallbackSummary.isQueryingSummary())) {
            return PointIdentifyUiState.Loading(crs84Point = crs84Point)
        }

        when (edrResult) {
            is EdrResult.RateLimited -> {
                return PointIdentifyUiState.Error(
                    crs84Point = crs84Point,
                    message = "Rate limited — retry in ${edrResult.retryAfterSeconds}s (${edrResult.message})",
                )
            }
            is EdrResult.UpstreamError -> {
                return PointIdentifyUiState.Error(
                    crs84Point = crs84Point,
                    message = edrResult.message,
                )
            }
            is EdrResult.Offline -> {
                return PointIdentifyUiState.Error(
                    crs84Point = crs84Point,
                    message = edrResult.message,
                )
            }
            is EdrResult.Success, null -> Unit
        }

        val isLive = isFresh(edrResult, now, serverClockOffsetMs)
        val effectiveCoverage = edrResult?.coverage ?: coverage
        if (effectiveCoverage != null && effectiveCoverage.ranges.isNotEmpty()) {
            val readings = extractCoverageReadings(effectiveCoverage, unitSystem)
            if (readings.isNotEmpty()) {
                return PointIdentifyUiState.Success(
                    crs84Point = crs84Point,
                    readings = readings.take(MAX_CARDS),
                    attribution = cleanAttribution,
                    isLive = isLive,
                    isStale = edrResult is EdrResult.Success && !isLive,
                )
            }
        }

        val rawSummary = edrResult?.summary ?: fallbackSummary
        if (edrResult == null && rawSummary.isRetryableErrorSummary()) {
            return PointIdentifyUiState.Error(
                crs84Point = crs84Point,
                message = rawSummary.orEmpty().ifBlank { "EDR endpoint unavailable" },
            )
        }

        val summaryReadings = parseSummaryReadings(rawSummary, unitSystem)
        return PointIdentifyUiState.Success(
            crs84Point = crs84Point,
            readings = summaryReadings.take(MAX_CARDS),
            attribution = cleanAttribution,
            isLive = isLive,
            isStale = edrResult is EdrResult.Success && !isLive,
        )
    }

    internal fun isFresh(result: EdrResult?, now: Instant, serverClockOffsetMs: Long): Boolean {
        val rawTimestamp = (result as? EdrResult.Success)?.timestampIso ?: return false
        val timestamp = runCatching { OffsetDateTime.parse(rawTimestamp).toInstant() }
            .recoverCatching { Instant.parse(rawTimestamp) }
            .getOrNull() ?: return false
        return !timestamp.isAfter(now.plusMillis(serverClockOffsetMs)) &&
            !StaleDataPolicy.isStale(timestamp, now, serverClockOffsetMs)
    }

    private fun formatSafePoint(lon: Double, lat: Double): String =
        if (lon.isFinite() && lat.isFinite() && lon in -180.0..180.0 && lat in -90.0..90.0) {
            OgcCoordinateFormatter.formatCrs84Point(lon, lat)
        } else {
            "POINT(-- --)"
        }

    private fun extractCoverageReadings(
        coverage: CoverageJson,
        unitSystem: MeasurementSystem,
    ): List<IdentifyTelemetryReading> {
        val readings = mutableListOf<IdentifyTelemetryReading>()
        val consumedIds = mutableSetOf<String>()

        // Combine vector wind components (e.g., UWND + VWND) into a single concise Wind card.
        val uId = coverage.ranges.keys.firstOrNull { isUWindId(it) }
        val vId = coverage.ranges.keys.firstOrNull { isVWindId(it) }
        if (uId != null && vId != null) {
            val uValues = coverage.ranges[uId]?.values
            val vValues = coverage.ranges[vId]?.values
            val sharedSize = if (uValues != null && vValues != null) minOf(uValues.size, vValues.size) else 0
            var uVal: Double? = null
            var vVal: Double? = null
            for (i in sharedSize - 1 downTo 0) {
                val uItem = (uValues?.get(i) as? CoverageValue.NumberValue)?.value?.takeIf { it.isFinite() }
                val vItem = (vValues?.get(i) as? CoverageValue.NumberValue)?.value?.takeIf { it.isFinite() }
                if (uItem != null && vItem != null) {
                    uVal = uItem
                    vVal = vItem
                    break
                }
            }
            if (uVal != null && vVal != null) {
                val unitRaw = coverage.parameters[uId]?.unitText()
                    ?: coverage.parameters[vId]?.unitText()
                val speed = hypot(uVal, vVal)
                val cardinal = meteorologicalWindCardinal(uVal, vVal)
                val formattedSpeed = formatWindSpeed(speed, unitRaw, unitSystem)
                readings += IdentifyTelemetryReading(
                    label = "Wind",
                    value = "$formattedSpeed $cardinal".trim(),
                )
                consumedIds += uId
                consumedIds += vId
            }
        }

        // Order prioritized meteorological parameters first while preserving remaining keys.
        val orderedIds = coverage.ranges.keys
            .filterNot { it in consumedIds }
            .sortedBy { parameterPriority(it) }

        for (id in orderedIds) {
            if (readings.size >= MAX_CARDS) break
            val range = coverage.ranges[id] ?: continue
            val param = coverage.parameters[id]
            val unitRaw = param?.unitText()
            val label = friendlyLabel(id, param?.description)
            val number = range.latestNumber()
            val valueText = if (number != null) {
                formatNumericReading(id, number, unitRaw, unitSystem)
            } else {
                val text = range.latestText() ?: "--"
                truncateValue(text)
            }
            readings += IdentifyTelemetryReading(label = label, value = valueText)
        }

        return readings
    }

    private fun formatNumericReading(
        parameterId: String,
        rawValue: Double,
        unitRaw: String?,
        unitSystem: MeasurementSystem,
    ): String {
        val normalizedUnit = unitRaw?.trim()?.lowercase(Locale.ROOT).orEmpty()

        parseTemperatureUnit(normalizedUnit)?.let { fromUnit ->
            val targetUnit = when (unitSystem) {
                MeasurementSystem.IMPERIAL -> PhysicalUnit.FAHRENHEIT
                MeasurementSystem.METRIC -> PhysicalUnit.CELSIUS
            }
            val converted = safeConvert(rawValue, fromUnit, targetUnit) ?: return "--"
            val suffix = if (targetUnit == PhysicalUnit.FAHRENHEIT) "°F" else "°C"
            return String.format(Locale.US, "%.1f %s", converted, suffix)
        }

        if (isSpeedUnit(normalizedUnit)) {
            return formatWindSpeed(rawValue, unitRaw, unitSystem)
        }

        parsePrecipUnit(normalizedUnit)?.let { precipUnit ->
            val rateSuffix = if (precipUnit.isRate) "/hr" else ""
            return when (unitSystem) {
                MeasurementSystem.IMPERIAL -> {
                    val inches = if (precipUnit.isMetric) rawValue / 25.4 else rawValue
                    String.format(Locale.US, "%.2f in%s", inches, rateSuffix)
                }
                MeasurementSystem.METRIC -> {
                    val mm = if (precipUnit.isMetric) rawValue else rawValue * 25.4
                    String.format(Locale.US, "%.1f mm%s", mm, rateSuffix)
                }
            }
        }

        if (normalizedUnit == "%" || normalizedUnit == "percent" || isHumidityId(parameterId)) {
            return String.format(Locale.US, "%.0f %%", rawValue)
        }

        val formattedNumber = if (kotlin.math.abs(rawValue) >= 100.0) {
            String.format(Locale.US, "%.0f", rawValue)
        } else {
            String.format(Locale.US, "%.1f", rawValue)
        }
        val shortUnit = unitRaw?.trim()?.take(6).orEmpty()
        return truncateValue(if (shortUnit.isEmpty()) formattedNumber else "$formattedNumber $shortUnit")
    }

    private fun formatWindSpeed(
        rawValue: Double,
        unitRaw: String?,
        unitSystem: MeasurementSystem,
    ): String {
        val normalizedUnit = unitRaw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val mps = when (normalizedUnit) {
            "m/s", "m s-1", "m.s-1", "m_s-1", "mps" ->
                safeConvert(rawValue, PhysicalUnit.METERS_PER_SECOND, PhysicalUnit.METERS_PER_SECOND)
            "km/h", "km/hr", "km h-1", "km_h-1", "kmh", "kph" ->
                safeConvert(rawValue, PhysicalUnit.KILOMETERS_PER_HOUR, PhysicalUnit.METERS_PER_SECOND)
            "mph", "mi/h", "mi h-1", "mi_h-1" ->
                safeConvert(rawValue, PhysicalUnit.MILES_PER_HOUR, PhysicalUnit.METERS_PER_SECOND)
            "kt", "kts", "kn", "knot", "knots" -> (rawValue / METERS_PER_SECOND_TO_KNOTS).takeIf { it.isFinite() }
            else -> {
                val formatted = String.format(Locale.US, "%.1f", rawValue)
                val shortUnit = unitRaw?.trim()?.take(8).orEmpty()
                return truncateValue(if (shortUnit.isEmpty()) formatted else "$formatted $shortUnit")
            }
        } ?: return "--"

        return when (unitSystem) {
            MeasurementSystem.IMPERIAL -> {
                val mph = safeConvert(
                    mps,
                    PhysicalUnit.METERS_PER_SECOND,
                    PhysicalUnit.MILES_PER_HOUR,
                )?.takeIf { it.isFinite() } ?: return "--"
                "${mph.roundToInt()} mph"
            }
            MeasurementSystem.METRIC -> {
                val kmh = safeConvert(
                    mps,
                    PhysicalUnit.METERS_PER_SECOND,
                    PhysicalUnit.KILOMETERS_PER_HOUR,
                )?.takeIf { it.isFinite() } ?: return "--"
                "${kmh.roundToInt()} km/h"
            }
        }
    }

    private fun safeConvert(value: Double, from: PhysicalUnit, to: PhysicalUnit): Double? =
        try {
            UnitConverter.convert(value, from, to).takeIf { it.isFinite() }
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun parseTemperatureUnit(normalized: String): PhysicalUnit? = when (normalized) {
        "k", "kelvin" -> PhysicalUnit.KELVIN
        "c", "°c", "degc", "celsius", "degree_celsius", "degrees_celsius" -> PhysicalUnit.CELSIUS
        "f", "°f", "degf", "fahrenheit", "degree_fahrenheit", "degrees_fahrenheit" -> PhysicalUnit.FAHRENHEIT
        else -> null
    }

    private fun isSpeedUnit(normalized: String): Boolean = normalized in setOf(
        "m/s", "m s-1", "m.s-1", "mps",
        "km/h", "km h-1", "kmh", "kph",
        "mph", "mi/h",
        "kt", "kts", "kn", "knot", "knots",
    )

    private data class PrecipUnitSpec(val isMetric: Boolean, val isRate: Boolean)

    private fun parsePrecipUnit(normalized: String): PrecipUnitSpec? = when (normalized) {
        "mm", "kg/m2", "kg m-2", "kg.m-2" -> PrecipUnitSpec(isMetric = true, isRate = false)
        "mm/h", "mm/hr", "mm h-1", "mm.h-1" -> PrecipUnitSpec(isMetric = true, isRate = true)
        "in", "inch", "inches" -> PrecipUnitSpec(isMetric = false, isRate = false)
        "in/h", "in/hr", "in h-1" -> PrecipUnitSpec(isMetric = false, isRate = true)
        else -> null
    }

    private fun meteorologicalWindCardinal(u: Double, v: Double): String {
        if (!u.isFinite() || !v.isFinite() || (u == 0.0 && v == 0.0)) return ""
        val fromDeg = (Math.toDegrees(atan2(-u, -v)) + 360.0) % 360.0
        val directions = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((fromDeg + 22.5) / 45.0).toInt() % directions.size
        return directions[index]
    }

    private fun parameterPriority(id: String): Int {
        val lower = id.lowercase(Locale.ROOT)
        return when {
            lower in setOf("temp", "tmp", "t2m", "airt", "air_temperature") -> 0
            lower in setOf("sst", "sea_surface_temperature") -> 1
            lower.contains("wind") || lower in setOf("wspd", "ff") -> 2
            lower.contains("precip") || lower in setOf("apcp", "tp", "prate", "qpf") -> 3
            lower.contains("dew") || lower in setOf("dpt", "td") -> 4
            isHumidityId(lower) -> 5
            else -> 10
        }
    }

    private fun friendlyLabel(id: String, description: String?): String {
        val lower = id.lowercase(Locale.ROOT)
        return when {
            lower in setOf("temp", "tmp", "t2m", "airt", "air_temperature") -> "Temp"
            lower in setOf("sst", "sea_surface_temperature") -> "Sea Temp"
            lower.contains("wind") || lower in setOf("wspd", "ff") -> "Wind"
            lower.contains("precip") || lower in setOf("apcp", "tp", "prate", "qpf") -> "Precip"
            lower.contains("dew") || lower in setOf("dpt", "td") -> "Dewpoint"
            isHumidityId(lower) -> "Humidity"
            !description.isNullOrBlank() && description.length <= 14 -> description.trim()
            else -> id.replace('_', ' ').trim().take(14)
        }
    }

    private fun isUWindId(id: String): Boolean =
        id.lowercase(Locale.ROOT) in setOf("uwnd", "ugrd", "u_wind", "u10", "u")

    private fun isVWindId(id: String): Boolean =
        id.lowercase(Locale.ROOT) in setOf("vwnd", "vgrd", "v_wind", "v10", "v")

    private fun isHumidityId(id: String): Boolean =
        id.lowercase(Locale.ROOT) in setOf("rh", "rh2m", "humidity", "rel_hum", "relative_humidity")

    private fun parseSummaryReadings(
        summary: String?,
        unitSystem: MeasurementSystem,
    ): List<IdentifyTelemetryReading> {
        val clean = summary?.trim().orEmpty()
        if (clean.isEmpty() || clean.equals("Tap map or press Identify Here", ignoreCase = true)) {
            return listOf(IdentifyTelemetryReading(label = "Status", value = "Tap map"))
        }

        val parsed = clean.split('|')
            .mapNotNull { segment ->
                val parts = segment.split(':', limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val rawKey = parts[0].trim()
                val rawVal = parts[1].trim()
                if (rawKey.isEmpty() || rawVal.isEmpty()) return@mapNotNull null
                val converted = convertInlineValueIfRecognized(rawKey, rawVal, unitSystem)
                IdentifyTelemetryReading(
                    label = friendlyLabel(rawKey, null),
                    value = truncateValue(converted),
                )
            }

        return if (parsed.isNotEmpty()) {
            parsed.take(MAX_CARDS)
        } else {
            listOf(IdentifyTelemetryReading(label = "Reading", value = truncateValue(clean)))
        }
    }

    private fun convertInlineValueIfRecognized(
        key: String,
        rawVal: String,
        unitSystem: MeasurementSystem,
    ): String {
        val match = INLINE_VALUE_REGEX.matchEntire(rawVal.trim()) ?: return rawVal
        val number = match.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return rawVal
        val unit = match.groupValues[2].trim().ifEmpty { null } ?: return rawVal
        return formatNumericReading(key, number, unit, unitSystem)
    }

    private fun truncateValue(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length <= 16) trimmed else trimmed.take(15) + "…"
    }

    private fun String?.isQueryingSummary(): Boolean =
        this != null && trim().startsWith("Querying", ignoreCase = true)

    private fun String?.isRetryableErrorSummary(): Boolean {
        val text = this?.trim() ?: return false
        return text.startsWith("EDR Error", ignoreCase = true) ||
            text.startsWith("Rate limited", ignoreCase = true) ||
            text.startsWith("Offline:", ignoreCase = true) ||
            text.contains("EDR timeout", ignoreCase = true)
    }

    private fun CoverageRange.latestNumber(): Double? =
        values.asReversed().firstNotNullOfOrNull {
            (it as? CoverageValue.NumberValue)?.value?.takeIf { n -> n.isFinite() }
        }

    private fun CoverageRange.latestText(): String? =
        values.asReversed().firstNotNullOfOrNull { value ->
            when (value) {
                is CoverageValue.TextValue -> value.value
                is CoverageValue.BooleanValue -> value.value.toString()
                is CoverageValue.NumberValue -> value.value.toString()
                CoverageValue.Missing -> null
            }
        }

    private fun com.geoauto.app.data.CoverageParameter.unitText(): String? =
        unitSymbol?.takeIf { it.isNotBlank() } ?: unitLabel?.takeIf { it.isNotBlank() }

    private val INLINE_VALUE_REGEX = Regex("""^([-+]?\d+(?:\.\d+)?)\s*([^\d\s].*)$""")
}
