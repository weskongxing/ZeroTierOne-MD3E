package io.legado.app.feature.zerotier.vpn

import java.math.BigInteger
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer

object IpPacketUtils {
    const val BROADCAST_MAC: Long = 0xFFFFFFFFFFFFL

    fun getIpVersion(packet: ByteArray): Int {
        if (packet.isEmpty()) return -1
        return (packet[0].toInt() ushr 4) and 0x0F
    }

    fun getSourceIp(packet: ByteArray): InetAddress? {
        return when (getIpVersion(packet)) {
            4 -> if (packet.size >= 20) {
                runCatching { InetAddress.getByAddress(packet.copyOfRange(12, 16)) }.getOrNull()
            } else null
            6 -> if (packet.size >= 40) {
                runCatching { InetAddress.getByAddress(packet.copyOfRange(8, 24)) }.getOrNull()
            } else null
            else -> null
        }
    }

    fun getDestIp(packet: ByteArray): InetAddress? {
        return when (getIpVersion(packet)) {
            4 -> if (packet.size >= 20) {
                runCatching { InetAddress.getByAddress(packet.copyOfRange(16, 20)) }.getOrNull()
            } else null
            6 -> if (packet.size >= 40) {
                runCatching { InetAddress.getByAddress(packet.copyOfRange(24, 40)) }.getOrNull()
            } else null
            else -> null
        }
    }

    fun calculateChecksum(data: ByteArray, initialSum: Long, start: Int, end: Int): Long {
        var sum = initialSum
        var i = start
        var remaining = end - start
        while (remaining > 1) {
            sum += ((data[i].toInt() shl 8) and 0xFF00) or (data[i + 1].toInt() and 0xFF)
            if ((sum and 0xFFFF0000L) != 0L) {
                sum = (sum and 0xFFFFL) + 1L
            }
            i += 2
            remaining -= 2
        }
        if (remaining > 0) {
            sum += (data[i].toInt() shl 8) and 0xFF00
            if ((sum and 0xFFFF0000L) != 0L) {
                sum = (sum and 0xFFFFL) + 1L
            }
        }
        return sum.inv() and 0xFFFFL
    }

    fun addressToNetmask(address: InetAddress, cidr: Int): ByteArray {
        val raw = address.address
        val length = raw.size
        val clampedCidr = cidr.coerceIn(0, length * 8)
        val hostBits = length * 8 - clampedCidr
        if (length == 4) {
            val maskInt = if (clampedCidr == 0) 0 else (-1 shl hostBits)
            return ByteBuffer.allocate(4).putInt(maskInt).array()
        }
        if (clampedCidr == 0) return ByteArray(16)
        val full = ByteArray(16) { -1 }
        val shifted = BigInteger(full).shiftRight(hostBits).shiftLeft(hostBits).toByteArray()
        if (shifted.size == 16) return shifted
        val result = ByteArray(16)
        if (shifted.size > 16) {
            System.arraycopy(shifted, shifted.size - 16, result, 0, 16)
        } else {
            val offset = 16 - shifted.size
            for (idx in 0 until offset) result[idx] = shifted[0]
            System.arraycopy(shifted, 0, result, offset, shifted.size)
        }
        return result
    }

    fun addressToRoute(address: InetAddress, cidr: Int): InetAddress? {
        if (cidr == 0) {
            return runCatching {
                when (address) {
                    is Inet4Address -> InetAddress.getByAddress(ByteArray(4))
                    is Inet6Address -> InetAddress.getByAddress(ByteArray(16))
                    else -> null
                }
            }.getOrNull()
        }
        return addressToRouteNo0Route(address, cidr)
    }

    fun addressToRouteNo0Route(address: InetAddress, cidr: Int): InetAddress? {
        val raw = address.address
        val mask = addressToNetmask(address, cidr)
        if (raw.size != mask.size) return null
        val masked = ByteArray(raw.size) { i -> (raw[i].toInt() and mask[i].toInt()).toByte() }
        return runCatching { InetAddress.getByAddress(masked) }.getOrNull()
    }

    fun multicastAddressToMac(address: InetAddress): Long {
        val raw = address.address
        return when (address) {
            is Inet4Address -> ByteBuffer.wrap(
                byteArrayOf(0, 0, 1, 0, 94, (raw[1].toInt() and 0x7F).toByte(), raw[2], raw[3])
            ).long
            is Inet6Address -> ByteBuffer.wrap(
                byteArrayOf(0, 0, 0x33, 0x33, raw[12], raw[13], raw[14], raw[15])
            ).long
            else -> 0L
        }
    }

    fun ipv6ToSolicitedNodeMulticastMac(address: InetAddress): Long {
        val raw = address.address
        if (raw.size != 16) return 0L
        return ByteBuffer.wrap(
            byteArrayOf(0, 0, 0x33, 0x33, 0xFF.toByte(), raw[13], raw[14], raw[15])
        ).long
    }
}

data class VirtualRoute(
    val address: InetAddress,
    val prefixLength: Int,
    var gateway: InetAddress? = null
) {
    fun belongsToRoute(dest: InetAddress): Boolean {
        if (address.address.size != dest.address.size) return false
        val maskedDest = IpPacketUtils.addressToRoute(dest, prefixLength) ?: return false
        return maskedDest == address
    }
}
