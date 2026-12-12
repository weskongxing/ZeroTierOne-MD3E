package io.legado.app.feature.zerotier.vpn

import io.legado.app.feature.zerotier.data.ZeroTierRuntimeSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object VpnStateHolder {
    private val _snapshot = MutableStateFlow(ZeroTierRuntimeSnapshot())
    val snapshot: StateFlow<ZeroTierRuntimeSnapshot> = _snapshot.asStateFlow()

    val current: ZeroTierRuntimeSnapshot
        get() = _snapshot.value

    fun update(transform: (ZeroTierRuntimeSnapshot) -> ZeroTierRuntimeSnapshot) {
        _snapshot.update(transform)
    }
}
