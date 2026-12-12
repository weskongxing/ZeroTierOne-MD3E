package io.legado.app.feature.zerotier.tiles

import android.net.VpnService
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.legado.app.feature.zerotier.vpn.ZeroTierVpnService

class VpnPermissionRelayActivity : ComponentActivity() {

    private var pendingNetworkId: Long = 0L

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && pendingNetworkId != 0L) {
            ZeroTierVpnService.startConnect(applicationContext, pendingNetworkId)
        } else {
            Toast.makeText(this, "未授予 VPN 权限，无法连接 ZeroTier 网络", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingNetworkId = intent.getLongExtra(ZeroTierVpnService.EXTRA_NETWORK_ID, 0L)
        if (pendingNetworkId == 0L) {
            finish()
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            ZeroTierVpnService.startConnect(applicationContext, pendingNetworkId)
            finish()
        } else {
            vpnPermissionLauncher.launch(prepareIntent)
        }
    }
}
