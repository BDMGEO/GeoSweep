package com.geoauto.app.networking

import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpResponseSupportTest {
    private fun body(declared: Long) = object : ResponseBody() {
        private val bytes = Buffer().writeUtf8("abc")
        override fun contentType() = null
        override fun contentLength() = declared
        override fun source() = bytes
    }

    @Test fun byteLimitAppliesToDeclaredAndActualLengths() {
        for (length in listOf(-1L, 1L, 3L)) {
            assertArrayEquals("abc".encodeToByteArray(), body(length).readBoundedBytes(3))
            assertNull(body(length).readBoundedBytes(2))
            assertEquals("abc", body(length).readBoundedUtf8(3L))
            assertNull(body(length).readBoundedUtf8(2L))
        }
        assertNull(body(4L).readBoundedBytes(3))
        assertEquals("abc", body(-1L).readBoundedUtf8(Long.MAX_VALUE))
    }

    @Test fun retryDateUsesSuppliedClockAndLeavesNumericPolicyToCaller() {
        val date = "Thu, 1 Jan 1970 00:00:10 GMT"
        assertEquals(8L, retryAfterSeconds(date, 1500L))
        assertEquals(1L, retryAfterSeconds(date, 12000L))
        assertEquals(450L, retryAfterSeconds(" 450 ", 0L))
        assertNull(retryAfterSeconds("invalid", 0L))
    }
}
