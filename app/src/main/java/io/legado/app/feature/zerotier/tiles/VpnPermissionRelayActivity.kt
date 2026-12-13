package io.legado.app.feature.zerotier.tiles

import android.content.Context
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.legado.app.R
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService

class VpnPermissionRelayActivity : ComponentActivity() {

    companion object {
        const val EXTRA_RELAY_ACTION = "extra_relay_action"
        const val ACTION_RELAY_CONNECT = "relay_connect"
        const val ACTION_RELAY_DISCONNECT = "relay_disconnect"
    }

    private var pendingNetworkId: Long = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(newBase))
    }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && pendingNetworkId != 0L) {
            ZeroTierVpnService.startConnect(applicationContext, pendingNetworkId)
        } else {
            val localized = AppLanguageManager.localizedContext(this)
            Toast.makeText(
                this,
                localized.getString(R.string.zt_msg_vpn_denied),
                Toast.LENGTH_SHORT
            ).show()
        }
        finishSilently()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        disableTransitions()
        super.onCreate(savedInstanceState)

        val relayAction = intent.getStringExtra(EXTRA_RELAY_ACTION) ?: ACTION_RELAY_CONNECT
        if (relayAction == ACTION_RELAY_DISCONNECT) {
            ZeroTierVpnService.disconnect(applicationContext)
            finishSilently()
            return
        }

        pendingNetworkId = intent.getLongExtra(ZeroTierVpnService.EXTRA_NETWORK_ID, 0L)
        if (pendingNetworkId == 0L) {
            finishSilently()
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            ZeroTierVpnService.startConnect(applicationContext, pendingNetworkId)
            finishSilently()
        } else {
            vpnPermissionLauncher.launch(prepareIntent)
        }
    }

    private fun disableTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun finishSilently() {
        finish()
        disableTransitions()
    }
}
