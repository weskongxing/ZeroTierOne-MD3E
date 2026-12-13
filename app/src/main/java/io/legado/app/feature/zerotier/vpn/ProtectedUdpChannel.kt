package io.legado.app.feature.zerotier.vpn

import android.util.Log
import com.zerotier.sdk.Node
import com.zerotier.sdk.PacketSender
import com.zerotier.sdk.ResultCode
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException

class ProtectedUdpChannel(
    private val socket: DatagramSocket,
    private val onDeadlineUpdated: (Long) -> Unit,
    private val onFatalError: (String) -> Unit
) : PacketSender, Runnable {

    companion object {
        private const val TAG = "ProtectedUdpChannel"
        private const val BUFFER_SIZE = 16384
    }

    @Volatile
    private var node: Node? = null

    @Volatile
    private var running = true

    fun attachNode(node: Node) {
        this.node = node
    }

    fun stop() {
        running = false
    }

    override fun onSendPacketRequested(
        localSocket: Long,
        remoteAddress: InetSocketAddress,
        packetData: ByteArray,
        ttl: Int
    ): Int {
        if (socket.isClosed) return -1
        return try {
            val packet = DatagramPacket(packetData, packetData.size, remoteAddress)
            socket.send(packet)
            0
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("ENETUNREACH", ignoreCase = true) || msg.contains("EHOSTUNREACH", ignoreCase = true)) {
                Log.d(TAG, "UDP path unreachable $remoteAddress: $msg")
            } else {
                Log.w(TAG, "UDP send failed to $remoteAddress: $msg")
            }
            -1
        }
    }

    override fun run() {
        Log.d(TAG, "UDP listen loop started")
        val buffer = ByteArray(BUFFER_SIZE)
        val nextDeadline = LongArray(1)
        while (running && !Thread.currentThread().isInterrupted && !socket.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                val length = packet.length
                val activeNode = node ?: continue
                if (length > 0) {
                    val payload = buffer.copyOf(length)
                    nextDeadline[0] = 0L
                    val result = activeNode.processWirePacket(
                        System.currentTimeMillis(),
                        -1L,
                        InetSocketAddress(packet.address, packet.port),
                        payload,
                        nextDeadline
                    )
                    if (result != ResultCode.RESULT_OK) {
                        Log.e(TAG, "processWirePacket failed: $result")
                        onFatalError("核心数据包处理异常: $result")
                        break
                    }
                    onDeadlineUpdated(nextDeadline[0])
                }
            } catch (_: SocketTimeoutException) {
                // Normal poll wakeup
            } catch (_: SocketException) {
                if (running) Log.d(TAG, "UDP socket closed")
                break
            } catch (e: Exception) {
                if (running) Log.e(TAG, "UDP receive loop error", e)
            }
        }
        Log.d(TAG, "UDP listen loop ended")
    }
}
