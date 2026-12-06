package app.geosweep.ogc

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class OgcEdrClientUnitTest {

    @Test
    fun parsesCoverageJsonUnitsSentinelsAndTimeSeries() = runBlocking {
        val server = MockWebServer()
        server.start()
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val coverageJson = """
                {
                  "type": "Coverage",
                  "parameters": {
                    "temp": {
                      "observedProperty": { "label": { "en": "Temp" } },
                      "unit": { "symbol": "°C" }
                    },
                    "wind": {
                      "observedProperty": { "label": { "en": "Wind" } },
                      "unit": { "symbol": { "value": "m/s" } }
                    }
                  },
                  "ranges": {
                    "temp": { "values": [12.5, -9999.0, 14.2] },
                    "wind": { "values": [null, -999.0] }
                  }
                }
            """.trimIndent()

            server.enqueue(MockResponse().setResponseCode(200).setBody(coverageJson))
            val client = OgcEdrClient(OkHttpClient())
            val res = client.queryPosition(
                baseCollectionUrl = server.url("/collections/surface").toString(),
                lon = -75.5602,
                lat = 39.0707,
                parameters = listOf("temp", "wind"),
                datetimeIsoOrInterval = "2026-12-06T08:00:00Z/2026-12-06T14:00:00Z",
                verticalZ = "850",
            ).getOrThrow()

            val recorded = server.takeRequest()
            assertEquals("POINT(-75.560200 39.070700)", recorded.requestUrl?.queryParameter("coords"))
            assertEquals("850", recorded.requestUrl?.queryParameter("z"))

            val temp = res.readings.first { it.key == "temp" }
            assertEquals("°C", temp.unitSymbol)
            assertTrue(temp.seriesValues[1].isNaN())
            assertEquals(14.2f, temp.latestValue, 0.01f)

            val wind = res.readings.first { it.key == "wind" }
            assertTrue(wind.latestValue.isNaN())
            assertEquals("Temp: 14.2 °C | Wind: -- m/s", res.summary)
        } finally {
            Locale.setDefault(originalLocale)
            server.shutdown()
        }
    }
}
