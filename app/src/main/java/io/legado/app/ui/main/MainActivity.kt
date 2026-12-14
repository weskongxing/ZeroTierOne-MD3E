package io.legado.app.ui.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.App
import io.legado.app.R
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.system.RecentsCardController
import io.legado.app.feature.zerotier.ui.LocalVpnConnectRequester
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService
import io.legado.app.ui.theme.AppTheme
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.utils.toastOnUi

open class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(newBase))
    }

    private var pendingConnectNetworkId: Long? = null
    private var openHomeSignal by mutableIntStateOf(0)

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val netId = pendingConnectNetworkId
        pendingConnectNetworkId = null
        if (result.resultCode == RESULT_OK && netId != null) {
            ZeroTierVpnService.startConnect(applicationContext, netId)
        } else if (netId != null) {
            toastOnUi(getString(R.string.zt_msg_vpn_denied))
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* optional notification permission */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        val app = application as App
        val repository = app.appearance
        val ztStore = app.ztStore

        RecentsCardController.apply(this, ztStore.currentState.settings.hideFromRecents)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val stored by repository.configuration.collectAsStateWithLifecycle()
            val ztState by ztStore.state.collectAsStateWithLifecycle()
            val configuration = stored.copy(isSystemDarkTheme = isSystemInDarkTheme()).applyRuntimeOverrides()
            val dark = configuration.isDarkTheme

            LaunchedEffect(ztState.settings.hideFromRecents) {
                RecentsCardController.apply(this@MainActivity, ztState.settings.hideFromRecents)
            }

            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
                if (configuration.appShell.showStatusBar) bars.show(WindowInsetsCompat.Type.statusBars())
                else bars.hide(WindowInsetsCompat.Type.statusBars())
            }
            AppTheme(configuration) {
                val windowBg = LegadoTheme.colorScheme.background
                SideEffect {
                    window.setBackgroundDrawable(ColorDrawable(windowBg.toArgb()))
                }
                CompositionLocalProvider(LocalVpnConnectRequester provides ::requestVpnConnect) {
                    Box(Modifier.fillMaxSize().background(windowBg)) {
                        TemplateNavigation(
                            openHomeSignal = openHomeSignal,
                            onExit = ::finishAndRemoveTask,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            openHomeSignal += 1
        }
    }

    override fun onResume() {
        super.onResume()
        val ztStore = (application as App).ztStore
        RecentsCardController.apply(this, ztStore.currentState.settings.hideFromRecents)
        ZeroTierVpnService.refreshActiveNetworkConfig(applicationContext)
    }

    private fun requestVpnConnect(networkId: Long) {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            ZeroTierVpnService.startConnect(applicationContext, networkId)
        } else {
            pendingConnectNetworkId = networkId
            vpnPermissionLauncher.launch(prepareIntent)
        }
    }
}
