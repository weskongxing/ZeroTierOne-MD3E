package io.legado.app.feature.zerotier.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.App
import io.legado.app.R
import io.legado.app.feature.zerotier.data.DnsMode
import io.legado.app.feature.zerotier.data.MoonOrbitRecord
import io.legado.app.feature.zerotier.data.NetworkRecord
import io.legado.app.feature.zerotier.data.PersistedState
import io.legado.app.feature.zerotier.data.QuickTileSlot
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierRuntimeSnapshot
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.system.RecentsCardController
import io.legado.app.feature.zerotier.tiles.TileSlotManager
import io.legado.app.feature.zerotier.vpn.VpnStateHolder
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 由 MainActivity 提供，发起带 VpnService.prepare 权限检查的网络连接或热切换。 */
val LocalVpnConnectRequester = staticCompositionLocalOf<(Long) -> Unit> { {} }

class ZeroTierViewModel(application: Application) : AndroidViewModel(application) {

    private val app: App = application as App
    private val store = app.ztStore

    val persisted: StateFlow<PersistedState> = store.state
    val runtime: StateFlow<ZeroTierRuntimeSnapshot> = VpnStateHolder.snapshot

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private fun str(@StringRes resId: Int, vararg args: Any): String =
        AppLanguageManager.localizedContext(app).getString(resId, *args)

    fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    fun joinNetwork(
        networkIdRaw: String,
        routeViaZeroTier: Boolean,
        dnsMode: DnsMode,
        dnsV4Primary: String,
        dnsV4Secondary: String,
        dnsV6Primary: String,
        dnsV6Secondary: String,
        onJoined: (Long) -> Unit,
    ) {
        val parsedId = ZeroTierValidators.parseNetworkId(networkIdRaw)
        if (parsedId == null) {
            emitMessage(str(R.string.zt_msg_invalid_network_id))
            return
        }
        val normalizedHex = ZeroTierValidators.formatNetworkId(parsedId)
        if (dnsMode == DnsMode.CUSTOM_DNS) {
            val v4List = listOf(dnsV4Primary, dnsV4Secondary).map { it.trim() }.filter { it.isNotEmpty() }
            val v6List = listOf(dnsV6Primary, dnsV6Secondary).map { it.trim() }.filter { it.isNotEmpty() }
            if (v4List.isEmpty() && v6List.isEmpty()) {
                emitMessage(str(R.string.zt_msg_dns_empty))
                return
            }
            if (v4List.any { !ZeroTierValidators.isValidIpv4(it) }) {
                emitMessage(str(R.string.zt_msg_invalid_ipv4_dns))
                return
            }
            if (v6List.any { !ZeroTierValidators.isValidIpv6(it) }) {
                emitMessage(str(R.string.zt_msg_invalid_ipv6_dns))
                return
            }
        }
        val existing = store.findNetwork(parsedId)
        val record = (existing ?: NetworkRecord(networkId = parsedId, networkIdHex = normalizedHex)).copy(
            routeViaZeroTier = routeViaZeroTier,
            dnsMode = dnsMode,
            customDnsV4Primary = dnsV4Primary.trim(),
            customDnsV4Secondary = dnsV4Secondary.trim(),
            customDnsV6Primary = dnsV6Primary.trim(),
            customDnsV6Secondary = dnsV6Secondary.trim(),
        )
        store.upsertNetwork(record)
        emitMessage(str(R.string.zt_msg_network_saved, normalizedHex))
        onJoined(parsedId)
    }

    fun setRouteViaZeroTier(networkId: Long, enabled: Boolean) {
        val existing = store.findNetwork(networkId) ?: return
        if (existing.routeViaZeroTier == enabled) return
        store.upsertNetwork(existing.copy(routeViaZeroTier = enabled))
        if (runtime.value.activeNetworkId == networkId &&
            runtime.value.connectionState == VpnConnectionState.CONNECTED
        ) {
            ZeroTierVpnService.reconfigure(app, networkId)
            emitMessage(str(R.string.zt_msg_config_reapplied))
        }
    }

