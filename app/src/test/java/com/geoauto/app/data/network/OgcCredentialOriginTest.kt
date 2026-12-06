package com.geoauto.app.data.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OgcCredentialOriginTest {
    @Test
    fun credentialsAreScopedToHttpsSchemeHostAndPort() {
        val origin = "https://ogc.example"

        assertTrue(
            hasExactHttpsOrigin(
                origin,
                "https://ogc.example/collections/wind?f=json".toHttpUrl()
            )
        )
        assertTrue(
            hasExactHttpsOrigin(
                origin,
                "https://ogc.example:443/tiles".toHttpUrl()
            )
        )
        assertFalse(hasExactHttpsOrigin(origin, "http://ogc.example/tiles".toHttpUrl()))
        assertFalse(hasExactHttpsOrigin(origin, "https://other.example/tiles".toHttpUrl()))
        assertFalse(hasExactHttpsOrigin(origin, "https://sub.ogc.example/tiles".toHttpUrl()))
        assertFalse(hasExactHttpsOrigin(origin, "https://ogc.example:8443/tiles".toHttpUrl()))
    }

    @Test
    fun originMustBeBareAndHttps() {
        val requestUrl = "https://ogc.example/tiles".toHttpUrl()

        assertFalse(hasExactHttpsOrigin("http://ogc.example", requestUrl))
        assertFalse(hasExactHttpsOrigin("https://ogc.example/path", requestUrl))
        assertFalse(hasExactHttpsOrigin("https://user@ogc.example", requestUrl))
    }
}
