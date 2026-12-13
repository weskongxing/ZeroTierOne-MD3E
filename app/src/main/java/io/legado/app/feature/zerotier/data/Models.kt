package io.legado.app.feature.zerotier.data

import kotlinx.serialization.Serializable

@Serializable
enum class DnsMode {
    NO_DNS,
    NETWORK_DNS,
    CUSTOM_DNS
}

@Serializable
enum class ThemeMode {
    FOLLOW_SYSTEM,
    LIGHT,
    DARK
}

@Serializable
data class NetworkRecord(
    val networkId: Long,
    val networkIdHex: String,
    val name: String = "",
    val routeViaZeroTier: Boolean = false,
    val dnsMode: DnsMode = DnsMode.NO_DNS,
    val customDnsV4Primary: String = "",
    val customDnsV4Secondary: String = "",
    val customDnsV6Primary: String = "",
    val customDnsV6Secondary: String = "",
    val lastConnectedAt: Long = 0L
) {
    val displayName: String
        get() = name.ifBlank { networkIdHex }

    fun customDnsServers(): List<String> = listOf(
        customDnsV4Primary,
        customDnsV4Secondary,
        customDnsV6Primary,
        customDnsV6Secondary
    ).map { it.trim() }.filter { it.isNotEmpty() }
}

@Serializable
data class MoonOrbitRecord(
    val worldId: Long,
    val worldIdHex: String,
    val seed: Long,
    val seedHex: String,
    val label: String = "",
    val fromFile: Boolean = false
)

@Serializable
data class QuickTileSlot(
    val slotIndex: Int, // 1..8
    val networkId: Long,
    val networkIdHex: String,
    val customLabel: String = ""
)

@Serializable
data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.FOLLOW_SYSTEM,
    val useSystemDynamicColor: Boolean = true,
    val customSeedColorArgb: Long = 0xFF386A20L,
    val amoledPureBlack: Boolean = false,
    // Template-aligned TopBar progressive blur & Liquid Glass settings
    val useFlexibleTopAppBar: Boolean = true,
    val enableTopBarBlur: Boolean = true,
    val enableTopBarProgressiveBlur: Boolean = true,
    val topBarLiquidGlassButtons: Boolean = true,
    val topBarBlurRadius: Int = 24,
    val topBarBlurAlpha: Int = 73,
    // Template-aligned Floating BottomBar Liquid Glass settings
    val enableBottomBarLiquidGlass: Boolean = true,
    val bottomBarLensRadius: Float = 24f,
    val bottomBarBlurRadius: Int = 8,
    val bottomBarBlurAlpha: Int = 40
)

@Serializable
data class AppSettings(
    val appearance: AppearanceSettings = AppearanceSettings(),
    val hideFromRecents: Boolean = false,
    val useCellularData: Boolean = false,
    val disableIpv6: Boolean = false,
    val disableConnectivityCheck: Boolean = false,
    val useCustomPlanet: Boolean = false,
    val customPlanetSource: String = "",
    val nodeIdHex: String = ""
)

@Serializable
data class PersistedState(
    val networks: List<NetworkRecord> = emptyList(),
    val moons: List<MoonOrbitRecord> = emptyList(),
    val tileSlots: List<QuickTileSlot> = emptyList(),
    val settings: AppSettings = AppSettings()
)

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class LiveNetworkStatus {
    REQUESTING_CONFIGURATION,
    OK,
    ACCESS_DENIED,
    NOT_FOUND,
    PORT_ERROR,
    CLIENT_TOO_OLD,
    AUTHENTICATION_REQUIRED,
    UNKNOWN
}

enum class LivePeerRole {
    LEAF,
    MOON,
    PLANET
}

data class LiveNetworkDetail(
    val networkId: Long,
    val networkIdHex: String,
    val name: String,
    val status: LiveNetworkStatus,
    val type: String,
    val macAddress: String,
    val mtu: Int,
    val broadcastEnabled: Boolean,
    val bridgeEnabled: Boolean,
    val assignedAddresses: List<String>,
    val managedRoutes: List<String>,
    val dnsDomain: String,
    val dnsServers: List<String>
)

data class LivePeerInfo(
    val addressHex: String,
    val role: LivePeerRole,
    val latencyMs: Int,
    val version: String,
    val activePath: String,
    val isDirect: Boolean,
    val pathCount: Int
)

data class ZeroTierRuntimeSnapshot(
    val connectionState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val activeNetworkId: Long? = null,
    val nodeIdHex: String = "",
    val nodeOnline: Boolean = false,
    val coreVersion: String = "1.12.2",
    val liveNetworkDetail: LiveNetworkDetail? = null,
    val peers: List<LivePeerInfo> = emptyList(),
    val lastError: String? = null,
    val connectedSinceMs: Long? = null
)