    fun updateNetworkConfig(
        networkId: Long,
        routeViaZeroTier: Boolean,
        dnsMode: DnsMode,
        dnsV4Primary: String,
        dnsV4Secondary: String,
        dnsV6Primary: String,
        dnsV6Secondary: String,
    ) {
        val existing = store.findNetwork(networkId) ?: return
        if (dnsMode == DnsMode.CUSTOM_DNS) {
            val v4List = listOf(dnsV4Primary, dnsV4Secondary).map { it.trim() }.filter { it.isNotEmpty() }
            val v6List = listOf(dnsV6Primary, dnsV6Secondary).map { it.trim() }.filter { it.isNotEmpty() }
            if (v4List.isEmpty() && v6List.isEmpty()) {
                emitMessage(str(R.string.zt_msg_dns_empty))
                return
            }
            if (v4List.any { !ZeroTierValidators.isValidIpv4(it) }) {
                emitMessage(str(R.string.zt_msg_invalid_ipv4_dns))
                return
            }
            if (v6List.any { !ZeroTierValidators.isValidIpv6(it) }) {
                emitMessage(str(R.string.zt_msg_invalid_ipv6_dns))
                return
            }
        }
        store.upsertNetwork(
            existing.copy(
                routeViaZeroTier = routeViaZeroTier,
                dnsMode = dnsMode,
                customDnsV4Primary = dnsV4Primary.trim(),
                customDnsV4Secondary = dnsV4Secondary.trim(),
                customDnsV6Primary = dnsV6Primary.trim(),
                customDnsV6Secondary = dnsV6Secondary.trim(),
            ),
        )
        if (runtime.value.activeNetworkId == networkId &&
            runtime.value.connectionState == VpnConnectionState.CONNECTED
        ) {
            ZeroTierVpnService.reconfigure(app, networkId)
            emitMessage(str(R.string.zt_msg_config_reapplied))
        } else {
            emitMessage(str(R.string.zt_msg_config_saved))
        }
    }

    fun deleteNetwork(networkId: Long) {
        if (runtime.value.activeNetworkId == networkId &&
            (runtime.value.connectionState == VpnConnectionState.CONNECTED ||
                runtime.value.connectionState == VpnConnectionState.CONNECTING)
        ) {
            ZeroTierVpnService.disconnect(app)
        }
        val freedSlots = store.deleteNetwork(networkId)
        freedSlots.forEach { slotIdx ->
            TileSlotManager.setSlotEnabled(app, slotIdx, false)
        }
        TileSlotManager.requestRefreshAll(app)
        emitMessage(str(R.string.zt_msg_network_deleted))
    }

    fun disconnectActiveNetwork() {
        ZeroTierVpnService.disconnect(app)
    }

    fun refreshPeers() {
        ZeroTierVpnService.refreshPeers(app)
        emitMessage(str(R.string.zt_msg_refreshing_peers))
    }

    fun orbitMoonManual(worldIdHexRaw: String, seedHexRaw: String, label: String) {
        val worldId = ZeroTierValidators.parseNodeOrMoonId(worldIdHexRaw)
        val seed = if (seedHexRaw.isBlank()) worldId else ZeroTierValidators.parseNodeOrMoonId(seedHexRaw)
        if (worldId == null || seed == null) {
            emitMessage(str(R.string.zt_msg_invalid_moon_id))
            return
        }
        val worldHex = ZeroTierValidators.formatNodeAddress(worldId)
        val seedHex = ZeroTierValidators.formatNodeAddress(seed)
        store.upsertMoon(
            MoonOrbitRecord(
                worldId = worldId,
                worldIdHex = worldHex,
                seed = seed,
                seedHex = seedHex,
                label = label.trim(),
                fromFile = false,
            ),
        )
        ZeroTierVpnService.orbitMoon(app, worldId, seed)
        emitMessage(str(R.string.zt_msg_moon_added, worldHex))
    }

