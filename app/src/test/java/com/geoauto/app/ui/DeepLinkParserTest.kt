package com.geoauto.app.ui

import com.geoauto.app.map.RadarColorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkParserTest {

    @Test
    fun parsesCustomSchemeAndHttpsOpenLinksWithValidQueryParams() {
        val custom = DeepLinkParser.parse(
            "geosweep://preset?lat=40.015&lon=-105.2705&zoom=11.5&preset=iem-nexrad-n0q&cud=true"
        )
        assertEquals(40.015, custom?.latitude ?: 0.0, 0.0001)
        assertEquals(-105.2705, custom?.longitude ?: 0.0, 0.0001)
        assertEquals(11.5, custom?.zoom ?: 0.0, 0.0001)
        assertEquals("iem-nexrad-n0q", custom?.presetId)
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, custom?.radarColorMode)

        val https = DeepLinkParser.parse(
            "https://geosweep.app/open?mode=observations&endpoint=https://edr.geosweep.app"
        )
        assertEquals("observations", https?.playbackMode)
        assertEquals("https://edr.geosweep.app", https?.ogcEndpoint)

        val customOpen = DeepLinkParser.parse(
            "geosweep://open?lat=52.5200&lon=13.4050&zoom=8.5&preset=iem-goes-east-ir"
        )
        assertEquals(52.5200, customOpen?.latitude ?: 0.0, 0.0001)
        assertEquals(13.4050, customOpen?.longitude ?: 0.0, 0.0001)
        assertEquals(8.5, customOpen?.zoom ?: 0.0, 0.0001)
        assertEquals("iem-goes-east-ir", customOpen?.presetId)
    }

    @Test
    fun rejectsUnsupportedSchemesHostsCredentialsAndOutOfRangeValues() {
        assertNull(DeepLinkParser.parse(null))
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse("javascript:alert(1)"))
        assertNull(DeepLinkParser.parse("https://evil.example/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("https://user:pass@geosweep.app/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://user:pass@open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://other?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://preset?lat=95&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://preset?lat=40&lon=190"))
        assertNull(DeepLinkParser.parse("geosweep://preset?endpoint=https://example.com?token=secret"))
        assertNull(DeepLinkParser.parse("geosweep://preset?preset=bad/../../path"))
        assertNull(DeepLinkParser.parse("geosweep://open?zoom=0.5"))
        assertNull(DeepLinkParser.parse("geosweep://open?zoom=25.0"))
    }

    @Test
    fun rejectsCleartextHttpLoopbackLanLinkLocalMdnsAndUnspecifiedOgcEndpoints() {
        val rejectedEndpoints = listOf(
            "http://edr.geosweep.app",
            "http://example.com/ogc",
            "https://127.0.0.1/ogc",
            "https://localhost/ogc",
            "https://[::1]/ogc",
            "https://10.0.0.1/ogc",
            "https://172.16.0.5/ogc",
            "https://192.168.1.10/ogc",
            "https://169.254.169.254/latest/meta-data",
            "https://radar.local/ogc",
            "https://0.0.0.0/ogc",
            "https://[::]/ogc",
        )
        for (endpoint in rejectedEndpoints) {
            assertNull(
                "Expected endpoint to be rejected: $endpoint",
                DeepLinkParser.parse("geosweep://open?endpoint=$endpoint"),
            )
            // When paired with another valid param, the unsafe endpoint itself must still be stripped.
            val target = DeepLinkParser.parse("geosweep://open?lat=40.0&lon=-105.0&endpoint=$endpoint")
            assertNull(
                "Expected unsafe endpoint to be stripped: $endpoint",
                target?.ogcEndpoint,
            )
        }
    }

    @Test
    fun allowsPublicDnsHostnameStartingWithZeroLabelAndRejectsIpv4MappedPrivateHosts() {
        val valid = DeepLinkParser.parse("geosweep://open?endpoint=https://0.example.com/ogc")
        assertEquals("https://0.example.com/ogc", valid?.ogcEndpoint)

        assertNull(DeepLinkParser.parse("geosweep://open?endpoint=https://[::ffff:169.254.169.254]/latest"))
        assertNull(DeepLinkParser.parse("geosweep://open?endpoint=https://[::ffff:10.0.0.1]/ogc"))
    }
}
