package io.legado.app.feature.zerotier

import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.feature.zerotier.vpn.ArpTable
import io.legado.app.feature.zerotier.vpn.IpPacketUtils
import io.legado.app.feature.zerotier.vpn.VirtualRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ZeroTierCoreLogicTest {

    @Test
    fun unsignedHighBitNetworkIdRoundTripsCorrectly() {
        val highBitHex = "8056c2e21c000001"
        assertTrue(ZeroTierValidators.isValidNetworkId(highBitHex))
        val parsed = ZeroTierValidators.parseNetworkId(highBitHex)
        assertNotNull(parsed)
        assertEquals(highBitHex, ZeroTierValidators.formatNetworkId(parsed!!))

        val maxHex = "ffffffffffffffff"
        val maxParsed = ZeroTierValidators.parseNetworkId(maxHex)
        assertNotNull(maxParsed)
        assertEquals(maxHex, ZeroTierValidators.formatNetworkId(maxParsed!!))

        assertNull(ZeroTierValidators.parseNetworkId("12345"))
        assertNull(ZeroTierValidators.parseNetworkId("zzzzzzzzzzzzzzzz"))
    }

    @Test
    fun nodeIdAndMacFormattingWork() {
        val nodeHex = "a1b2c3d4e5"
        assertTrue(ZeroTierValidators.isValidNodeOrMoonId(nodeHex))
        val parsed = ZeroTierValidators.parseNodeOrMoonId(nodeHex)
        assertNotNull(parsed)
        assertEquals(nodeHex, ZeroTierValidators.formatNodeAddress(parsed!!))
        assertEquals("02:42:ac:11:00:02", ZeroTierValidators.formatMacAddress(0x0242AC110002L))
    }

    @Test
    fun ipv4AndIpv6DnsValidation() {
        assertTrue(ZeroTierValidators.isValidIpv4("1.1.1.1"))
        assertTrue(ZeroTierValidators.isValidIpv4("10.147.20.1"))
        assertFalse(ZeroTierValidators.isValidIpv4("999.1.1.1"))
        assertTrue(ZeroTierValidators.isValidIpv6("2606:4700:4700::1111"))
        assertTrue(ZeroTierValidators.isValidIpv6("fd80::1"))
        assertFalse(ZeroTierValidators.isValidIpv6("not-an-ipv6"))
    }

    @Test
    fun cidrRouteMatchingWorksForIpv4() {
        val networkAddr = InetAddress.getByName("10.147.20.0")
        val route = VirtualRoute(networkAddr, 24)
        assertTrue(route.belongsToRoute(InetAddress.getByName("10.147.20.42")))
        assertFalse(route.belongsToRoute(InetAddress.getByName("10.147.21.42")))
        assertEquals(
            InetAddress.getByName("10.147.20.0"),
            IpPacketUtils.addressToRoute(InetAddress.getByName("10.147.20.99"), 24)
        )
    }

    @Test
    fun arpTableGeneratesAndProcessesRequest() {
        val arp = ArpTable()
        val srcMac = 0x112233445566L
        val srcIp = InetAddress.getByName("10.147.20.10")
        val targetIp = InetAddress.getByName("10.147.20.20")

        val reqPacket = arp.buildRequestPacket(srcMac, srcIp, targetIp)
        assertEquals(28, reqPacket.size)

        val replyTarget = arp.processArpPacket(reqPacket)
        assertNotNull(replyTarget)
        assertEquals(srcMac, replyTarget!!.destMac)
        assertEquals(srcIp, replyTarget.destAddress)
        assertTrue(arp.hasMacForAddress(srcIp))
        assertEquals(srcMac, arp.getMacForAddress(srcIp))
    }
}
