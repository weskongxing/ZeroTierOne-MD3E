package io.legado.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.zerotier.sdk.Event
import com.zerotier.sdk.EventListener
import com.zerotier.sdk.Node
import com.zerotier.sdk.PacketSender
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkConfigListener
import com.zerotier.sdk.VirtualNetworkConfigOperation
import com.zerotier.sdk.VirtualNetworkFrameListener
import io.legado.app.data.repository.AppearanceStore
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.domain.gateway.ThemePackageSettingsGateway
import io.legado.app.domain.gateway.ThemeSettingsGateway
import io.legado.app.feature.zerotier.data.ZeroTierStore
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.feature.zerotier.tiles.TileSlotManager
import io.legado.app.feature.zerotier.tiles.VpnPermissionRelayActivity
import io.legado.app.feature.zerotier.ui.ZeroTierViewModel
import io.legado.app.feature.zerotier.vpn.VpnStateHolder
import io.legado.app.feature.zerotier.vpn.ZeroTierDataStore
import io.legado.app.help.config.ThemePackageManager
import io.legado.app.ui.config.customTheme.CustomThemeViewModel
import io.legado.app.ui.config.themeConfig.ThemeConfigViewModel
import io.legado.app.ui.config.themeManage.ThemeManageViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.net.InetSocketAddress
import java.util.concurrent.Executors

class App : Application() {
    val appearance by lazy { AppearanceStore(this) }
    val ztStore by lazy { ZeroTierStore(this) }
    private val probeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "zt-identity-probe").apply { isDaemon = true }
    }
    private var resumedActivityCount = 0

    @Volatile
    var isAppInForeground: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                if (activity !is VpnPermissionRelayActivity) {
                    resumedActivityCount++
                    isAppInForeground = resumedActivityCount > 0
                }
            }
            override fun onActivityPaused(activity: Activity) {
                if (activity !is VpnPermissionRelayActivity) {
                    resumedActivityCount = (resumedActivityCount - 1).coerceAtLeast(0)
                    isAppInForeground = resumedActivityCount > 0
                }
            }
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        startKoin {
            androidContext(this@App)
            modules(module {
                single<AppShellSettingsGateway> { appearance.appShellSettings }
                single<ThemeSettingsGateway> { appearance.themeSettings }
                single<ThemePackageSettingsGateway> { appearance }
                single { ThemePackageManager(get(), get()) }
                viewModelOf(::ThemeConfigViewModel)
                viewModelOf(::CustomThemeViewModel)
                viewModelOf(::ThemeManageViewModel)
                viewModelOf(::ZeroTierViewModel)
            })
        }

        val savedNodeId = ztStore.currentState.settings.nodeIdHex
        if (savedNodeId.isNotBlank()) {
            VpnStateHolder.update { it.copy(nodeIdHex = savedNodeId) }
        }
        TileSlotManager.syncAllSlotComponents(this, ztStore.currentState.tileSlots)
        if (savedNodeId.isBlank()) {
            probeNativeCoreIdentity()
        }
    }

    fun probeNativeCoreIdentity() {
        probeExecutor.execute {
            runCatching {
                System.loadLibrary("ZeroTierOneJNI")
                val dataStore = ZeroTierDataStore(this, ztStore)
                val noopSender = PacketSender { _, _, _, _ -> 0 }
                val noopFrame = VirtualNetworkFrameListener { _, _, _, _, _, _ -> }
                val noopNet = VirtualNetworkConfigListener { _, _, _ -> 0 }
                val noopEvent = object : EventListener {
                    override fun onEvent(event: Event?) = Unit
                    override fun onTrace(message: String?) = Unit
                }
                val node = Node(System.currentTimeMillis())
                node.init(
                    dataStore,
                    dataStore,
                    noopSender,
                    noopEvent,
                    noopFrame,
                    noopNet,
                    null,
                )
                val nodeHex = ZeroTierValidators.formatNodeAddress(node.address())
                val v = node.version
                val versionStr = "${v.major}.${v.minor}.${v.revision}"
                node.close()
                ztStore.updateSettings { it.copy(nodeIdHex = nodeHex) }
                VpnStateHolder.update { it.copy(nodeIdHex = nodeHex, coreVersion = versionStr) }
                Log.i("ZeroTierApp", "ZeroTier native core ready: v$versionStr, node=$nodeHex")
            }.onFailure { err ->
                Log.w("ZeroTierApp", "Failed probing ZeroTier native core", err)
            }
        }
    }
}
