package com.geoauto.app.config

enum class PhysicalUnit(val dimension: Dimension) {
    METERS_PER_SECOND(Dimension.SPEED),
    KILOMETERS_PER_HOUR(Dimension.SPEED),
    MILES_PER_HOUR(Dimension.SPEED),
    KELVIN(Dimension.TEMPERATURE),
    CELSIUS(Dimension.TEMPERATURE),
    FAHRENHEIT(Dimension.TEMPERATURE)
}

enum class Dimension {
    SPEED,
    TEMPERATURE
}

object UnitConverter {
    fun convert(value: Double, from: PhysicalUnit, to: PhysicalUnit): Double {
        require(from.dimension == to.dimension) { "Cannot convert between different dimensions" }
        require(value.isFinite()) { "Value must be finite" }
        if (from == to) return value

        val result = when (from.dimension) {
            Dimension.SPEED -> {
                val metersPerSecond = when (from) {
                    PhysicalUnit.METERS_PER_SECOND -> value
                    PhysicalUnit.KILOMETERS_PER_HOUR -> value / 3.6
                    PhysicalUnit.MILES_PER_HOUR -> value / 2.2369362920544
                    else -> error("Unsupported speed unit")
                }
                when (to) {
                    PhysicalUnit.METERS_PER_SECOND -> metersPerSecond
                    PhysicalUnit.KILOMETERS_PER_HOUR -> metersPerSecond * 3.6
                    PhysicalUnit.MILES_PER_HOUR -> metersPerSecond * 2.2369362920544
                    else -> error("Unsupported speed unit")
                }
            }
            Dimension.TEMPERATURE -> {
                val celsius = when (from) {
                    PhysicalUnit.KELVIN -> value - 273.15
                    PhysicalUnit.CELSIUS -> value
                    PhysicalUnit.FAHRENHEIT -> (value - 32.0) * 5.0 / 9.0
                    else -> error("Unsupported temperature unit")
                }
                when (to) {
                    PhysicalUnit.KELVIN -> celsius + 273.15
                    PhysicalUnit.CELSIUS -> celsius
                    PhysicalUnit.FAHRENHEIT -> celsius * 9.0 / 5.0 + 32.0
                    else -> error("Unsupported temperature unit")
                }
            }
        }
        require(result.isFinite()) { "Converted value overflows finite range" }
        return result
    }
}

enum class ThresholdDirection {
    AT_OR_ABOVE,
    AT_OR_BELOW
}

data class ThresholdRule(
    val id: String,
    val threshold: Double,
    val direction: ThresholdDirection
) {
    init {
        require(id.isNotBlank())
        require(threshold.isFinite())
    }
}

/**
 * Reports only transitions into a threshold condition, avoiding repeated alerts while
 * readings remain on the same side of the threshold.
 */
class ThresholdAlertTracker(rules: List<ThresholdRule>) {
    private val rulesById = rules.associateBy { it.id }
    private val active = mutableSetOf<String>()

    init {
        require(rulesById.size == rules.size) { "Threshold rule IDs must be unique" }
    }

    @Synchronized
    fun update(readings: Map<String, Double>): List<ThresholdRule> {
        val entered = mutableListOf<ThresholdRule>()
        rulesById.values.forEach { rule ->
            val value = readings[rule.id]
            if (value == null || !value.isFinite()) return@forEach
            val nowActive = when (rule.direction) {
                ThresholdDirection.AT_OR_ABOVE -> value >= rule.threshold
                ThresholdDirection.AT_OR_BELOW -> value <= rule.threshold
            }
            if (nowActive && active.add(rule.id)) entered += rule
            if (!nowActive) active.remove(rule.id)
        }
        return entered
    }
}
