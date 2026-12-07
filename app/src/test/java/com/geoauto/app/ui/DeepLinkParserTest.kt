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
            "https://geosweep.app/open?mode=observations&endpoint=https://demo.pygeoapi.io/master"
        )
        assertEquals("observations", https?.playbackMode)
        assertEquals("https://demo.pygeoapi.io/master", https?.ogcEndpoint)
    }

    @Test
    fun rejectsUnsupportedSchemesHostsCredentialsAndOutOfRangeValues() {
        assertNull(DeepLinkParser.parse(null))
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse("javascript:alert(1)"))
        assertNull(DeepLinkParser.parse("https://evil.example/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("https://user:pass@geosweep.app/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://other?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://preset?lat=95&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://preset?lat=40&lon=190"))
        assertNull(DeepLinkParser.parse("geosweep://preset?endpoint=https://example.com?token=secret"))
        assertNull(DeepLinkParser.parse("geosweep://preset?preset=bad/../../path"))
    }
}
