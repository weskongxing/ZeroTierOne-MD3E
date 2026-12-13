package io.legado.app.feature.zerotier.tiles

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import android.util.Log
import io.legado.app.R
import io.legado.app.feature.zerotier.data.QuickTileSlot
import io.legado.app.feature.zerotier.data.ZeroTierStore

object TileSlotManager {
    private const val TAG = "TileSlotManager"

    fun serviceClassForSlot(slotIndex: Int): Class<out ZeroTierTileService> = when (slotIndex) {
        1 -> ZeroTierTileService.Slot1::class.java
        2 -> ZeroTierTileService.Slot2::class.java
        3 -> ZeroTierTileService.Slot3::class.java
        4 -> ZeroTierTileService.Slot4::class.java
        5 -> ZeroTierTileService.Slot5::class.java
        6 -> ZeroTierTileService.Slot6::class.java
        7 -> ZeroTierTileService.Slot7::class.java
        8 -> ZeroTierTileService.Slot8::class.java
        else -> throw IllegalArgumentException("Invalid tile slot index: $slotIndex")
    }

    fun componentNameForSlot(context: Context, slotIndex: Int): ComponentName =
        ComponentName(context, serviceClassForSlot(slotIndex))

    fun setSlotEnabled(context: Context, slotIndex: Int, enabled: Boolean) {
        val pm = context.packageManager
        val component = componentNameForSlot(context, slotIndex)
        val newState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val currentState = runCatching { pm.getComponentEnabledSetting(component) }
            .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        val alreadyMatches = if (enabled) {
            currentState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            currentState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                currentState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        if (alreadyMatches) {
            return
        }
        runCatching {
            pm.setComponentEnabledSetting(component, newState, PackageManager.DONT_KILL_APP)
            if (enabled) {
                TileService.requestListeningState(context, component)
            }
        }.onFailure {
            Log.w(TAG, "Failed setting tile slot $slotIndex enabled=$enabled", it)
        }
    }

    fun syncAllSlotComponents(context: Context, activeSlots: List<QuickTileSlot>) {
        val enabledSet = activeSlots.map { it.slotIndex }.toSet()
        for (slot in 1..ZeroTierStore.MAX_TILE_SLOTS) {
            setSlotEnabled(context, slot, slot in enabledSet)
        }
    }

    fun requestRefreshAll(context: Context) {
        val app = context.applicationContext
        val pm = app.packageManager
        for (slot in 1..ZeroTierStore.MAX_TILE_SLOTS) {
            val component = componentNameForSlot(app, slot)
            val state = runCatching { pm.getComponentEnabledSetting(component) }
                .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                runCatching { TileService.requestListeningState(app, component) }
            }
        }
    }

    fun requestAddTileToQuickSettings(
        context: Context,
        slotIndex: Int,
        label: String,
        onResult: (String) -> Unit
    ) {
        setSlotEnabled(context, slotIndex, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            if (sbm != null) {
                val component = componentNameForSlot(context, slotIndex)
                val icon = Icon.createWithResource(context, R.drawable.ic_tile_zerotier)
                runCatching {
                    sbm.requestAddTileService(
                        component,
                        label,
                        icon,
                        context.mainExecutor
                    ) { resultCode ->
                        val msg = when (resultCode) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                context.getString(R.string.zt_tile_added, label)
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                context.getString(R.string.zt_tile_already_added, label)
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                                context.getString(R.string.zt_tile_not_added)
                            else -> context.getString(R.string.zt_tile_slot_activated, slotIndex)
                        }
                        onResult(msg)
                    }
                    return
                }.onFailure {
                    Log.w(TAG, "requestAddTileService failed", it)
                }
            }
        }
        onResult(context.getString(R.string.zt_tile_slot_activated, slotIndex))
    }
}
