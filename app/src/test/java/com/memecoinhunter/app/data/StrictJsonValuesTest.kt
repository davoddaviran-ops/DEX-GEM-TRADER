package com.memecoinhunter.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StrictJsonValuesTest {

    @Test
    fun acceptsFiniteJsonNumbersAndNumericStrings() {
        assertEquals(12.5, strictJsonDouble(12.5)!!, 0.0)
        assertEquals(12.5, strictJsonDouble("12.5")!!, 0.0)
        assertEquals(7, strictJsonNonNegativeInt(7))
        assertEquals(7, strictJsonNonNegativeInt(7L))
        assertEquals(7, strictJsonNonNegativeInt("7"))
    }

    @Test
    fun rejectsNonScalarAndNonFiniteDoubleValues() {
        assertNull(strictJsonDouble(true))
        assertNull(strictJsonDouble(JSONObject()))
        assertNull(strictJsonDouble(JSONArray()))
        assertNull(strictJsonDouble(JSONObject.NULL))
        assertNull(strictJsonDouble(Double.NaN))
        assertNull(strictJsonDouble(Double.POSITIVE_INFINITY))
        assertNull(strictJsonDouble("NaN"))
        assertNull(strictJsonDouble("Infinity"))
    }

    @Test
    fun rejectsMalformedIntegerCounters() {
        assertNull(strictJsonNonNegativeInt(true))
        assertNull(strictJsonNonNegativeInt(JSONObject()))
        assertNull(strictJsonNonNegativeInt(JSONArray()))
        assertNull(strictJsonNonNegativeInt(JSONObject.NULL))
        assertNull(strictJsonNonNegativeInt(-1))
        assertNull(strictJsonNonNegativeInt("-1"))
        assertNull(strictJsonNonNegativeInt(1.5))
        assertNull(strictJsonNonNegativeInt("1.5"))
        assertNull(strictJsonNonNegativeInt(Long.MAX_VALUE))
        assertNull(strictJsonNonNegativeInt("2147483648"))
    }

    @Test
    fun objectReadersRejectCoercedTypes() {
        val json = JSONObject()
            .put("number", true)
            .put("count", JSONObject())
            .put("validNumber", "4.25")
            .put("validCount", 9)

        assertNull(json.strictNumber("number"))
        assertNull(json.strictNonNegativeInt("count"))
        assertEquals(4.25, json.strictNumber("validNumber")!!, 0.0)
        assertEquals(9, json.strictNonNegativeInt("validCount"))
    }
}
