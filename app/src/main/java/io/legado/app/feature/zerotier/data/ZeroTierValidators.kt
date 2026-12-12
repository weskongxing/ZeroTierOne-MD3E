package io.legado.app.feature.zerotier.data

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

object ZeroTierValidators {

    private val hexRegex = Regex("^[0-9a-fA-F]+$")
    private val ipv4Regex = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )

    fun sanitizeHexInput(input: String, maxLength: Int): String =
        input.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            .lowercase()
            .take(maxLength)

    fun isValidNetworkId(hex: String): Boolean =
        hex.length == 16 && hexRegex.matches(hex)

    fun parseNetworkId(hex: String): Long? {
        val cleaned = hex.trim().lowercase()
        if (!isValidNetworkId(cleaned)) return null
        return runCatching { java.lang.Long.parseUnsignedLong(cleaned, 16) }.getOrNull()
    }

    fun formatNetworkId(networkId: Long): String =
        java.lang.Long.toUnsignedString(networkId, 16).padStart(16, '0')

    fun isValidNodeOrMoonId(hex: String): Boolean =
        hex.length == 10 && hexRegex.matches(hex)

    fun parseNodeOrMoonId(hex: String): Long? {
        val cleaned = hex.trim().lowercase()
        if (!isValidNodeOrMoonId(cleaned)) return null
        return runCatching { java.lang.Long.parseUnsignedLong(cleaned, 16) }.getOrNull()
    }

    fun formatNodeAddress(address: Long): String =
        java.lang.Long.toUnsignedString(address, 16).padStart(10, '0')

    fun formatMacAddress(mac: Long): String {
        val hex = java.lang.Long.toUnsignedString(mac and 0xFFFFFFFFFFFFL, 16).padStart(12, '0')
        return hex.chunked(2).joinToString(":")
    }

    fun isValidIpv4(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return true
        return ipv4Regex.matches(trimmed)
    }

    fun isValidIpv6(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return true
        if (!trimmed.contains(':')) return false
        return runCatching {
            val addr = InetAddress.getByName(trimmed)
            addr is Inet6Address
        }.getOrDefault(false)
    }

    fun isValidIp(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        return if (trimmed.contains(':')) isValidIpv6(trimmed) else isValidIpv4(trimmed)
    }

    fun parseInetAddressOrNull(value: String): InetAddress? {
        val trimmed = value.trim()
        if (!isValidIp(trimmed)) return null
        return runCatching {
            val addr = InetAddress.getByName(trimmed)
            if (addr is Inet4Address || addr is Inet6Address) addr else null
        }.getOrNull()
    }
}
