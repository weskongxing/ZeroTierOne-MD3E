package io.legado.app.feature.zerotier.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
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
import com.zerotier.sdk.PathChecker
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

class ZeroTierVpnService : VpnService(), EventListener, VirtualNetworkConfigListener, PathChecker {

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

        @Volatile
        internal var runningInstance: ZeroTierVpnService? = null

        fun startConnect(context: Context, networkId: Long): Boolean {
            val active = runningInstance
            if (active != null && active.requestConnectDirect(networkId)) {
                return true
            }
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_NETWORK_ID, networkId)
            }
            return try {
                val component = context.startForegroundService(intent)
                if (component == null) {
                    Log.w(TAG, "startForegroundService returned null for network=$networkId")
                    false
                } else {
                    true
                }
            } catch (t: Throwable) {
                Log.w(TAG, "startForegroundService blocked for network=$networkId", t)
                false
            }
        }

        fun disconnect(context: Context): Boolean {
            val active = runningInstance
            if (active != null) {
                active.requestDisconnectDirect()
                return true
            }
            val intent = Intent(context, ZeroTierVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            val started = runCatching { context.startService(intent) != null }.getOrDefault(false)
            if (started) {
                return true
            }
            VpnStateHolder.update { snap ->
                snap.copy(
                    connectionState = VpnConnectionState.DISCONNECTED,
                    activeNetworkId = null,
                    nodeOnline = false,
                    liveNetworkDetail = null,
                    peers = emptyList(),
                    connectedSinceMs = null,
                    lastError = null
                )
            }
            TileSlotManager.requestRefreshAll(context)
            return false
        }

        fun reconfigure(context: Context, networkId: Long) {
            val active = runningInstance
            if (active != null) {
                active.requestReconfigureDirect(networkId)
                return
            }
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

        fun refreshActiveNetworkConfig(context: Context) {
            val active = runningInstance ?: return
            active.requestConfigRefreshDirect()
        }
    }

    private data class PhysicalNetworkSnapshot(
        val key: String = "NONE",
        val hasIpv4: Boolean = true,
        val hasIpv6: Boolean = true,
        val bestMtu: Int? = null,
        val cellularOnly: Boolean = false
    )

    private val store by lazy { (application as App).ztStore }
    private val ztDataStore by lazy { ZeroTierDataStore(applicationContext, store) }
    private val controlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ZT-Control")
    }
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "ZT-Timer")
    }

    private val configCache = ConcurrentHashMap<Long, VirtualNetworkConfig>()
    private val scheduledTasks = CopyOnWriteArrayList<ScheduledFuture<*>>()
    private val lock = Any()
    private val bgWakeLock = ReentrantLock()
    private val bgWakeCondition = bgWakeLock.newCondition()
    private val commandSeq = AtomicLong(0L)

    @Volatile
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var physicalSnapshot: PhysicalNetworkSnapshot = PhysicalNetworkSnapshot()

    @Volatile
    private var lastPhysicalNetworkKey: String? = null

    @Volatile
    private var pendingHandoffTask: ScheduledFuture<*>? = null

    @Volatile
    private var appliedTunnelMtu: Int = 0

    @Volatile
    private var appliedTunnelConfig: VirtualNetworkConfig? = null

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
    private var bgWakeupRequested: Boolean = false

    @Volatile
    private var lastLiveConfigRefreshMs: Long = 0L

    @Volatile
    private var isForegroundStarted = false

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
    }

    internal fun requestConnectDirect(targetId: Long, startId: Int? = null): Boolean {
        if (targetId == 0L) return false
        val seq = commandSeq.incrementAndGet()
        val record = store.findNetwork(targetId)
        val title = record?.displayName ?: ZeroTierValidators.formatNetworkId(targetId)
        if (!ensureForeground(lstr(R.string.zt_vpn_notif_connecting, title))) {
            return false
        }
        VpnStateHolder.update {
            it.copy(
                connectionState = VpnConnectionState.CONNECTING,
                activeNetworkId = targetId,
                liveNetworkDetail = if (it.activeNetworkId == targetId) it.liveNetworkDetail else null,
                lastError = null
            )
        }
        TileSlotManager.requestRefreshAll(this)
        controlExecutor.execute { handleConnect(targetId, seq, startId) }
        return true
    }

    internal fun requestDisconnectDirect(startId: Int? = null) {
        val seq = commandSeq.incrementAndGet()
        VpnStateHolder.update {
            it.copy(
                connectionState = VpnConnectionState.DISCONNECTED,
                activeNetworkId = null,
                nodeOnline = false,
                liveNetworkDetail = null,
                peers = emptyList(),
                connectedSinceMs = null,
                lastError = null
            )
        }
        TileSlotManager.requestRefreshAll(this)
        controlExecutor.execute {
            if (commandSeq.get() != seq) return@execute
            stopZeroTierInternal(emitDisconnectedState = commandSeq.get() == seq)
            if (commandSeq.get() == seq) {
                stopForegroundAndSelf(startId)
            }
        }
    }

    internal fun requestReconfigureDirect(targetId: Long) {
        controlExecutor.execute {
            if (activeNetworkId == targetId) {
                val rec = store.findNetwork(targetId)
                if (rec != null) {
                    applyTunnelConfig(rec, force = true)
                }
            }
        }
    }

    internal fun requestConfigRefreshDirect() {
        val activeId = activeNetworkId ?: return
        if (node == null) return
        val now = System.currentTimeMillis()
        val shouldQueryController = (now - lastLiveConfigRefreshMs) >= 1500L
        if (shouldQueryController) {
            lastLiveConfigRefreshMs = now
        }
        scheduleBackgroundWakeup(0L)
        controlExecutor.execute {
            if (activeNetworkId != activeId) return@execute
            if (shouldQueryController) {
                // Node::join on an already-joined network triggers an immediate
                // controller config request (detecting both authorization & revocation).
                runCatching { node?.join(activeId) }
            }
            publishPeersAndStatus()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        when (action) {
            ACTION_CONNECT -> {
                val targetId = intent.getLongExtra(EXTRA_NETWORK_ID, 0L)
                if (targetId == 0L || !requestConnectDirect(targetId, startId)) {
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                requestDisconnectDirect(startId)
                return START_NOT_STICKY
            }
            ACTION_RECONFIGURE -> {
                val targetId = intent.getLongExtra(EXTRA_NETWORK_ID, 0L)
                controlExecutor.execute {
                    if (activeNetworkId == targetId) {
                        val rec = store.findNetwork(targetId)
                        if (rec != null) applyTunnelConfig(rec, force = true)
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
                val seq = commandSeq.incrementAndGet()
                controlExecutor.execute {
                    if (commandSeq.get() != seq) return@execute
                    val prevNet = activeNetworkId
                    if (prevNet != null) {
                        stopZeroTierInternal(emitDisconnectedState = false)
                        handleConnect(prevNet, seq, startId)
                    }
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun handleConnect(targetNetworkId: Long, seq: Long, startId: Int?) {
        if (commandSeq.get() != seq) return

        val settings = store.currentState.settings
        if (!settings.disableConnectivityCheck) {
            val netCheck = checkConnectivityPolicy(settings.useCellularData)
            if (netCheck != null) {
                if (commandSeq.get() == seq) {
                    VpnStateHolder.update {
                        it.copy(
                            connectionState = VpnConnectionState.ERROR,
                            activeNetworkId = null,
                            liveNetworkDetail = null,
                            lastError = netCheck
                        )
                    }
                    TileSlotManager.requestRefreshAll(this)
                    stopForegroundAndSelf(startId)
                }
                return
            }
        }

        if (prepare(this) != null) {
            if (commandSeq.get() == seq) {
                VpnStateHolder.update {
                    it.copy(
                        connectionState = VpnConnectionState.ERROR,
                        activeNetworkId = null,
                        lastError = lstr(R.string.zt_vpn_err_no_permission)
                    )
                }
                TileSlotManager.requestRefreshAll(this)
                stopForegroundAndSelf(startId)
            }
            return
        }

        val record = store.findNetwork(targetNetworkId)
        val displayTitle = record?.displayName ?: ZeroTierValidators.formatNetworkId(targetNetworkId)

        if (commandSeq.get() != seq) return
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
            if (commandSeq.get() != seq) return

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
                    if (commandSeq.get() == seq) {
                        TileSlotManager.requestRefreshAll(this)
                        stopForegroundAndSelf(startId)
                    }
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
                if (commandSeq.get() == seq) {
                    VpnStateHolder.update {
                        it.copy(
                            connectionState = VpnConnectionState.ERROR,
                            activeNetworkId = null,
                            lastError = msg
                        )
                    }
                    TileSlotManager.requestRefreshAll(this)
                    stopZeroTierInternal(emitDisconnectedState = false)
                    stopForegroundAndSelf(startId)
                }
                return
            }

            // Re-apply persisted Moon orbits
            store.currentState.moons.forEach { moon ->
                runCatching { node?.orbit(moon.worldId, moon.seed) }
            }
            store.markNetworkConnected(targetNetworkId)
            scheduleBackgroundWakeup(0L)
            publishPeersAndStatus()
        }
    }

    private fun startCoreNodeLocked(initialNetworkId: Long): Boolean {
        return try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                soTimeout = 1000
                runCatching {
                    receiveBufferSize = 1024 * 1024
                    sendBufferSize = 1024 * 1024
                }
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
                onDeadlineUpdated = { deadline -> scheduleBackgroundWakeup(deadline) },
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
                onDeadlineUpdated = { deadline -> scheduleBackgroundWakeup(deadline) }
            )
            tunTapAdapter = adapter

            val currentPhysical = inspectPhysicalNetwork()
            physicalSnapshot = currentPhysical
            lastPhysicalNetworkKey = currentPhysical.key
            Log.i(TAG, "Starting ZeroTier core on physical=${currentPhysical.key} (v4=${currentPhysical.hasIpv4}, v6=${currentPhysical.hasIpv6}, mtu=${currentPhysical.bestMtu})")

            val newNode = Node(System.currentTimeMillis())
            val initResult = newNode.init(
                ztDataStore,
                ztDataStore,
                channel,
                this,
                adapter,
                this,
                this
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

            bgWakeLock.lock()
            try {
                nextDeadlineMs = 0L
                bgWakeupRequested = true
            } finally {
                bgWakeLock.unlock()
            }
            udpThread = Thread(channel, "ZT-UdpListener").apply { start() }
            backgroundThread = Thread({ runBackgroundLoop() }, "ZT-BgTasks").apply { start() }
            registerNetworkCallback()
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

    private fun scheduleBackgroundWakeup(deadline: Long) {
        bgWakeLock.lock()
        try {
            if (deadline <= 0L) {
                bgWakeupRequested = true
                nextDeadlineMs = 0L
                bgWakeCondition.signalAll()
            } else if (nextDeadlineMs <= 0L || deadline < nextDeadlineMs) {
                nextDeadlineMs = deadline
                bgWakeCondition.signalAll()
            }
        } finally {
            bgWakeLock.unlock()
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
                val shouldRunBg: Boolean
                bgWakeLock.lock()
                try {
                    shouldRunBg = bgWakeupRequested || nextDeadlineMs <= now
                    if (shouldRunBg) {
                        bgWakeupRequested = false
                    }
                } finally {
                    bgWakeLock.unlock()
                }
                if (shouldRunBg) {
                    nextArr[0] = 0L
                    val res = activeNode.processBackgroundTasks(now, nextArr)
                    bgWakeLock.lock()
                    try {
                        if (!bgWakeupRequested) {
                            nextDeadlineMs = nextArr[0]
                        }
                    } finally {
                        bgWakeLock.unlock()
                    }
                    if (res != ResultCode.RESULT_OK) {
                        Log.e(TAG, "processBackgroundTasks error: $res")
                        break
                    }
                }
                if (now - lastUiPollMs >= 2000L) {
                    lastUiPollMs = now
                    publishPeersAndStatus()
                }
                bgWakeLock.lock()
                try {
                    if (!bgWakeupRequested) {
                        val remaining = nextDeadlineMs - System.currentTimeMillis()
                        if (remaining > 0L) {
                            bgWakeCondition.await(remaining.coerceAtMost(250L), TimeUnit.MILLISECONDS)
                        }
                    }
                } finally {
                    bgWakeLock.unlock()
                }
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
        return try {
            Log.i(TAG, "Network config op=$op status=${config.status} name=${config.name} ips=${config.assignedAddresses?.size ?: 0}")
            if (networkId != activeNetworkId) return 0

            when (op) {
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_UP,
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_CONFIG_UPDATE -> {
                    handleNetworkConfigUpdate(networkId, config, fromCallback = true)
                }
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DOWN,
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DESTROY -> {
                    configCache.remove(networkId)
                }
            }
            0
        } catch (t: Throwable) {
            Log.e(TAG, "Error handling onNetworkConfigurationUpdated for $networkId", t)
            0
        }
    }

    private fun handleNetworkConfigUpdate(
        networkId: Long,
        config: VirtualNetworkConfig,
        fromCallback: Boolean
    ) {
        if (networkId != activeNetworkId) return

        val prev = configCache[networkId]
        val sameConfig = isSameNetworkConfig(prev, config)
        val statusChanged = prev?.status != config.status
        configCache[networkId] = config

        if (!config.name.isNullOrBlank()) {
            store.updateNetworkName(networkId, config.name)
        }
        if (fromCallback || !sameConfig) {
            publishNetworkDetail(networkId, config, notifyTiles = !sameConfig || statusChanged)
        }

        val disableIpv6 = store.currentState.settings.disableIpv6
        val hasUsableIp = hasUsableAssignedAddress(config, disableIpv6)

        if (config.status == VirtualNetworkStatus.NETWORK_STATUS_OK) {
            if (hasUsableIp && (vpnDescriptor == null || !sameConfig)) {
                val expectedSeq = commandSeq.get()
                controlExecutor.execute {
                    if (commandSeq.get() != expectedSeq) return@execute
                    val rec = store.findNetwork(networkId)
                    if (rec != null && activeNetworkId == networkId) {
                        applyTunnelConfig(rec)
                    }
                }
            } else if (!hasUsableIp) {
                if (!sameConfig || statusChanged) {
                    Log.i(TAG, "Network ${ZeroTierValidators.formatNetworkId(networkId)} authorized (OK), awaiting IP assignment")
                    val title = store.findNetwork(networkId)?.displayName ?: ZeroTierValidators.formatNetworkId(networkId)
                    updateNotification(
                        lstr(R.string.zt_vpn_notif_connecting_title, title),
                        lstr(R.string.zt_waiting_controller_ip)
                    )
                }
                if (fromCallback) {
                    scheduleBackgroundWakeup(0L)
                }
            }
        } else if (config.status != VirtualNetworkStatus.NETWORK_STATUS_REQUESTING_CONFIGURATION) {
            if (vpnDescriptor != null) {
                val expectedSeq = commandSeq.get()
                controlExecutor.execute {
                    synchronized(lock) {
                        if (commandSeq.get() != expectedSeq || activeNetworkId != networkId) return@synchronized
                        if (configCache[networkId]?.status != VirtualNetworkStatus.NETWORK_STATUS_OK) {
                            cancelScheduledWarmups()
                            tunTapAdapter?.stopTunnel()
                            tunTapAdapter?.clearRoutes()
                            closeVpnDescriptorLocked()
                            Log.i(TAG, "ZeroTier TUN closed for ${ZeroTierValidators.formatNetworkId(networkId)} (status=${configCache[networkId]?.status})")
                        }
                    }
                }
            }
            if (!sameConfig || statusChanged) {
                val statusText = statusToHumanText(mapStatus(config.status))
                updateNotification("ZeroTier: $statusText", ZeroTierValidators.formatNetworkId(networkId))
            }
        }
    }

    private fun hasUsableAssignedAddress(config: VirtualNetworkConfig, disableIpv6: Boolean): Boolean {
        val addrs = config.assignedAddresses ?: return false
        return addrs.any { isa ->
            val inet = isa?.address ?: return@any false
            !disableIpv6 || inet !is Inet6Address
        }
    }

    private fun isSameNetworkConfig(a: VirtualNetworkConfig?, b: VirtualNetworkConfig): Boolean {
        if (a == null) return false
        if (a === b) return true
        return runCatching { a == b }.getOrElse {
            a.nwid == b.nwid &&
                a.status == b.status &&
                a.name == b.name &&
                a.mtu == b.mtu &&
                a.netconfRevision == b.netconfRevision &&
                (a.assignedAddresses?.size ?: 0) == (b.assignedAddresses?.size ?: 0) &&
                (a.routes?.size ?: 0) == (b.routes?.size ?: 0)
        }
    }

    private fun applyTunnelConfig(record: NetworkRecord, force: Boolean = false) {
        synchronized(lock) {
            if (activeNetworkId != record.networkId) return
            val activeNode = node ?: return
            val adapter = tunTapAdapter ?: return
            val vnc = configCache[record.networkId] ?: return
            if (vnc.status != VirtualNetworkStatus.NETWORK_STATUS_OK) return
            val disableIpv6 = store.currentState.settings.disableIpv6
            val baseMtu = if (vnc.mtu > 0) vnc.mtu else 2800
            val mtu = computeSafeTunnelMtu(baseMtu)
            if (!force &&
                vpnDescriptor != null &&
                appliedTunnelMtu == mtu &&
                isSameNetworkConfig(appliedTunnelConfig, vnc)
            ) {
                return
            }

            adapter.stopTunnel()
            adapter.clearRoutes()
            closeVpnDescriptorLocked()

            val builder = Builder()
            var addedV4Address = false
            var addedV6Address = false
            for (addr in vnc.assignedAddresses) {
                val inet = addr.address ?: continue
                if (disableIpv6 && inet is Inet6Address) continue
                val prefix = addr.port
                val routeAddr = IpPacketUtils.addressToRoute(inet, prefix) ?: continue
                val raw = inet.address
                val (mcastGroup, mcastAdi) = if (raw.size == 4) {
                    IpPacketUtils.BROADCAST_MAC to (ByteBuffer.wrap(raw).int.toLong() and 0xFFFFFFFFL)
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
                    if (inet is Inet4Address) addedV4Address = true
                    if (inet is Inet6Address) addedV6Address = true
                }.onFailure {
                    Log.w(TAG, "Failed adding address $inet/$prefix: ${it.message}")
                }
            }

            if (!addedV4Address && !addedV6Address) {
                Log.w(TAG, "No assigned IP addresses available yet; waiting for controller")
                return
            }

            val v4Any = InetAddress.getByName("0.0.0.0")
            val v6Any = InetAddress.getByName("::")
            var addedDefaultV4 = false
            var addedDefaultV6 = false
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
                        val viaAddr = r.via?.address?.takeUnless { it.isAnyLocalAddress }
                        adapter.addRoute(VirtualRoute(routeNet, targetPrefix, viaAddr))
                        if (isDefaultRoute) {
                            if (isV6) addedDefaultV6 = true else addedDefaultV4 = true
                        }
                    }
                }
            }
            runCatching { builder.addRoute(InetAddress.getByName("224.0.0.0"), 4) }

            // In split-tunnel mode, allow un-tunneled address families to bypass VPN so dual-stack
            // 4G/5G IPv6 traffic isn't blackholed. In global routing mode (0.0.0.0/0 active without
            // IPv6 tunnel), do NOT allow IPv6 bypass so global traffic doesn't leak outside ZeroTier.
            if (!addedV4Address && !(record.routeViaZeroTier && addedDefaultV6)) {
                runCatching { builder.allowFamily(OsConstants.AF_INET) }
            }
            if (!addedV6Address && !(record.routeViaZeroTier && addedDefaultV4)) {
                runCatching { builder.allowFamily(OsConstants.AF_INET6) }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }
            runCatching { builder.setUnderlyingNetworks(null) }

            applyDnsToBuilder(builder, record, vnc, disableIpv6)

            appliedTunnelMtu = mtu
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
            appliedTunnelConfig = vnc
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
            scheduleGatewayArpWarmup(record.networkId, commandSeq.get())
            Log.i(TAG, "ZeroTier TUN established for ${record.networkIdHex} (mtu=$mtu, globalRoute=${record.routeViaZeroTier}, defaultV4=$addedDefaultV4, defaultV6=$addedDefaultV6)")
        }
    }

    override fun onPathCheck(
        ztAddress: Long,
        localSocket: Long,
        remoteAddress: InetSocketAddress?
    ): Boolean {
        val addr = remoteAddress?.address ?: return false
        if (addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isMulticastAddress) {
            return false
        }
        val snap = physicalSnapshot
        when (addr) {
            is Inet6Address -> {
                if (!snap.hasIpv6) return false
                if (addr.isLinkLocalAddress || addr.isSiteLocalAddress) return false
                // Reject RFC 4193 ULA (fc00::/7, e.g. fd.. local addresses of remote peers)
                val firstByte = addr.address[0].toInt() and 0xFF
                if ((firstByte and 0xFE) == 0xFC) return false
            }
            is Inet4Address -> {
                if (!snap.hasIpv4) return false
            }
        }
        if (tunTapAdapter?.isVirtualRouteAddress(addr) == true) {
            return false
        }
        return true
    }

    override fun onPathLookup(ztAddress: Long, ssFamily: Int): InetSocketAddress? = null

    private fun scheduleGatewayArpWarmup(networkId: Long, expectedSeq: Long) {
        cancelScheduledWarmups()
        val delaysMs = longArrayOf(0L, 800L, 2200L, 4500L)
        for (delay in delaysMs) {
            val future = runCatching {
                scheduler.schedule({
                    if (commandSeq.get() != expectedSeq || activeNetworkId != networkId) return@schedule
                    val adapter = tunTapAdapter ?: return@schedule
                    if (adapter.probeGateways()) {
                        cancelScheduledWarmups()
                    }
                }, delay, TimeUnit.MILLISECONDS)
            }.getOrNull()
            if (future != null) scheduledTasks.add(future)
        }
    }

    private fun cancelScheduledWarmups() {
        scheduledTasks.forEach { it.cancel(false) }
        scheduledTasks.clear()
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

    private fun publishNetworkDetail(
        networkId: Long,
        config: VirtualNetworkConfig,
        notifyTiles: Boolean = true
    ) {
        val disableIpv6 = store.currentState.settings.disableIpv6
        val mappedStatus = mapStatus(config.status)
        val isAuthorized = mappedStatus == LiveNetworkStatus.OK
        val ips = if (isAuthorized) {
            config.assignedAddresses.orEmpty().mapNotNull { isa ->
                val addr = isa?.address ?: return@mapNotNull null
                if (disableIpv6 && addr is Inet6Address) return@mapNotNull null
                "${addr.hostAddress}/${isa.port}"
            }
        } else {
            emptyList()
        }
        val routes = if (isAuthorized) {
            config.routes.orEmpty().mapNotNull { r ->
                val target = r?.target ?: return@mapNotNull null
                val addr = target.address ?: return@mapNotNull null
                if (disableIpv6 && addr is Inet6Address) return@mapNotNull null
                val viaStr = r.via?.address?.hostAddress?.let { " via $it" }.orEmpty()
                "${addr.hostAddress}/${target.port}$viaStr"
            }
        } else {
            emptyList()
        }
        val dnsServers = if (isAuthorized) {
            config.dns?.servers?.mapNotNull { it?.address?.hostAddress }.orEmpty()
        } else {
            emptyList()
        }
        val detail = LiveNetworkDetail(
            networkId = networkId,
            networkIdHex = ZeroTierValidators.formatNetworkId(networkId),
            name = config.name.orEmpty(),
            status = mappedStatus,
            type = if (config.type == VirtualNetworkType.NETWORK_TYPE_PUBLIC) "PUBLIC" else "PRIVATE",
            macAddress = ZeroTierValidators.formatMacAddress(config.mac),
            mtu = config.mtu,
            broadcastEnabled = config.isBroadcastEnabled,
            bridgeEnabled = config.isBridge,
            assignedAddresses = ips,
            managedRoutes = routes,
            dnsDomain = if (isAuthorized) config.dns?.domain.orEmpty() else "",
            dnsServers = dnsServers
        )
        VpnStateHolder.update { snap ->
            val nextState = when {
                snap.activeNetworkId != networkId -> snap.connectionState
                detail.status == LiveNetworkStatus.OK && vpnDescriptor != null -> VpnConnectionState.CONNECTED
                detail.status == LiveNetworkStatus.ACCESS_DENIED ||
                    detail.status == LiveNetworkStatus.NOT_FOUND ||
                    detail.status == LiveNetworkStatus.AUTHENTICATION_REQUIRED ||
                    detail.status == LiveNetworkStatus.PORT_ERROR -> VpnConnectionState.CONNECTING
                else -> snap.connectionState
            }
            snap.copy(
                connectionState = nextState,
                connectedSinceMs = if (nextState == VpnConnectionState.CONNECTED) snap.connectedSinceMs else null,
                liveNetworkDetail = detail
            )
        }
        if (notifyTiles) {
            TileSlotManager.requestRefreshAll(this)
        }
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

        // Belt-and-suspenders reconciliation: ensure any post-authorization config/IP update
        // reflected in the native core immediately updates UI state and establishes the TUN.
        val activeId = activeNetworkId
        if (activeId != null) {
            val liveCfg = runCatching { activeNode.networkConfig(activeId) }.getOrNull()
            if (liveCfg != null) {
                handleNetworkConfigUpdate(activeId, liveCfg, fromCallback = false)
            }
        }
    }

    private fun stopZeroTierInternal(emitDisconnectedState: Boolean = true) {
        synchronized(lock) {
            unregisterNetworkCallback()
            cancelScheduledWarmups()
            pendingHandoffTask?.cancel(false)
            pendingHandoffTask = null
            lastPhysicalNetworkKey = null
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
            bgWakeLock.lock()
            try {
                nextDeadlineMs = 0L
                bgWakeupRequested = false
            } finally {
                bgWakeLock.unlock()
            }

            if (emitDisconnectedState) {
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
    }

    private fun closeVpnDescriptorLocked() {
        runCatching { vpnDescriptor?.close() }
        vpnDescriptor = null
        appliedTunnelConfig = null
    }

    private fun stopForegroundAndSelf(startId: Int? = null) {
        if (isForegroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundStarted = false
        }
        if (startId != null) {
            stopSelfResult(startId)
        } else {
            stopSelf()
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onUnderlyingNetworkChanged()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                onUnderlyingNetworkChanged()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                onUnderlyingNetworkChanged()
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, cb)
            networkCallback = cb
        }.onFailure {
            Log.w(TAG, "Failed registering network callback: ${it.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun onUnderlyingNetworkChanged() {
        val activeId = activeNetworkId ?: return
        val newSnap = inspectPhysicalNetwork()
        physicalSnapshot = newSnap

        val settings = store.currentState.settings
        if (!settings.disableConnectivityCheck) {
            val policyErr = checkConnectivityPolicy(settings.useCellularData)
            if (policyErr != null && policyErr == lstr(R.string.zt_vpn_err_cellular_blocked)) {
                Log.i(TAG, "Switched to cellular-only while cellular data is disabled; stopping VPN")
                val seq = commandSeq.incrementAndGet()
                controlExecutor.execute {
                    if (commandSeq.get() != seq) return@execute
                    VpnStateHolder.update {
                        it.copy(
                            connectionState = VpnConnectionState.ERROR,
                            activeNetworkId = null,
                            liveNetworkDetail = null,
                            lastError = policyErr
                        )
                    }
                    TileSlotManager.requestRefreshAll(this)
                    stopZeroTierInternal(emitDisconnectedState = false)
                    stopForegroundAndSelf()
                }
                return
            }
        }
        if (activeId == 0L) return

        val prevKey = lastPhysicalNetworkKey
        if (prevKey != null && newSnap.key != "NONE" && newSnap.key != prevKey) {
            Log.i(TAG, "Physical network changed ($prevKey -> ${newSnap.key}); scheduling seamless core refresh")
            val expectedSeq = commandSeq.get()
            pendingHandoffTask?.cancel(false)
            pendingHandoffTask = runCatching {
                scheduler.schedule({
                    controlExecutor.execute {
                        if (commandSeq.get() != expectedSeq || activeNetworkId != activeId) return@execute
                        val latestSnap = inspectPhysicalNetwork()
                        physicalSnapshot = latestSnap
                        if (latestSnap.key == "NONE" || latestSnap.key == lastPhysicalNetworkKey) return@execute
                        Log.i(TAG, "Executing seamless core refresh for ${ZeroTierValidators.formatNetworkId(activeId)} on ${latestSnap.key}")
                        synchronized(lock) {
                            if (commandSeq.get() != expectedSeq || activeNetworkId != activeId) return@synchronized
                            stopZeroTierInternal(emitDisconnectedState = false)
                            if (!startCoreNodeLocked(activeId)) return@synchronized
                            activeNetworkId = activeId
                            val joinRes = node?.join(activeId)
                            if (joinRes == ResultCode.RESULT_OK) {
                                store.currentState.moons.forEach { moon ->
                                    runCatching { node?.orbit(moon.worldId, moon.seed) }
                                }
                                scheduleBackgroundWakeup(0L)
                                publishPeersAndStatus()
                            }
                        }
                    }
                }, 750L, TimeUnit.MILLISECONDS)
            }.getOrNull()
            return
        }

        // Wake ZeroTier background tasks so paths are re-probed immediately on link updates.
        scheduleBackgroundWakeup(0L)
        val vnc = configCache[activeId]
        if (vnc != null && vpnDescriptor != null) {
            val desiredMtu = computeSafeTunnelMtu(if (vnc.mtu > 0) vnc.mtu else 2800)
            if (desiredMtu != appliedTunnelMtu) {
                Log.i(TAG, "Underlying network MTU changed ($appliedTunnelMtu -> $desiredMtu); reconfiguring TUN")
                val expectedSeq = commandSeq.get()
                controlExecutor.execute {
                    if (commandSeq.get() != expectedSeq) return@execute
                    val rec = store.findNetwork(activeId)
                    if (rec != null && activeNetworkId == activeId) {
                        applyTunnelConfig(rec, force = true)
                    }
                }
            }
        }
    }

    private fun isGlobalUnicastIpv6(addr: Inet6Address): Boolean {
        if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isMulticastAddress) {
            return false
        }
        val firstByte = addr.address[0].toInt() and 0xFF
        // Exclude RFC 4193 ULA (fc00::/7)
        return (firstByte and 0xFE) != 0xFC
    }

    private fun inspectPhysicalNetwork(): PhysicalNetworkSnapshot {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return PhysicalNetworkSnapshot()
        val activeNet = cm.activeNetwork
        val candidates = buildList {
            if (activeNet != null) add(activeNet)
            @Suppress("DEPRECATION")
            cm.allNetworks.forEach { if (it != activeNet) add(it) }
        }
        val wifiOrEthNets = mutableListOf<Pair<Network, LinkProperties>>()
        val cellularNets = mutableListOf<Pair<Network, LinkProperties>>()
        for (net in candidates) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) continue
            val lp = cm.getLinkProperties(net) ?: continue
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> wifiOrEthNets.add(net to lp)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> cellularNets.add(net to lp)
            }
        }
        val primaryNets = if (wifiOrEthNets.isNotEmpty()) wifiOrEthNets else cellularNets
        if (primaryNets.isEmpty()) {
            return PhysicalNetworkSnapshot(key = "NONE", hasIpv4 = true, hasIpv6 = true, bestMtu = null, cellularOnly = false)
        }
        var hasV4 = false
        var hasV6 = false
        var bestMtu: Int? = null
        val keyParts = mutableListOf<String>()
        for ((_, lp) in primaryNets) {
            val ifName = lp.interfaceName.orEmpty()
            val v4Addrs = lp.linkAddresses.mapNotNull { it.address as? Inet4Address }
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            val v6Addrs = lp.linkAddresses.mapNotNull { it.address as? Inet6Address }
                .filter { isGlobalUnicastIpv6(it) }
            if (v4Addrs.isNotEmpty()) hasV4 = true
            if (v6Addrs.isNotEmpty()) hasV6 = true
            val linkMtu = lp.mtu.takeIf { it in 576..9000 }
            if (linkMtu != null) {
                bestMtu = if (bestMtu == null) linkMtu else minOf(bestMtu, linkMtu)
            }
            val addrSummary = (v4Addrs.map { it.hostAddress } + v6Addrs.map { it.hostAddress }).sorted().joinToString(",")
            keyParts.add("$ifName:$addrSummary")
        }
        if (!hasV4 && !hasV6) {
            // Defensive fallback if LinkAddresses aren't populated yet
            hasV4 = true
        }
        val transportTag = if (wifiOrEthNets.isNotEmpty()) "WIFI" else "CELL"
        val key = "$transportTag|v4=$hasV4|v6=$hasV6|${keyParts.sorted().joinToString(";")}"
        return PhysicalNetworkSnapshot(
            key = key,
            hasIpv4 = hasV4,
            hasIpv6 = hasV6,
            bestMtu = bestMtu,
            cellularOnly = wifiOrEthNets.isEmpty() && cellularNets.isNotEmpty()
        )
    }

    /**
     * Cap TUN MTU to stay safely inside the underlying physical interface MTU (especially 4G/5G cellular,
     * where carrier MTU is typically 1400 and ZeroTier UDP encapsulation + IPv6/IPv4 headers add ~90-120 bytes).
     * Advertising a safe TCP MSS via TUN MTU prevents multi-KB TCP responses from blackholing on cellular links.
     */
    private fun computeSafeTunnelMtu(networkConfigMtu: Int): Int {
        val snap = inspectPhysicalNetwork()
        physicalSnapshot = snap
        val bestPhysicalMtu = snap.bestMtu
        val safeCap = when {
            snap.cellularOnly -> ((bestPhysicalMtu ?: 1400) - 120).coerceIn(1280, 1340)
            bestPhysicalMtu != null && bestPhysicalMtu < 1500 -> (bestPhysicalMtu - 120).coerceIn(1280, 1380)
            else -> 1380
        }
        return minOf(networkConfigMtu, safeCap).coerceAtLeast(1280)
    }

    private fun checkConnectivityPolicy(useCellularData: Boolean): String? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val activeNet = cm.activeNetwork
        val activeCaps = activeNet?.let { cm.getNetworkCapabilities(it) }

        val physicalCaps: List<NetworkCapabilities> = buildList {
            if (activeCaps != null &&
                activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) {
                add(activeCaps)
            }
            @Suppress("DEPRECATION")
            cm.allNetworks.forEach { net ->
                if (net == activeNet) return@forEach
                val c = cm.getNetworkCapabilities(net) ?: return@forEach
                if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ) {
                    add(c)
                }
            }
        }

        if (physicalCaps.isEmpty()) {
            // If only a VPN transport is reported or no physical network is enumerated yet,
            // allow ZeroTier to attempt sockets when activeNet exists; fail only if totally offline.
            return if (activeNet == null) lstr(R.string.zt_vpn_err_no_internet) else null
        }

        val hasNonCellular = physicalCaps.any { caps ->
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        val hasCellular = physicalCaps.any { caps ->
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        }
        if (hasCellular && !hasNonCellular && !useCellularData) {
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
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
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

    private fun ensureForeground(title: String): Boolean {
        val notif = buildNotification(title, lstr(R.string.zt_vpn_notif_bg_service))
        if (!isForegroundStarted) {
            val started = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed promoting ZeroTierVpnService to foreground", err)
                VpnStateHolder.update {
                    it.copy(
                        connectionState = VpnConnectionState.DISCONNECTED,
                        activeNetworkId = null,
                        liveNetworkDetail = null,
                        lastError = null
                    )
                }
                TileSlotManager.requestRefreshAll(this)
            }.isSuccess
            if (started) {
                isForegroundStarted = true
            }
            return started
        } else {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notif)
            return true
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
        if (runningInstance === this) {
            runningInstance = null
        }
        stopZeroTierInternal()
        scheduler.shutdownNow()
        controlExecutor.shutdownNow()
        super.onDestroy()
    }
}
