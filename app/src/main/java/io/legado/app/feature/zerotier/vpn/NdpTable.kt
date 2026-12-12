package io.legado.app.feature.zerotier.vpn

import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

class NdpTable {
    companion object {
        private const val ENTRY_TIMEOUT_MS = 120_000L
    }

    private data class Entry(val mac: Long, val address: InetAddress, @Volatile var lastSeenMs: Long)

    private val byIp = ConcurrentHashMap<InetAddress, Entry>()
    private val byMac = ConcurrentHashMap<Long, Entry>()

    fun setAddress(address: InetAddress, mac: Long) {
        val now = System.currentTimeMillis()
        val entry = Entry(mac, address, now)
        byIp[address] = entry
        byMac[mac] = entry
    }

    fun hasMacForAddress(address: InetAddress): Boolean {
        val entry = byIp[address] ?: return false
        if (System.currentTimeMillis() - entry.lastSeenMs > ENTRY_TIMEOUT_MS) {
            byIp.remove(entry.address, entry)
            byMac.remove(entry.mac, entry)
            return false
        }
        return true
    }

    fun getMacForAddress(address: InetAddress): Long {
        val entry = byIp[address] ?: return -1L
        val now = System.currentTimeMillis()
        if (now - entry.lastSeenMs > ENTRY_TIMEOUT_MS) {
            byIp.remove(entry.address, entry)
            byMac.remove(entry.mac, entry)
            return -1L
        }
        entry.lastSeenMs = now
        return entry.mac
    }

    fun clear() {
        byIp.clear()
        byMac.clear()
    }

    fun buildNeighborSolicitationPacket(
        srcIp: InetAddress,
        targetIp: InetAddress,
        localMac: Long
    ): ByteArray {
        val packet = ByteArray(72)
        // IPv6 pseudo-header for ICMPv6 checksum
        System.arraycopy(srcIp.address, 0, packet, 0, 16)
        System.arraycopy(targetIp.address, 0, packet, 16, 16)
        System.arraycopy(ByteBuffer.allocate(4).putInt(32).array(), 0, packet, 32, 4)
        packet[39] = 58 // ICMPv6
        // ICMPv6 Neighbor Solicitation (type 135 = -121)
        packet[40] = (-121).toByte()
        System.arraycopy(targetIp.address, 0, packet, 48, 16)
        val macBytes = ByteBuffer.allocate(8).putLong(localMac).array()
        packet[64] = 1 // Source Link-Layer Address option
        packet[65] = 1 // Length in units of 8 octets
        System.arraycopy(macBytes, 2, packet, 66, 6)

        val checksum = IpPacketUtils.calculateChecksum(packet, 0L, 0, 72).toShort()
        System.arraycopy(ByteBuffer.allocate(2).putShort(checksum).array(), 0, packet, 42, 2)

        // Replace pseudo-header with actual IPv6 header
        for (i in 0 until 40) packet[i] = 0
        packet[0] = 0x60 // Version 6
        System.arraycopy(ByteBuffer.allocate(2).putShort(32).array(), 0, packet, 4, 2)
        packet[6] = 58 // Next Header: ICMPv6
        packet[7] = (-1).toByte() // Hop Limit: 255
        System.arraycopy(srcIp.address, 0, packet, 8, 16)
        System.arraycopy(targetIp.address, 0, packet, 24, 16)
        return packet
    }
}
