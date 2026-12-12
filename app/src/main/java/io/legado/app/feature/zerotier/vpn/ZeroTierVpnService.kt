package io.legado.app.feature.zerotier.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.legado.app.ui.main.MainActivity
import io.legado.app.R
import io.legado.app.App
import io.legado.app.feature.zerotier.data.DnsMode
import io.legado.app.feature.zerotier.data.LiveNetworkDetail
import io.legado.app.feature.zerotier.data.LiveNetworkStatus
import io.legado.app.feature.zerotier.data.LivePeerInfo
import io.legado.app.feature.zerotier.data.LivePeerRole
import io.legado.app.feature.zerotier.data.NetworkRecord
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.tiles.TileSlotManager
import com.zerotier.sdk.Event
import com.zerotier.sdk.EventListener
import com.zerotier.sdk.Node
import com.zerotier.sdk.PeerRole
import com.zerotier.sdk.ResultCode
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkConfigListener
import com.zerotier.sdk.VirtualNetworkConfigOperation
import com.zerotier.sdk.VirtualNetworkStatus
import com.zerotier.sdk.VirtualNetworkType
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class ZeroTierVpnService : VpnService(), EventListener, VirtualNetworkConfigListener {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(base))
    }

    private fun lstr(resId: Int, vararg args: Any): String =
        AppLanguageManager.localizedContext(this).getString(resId, *args)

    companion object {
        private const val TAG = "ZeroTierVpnService"
        private const val CHANNEL_ID = "zerotier_vpn_channel"
        private const val NOTIFICATION_ID = 5919812

        const val ACTION_CONNECT = "com.zerotier.one.md3e.action.CONNECT"
        const val ACTION_DISCONNECT = "com.zerotier.one.md3e.action.DISCONNECT"
        const val ACTION_RECONFIGURE = "com.zerotier.one.md3e.action.RECONFIGURE"
        const val ACTION_ORBIT_MOON = "com.zerotier.one.md3e.action.ORBIT_MOON"
        const val ACTION_DEORBIT_MOON = "com.zerotier.one.md3e.action.DEORBIT_MOON"
        const val ACTION_REFRESH_PEERS = "com.zerotier.one.md3e.action.REFRESH_PEERS"
        const val ACTION_RELOAD_PLANET = "com.zerotier.one.md3e.action.RELOAD_PLANET"

        const val EXTRA_NETWORK_ID = "extra_network_id"
        const val EXTRA_MOON_WORLD_ID = "extra_moon_world_id"
        const val EXTRA_MOON_SEED = "extra_moon_seed"

        private val DISALLOWED_APPS = arrayOf("com.android.vending")

        fun startConnect(context: Context, networkId: Long) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_NETWORK_ID, networkId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun disconnect(context: Context) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            runCatching { context.startService(intent) }
        }

        fun reconfigure(context: Context, networkId: Long) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_RECONFIGURE
                putExtra(EXTRA_NETWORK_ID, networkId)
            }
            runCatching { context.startService(intent) }
        }

        fun orbitMoon(context: Context, worldId: Long, seed: Long) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_ORBIT_MOON
                putExtra(EXTRA_MOON_WORLD_ID, worldId)
                putExtra(EXTRA_MOON_SEED, seed)
            }
            runCatching { context.startService(intent) }
        }

        fun deorbitMoon(context: Context, worldId: Long) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_DEORBIT_MOON
                putExtra(EXTRA_MOON_WORLD_ID, worldId)
            }
            runCatching { context.startService(intent) }
        }

        fun refreshPeers(context: Context) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_REFRESH_PEERS
            }
            runCatching { context.startService(intent) }
        }

        fun reloadPlanet(context: Context) {
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_RELOAD_PLANET
            }
            runCatching { context.startService(intent) }
        }
    }

    private val store by lazy { (application as App).ztStore }
    private val ztDataStore by lazy { ZeroTierDataStore(applicationContext, store) }
    private val controlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ZT-Control")
    }

    private val configCache = ConcurrentHashMap<Long, VirtualNetworkConfig>()
    private val lock = Any()

    @Volatile
    private var node: Node? = null

    @Volatile
    private var udpSocket: DatagramSocket? = null

    @Volatile
    private var udpChannel: ProtectedUdpChannel? = null

    @Volatile
    private var udpThread: Thread? = null

    @Volatile
    private var backgroundThread: Thread? = null

    @Volatile
    private var tunTapAdapter: TunTapAdapter? = null

    @Volatile
    private var vpnDescriptor: ParcelFileDescriptor? = null

    @Volatile
    private var activeNetworkId: Long? = null

    @Volatile
    private var nextDeadlineMs: Long = 0L

    @Volatile
    private var isForegroundStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        when (action) {
            ACTION_CONNECT -> {
                val targetId = intent.getLongExtra(EXTRA_NETWORK_ID, 0L)
                if (targetId == 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val record = store.findNetwork(targetId)
                val title = record?.displayName ?: ZeroTierValidators.formatNetworkId(targetId)
                ensureForeground(lstr(R.string.zt_vpn_notif_connecting, title))
                controlExecutor.execute { handleConnect(targetId) }
                return START_STICKY
            }
            ACTION_DISCONNECT -> {
                controlExecutor.execute {
                    stopZeroTierInternal()
                    stopForegroundAndSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_RECONFIGURE -> {
                val targetId = intent.getLongExtra(EXTRA_NETWORK_ID, 0L)
                controlExecutor.execute {
                    if (activeNetworkId == targetId) {
                        val rec = store.findNetwork(targetId)
                        if (rec != null) applyTunnelConfig(rec)
                    }
                }
                return START_STICKY
            }
            ACTION_ORBIT_MOON -> {
                val worldId = intent.getLongExtra(EXTRA_MOON_WORLD_ID, 0L)
                val seed = intent.getLongExtra(EXTRA_MOON_SEED, 0L)
                controlExecutor.execute {
                    node?.orbit(worldId, seed)
                    publishPeersAndStatus()
                }
                return START_STICKY
            }
            ACTION_DEORBIT_MOON -> {
                val worldId = intent.getLongExtra(EXTRA_MOON_WORLD_ID, 0L)
                controlExecutor.execute {
                    node?.deorbit(worldId)
                    publishPeersAndStatus()
                }
                return START_STICKY
            }
            ACTION_REFRESH_PEERS -> {
                controlExecutor.execute { publishPeersAndStatus() }
                return START_STICKY
            }
            ACTION_RELOAD_PLANET -> {
                controlExecutor.execute {
                    val prevNet = activeNetworkId
                    if (prevNet != null) {
                        stopZeroTierInternal()
                        handleConnect(prevNet)
                    }
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun handleConnect(targetNetworkId: Long) {
        val settings = store.currentState.settings
        val netCheck = checkConnectivityPolicy(settings.useCellularData)
        if (netCheck != null) {
            VpnStateHolder.update {
                it.copy(
                    connectionState = VpnConnectionState.ERROR,
                    activeNetworkId = null,
                    liveNetworkDetail = null,
                    lastError = netCheck
                )
            }
            TileSlotManager.requestRefreshAll(this)
            stopForegroundAndSelf()
            return
        }

        if (prepare(this) != null) {
            VpnStateHolder.update {
                it.copy(
                    connectionState = VpnConnectionState.ERROR,
                    activeNetworkId = null,
                    lastError = lstr(R.string.zt_vpn_err_no_permission)
                )
            }
            TileSlotManager.requestRefreshAll(this)
            stopForegroundAndSelf()
            return
        }

        val record = store.findNetwork(targetNetworkId)
        val displayTitle = record?.displayName ?: ZeroTierValidators.formatNetworkId(targetNetworkId)

        VpnStateHolder.update {
            it.copy(
                connectionState = VpnConnectionState.CONNECTING,
                activeNetworkId = targetNetworkId,
                liveNetworkDetail = null,
                lastError = null
            )
        }
        TileSlotManager.requestRefreshAll(this)
        updateNotification(
            lstr(R.string.zt_vpn_notif_connecting_title, displayTitle),
            ZeroTierValidators.formatNetworkId(targetNetworkId)
        )

        synchronized(lock) {
            val previousId = activeNetworkId
            if (previousId != null && previousId != targetNetworkId) {
                Log.i(TAG, "Switching active network from ${ZeroTierValidators.formatNetworkId(previousId)} to ${ZeroTierValidators.formatNetworkId(targetNetworkId)}")
                runCatching { node?.leave(previousId) }
                configCache.remove(previousId)
                tunTapAdapter?.stopTunnel()
                closeVpnDescriptorLocked()
            }

            if (node == null) {
                if (!startCoreNodeLocked(targetNetworkId)) {
                    stopForegroundAndSelf()
                    return
                }
            } else {
                tunTapAdapter?.updateNetworkId(targetNetworkId)
            }

            activeNetworkId = targetNetworkId
            val joinResult = node?.join(targetNetworkId)
            if (joinResult != ResultCode.RESULT_OK) {
                val msg = lstr(R.string.zt_vpn_err_join_failed, joinResult.toString())
                Log.e(TAG, msg)
                VpnStateHolder.update {
                    it.copy(
                        connectionState = VpnConnectionState.ERROR,
                        activeNetworkId = null,
                        lastError = msg
                    )
                }
                TileSlotManager.requestRefreshAll(this)
                stopZeroTierInternal()
                stopForegroundAndSelf()
                return
            }

            // Re-apply persisted Moon orbits
            store.currentState.moons.forEach { moon ->
                runCatching { node?.orbit(moon.worldId, moon.seed) }
            }
            store.markNetworkConnected(targetNetworkId)
            publishPeersAndStatus()
        }
    }

    private fun startCoreNodeLocked(initialNetworkId: Long): Boolean {
        return try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                soTimeout = 1000
                try {
                    bind(InetSocketAddress(9994))
                } catch (_: Exception) {
                    bind(InetSocketAddress(0))
                }
            }
            if (!protect(sock)) {
                Log.e(TAG, "Failed to protect ZeroTier UDP socket")
            }
            udpSocket = sock

            val channel = ProtectedUdpChannel(
                socket = sock,
                onDeadlineUpdated = { deadline -> nextDeadlineMs = deadline },
                onFatalError = { err ->
                    VpnStateHolder.update {
                        it.copy(connectionState = VpnConnectionState.ERROR, lastError = err)
                    }
                    controlExecutor.execute {
                        stopZeroTierInternal()
                        stopForegroundAndSelf()
                    }
                }
            )
            udpChannel = channel

            val adapter = TunTapAdapter(
                getVirtualNetworkConfig = { nwid -> configCache[nwid] },
                onDeadlineUpdated = { deadline -> nextDeadlineMs = deadline }
            )
            tunTapAdapter = adapter

            val newNode = Node(System.currentTimeMillis())
            val initResult = newNode.init(
                ztDataStore,
                ztDataStore,
                channel,
                this,
                adapter,
                this,
                null
            )
            if (initResult != ResultCode.RESULT_OK) {
                Log.e(TAG, "ZeroTier Node init failed: $initResult")
                VpnStateHolder.update {
                    it.copy(
                        connectionState = VpnConnectionState.ERROR,
                        activeNetworkId = null,
                        lastError = lstr(R.string.zt_vpn_err_core_init, initResult.toString())
                    )
                }
                runCatching { newNode.close() }
                runCatching { sock.close() }
                return false
            }

            node = newNode
            channel.attachNode(newNode)
            adapter.attachNode(newNode, initialNetworkId)

            val nodeHex = ZeroTierValidators.formatNodeAddress(newNode.address())
            val ver = newNode.version
            val verStr = "${ver.major}.${ver.minor}.${ver.revision}"
            store.updateSettings { it.copy(nodeIdHex = nodeHex) }
            VpnStateHolder.update {
                it.copy(nodeIdHex = nodeHex, coreVersion = verStr)
            }

            udpThread = Thread(channel, "ZT-UdpListener").apply { start() }
            backgroundThread = Thread({ runBackgroundLoop() }, "ZT-BgTasks").apply { start() }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting ZeroTier node", e)
            VpnStateHolder.update {
                it.copy(
                    connectionState = VpnConnectionState.ERROR,
                    activeNetworkId = null,
                    lastError = lstr(R.string.zt_vpn_err_start_failed, e.localizedMessage ?: e.javaClass.simpleName)
                )
            }
            false
        }
    }

    private fun runBackgroundLoop() {
        Log.d(TAG, "ZeroTier background task loop started")
        val nextArr = LongArray(1)
        var lastUiPollMs = 0L
        while (!Thread.currentThread().isInterrupted) {
            val activeNode = node ?: break
            try {
                val now = System.currentTimeMillis()
                if (nextDeadlineMs <= now) {
                    nextArr[0] = 0L
                    val res = activeNode.processBackgroundTasks(now, nextArr)
                    nextDeadlineMs = nextArr[0]
                    if (res != ResultCode.RESULT_OK) {
                        Log.e(TAG, "processBackgroundTasks error: $res")
                        break
                    }
                }
                if (now - lastUiPollMs >= 2500L) {
                    lastUiPollMs = now
                    publishPeersAndStatus()
                }
                val sleepMs = (nextDeadlineMs - System.currentTimeMillis()).coerceIn(50L, 500L)
                Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "Background task loop warning: ${e.message}")
            }
        }
        Log.d(TAG, "ZeroTier background task loop stopped")
    }

    override fun onEvent(event: Event) {
        Log.d(TAG, "ZT Event: $event")
        publishPeersAndStatus()
    }

    override fun onTrace(message: String) {
        Log.d(TAG, "ZT Trace: $message")
    }

    override fun onNetworkConfigurationUpdated(
        networkId: Long,
        op: VirtualNetworkConfigOperation,
        config: VirtualNetworkConfig
    ): Int {
        Log.i(TAG, "Network config op=$op status=${config.status} name=${config.name}")
        if (networkId != activeNetworkId) return 0

        when (op) {
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_UP -> {
                configCache[networkId] = config
                publishNetworkDetail(networkId, config)
            }
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_CONFIG_UPDATE -> {
                val prev = configCache[networkId]
                configCache[networkId] = config
                if (!config.name.isNullOrBlank()) {
                    store.updateNetworkName(networkId, config.name)
                }
                publishNetworkDetail(networkId, config)

                val changed = prev == null || prev != config
                if (changed && config.status == VirtualNetworkStatus.NETWORK_STATUS_OK) {
                    controlExecutor.execute {
                        val rec = store.findNetwork(networkId)
                        if (rec != null && activeNetworkId == networkId) {
                            applyTunnelConfig(rec)
                        }
                    }
                } else if (config.status != VirtualNetworkStatus.NETWORK_STATUS_OK &&
                    config.status != VirtualNetworkStatus.NETWORK_STATUS_REQUESTING_CONFIGURATION
                ) {
                    val statusText = statusToHumanText(mapStatus(config.status))
                    updateNotification("ZeroTier: $statusText", ZeroTierValidators.formatNetworkId(networkId))
                }
            }
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DOWN,
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DESTROY -> {
                configCache.remove(networkId)
            }
        }
        return 0
    }

    private fun applyTunnelConfig(record: NetworkRecord) {
        synchronized(lock) {
            val activeNode = node ?: return
            val adapter = tunTapAdapter ?: return
            val vnc = configCache[record.networkId] ?: return
            val disableIpv6 = store.currentState.settings.disableIpv6

            adapter.stopTunnel()
            adapter.clearRoutes()
            closeVpnDescriptorLocked()

            val builder = Builder()
            var addedAnyAddress = false
            for (addr in vnc.assignedAddresses) {
                val inet = addr.address ?: continue
                if (disableIpv6 && inet is Inet6Address) continue
                val prefix = addr.port
                val routeAddr = IpPacketUtils.addressToRoute(inet, prefix) ?: continue
                val raw = inet.address
                val (mcastGroup, mcastAdi) = if (raw.size == 4) {
                    IpPacketUtils.BROADCAST_MAC to ByteBuffer.wrap(raw).int.toLong()
                } else {
                    ByteBuffer.wrap(
                        byteArrayOf(0, 0, 0x33, 0x33, 0xFF.toByte(), raw[13], raw[14], raw[15])
                    ).long to 0L
                }
                activeNode.multicastSubscribe(record.networkId, mcastGroup, mcastAdi)
                runCatching {
                    builder.addAddress(inet, prefix)
                    builder.addRoute(routeAddr, prefix)
                    adapter.addRoute(VirtualRoute(routeAddr, prefix))
                    addedAnyAddress = true
                }.onFailure {
                    Log.w(TAG, "Failed adding address $inet/$prefix: ${it.message}")
                }
            }

            if (!addedAnyAddress) {
                Log.w(TAG, "No assigned IP addresses available yet; waiting for controller")
                return
            }

            val v4Any = InetAddress.getByName("0.0.0.0")
            val v6Any = InetAddress.getByName("::")
            for (r in vnc.routes) {
                val target = r.target ?: continue
                val targetAddr = target.address ?: continue
                val targetPrefix = target.port
                val routeNet = IpPacketUtils.addressToRoute(targetAddr, targetPrefix) ?: continue
                val isV6 = targetAddr is Inet6Address || routeNet is Inet6Address
                if (disableIpv6 && isV6) continue
                val isDefaultRoute = routeNet == v4Any || routeNet == v6Any
                if (record.routeViaZeroTier || !isDefaultRoute) {
                    runCatching {
                        builder.addRoute(routeNet, targetPrefix)
                        adapter.addRoute(VirtualRoute(routeNet, targetPrefix, r.via?.address))
                    }
                }
            }
            runCatching { builder.addRoute(InetAddress.getByName("224.0.0.0"), 4) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            applyDnsToBuilder(builder, record, vnc, disableIpv6)

            val mtu = if (vnc.mtu > 0) vnc.mtu else 2800
            builder.setMtu(mtu)
            builder.setSession("ZeroTier One (${record.displayName})")

            if (!record.routeViaZeroTier) {
                DISALLOWED_APPS.forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }

            val established = runCatching { builder.establish() }.getOrNull()
            if (established == null) {
                VpnStateHolder.update {
                    it.copy(
                        connectionState = VpnConnectionState.ERROR,
                        lastError = lstr(R.string.zt_vpn_err_tun_failed)
                    )
                }
                TileSlotManager.requestRefreshAll(this)
                return
            }

            vpnDescriptor = established
            adapter.startTunnel(established)

            val now = System.currentTimeMillis()
            VpnStateHolder.update {
                it.copy(
                    connectionState = VpnConnectionState.CONNECTED,
                    activeNetworkId = record.networkId,
                    connectedSinceMs = it.connectedSinceMs ?: now,
                    lastError = null
                )
            }
            updateNotification(
                lstr(R.string.zt_vpn_notif_connected_title, record.displayName),
                vnc.assignedAddresses.firstOrNull()?.let { "${it.address.hostAddress}/${it.port}" }
                    ?: record.networkIdHex
            )
            TileSlotManager.requestRefreshAll(this)
            Log.i(TAG, "ZeroTier TUN established for ${record.networkIdHex}")
        }
    }

    private fun applyDnsToBuilder(
        builder: Builder,
        record: NetworkRecord,
        vnc: VirtualNetworkConfig,
        disableIpv6: Boolean
    ) {
        when (record.dnsMode) {
            DnsMode.NO_DNS -> Unit
            DnsMode.NETWORK_DNS -> {
                val dns = vnc.dns ?: return
                if (!dns.domain.isNullOrBlank()) {
                    runCatching { builder.addSearchDomain(dns.domain) }
                }
                dns.servers?.forEach { server ->
                    val addr = server.address ?: return@forEach
                    if (addr is Inet4Address || (addr is Inet6Address && !disableIpv6)) {
                        runCatching { builder.addDnsServer(addr) }
                    }
                }
            }
            DnsMode.CUSTOM_DNS -> {
                record.customDnsServers().forEach { ipStr ->
                    val addr = ZeroTierValidators.parseInetAddressOrNull(ipStr) ?: return@forEach
                    if (addr is Inet4Address || (addr is Inet6Address && !disableIpv6)) {
                        runCatching { builder.addDnsServer(addr) }
                    }
                }
            }
        }
    }

    private fun publishNetworkDetail(networkId: Long, config: VirtualNetworkConfig) {
        val disableIpv6 = store.currentState.settings.disableIpv6
        val ips = config.assignedAddresses.mapNotNull { isa ->
            val addr = isa.address ?: return@mapNotNull null
            if (disableIpv6 && addr is Inet6Address) return@mapNotNull null
            "${addr.hostAddress}/${isa.port}"
        }
        val routes = config.routes.mapNotNull { r ->
            val target = r.target ?: return@mapNotNull null
            val addr = target.address ?: return@mapNotNull null
            if (disableIpv6 && addr is Inet6Address) return@mapNotNull null
            val viaStr = r.via?.address?.hostAddress?.let { " via $it" }.orEmpty()
            "${addr.hostAddress}/${target.port}$viaStr"
        }
        val dnsServers = config.dns?.servers?.mapNotNull { it.address?.hostAddress }.orEmpty()
        val detail = LiveNetworkDetail(
            networkId = networkId,
            networkIdHex = ZeroTierValidators.formatNetworkId(networkId),
            name = config.name.orEmpty(),
            status = mapStatus(config.status),
            type = if (config.type == VirtualNetworkType.NETWORK_TYPE_PUBLIC) "PUBLIC" else "PRIVATE",
            macAddress = ZeroTierValidators.formatMacAddress(config.mac),
            mtu = config.mtu,
            broadcastEnabled = config.isBroadcastEnabled,
            bridgeEnabled = config.isBridge,
            assignedAddresses = ips,
            managedRoutes = routes,
            dnsDomain = config.dns?.domain.orEmpty(),
            dnsServers = dnsServers
        )
        VpnStateHolder.update { snap ->
            val nextState = when {
                snap.activeNetworkId != networkId -> snap.connectionState
                detail.status == LiveNetworkStatus.OK && vpnDescriptor != null -> VpnConnectionState.CONNECTED
                detail.status == LiveNetworkStatus.ACCESS_DENIED ||
                    detail.status == LiveNetworkStatus.NOT_FOUND ||
                    detail.status == LiveNetworkStatus.PORT_ERROR -> VpnConnectionState.CONNECTING
                else -> snap.connectionState
            }
            snap.copy(
                connectionState = nextState,
                liveNetworkDetail = detail
            )
        }
        TileSlotManager.requestRefreshAll(this)
    }

    private fun publishPeersAndStatus() {
        val activeNode = node ?: return
        if (!activeNode.isInited) return
        val status = runCatching { activeNode.status() }.getOrNull()
        val version = runCatching { activeNode.version }.getOrNull()
        val peers = runCatching { activeNode.peers() }.getOrNull().orEmpty().map { peer ->
            val paths = peer.paths.orEmpty()
            val preferred = paths.firstOrNull { it.isPreferred }
                ?: paths.firstOrNull { it.lastReceive > 0L }
                ?: paths.firstOrNull()
            val pathStr = preferred?.address?.let { "${it.address?.hostAddress}:${it.port}" } ?: "中继 (Relay)"
            LivePeerInfo(
                addressHex = ZeroTierValidators.formatNodeAddress(peer.address),
                role = when (peer.role) {
                    PeerRole.PEER_ROLE_PLANET -> LivePeerRole.PLANET
                    PeerRole.PEER_ROLE_MOON -> LivePeerRole.MOON
                    else -> LivePeerRole.LEAF
                },
                latencyMs = peer.latency,
                version = if (peer.versionMajor >= 0) "${peer.versionMajor}.${peer.versionMinor}.${peer.versionRev}" else "-",
                activePath = pathStr,
                isDirect = preferred != null && (preferred.isPreferred || preferred.lastReceive > 0L),
                pathCount = paths.size
            )
        }.sortedWith(compareBy<LivePeerInfo> {
            when (it.role) {
                LivePeerRole.PLANET -> 0
                LivePeerRole.MOON -> 1
                LivePeerRole.LEAF -> 2
            }
        }.thenBy { it.addressHex })

        VpnStateHolder.update { snap ->
            snap.copy(
                nodeOnline = status?.isOnline ?: false,
                nodeIdHex = status?.address?.let { ZeroTierValidators.formatNodeAddress(it) } ?: snap.nodeIdHex,
                coreVersion = version?.let { "${it.major}.${it.minor}.${it.revision}" } ?: snap.coreVersion,
                peers = peers
            )
        }
    }

    private fun stopZeroTierInternal() {
        synchronized(lock) {
            val prevId = activeNetworkId
            activeNetworkId = null
            if (prevId != null) {
                runCatching { node?.leave(prevId) }
            }
            udpChannel?.stop()
            runCatching { udpSocket?.close() }
            udpSocket = null

            udpThread?.let { t ->
                t.interrupt()
                runCatching { t.join(800) }
            }
            udpThread = null

            backgroundThread?.let { t ->
                t.interrupt()
                runCatching { t.join(800) }
            }
            backgroundThread = null

            tunTapAdapter?.destroy()
            tunTapAdapter = null

            closeVpnDescriptorLocked()

            runCatching { node?.close() }
            node = null
            configCache.clear()

            VpnStateHolder.update {
                it.copy(
                    connectionState = VpnConnectionState.DISCONNECTED,
                    activeNetworkId = null,
                    nodeOnline = false,
                    liveNetworkDetail = null,
                    peers = emptyList(),
                    connectedSinceMs = null
                )
            }
            TileSlotManager.requestRefreshAll(this)
        }
    }

    private fun closeVpnDescriptorLocked() {
        runCatching { vpnDescriptor?.close() }
        vpnDescriptor = null
    }

    private fun stopForegroundAndSelf() {
        if (isForegroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundStarted = false
        }
        stopSelf()
    }

    private fun checkConnectivityPolicy(useCellularData: Boolean): String? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val activeNet = cm.activeNetwork ?: return lstr(R.string.zt_vpn_err_no_internet)
        val caps = cm.getNetworkCapabilities(activeNet) ?: return null
        val isCellularOnly = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (isCellularOnly && !useCellularData) {
            return lstr(R.string.zt_vpn_err_cellular_blocked)
        }
        return null
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.vpn_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        ensureNotificationChannel()
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ZeroTierVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_zerotier)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, lstr(R.string.zt_disconnect), disconnectIntent)
            .build()
    }

    private fun ensureForeground(title: String) {
        val notif = buildNotification(title, lstr(R.string.zt_vpn_notif_bg_service))
        if (!isForegroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            isForegroundStarted = true
        } else {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(title: String, subtitle: String) {
        if (!isForegroundStarted) return
        val notif = buildNotification(title, subtitle)
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notif)
    }

    private fun mapStatus(status: VirtualNetworkStatus?): LiveNetworkStatus = when (status) {
        VirtualNetworkStatus.NETWORK_STATUS_REQUESTING_CONFIGURATION -> LiveNetworkStatus.REQUESTING_CONFIGURATION
        VirtualNetworkStatus.NETWORK_STATUS_OK -> LiveNetworkStatus.OK
        VirtualNetworkStatus.NETWORK_STATUS_ACCESS_DENIED -> LiveNetworkStatus.ACCESS_DENIED
        VirtualNetworkStatus.NETWORK_STATUS_NOT_FOUND -> LiveNetworkStatus.NOT_FOUND
        VirtualNetworkStatus.NETWORK_STATUS_PORT_ERROR -> LiveNetworkStatus.PORT_ERROR
        VirtualNetworkStatus.NETWORK_STATUS_CLIENT_TOO_OLD -> LiveNetworkStatus.CLIENT_TOO_OLD
        VirtualNetworkStatus.NETWORK_STATUS_AUTHENTICATION_REQUIRED -> LiveNetworkStatus.AUTHENTICATION_REQUIRED
        else -> LiveNetworkStatus.UNKNOWN
    }

    private fun statusToHumanText(status: LiveNetworkStatus): String = when (status) {
        LiveNetworkStatus.OK -> lstr(R.string.zt_connected)
        LiveNetworkStatus.REQUESTING_CONFIGURATION -> lstr(R.string.zt_status_requesting_config)
        LiveNetworkStatus.ACCESS_DENIED -> lstr(R.string.zt_status_access_denied)
        LiveNetworkStatus.NOT_FOUND -> lstr(R.string.zt_status_not_found)
        LiveNetworkStatus.PORT_ERROR -> lstr(R.string.zt_status_port_error)
        LiveNetworkStatus.CLIENT_TOO_OLD -> lstr(R.string.zt_status_client_too_old)
        LiveNetworkStatus.AUTHENTICATION_REQUIRED -> lstr(R.string.zt_status_auth_required)
        LiveNetworkStatus.UNKNOWN -> lstr(R.string.zt_status_unknown)
    }

    override fun onRevoke() {
        controlExecutor.execute {
            stopZeroTierInternal()
            stopForegroundAndSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        stopZeroTierInternal()
        controlExecutor.shutdownNow()
        super.onDestroy()
    }
}
