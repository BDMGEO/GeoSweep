package com.geoauto.app.testing

import kotlin.random.Random

/**
 * Lightweight, deterministic, zero-dependency property-based test runner for JVM unit tests.
 *
 * Uses a fixed seed by default so failures are always reproducible in CI and prints the exact
 * trial index, seed, and counterexample on failure.
 */
internal object PropertyCheck {
    const val DEFAULT_SEED: Long = 0x6E05_F1F0_CAFE_BABEL
    const val DEFAULT_TRIALS: Int = 250

    fun <T> forAll(
        name: String,
        trials: Int = DEFAULT_TRIALS,
        seed: Long = DEFAULT_SEED,
        generator: (Random) -> T,
        property: (T) -> Unit,
    ) {
        require(trials > 0) { "trials must be positive" }
        val rng = Random(seed)
        for (trial in 1..trials) {
            val sample = generator(rng)
            try {
                property(sample)
            } catch (t: Throwable) {
                throw AssertionError(
                    "Property '$name' failed on trial $trial/$trials (seed=0x${seed.toULong().toString(16)}) " +
                        "for sample=<$sample>: ${t.message}",
                    t
                )
            }
        }
    }

    fun <T> forAllEdgeAndRandom(
        name: String,
        edgeCases: List<T>,
        trials: Int = DEFAULT_TRIALS,
        seed: Long = DEFAULT_SEED,
        generator: (Random) -> T,
        property: (T) -> Unit,
    ) {
        for ((index, sample) in edgeCases.withIndex()) {
            try {
                property(sample)
            } catch (t: Throwable) {
                throw AssertionError(
                    "Property '$name' failed on edge case #${index + 1}/${edgeCases.size} " +
                        "for sample=<$sample>: ${t.message}",
                    t
                )
            }
        }
        forAll(name = name, trials = trials, seed = seed, generator = generator, property = property)
    }

    fun Random.nextLat(): Double = nextDouble(-90.0, 90.0)
    fun Random.nextLon(): Double = nextDouble(-180.0, 180.0)

    fun Random.nextNonFiniteOrWeirdFloat(): Float = when (nextInt(6)) {
        0 -> Float.NaN
        1 -> Float.POSITIVE_INFINITY
        2 -> Float.NEGATIVE_INFINITY
        3 -> -0.0f
        4 -> -nextFloat() * 100f
        else -> nextFloat() * 100f
    }

    fun Random.nextAlphaNum(minLen: Int = 1, maxLen: Int = 24): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val len = nextInt(minLen, maxLen + 1)
        return buildString(len) {
            repeat(len) { append(chars[nextInt(chars.length)]) }
        }
    }

    fun Random.nextSecretToken(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._~+/=-"
        val len = nextInt(8, 40)
        return buildString(len) {
            repeat(len) { append(chars[nextInt(chars.length)]) }
        }
    }
}
