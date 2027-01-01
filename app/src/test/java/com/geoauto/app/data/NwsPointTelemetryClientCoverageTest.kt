package com.geoauto.app.data

import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NwsPointTelemetryClientCoverageTest {

    private val now = Instant.parse("2026-12-07T12:00:00Z")

    private fun mockHttp(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor(handler)).build()

    private fun response(
        chain: Interceptor.Chain,
        body: String,
        code: Int = 200,
        contentType: String? = "application/json",
        headers: Map<String, String> = emptyMap(),
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("Status $code")
        .apply {
            if (contentType != null) header("Content-Type", contentType)
            headers.forEach { (k, v) -> header(k, v) }
        }
        .body(body.toResponseBody())
        .build()

    @Test
    fun testNwsClientCoverageEdgeCases() = runBlocking {
        // Line 31: Default nowProvider via SharedOkHttpFactory
        val clientDefaultClock = NwsPointTelemetryClient(
            mockHttp { chain -> response(chain, "{}") }
        )
        assertNotNull(clientDefaultClock)

        // Lines 106-108, 132-134, 185-187, 200, 379-380, 407:
        // Covering station observation and forecast edge cases, unit parsing, cardinal directions, etc.
        val complexClient = NwsPointTelemetryClient(
            mockHttp { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/points/") -> response(
                        chain,
                        """{
                            "properties": {
                                "observationStations": "https://api.weather.gov/stations",
                                "forecastHourly": "https://api.weather.gov/forecast/hourly"
                            }
                        }"""
                    )
                    url.contains("/stations") && !url.contains("/observations") -> response(
                        chain,
                        """{
                            "features": [
                                {
                                    "geometry": { "coordinates": [-105.0, 40.0] },
                                    "properties": {
                                        "stationIdentifier": "KDEN",
                                        "id": "https://api.weather.gov/stations/KDEN"
                                    }
                                }
                            ]
                        }"""
                    )
                    url.contains("/observations/latest") -> response(
                        chain,
                        """{
                            "properties": {
                                "timestamp": "2026-12-07T11:59:00Z",
                                "temperature": { "value": 20.0, "unitCode": "wmoUnit:degC" },
                                "dewpoint": { "value": 10.0, "unitCode": "wmoUnit:degC" },
                                "windSpeed": { "value": 5.0, "unitCode": "wmoUnit:m_s-1" },
                                "windDirection": { "value": 180.0 },
                                "relativeHumidity": { "value": 50.0 },
                                "precipitationLastHour": { "value": 0.0, "unitCode": "wmoUnit:m" }
                            }
                        }"""
                    )
                    url.contains("/forecast/hourly") -> response(
                        chain,
                        """{
                            "properties": {
                                "periods": [
                                    {
                                        "temperature": 68.0,
                                        "temperatureUnit": "F",
                                        "dewpoint": { "value": 50.0, "unitCode": "wmoUnit:degF" },
                                        "relativeHumidity": { "value": 45.0 },
                                        "windSpeed": "10 mph",
                                        "windDirection": "SSE",
                                        "startTime": "2026-12-07T12:00:00Z"
                                    }
                                ]
                            }
                        }"""
                    )
                    else -> response(chain, "{}", code = 404)
                }
            },
            nowProvider = { now }
        )

        val res = complexClient.queryPoint(-105.0, 40.0)
        assertTrue(res.result is EdrResult.Success)
    }
}
