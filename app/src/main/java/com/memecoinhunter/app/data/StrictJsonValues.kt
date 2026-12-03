package com.memecoinhunter.app.data

import org.json.JSONObject

/**
 * Reads provider values without JSONObject.optString coercion.
 * Accepts JSON numbers and numeric strings, but rejects booleans, objects,
 * arrays, nulls, non-finite numbers, and fractional integer counters.
 */
internal fun strictJsonDouble(value: Any?): Double? {
    val parsed = when (value) {
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull()
        else -> null
    } ?: return null

    return parsed.takeIf { it.isFinite() }
}

internal fun strictJsonNonNegativeInt(value: Any?): Int? {
    return when (value) {
        is Int -> value.takeIf { it >= 0 }
        is Long -> value.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
        is Short -> value.toInt().takeIf { it >= 0 }
        is Byte -> value.toInt().takeIf { it >= 0 }
        is Float, is Double -> {
            val parsed = (value as Number).toDouble()
            parsed.takeIf {
                it.isFinite() && it >= 0.0 &&
                    it <= Int.MAX_VALUE.toDouble() && it % 1.0 == 0.0
            }?.toInt()
        }
        is String -> value.toIntOrNull()?.takeIf { it >= 0 }
        else -> null
    }
}

internal fun JSONObject.strictNumber(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return strictJsonDouble(opt(key))
}

internal fun JSONObject.strictNonNegativeInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return strictJsonNonNegativeInt(opt(key))
}

/** Reads a non-negative integer only when the JSON value is a number, not a numeric string. */
internal fun JSONObject.strictNumericNonNegativeInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val value = opt(key) as? Number ?: return null
    val parsed = value.toDouble()
    if (!parsed.isFinite() || parsed < 0.0 || parsed > Int.MAX_VALUE.toDouble() || parsed % 1.0 != 0.0) {
        return null
    }
    return parsed.toInt()
}
