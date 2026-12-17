package com.haut.assistant.transfer

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** 同一局域网里另一台装了 HAUT 的设备。port 为 0 表示它当前没有开着文件服务。 */
data class HautPeer(
    val host: String,
    val port: Int,
    val tail: String
)

/**
 * 局域网发现：UDP 45454 广播很小的文本包，只带学号后四位与临时文件服务端口。
 * 不广播完整学号、姓名或任何账号资料。页面离开就关掉。
 */
object LanDiscovery {
    private const val PORT = 45454
    private const val MAGIC = "HAUT_LAN_V1"
    private val peers = ConcurrentHashMap<String, PeerEntry>()
    private var socket: DatagramSocket? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var httpPort = 0
    @Volatile private var tail = ""

    private data class PeerEntry(val peer: HautPeer, val seenAt: Long)

    @Synchronized
    fun start(ctx: Context, portProvider: () -> Int) {
        if (running) {
            httpPort = portProvider()
            return
        }
        val app = ctx.applicationContext
        val s = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                soTimeout = 1500
                bind(InetSocketAddress(PORT))
            }
        } catch (_: Exception) {
            return
        }
        socket = s
        running = true
        httpPort = portProvider()
        val t = Thread {
            var tick = 0
            var lastSend = 0L
            val buf = ByteArray(256)
            while (running) {
                try {
                    val now = System.currentTimeMillis()
                    tail = Prefs.studentNo(app).takeLast(4)
                    if (now - lastSend >= 2000L) {
                        lastSend = now
                        tick += 1
                        val nonce = Random.nextInt(100000, 999999).toString()
                        val text = "$MAGIC|hello|$tail|$httpPort|$tick|$nonce"
                        val out = text.toByteArray(Charsets.UTF_8)
                        broadcastTargets().forEach { addr ->
                            try { s.send(DatagramPacket(out, out.size, addr, PORT)) } catch (_: Exception) {}
                        }
                    }
                    peers.entries.removeIf { now - it.value.seenAt > 10000L }
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                    val from = p.address?.hostAddress ?: continue
                    if (isLocalAddress(from)) continue
                    val text = String(p.data, p.offset, p.length, Charsets.UTF_8)
                    val parts = text.split("|")
                    if (parts.size < 6 || parts[0] != MAGIC) continue
                    val kind = parts[1]
                    val remoteTail = parts[2].take(4).filter { it.isDigit() }
                    val remotePort = parts[3].toIntOrNull()?.coerceIn(0, 65535) ?: 0
                    val nonce = parts[5]
                    if (remoteTail.length == 4) {
                        peers[from] = PeerEntry(HautPeer(from, remotePort, remoteTail), now)
                    }
                    if (kind == "hello") {
                        val reply = "$MAGIC|here|$tail|$httpPort|$tick|$nonce"
                        val out = reply.toByteArray(Charsets.UTF_8)
                        try { s.send(DatagramPacket(out, out.size, p.address, p.port)) } catch (_: Exception) {}
                    }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
        t.isDaemon = true
        t.name = "haut-lan-discovery"
        thread = t
        t.start()
    }

    @Synchronized
    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        thread = null
        peers.clear()
    }

    fun currentPeers(): List<HautPeer> = peers.values.map { it.peer }.sortedBy { it.tail }

    private fun broadcastTargets(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        try { result.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b is Inet4Address) result.add(b)
                }
            }
        } catch (_: Exception) {}
        return result.toList()
    }

    private fun isLocalAddress(host: String): Boolean {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    if (addrs.nextElement().hostAddress == host) return true
                }
            }
            false
        } catch (_: Exception) { false }
    }
}
