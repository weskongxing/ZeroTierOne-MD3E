package io.legado.app.feature.zerotier.vpn

import android.os.ParcelFileDescriptor
import android.util.Log
import com.zerotier.sdk.Node
import com.zerotier.sdk.ResultCode
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkFrameListener
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList

class TunTapAdapter(
    private val getVirtualNetworkConfig: (Long) -> VirtualNetworkConfig?,
    private val onDeadlineUpdated: (Long) -> Unit
) : VirtualNetworkFrameListener {

    companion object {
        private const val TAG = "TunTapAdapter"
        private const val ETHERTYPE_IPV4 = 0x0800
        private const val ETHERTYPE_ARP = 0x0806
        private const val ETHERTYPE_IPV6 = 0x86DD
    }

    @Volatile
    var networkId: Long = 0L
        private set

    @Volatile
    private var node: Node? = null

    @Volatile
    private var vpnDescriptor: ParcelFileDescriptor? = null

    @Volatile
    private var inputStream: FileInputStream? = null

    @Volatile
    private var outputStream: FileOutputStream? = null

    @Volatile
    private var receiveThread: Thread? = null

    @Volatile
    private var running = false

    private val arpTable = ArpTable()
    private val ndpTable = NdpTable()
    private val routes = CopyOnWriteArrayList<VirtualRoute>()

    fun attachNode(node: Node, targetNetworkId: Long) {
        this.node = node
        this.networkId = targetNetworkId
        runCatching {
            val multicast = InetAddress.getByName("224.224.224.224")
            node.multicastSubscribe(targetNetworkId, IpPacketUtils.multicastAddressToMac(multicast))
        }
    }

    fun updateNetworkId(targetNetworkId: Long) {
        this.networkId = targetNetworkId
        clearRoutes()
        arpTable.clear()
        ndpTable.clear()
        node?.let { n ->
            runCatching {
                val multicast = InetAddress.getByName("224.224.224.224")
                n.multicastSubscribe(targetNetworkId, IpPacketUtils.multicastAddressToMac(multicast))
            }
        }
    }

    fun addRoute(route: VirtualRoute) {
        routes.add(route)
    }

    fun clearRoutes() {
        routes.clear()
    }

    fun startTunnel(descriptor: ParcelFileDescriptor) {
        stopTunnel()
        vpnDescriptor = descriptor
        val fin = FileInputStream(descriptor.fileDescriptor)
        val fout = FileOutputStream(descriptor.fileDescriptor)
        inputStream = fin
        outputStream = fout
        running = true

        val thread = Thread({
            Log.d(TAG, "TUN read thread started for network ${java.lang.Long.toUnsignedString(networkId, 16)}")
            val buffer = ByteBuffer.allocate(32767).apply { order(ByteOrder.LITTLE_ENDIAN) }
            while (running && !Thread.currentThread().isInterrupted) {
                try {
                    val readLen = fin.read(buffer.array())
                    if (readLen > 0) {
                        val packet = buffer.array().copyOf(readLen)
                        when (IpPacketUtils.getIpVersion(packet)) {
                            4 -> handleOutboundIpv4(packet)
                            6 -> handleOutboundIpv6(packet)
                        }
                        buffer.clear()
                    } else {
                        Thread.sleep(10)
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (e: IOException) {
                    if (running) Log.w(TAG, "TUN read closed/error: ${e.message}")
                    break
                } catch (e: Exception) {
                    if (running) Log.e(TAG, "TUN read unexpected error", e)
                }
            }
            Log.d(TAG, "TUN read thread stopped")
        }, "ZT-TunReceive")
        receiveThread = thread
        thread.start()
    }

    fun stopTunnel() {
        running = false
        val t = receiveThread
        receiveThread = null
        runCatching { inputStream?.close() }
        runCatching { outputStream?.close() }
        inputStream = null
        outputStream = null
        vpnDescriptor = null
        if (t != null && t.isAlive) {
            t.interrupt()
            runCatching { t.join(1000) }
        }
    }

    fun destroy() {
        stopTunnel()
        clearRoutes()
        arpTable.clear()
        ndpTable.clear()
    }

    private fun isIpv4Multicast(addr: InetAddress): Boolean =
        (addr.address[0].toInt() and 0xF0) == 0xE0

    private fun isIpv6Multicast(addr: InetAddress): Boolean =
        (addr.address[0].toInt() and 0xFF) == 0xFF

    private fun isNeighborSolicitation(packet: ByteArray): Boolean =
        packet.size > 40 && packet[6].toInt() == 58 && packet[40].toInt() == -121

    private fun isNeighborAdvertisement(packet: ByteArray): Boolean =
        packet.size > 40 && packet[6].toInt() == 58 && packet[40].toInt() == -120

    private fun routeForDestination(dest: InetAddress): VirtualRoute? =
        routes.firstOrNull { it.belongsToRoute(dest) }

    private fun handleOutboundIpv4(packet: ByteArray) {
        val activeNode = node ?: return
        val nwid = networkId
        val config = getVirtualNetworkConfig(nwid) ?: return
        var destIp = IpPacketUtils.getDestIp(packet) ?: return
        val sourceIp = IpPacketUtils.getSourceIp(packet) ?: return

        val isMulticast = if (isIpv4Multicast(destIp)) {
            activeNode.multicastSubscribe(nwid, IpPacketUtils.multicastAddressToMac(destIp))
            true
        } else {
            false
        }

        val localEntry = config.assignedAddresses.firstOrNull { it.address is Inet4Address } ?: return
        val localV4 = localEntry.address
        val cidr = localEntry.port

        val route = routeForDestination(destIp)
        val gateway = route?.gateway
        val destNet = IpPacketUtils.addressToRouteNo0Route(destIp, cidr)
        val srcNet = IpPacketUtils.addressToRouteNo0Route(sourceIp, cidr)
        if (gateway != null && destNet != srcNet) {
            destIp = gateway
        }

        val localMac = config.mac
        val nextDeadline = LongArray(1)
        if (isMulticast || arpTable.hasMacForAddress(destIp)) {
            val destMac = if (isIpv4Multicast(destIp)) {
                IpPacketUtils.multicastAddressToMac(destIp)
            } else {
                arpTable.getMacForAddress(destIp)
            }
            val result = activeNode.processVirtualNetworkFrame(
                System.currentTimeMillis(), nwid, localMac, destMac, ETHERTYPE_IPV4, 0, packet, nextDeadline
            )
            if (result == ResultCode.RESULT_OK) {
                onDeadlineUpdated(nextDeadline[0])
            }
        } else {
            val arpReq = arpTable.buildRequestPacket(localMac, localV4, destIp)
            val result = activeNode.processVirtualNetworkFrame(
                System.currentTimeMillis(), nwid, localMac, IpPacketUtils.BROADCAST_MAC, ETHERTYPE_ARP, 0, arpReq, nextDeadline
            )
            if (result == ResultCode.RESULT_OK) {
                onDeadlineUpdated(nextDeadline[0])
            }
        }
    }

    private fun handleOutboundIpv6(packet: ByteArray) {
        val activeNode = node ?: return
        val nwid = networkId
        val config = getVirtualNetworkConfig(nwid) ?: return
        var destIp = IpPacketUtils.getDestIp(packet) ?: return
        val sourceIp = IpPacketUtils.getSourceIp(packet) ?: return

        if (isIpv6Multicast(destIp)) {
            activeNode.multicastSubscribe(nwid, IpPacketUtils.multicastAddressToMac(destIp))
        }

        val localEntry = config.assignedAddresses.firstOrNull { it.address is Inet6Address } ?: return
        val cidr = localEntry.port

        val route = routeForDestination(destIp)
        val gateway = route?.gateway
        val destNet = IpPacketUtils.addressToRouteNo0Route(destIp, cidr)
        val srcNet = IpPacketUtils.addressToRouteNo0Route(sourceIp, cidr)
        if (gateway != null && destNet != srcNet) {
            destIp = gateway
        }

        val localMac = config.mac
        val nextDeadline = LongArray(1)
        var sendNs = false
        val destMac: Long = when {
            isNeighborSolicitation(packet) -> {
                if (ndpTable.hasMacForAddress(destIp)) ndpTable.getMacForAddress(destIp)
                else IpPacketUtils.ipv6ToSolicitedNodeMulticastMac(destIp)
            }
            isIpv6Multicast(destIp) -> IpPacketUtils.multicastAddressToMac(destIp)
            isNeighborAdvertisement(packet) -> {
                sendNs = true
                if (ndpTable.hasMacForAddress(destIp)) ndpTable.getMacForAddress(destIp) else 0L
            }
            else -> {
                if (ndpTable.hasMacForAddress(destIp)) {
                    ndpTable.getMacForAddress(destIp)
                } else {
                    sendNs = true
                    0L
                }
            }
        }

        if (destMac != 0L) {
            val result = activeNode.processVirtualNetworkFrame(
                System.currentTimeMillis(), nwid, localMac, destMac, ETHERTYPE_IPV6, 0, packet, nextDeadline
            )
            if (result == ResultCode.RESULT_OK) onDeadlineUpdated(nextDeadline[0])
        }
        if (sendNs) {
            val nsDestMac = if (destMac == 0L) IpPacketUtils.ipv6ToSolicitedNodeMulticastMac(destIp) else destMac
            val nsPacket = ndpTable.buildNeighborSolicitationPacket(sourceIp, destIp, localMac)
            val result = activeNode.processVirtualNetworkFrame(
                System.currentTimeMillis(), nwid, localMac, nsDestMac, ETHERTYPE_IPV6, 0, nsPacket, nextDeadline
            )
            if (result == ResultCode.RESULT_OK) onDeadlineUpdated(nextDeadline[0])
        }
    }

    override fun onVirtualNetworkFrame(
        nwid: Long,
        srcMac: Long,
        destMac: Long,
        etherType: Long,
        vlanId: Long,
        frameData: ByteArray
    ) {
        if (nwid != networkId) return
        val out = outputStream ?: return
        val activeNode = node ?: return

        when (etherType.toInt()) {
            ETHERTYPE_ARP -> {
                val reply = arpTable.processArpPacket(frameData) ?: return
                val cfg = activeNode.networkConfig(nwid) ?: return
                val localV4 = cfg.assignedAddresses.firstOrNull { it.address is Inet4Address }?.address ?: return
                val replyPacket = arpTable.buildReplyPacket(cfg.mac, localV4, reply.destMac, reply.destAddress)
                val nextDeadline = LongArray(1)
                val res = activeNode.processVirtualNetworkFrame(
                    System.currentTimeMillis(), nwid, cfg.mac, srcMac, ETHERTYPE_ARP, 0, replyPacket, nextDeadline
                )
                if (res == ResultCode.RESULT_OK) onDeadlineUpdated(nextDeadline[0])
            }
            ETHERTYPE_IPV4 -> {
                val srcIp = IpPacketUtils.getSourceIp(frameData)
                if (srcIp != null) {
                    if (isIpv4Multicast(srcIp)) {
                        activeNode.multicastSubscribe(nwid, IpPacketUtils.multicastAddressToMac(srcIp))
                    } else {
                        arpTable.setAddress(srcIp, srcMac)
                    }
                }
                runCatching { out.write(frameData) }
            }
            ETHERTYPE_IPV6 -> {
                val srcIp = IpPacketUtils.getSourceIp(frameData)
                if (srcIp != null) {
                    if (isIpv6Multicast(srcIp)) {
                        activeNode.multicastSubscribe(nwid, IpPacketUtils.multicastAddressToMac(srcIp))
                    } else {
                        ndpTable.setAddress(srcIp, srcMac)
                    }
                }
                runCatching { out.write(frameData) }
            }
        }
    }
}
