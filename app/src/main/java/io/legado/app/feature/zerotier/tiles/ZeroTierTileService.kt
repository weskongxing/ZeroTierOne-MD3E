package io.legado.app.feature.zerotier.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.legado.app.App
import io.legado.app.R
import io.legado.app.feature.zerotier.data.LiveNetworkStatus
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.vpn.VpnStateHolder
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

abstract class ZeroTierTileService(private val slotIndex: Int) : TileService() {

    companion object {
        private const val CLICK_DEBOUNCE_MS = 450L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateObserveJob: Job? = null
    private var lastClickElapsedMs: Long = 0L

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
        startObservingLiveState()
    }

    override fun onStopListening() {
        stateObserveJob?.cancel()
        stateObserveJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        stateObserveJob?.cancel()
        stateObserveJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileVisual()
    }

    private fun startObservingLiveState() {
        stateObserveJob?.cancel()
        val store = (application as App).ztStore
        stateObserveJob = serviceScope.launch {
            combine(VpnStateHolder.snapshot, store.state) { snap, persisted ->
                snap to persisted
            }.collect {
                refreshTileVisual()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { handleTileClick() }
        } else {
            handleTileClick()
        }
    }

    private fun handleTileClick() {
        if (stateObserveJob?.isActive != true) {
            startObservingLiveState()
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickElapsedMs < CLICK_DEBOUNCE_MS) {
            refreshTileVisual()
            return
        }
        lastClickElapsedMs = now

        val store = (application as App).ztStore
        val slot = store.getTileSlot(slotIndex)
        if (slot == null) {
            refreshTileVisual()
            return
        }

        val snap = VpnStateHolder.current
        val isServiceAlive = ZeroTierVpnService.runningInstance != null
        val isThisActive = isServiceAlive &&
            snap.activeNetworkId == slot.networkId &&
            (snap.connectionState == VpnConnectionState.CONNECTED ||
                snap.connectionState == VpnConnectionState.CONNECTING)

        if (isThisActive) {
            val stopped = ZeroTierVpnService.disconnect(applicationContext)
            if (!stopped) {
                launchRelayActivity(
                    relayAction = VpnPermissionRelayActivity.ACTION_RELAY_DISCONNECT,
                    networkId = slot.networkId
                )
            }
            refreshTileVisual()
        } else if (isServiceAlive) {
            // VPN service is already running in foreground; switch networks directly in-process.
            val switched = ZeroTierVpnService.startConnect(applicationContext, slot.networkId)
            if (!switched) {
                launchRelayActivity(
                    relayAction = VpnPermissionRelayActivity.ACTION_RELAY_CONNECT,
                    networkId = slot.networkId
                )
            }
            refreshTileVisual()
        } else {
            // Cold-start VPN connect when no ZeroTierVpnService is alive:
            // On Android 14+ and OEM ROMs (ColorOS/HyperOS), calling startForegroundService()
            // directly from a background TileService can throw ForegroundServiceStartNotAllowedException
            // or be silently dropped. Routing through our transparent relay Activity via
            // startActivityAndCollapse(PendingIntent) elevates to TOP foreground for ~15ms and
            // guarantees FGS start & VPN permission handling.
            val prepareIntent = VpnService.prepare(applicationContext)
            val appInForeground = (application as? App)?.isAppInForeground == true
            if (prepareIntent == null && appInForeground) {
                if (!ZeroTierVpnService.startConnect(applicationContext, slot.networkId)) {
                    launchRelayActivity(
                        relayAction = VpnPermissionRelayActivity.ACTION_RELAY_CONNECT,
                        networkId = slot.networkId
                    )
                }
            } else {
                launchRelayActivity(
                    relayAction = VpnPermissionRelayActivity.ACTION_RELAY_CONNECT,
                    networkId = slot.networkId
                )
            }
            refreshTileVisual()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchRelayActivity(relayAction: String, networkId: Long) {
        val relayIntent = Intent(applicationContext, VpnPermissionRelayActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            putExtra(VpnPermissionRelayActivity.EXTRA_RELAY_ACTION, relayAction)
            putExtra(ZeroTierVpnService.EXTRA_NETWORK_ID, networkId)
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
                    tile.subtitle = when (snap.liveNetworkDetail?.takeIf { it.networkId == slot.networkId }?.status) {
                        LiveNetworkStatus.ACCESS_DENIED -> localized.getString(R.string.zt_status_access_denied)
                        LiveNetworkStatus.NOT_FOUND -> localized.getString(R.string.zt_status_not_found)
                        LiveNetworkStatus.AUTHENTICATION_REQUIRED -> localized.getString(R.string.zt_status_auth_required)
                        LiveNetworkStatus.PORT_ERROR -> localized.getString(R.string.zt_status_port_error)
                        else -> localized.getString(R.string.zt_connecting_ellipsis)
                    }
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
