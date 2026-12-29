package com.geoauto.app.networking

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class OriginDnsTest {
    private val publicAddress = InetAddress.getByName("192.0.2.1")
    private var answers = listOf(publicAddress)
    private val dns = OriginDns(object : Dns {
        override fun lookup(hostname: String) = answers
    })

    @Test
    fun everyCandidateIsCheckedAgainOnReconnection() {
        val host = "tiles.example.test"
        assertEquals(answers, dns.lookup(host))
        for (restricted in listOf("127.0.0.1", "10.0.0.1", "100.64.0.1", "169.254.1.1",
            "192.168.1.1", "fc00::1", "fe90::1", "::", "::1", "ff02::1")) {
            answers = listOf(publicAddress, InetAddress.getByName(restricted))
            assertThrows(UnknownHostException::class.java) { dns.lookup(host) }
        }
    }

    @Test
    fun tailscaleMagicDnsAllowsCgnatOnlyAndBlocksOtherPrivateRanges() {
        val cgnat = InetAddress.getByName("100.64.0.1")
        answers = listOf(cgnat)
        assertEquals(answers, dns.lookup("node.example.ts.net"))
        for (restricted in listOf("127.0.0.1", "10.0.0.1", "169.254.1.1", "192.168.1.1", "172.16.0.1")) {
            answers = listOf(InetAddress.getByName(restricted))
            assertThrows(UnknownHostException::class.java) { dns.lookup("node.example.ts.net") }
        }
    }

    @Test
    fun explicitLocalRoutesRemainUsableAndLocalNamesCannotBecomeLoopback() {
        answers = listOf(InetAddress.getByName("192.168.1.2"))
        assertEquals(answers, dns.lookup("192.168.1.2"))
        assertEquals(answers, dns.lookup("weather.local"))
        answers = listOf(InetAddress.getByName("127.0.0.1"))
        assertEquals(answers, dns.lookup("127.0.0.1"))
        assertThrows(UnknownHostException::class.java) { dns.lookup("weather.local") }
    }
}