    fun importMoonFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveDisplayName(context, uri) ?: "imported.moon"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error(str(R.string.zt_msg_moon_read_failed))
                    store.importMoonBytes(fileName, bytes).getOrThrow()
                }
            }
            result.onSuccess { moon ->
                ZeroTierVpnService.orbitMoon(app, moon.worldId, moon.seed)
                emitMessage(str(R.string.zt_msg_moon_imported, moon.worldIdHex))
            }.onFailure { err ->
                emitMessage(err.message ?: str(R.string.zt_msg_moon_import_failed))
            }
        }
    }

    fun removeMoon(moon: MoonOrbitRecord) {
        store.removeMoon(moon.worldId)
        ZeroTierVpnService.deorbitMoon(app, moon.worldId)
        emitMessage(str(R.string.zt_msg_moon_removed, moon.worldIdHex))
    }

    fun importCustomPlanetFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveDisplayName(context, uri) ?: "planet"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error(str(R.string.zt_msg_planet_read_failed))
                    store.saveCustomPlanetBytes(bytes, str(R.string.zt_msg_planet_local_prefix, fileName)).getOrThrow()
                }
            }
            result.onSuccess {
                ZeroTierVpnService.reloadPlanet(app)
                emitMessage(str(R.string.zt_msg_planet_imported))
            }.onFailure { err ->
                emitMessage(err.message ?: str(R.string.zt_msg_planet_import_failed))
            }
        }
    }

    fun downloadCustomPlanet(url: String) {
        if (!url.trim().startsWith("http://") && !url.trim().startsWith("https://")) {
            emitMessage(str(R.string.zt_msg_planet_url_invalid))
            return
        }
        viewModelScope.launch {
            val result = store.downloadCustomPlanet(url)
            result.onSuccess {
                ZeroTierVpnService.reloadPlanet(app)
                emitMessage(str(R.string.zt_msg_planet_downloaded))
            }.onFailure { err ->
                emitMessage(err.message ?: str(R.string.zt_msg_planet_download_failed))
            }
        }
    }

    fun setUseCustomPlanet(enabled: Boolean) {
        if (enabled && !store.hasCustomPlanetFile()) {
            emitMessage(str(R.string.zt_msg_planet_missing))
            return
        }
        store.updateSettings { it.copy(useCustomPlanet = enabled) }
        ZeroTierVpnService.reloadPlanet(app)
        emitMessage(if (enabled) str(R.string.zt_msg_planet_switched_custom) else str(R.string.zt_msg_planet_switched_official))
    }

    fun bindQuickTile(
        context: Context,
        networkId: Long,
        customLabel: String,
        requestSystemAdd: Boolean = false,
    ) {
        val result = store.allocateTileSlot(networkId, customLabel)
        result.onSuccess { slot ->
            val network = store.findNetwork(networkId)
            val label = slot.customLabel.ifBlank { network?.displayName ?: slot.networkIdHex.take(10) }
            if (requestSystemAdd) {
                TileSlotManager.requestAddTileToQuickSettings(context, slot.slotIndex, label) { msg ->
                    emitMessage(msg)
                }
            } else {
                TileSlotManager.setSlotEnabled(app, slot.slotIndex, true)
                emitMessage(str(R.string.zt_msg_tile_enabled, label, slot.slotIndex))
            }
            TileSlotManager.requestRefreshAll(app)
        }.onFailure { err ->
            emitMessage(err.message ?: str(R.string.zt_msg_tile_bind_failed))
        }
    }

    fun updateQuickTileLabel(slotIndex: Int, newLabel: String) {
        store.updateTileSlotLabel(slotIndex, newLabel)
        TileSlotManager.requestRefreshAll(app)
        emitMessage(str(R.string.zt_msg_tile_renamed))
    }

    fun removeQuickTile(slot: QuickTileSlot) {
        store.removeTileSlot(slot.slotIndex)
        TileSlotManager.setSlotEnabled(app, slot.slotIndex, false)
        TileSlotManager.requestRefreshAll(app)
        emitMessage(str(R.string.zt_msg_tile_removed, slot.slotIndex))
    }

    fun requestAddExistingTile(context: Context, slot: QuickTileSlot) {
        val network = store.findNetwork(slot.networkId)
        val label = slot.customLabel.ifBlank { network?.displayName ?: slot.networkIdHex.take(10) }
        TileSlotManager.requestAddTileToQuickSettings(context, slot.slotIndex, label) { msg ->
            emitMessage(msg)
        }
    }

    fun setHideFromRecents(context: Context, enabled: Boolean) {
        store.updateSettings { it.copy(hideFromRecents = enabled) }
        RecentsCardController.apply(context, enabled)
        emitMessage(if (enabled) str(R.string.zt_msg_recents_hidden) else str(R.string.zt_msg_recents_shown))
    }

    fun setUseCellularData(enabled: Boolean) {
        store.updateSettings { it.copy(useCellularData = enabled) }
        emitMessage(if (enabled) str(R.string.zt_msg_cellular_enabled) else str(R.string.zt_msg_cellular_disabled))
    }

    fun setDisableIpv6(enabled: Boolean) {
        store.updateSettings { it.copy(disableIpv6 = enabled) }
        val activeId = runtime.value.activeNetworkId
        if (activeId != null && runtime.value.connectionState == VpnConnectionState.CONNECTED) {
            ZeroTierVpnService.reconfigure(app, activeId)
        }
        emitMessage(if (enabled) str(R.string.zt_msg_ipv6_disabled) else str(R.string.zt_msg_ipv6_enabled))
    }

    fun setDisableConnectivityCheck(enabled: Boolean) {
        store.updateSettings { it.copy(disableConnectivityCheck = enabled) }
        emitMessage(
            if (enabled) str(R.string.zt_msg_conn_check_disabled)
            else str(R.string.zt_msg_conn_check_enabled)
        )
    }

    fun resetNodeIdentity() {
        ZeroTierVpnService.disconnect(app)
        store.resetIdentityFiles()
        VpnStateHolder.update { it.copy(nodeIdHex = "", nodeOnline = false, peers = emptyList()) }
        app.probeNativeCoreIdentity()
        emitMessage(str(R.string.zt_msg_identity_reset))
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
