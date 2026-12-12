package io.legado.app.feature.zerotier.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.legado.app.App
import io.legado.app.R
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.vpn.VpnStateHolder
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService

abstract class ZeroTierTileService(private val slotIndex: Int) : TileService() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(base))
    }

    class Slot1 : ZeroTierTileService(1)
    class Slot2 : ZeroTierTileService(2)
    class Slot3 : ZeroTierTileService(3)
    class Slot4 : ZeroTierTileService(4)
    class Slot5 : ZeroTierTileService(5)
    class Slot6 : ZeroTierTileService(6)
    class Slot7 : ZeroTierTileService(7)
    class Slot8 : ZeroTierTileService(8)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisual()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileVisual()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val store = (application as App).ztStore
        val slot = store.getTileSlot(slotIndex)
        if (slot == null) {
            refreshTileVisual()
            return
        }

        val snap = VpnStateHolder.current
        val isThisActive = snap.activeNetworkId == slot.networkId &&
            (snap.connectionState == VpnConnectionState.CONNECTED ||
                snap.connectionState == VpnConnectionState.CONNECTING)

        if (isThisActive) {
            ZeroTierVpnService.disconnect(applicationContext)
        } else {
            // Either disconnected or connected to ANOTHER network:
            // ZeroTierVpnService.startConnect seamlessly disconnects the old network and connects this one.
            val prepareIntent = VpnService.prepare(applicationContext)
            if (prepareIntent == null) {
                ZeroTierVpnService.startConnect(applicationContext, slot.networkId)
            } else {
                val relayIntent = Intent(applicationContext, VpnPermissionRelayActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(ZeroTierVpnService.EXTRA_NETWORK_ID, slot.networkId)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = PendingIntent.getActivity(
                        this,
                        1000 + slotIndex,
                        relayIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(relayIntent)
                }
            }
        }
        refreshTileVisual()
    }

    private fun refreshTileVisual() {
        val tile = qsTile ?: return
        val localized = AppLanguageManager.localizedContext(this)
        val store = (application as App).ztStore
        val slot = store.getTileSlot(slotIndex)
        if (slot == null) {
            tile.label = localized.getString(R.string.zt_tile_unbound_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = localized.getString(R.string.zt_tile_unbound_subtitle)
            }
            tile.state = Tile.STATE_UNAVAILABLE
            tile.updateTile()
            return
        }

        val network = store.findNetwork(slot.networkId)
        val label = slot.customLabel.ifBlank {
            network?.name?.ifBlank { slot.networkIdHex.take(10) } ?: slot.networkIdHex.take(10)
        }
        val snap = VpnStateHolder.current
        val isThisNetwork = snap.activeNetworkId == slot.networkId
        val isOtherNetworkActive = snap.activeNetworkId != null &&
            snap.activeNetworkId != slot.networkId &&
            (snap.connectionState == VpnConnectionState.CONNECTED ||
                snap.connectionState == VpnConnectionState.CONNECTING)

        tile.label = label
        when {
            isThisNetwork && snap.connectionState == VpnConnectionState.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val ip = snap.liveNetworkDetail?.assignedAddresses?.firstOrNull()?.substringBefore('/')
                    tile.subtitle = if (ip != null) {
                        localized.getString(R.string.zt_tile_connected_ip, ip)
                    } else {
                        localized.getString(R.string.zt_connected)
                    }
                }
            }
            isThisNetwork && snap.connectionState == VpnConnectionState.CONNECTING -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = localized.getString(R.string.zt_connecting_ellipsis)
                }
            }
            isOtherNetworkActive -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = localized.getString(R.string.zt_tile_tap_to_switch)
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = localized.getString(R.string.zt_disconnected)
                }
            }
        }
        tile.updateTile()
    }
}
