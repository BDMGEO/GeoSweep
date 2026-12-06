package com.geoauto.app.data.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

class SatcorpsDataFreshnessClientTest {
    @Test
    fun freshnessUrlUsesDocumentedDatastoreRoute() {
        assertEquals(
            "https://satcorps.larc.nasa.gov/api/zarr/api/datastores/gcc_geo_leo/freshness"
                .toHttpUrl(),
            buildFreshnessUrl(
                "https://satcorps.larc.nasa.gov/api/zarr",
                "gcc_geo_leo"
            )
        )
    }

    @Test
    fun parsesLatestAvailableTimestampAndConvertsToTileTimeInUtc() {
        val latest = parseSatcorpsLatestDataTime(
            """{"status":"ready","latest_data_time":"2026-12-06T01:00:00.000000000Z"}"""
        )

        assertEquals(Instant.parse("2026-12-06T01:00:00Z"), latest)
        assertEquals("2026-12-06T01:00", formatSatcorpsTileTime(latest))
    }

    @Test
    fun rejectsUnavailableOrInvalidLatestTimes() {
        assertThrows(IllegalArgumentException::class.java) {
            parseSatcorpsLatestDataTime(
                """{"status":"loading","latest_data_time":"2026-12-06T01:00:00Z"}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseSatcorpsLatestDataTime(
                """{"status":"ready","latest_data_time":null}"""
            )
        }
    }
}
