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
            "geosweep://open?lat=52.5200&lon=13.4050&zoom=8.5&preset=satcorps-cloud-eff-particle-size"
        )
        assertEquals(52.5200, customOpen?.latitude ?: 0.0, 0.0001)
        assertEquals(13.4050, customOpen?.longitude ?: 0.0, 0.0001)
        assertEquals(8.5, customOpen?.zoom ?: 0.0, 0.0001)
        assertEquals("satcorps-cloud-eff-particle-size", customOpen?.presetId)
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
}
