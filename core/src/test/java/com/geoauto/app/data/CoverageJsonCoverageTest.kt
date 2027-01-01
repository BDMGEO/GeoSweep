package com.geoauto.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageJsonCoverageTest {

    @Test
    fun edrModelsUseDefaultNullCoverageAndExposeExplicitValues() {
        val defaultSuccess = EdrResult.Success(
            summary = "temp: 21.5 C",
            timestampIso = null,
            rawJson = "{}"
        )
        assertEquals("temp: 21.5 C", defaultSuccess.summary)
        assertNull(defaultSuccess.timestampIso)
        assertEquals("{}", defaultSuccess.rawJson)
        assertNull(defaultSuccess.coverage)

        val defaultIdentify = EdrIdentifyResult(
            lon = -105.0,
            lat = 40.0,
            valuesSummary = "21.5 C",
            rawJson = "{}"
        )
        assertEquals(-105.0, defaultIdentify.lon, 0.0)
        assertEquals(40.0, defaultIdentify.lat, 0.0)
        assertEquals("21.5 C", defaultIdentify.valuesSummary)
        assertEquals("{}", defaultIdentify.rawJson)
        assertNull(defaultIdentify.coverage)

        val coverage = CoverageJsonParser.parse("""{}""")
        val populatedIdentify = EdrIdentifyResult(
            lon = -104.5,
            lat = 39.7,
            valuesSummary = "clear",
            rawJson = """{"domain":null}""",
            coverage = coverage
        )
        assertEquals(coverage, populatedIdentify.coverage)
    }

    @Test
    fun parseHandlesMissingAndNullTopLevelSections() {
        val empty = CoverageJsonParser.parse("""{}""")
        assertNull(empty.domainType)
        assertTrue(empty.axes.isEmpty())
        assertTrue(empty.parameters.isEmpty())
        assertTrue(empty.ranges.isEmpty())

        val nullsAndBlanks = CoverageJsonParser.parse(
            """
            {
              "domain": {
                "type": null,
                "axes": null
              },
              "parameters": null,
              "ranges": null
            }
            """.trimIndent()
        )
        assertNull(nullsAndBlanks.domainType)
        assertTrue(nullsAndBlanks.axes.isEmpty())
        assertTrue(nullsAndBlanks.parameters.isEmpty())
        assertTrue(nullsAndBlanks.ranges.isEmpty())

        val blankDomainType = CoverageJsonParser.parse("""{"domain":{"type":"   "}}""")
        assertNull(blankDomainType.domainType)
    }

    @Test
    fun parseCoversMissingSentinelsValueTypesAndNullArrays() {
        val raw = """
            {
              "domain": {
                "type": "Point",
                "axes": {
                  "skipNonObject": "not-an-object",
                  "noValues": {},
                  "nullValues": { "values": null },
                  "mixed": {
                    "values": [
                      null,
                      "null",
                      "NULL",
                      "NaN",
                      "nan",
                      "Infinity",
                      "-Infinity",
                      "+NaN",
                      -999,
                      -999.0,
                      -9999,
                      -9999.0,
                      9999,
                      9999.0,
                      "-999",
                      "-9999.0",
                      "9999",
                      21.5,
                      "18.25",
                      true,
                      false,
                      "clear",
                      {"nested": 1},
                      [1, 2]
                    ]
                  }
                }
              },
              "parameters": {
                "skipNonObject": 42,
                "directStrings": {
                  "description": "   ",
                  "unit": {
                    "symbol": "C",
                    "label": "   "
                  }
                },
                "directBlankSymbol": {
                  "description": null,
                  "unit": {
                    "symbol": "",
                    "label": "Kelvin"
                  }
                },
                "objectUnits": {
                  "description": "Air temperature",
                  "unit": {
                    "symbol": { "value": "   " },
                    "label": { "en": null }
                  }
                },
                "nullUnits": {
                  "unit": {
                    "symbol": null,
                    "label": { "en": "Celsius" }
                  }
                }
              },
              "ranges": {
                "skipNonObject": [],
                "missingArrays": {},
                "nullArrays": {
                  "axisNames": null,
                  "shape": null,
                  "values": null
                },
                "mixedArrays": {
                  "axisNames": ["x", "", "   ", "t"],
                  "shape": [2, "3", "bad", null, 4.5, {}],
                  "values": [9999, -9999, -999, "Infinity", 12.0]
                }
              }
            }
        """.trimIndent()

        val parsed = CoverageJsonParser.parse(raw)
        assertEquals("Point", parsed.domainType)

        assertEquals(setOf("noValues", "nullValues", "mixed"), parsed.axes.keys)
        assertTrue(parsed.axes.getValue("noValues").values.isEmpty())
        assertTrue(parsed.axes.getValue("nullValues").values.isEmpty())

        val mixedValues = parsed.axes.getValue("mixed").values
        assertEquals(24, mixedValues.size)
        for (i in 0..16) {
            if (i == 7) {
                assertTrue(mixedValues[i] is CoverageValue.Missing || mixedValues[i] is CoverageValue.TextValue)
            } else {
                assertEquals("Expected Missing at index $i", CoverageValue.Missing, mixedValues[i])
            }
        }
        assertEquals(CoverageValue.NumberValue(21.5), mixedValues[17])
        assertEquals(CoverageValue.NumberValue(18.25), mixedValues[18])
        assertEquals(CoverageValue.BooleanValue(true), mixedValues[19])
        assertEquals(CoverageValue.BooleanValue(false), mixedValues[20])
        assertEquals(CoverageValue.TextValue("clear"), mixedValues[21])
        assertTrue(mixedValues[22] is CoverageValue.TextValue)
        assertTrue(mixedValues[23] is CoverageValue.TextValue)

        val directStrings = parsed.parameters.getValue("directStrings")
        assertNull(directStrings.description)
        assertEquals("C", directStrings.unitSymbol)
        assertNull(directStrings.unitLabel)

        val directBlankSymbol = parsed.parameters.getValue("directBlankSymbol")
        assertNull(directBlankSymbol.description)
        assertNull(directBlankSymbol.unitSymbol)
        assertEquals("Kelvin", directBlankSymbol.unitLabel)

        val objectUnits = parsed.parameters.getValue("objectUnits")
        assertEquals("Air temperature", objectUnits.description)
        assertNull(objectUnits.unitSymbol)
        assertNull(objectUnits.unitLabel)

        val nullUnits = parsed.parameters.getValue("nullUnits")
        assertNull(nullUnits.description)
        assertNull(nullUnits.unitSymbol)
        assertEquals("Celsius", nullUnits.unitLabel)

        val missingArrays = parsed.ranges.getValue("missingArrays")
        assertTrue(missingArrays.axisNames.isEmpty())
        assertTrue(missingArrays.shape.isEmpty())
        assertTrue(missingArrays.values.isEmpty())

        val nullArrays = parsed.ranges.getValue("nullArrays")
        assertTrue(nullArrays.axisNames.isEmpty())
        assertTrue(nullArrays.shape.isEmpty())
        assertTrue(nullArrays.values.isEmpty())

        val mixedArrays = parsed.ranges.getValue("mixedArrays")
        assertEquals(listOf("x", "t"), mixedArrays.axisNames)
        assertEquals(listOf(2, 3), mixedArrays.shape)
        assertEquals(
            listOf(
                CoverageValue.Missing,
                CoverageValue.Missing,
                CoverageValue.Missing,
                CoverageValue.Missing,
                CoverageValue.NumberValue(12.0)
            ),
            mixedArrays.values
        )
    }

    @Test
    fun parseEnforcesCollectionAndArrayLimits() {
        val axesJson = (1..20).joinToString(",") { i ->
            """"a$i":{"values":[$i]}"""
        }
        val paramsJson = (1..68).joinToString(",") { i ->
            """"p$i":{"description":"d$i"}"""
        }
        val axisNamesJson = (1..20).joinToString(",") { i -> """"ax$i"""" }
        val shapeJson = (1..20).joinToString(",") { i -> "$i" }
        val valuesJson = (1..260).joinToString(",") { i -> "$i" }
        val rangesJson = (1..68).joinToString(",") { i ->
            """"r$i":{"axisNames":[$axisNamesJson],"shape":[$shapeJson],"values":[$valuesJson]}"""
        }

        val parsed = CoverageJsonParser.parse(
            """{"domain":{"axes":{$axesJson}},"parameters":{$paramsJson},"ranges":{$rangesJson}}"""
        )
        assertEquals(CoverageJsonParser.MAX_AXES, parsed.axes.size)
        assertEquals(CoverageJsonParser.MAX_PARAMETERS, parsed.parameters.size)
        assertEquals(CoverageJsonParser.MAX_RANGES, parsed.ranges.size)

        val firstRange = parsed.ranges.values.first()
        assertEquals(CoverageJsonParser.MAX_AXES, firstRange.axisNames.size)
        assertEquals(CoverageJsonParser.MAX_AXES, firstRange.shape.size)
        assertEquals(CoverageJsonParser.MAX_VALUES_PER_RANGE, firstRange.values.size)
    }
}
