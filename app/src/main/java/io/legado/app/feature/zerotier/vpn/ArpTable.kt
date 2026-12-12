package io.legado.app.feature.zerotier.vpn

import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

data class ArpReplyTarget(
    val destMac: Long,
    val destAddress: InetAddress
)

class ArpTable {
    companion object {
        private const val ENTRY_TIMEOUT_MS = 120_000L
        private const val OP_REQUEST = 1
        private const val OP_REPLY = 2
    }

    private data class Entry(val mac: Long, val address: InetAddress, @Volatile var lastSeenMs: Long)

    private val byIp = ConcurrentHashMap<InetAddress, Entry>()
    private val byMac = ConcurrentHashMap<Long, Entry>()

    fun setAddress(address: InetAddress, mac: Long) {
        val now = System.currentTimeMillis()
        val entry = Entry(mac, address, now)
        byIp[address] = entry
        byMac[mac] = entry
        evictExpired(now)
    }

    fun hasMacForAddress(address: InetAddress): Boolean {
        val entry = byIp[address] ?: return false
        if (System.currentTimeMillis() - entry.lastSeenMs > ENTRY_TIMEOUT_MS) {
            removeEntry(entry)
            return false
        }
        return true
    }

    fun getMacForAddress(address: InetAddress): Long {
        val entry = byIp[address] ?: return -1L
        val now = System.currentTimeMillis()
        if (now - entry.lastSeenMs > ENTRY_TIMEOUT_MS) {
            removeEntry(entry)
            return -1L
        }
        entry.lastSeenMs = now
        return entry.mac
    }

    fun clear() {
        byIp.clear()
        byMac.clear()
    }

    fun buildRequestPacket(srcMac: Long, srcIp: InetAddress, targetIp: InetAddress): ByteArray =
        buildArpPacket(OP_REQUEST, srcMac, 0L, srcIp, targetIp)

    fun buildReplyPacket(
        srcMac: Long,
        srcIp: InetAddress,
        dstMac: Long,
        dstIp: InetAddress
    ): ByteArray = buildArpPacket(OP_REPLY, srcMac, dstMac, srcIp, dstIp)

    private fun buildArpPacket(
        op: Int,
        srcMac: Long,
        dstMac: Long,
        srcIp: InetAddress,
        dstIp: InetAddress
    ): ByteArray {
        val packet = ByteArray(28)
        packet[0] = 0
        packet[1] = 1 // Ethernet
        packet[2] = 8
        packet[3] = 0 // IPv4
        packet[4] = 6 // MAC len
        packet[5] = 4 // IP len
        packet[6] = 0
        packet[7] = op.toByte()
        val srcMacBytes = ByteBuffer.allocate(8).putLong(srcMac).array()
        val dstMacBytes = ByteBuffer.allocate(8).putLong(dstMac).array()
        System.arraycopy(srcMacBytes, 2, packet, 8, 6)
        System.arraycopy(srcIp.address, 0, packet, 14, 4)
        System.arraycopy(dstMacBytes, 2, packet, 18, 6)
        System.arraycopy(dstIp.address, 0, packet, 24, 4)
        return packet
    }

    fun processArpPacket(packetData: ByteArray): ArpReplyTarget? {
        if (packetData.size < 28) return null
        val rawSrcMac = ByteArray(8)
        System.arraycopy(packetData, 8, rawSrcMac, 2, 6)
        val rawSrcIp = packetData.copyOfRange(14, 18)

        val rawDstMac = ByteArray(8)
        System.arraycopy(packetData, 18, rawDstMac, 2, 6)
        val rawDstIp = packetData.copyOfRange(24, 28)

        val srcMac = ByteBuffer.wrap(rawSrcMac).long
        val dstMac = ByteBuffer.wrap(rawDstMac).long
        val srcIp = runCatching { InetAddress.getByAddress(rawSrcIp) }.getOrNull()
        val dstIp = runCatching { InetAddress.getByAddress(rawDstIp) }.getOrNull()

        if (srcMac != 0L && srcIp != null) setAddress(srcIp, srcMac)
        if (dstMac != 0L && dstIp != null) setAddress(dstIp, dstMac)

        val op = packetData[7].toInt() and 0xFF
        return if (op == OP_REQUEST && srcMac != 0L && srcIp != null) {
            ArpReplyTarget(srcMac, srcIp)
        } else {
            null
        }
    }

    private fun removeEntry(entry: Entry) {
        byIp.remove(entry.address, entry)
        byMac.remove(entry.mac, entry)
    }

    private fun evictExpired(now: Long) {
        if (byIp.size < 64) return
        byIp.values.forEach { entry ->
            if (now - entry.lastSeenMs > ENTRY_TIMEOUT_MS) {
                removeEntry(entry)
            }
        }
    }
}
