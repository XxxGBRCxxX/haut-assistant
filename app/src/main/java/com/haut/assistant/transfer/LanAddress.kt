package com.haut.assistant.transfer

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Collections

/**
 * 读本机的局域网地址，以及做那两次「探得到探不到」的检查。**这一层只碰 `java.net`**，
 * 没有一行 `android.*` —— 所以不用申请任何权限（`NetworkInterface` 遍历是普通 Java，
 * 不是 `WifiManager`，不需要定位或 WiFi 权限）。
 *
 * ## 为什么不问系统「现在连的是哪个 WiFi」
 * `WifiManager` 那条路要 `ACCESS_FINE_LOCATION`（Android 8.1 起读 SSID 更是硬要求），
 * 而这个功能**根本不需要知道连的是哪个 WiFi**：它只要一个能用的内网地址。
 * 遍历网卡拿到的是同一件事，而且一个权限都不要 —— 少一个权限就少一次让用户为难的解释。
 *
 * ## 「有没有被隔离」这件事我们**探不出来**，所以不许假装探过
 * 设备隔离发生在**两台设备之间**（AP 不让客户端之间互相转发），一台手机上没有任何办法
 * 能证明「对面被隔离了」。[current] 只回答「本机有没有内网地址」，
 * [selfTest] 只回答「本机连得上自己刚开的端口吗」，[reachable] 只回答
 * 「这个地址现在连得上吗」。三件事都不是同义词，界面上的话也不许混着说
 * （见 [TransferText.selfCheckNote] 与 [TransferText.unreachableNote]）。
 */
object LanAddress {

    /** 连接超时：局域网里 TCP 握手是毫秒级的，一秒多还没握手就是没通。 */
    private const val SELF_TEST_TIMEOUT_MS = 900

    /** 试对端时的超时。比自检宽一点：对面可能正在被系统省电掐着。 */
    private const val REACH_TIMEOUT_MS = 1500

    /**
     * 本机当前可以用来给别人访问的那个内网地址；一个都没有时回 null。
     *
     * 有多个候选时按「像不像一个家里的局域网」排序挑第一个：无线网卡优先（手机连 WiFi
     * 就是这一条）、内网段（`192.168.` / `10.` / `172.16`-`172.31`）优先。
     * 移动数据那条网卡也常常有一个地址（`10.x`），它照样会被挑中 —— 那种情况下
     * 别的设备确实连不上，我们**不假装能连**：地址照给，页面上 [TransferText.ISOLATION]
     * 那句话正好解释了为什么没人来取。
     */
    fun current(): String? = candidates().firstOrNull()

    /**
     * 全部候选地址，已经按「最可能是那个能互通的地址」排好序。
     *
     * 界面不直接用它，留着是为了排错（以及单测能钉住排序的判据）。
     */
    fun candidates(): List<String> {
        val found = ArrayList<Pair<String, Int>>()
        val list = runCatching { Collections.list(NetworkInterface.getNetworkInterfaces()) }.getOrDefault(emptyList())
        for (nic in list) {
            val usable = runCatching { nic.isUp && !nic.isLoopback && !nic.isVirtual }.getOrDefault(false)
            if (!usable) continue
            for (addr in runCatching { Collections.list(nic.inetAddresses) }.getOrDefault(emptyList())) {
                if (addr !is Inet4Address) continue
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) continue
                if (!addr.isSiteLocalAddress) continue
                found.add(addr.hostAddress.orEmpty() to scoreOf(nic.name.orEmpty()))
            }
        }
        // 分数高的在前；同分时按地址串排一下，保证同一台机器上每次的结果一样（可预期比随机好）
        return found.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .map { it.first }
    }

    /**
     * 自检：连一次**自己刚开的那个端口**。true 表示本机到这个监听端口的回路是通的。
     *
     * 它**不能**证明别的设备连得上（同一台手机到自己是本机回路，连 WiFi 都不用），
     * 所以界面上的原话只能是「本机连得上自己刚开的这个端口」（[TransferText.selfCheckNote]）。
     * 反过来，它回 false 是有意义的：那说明这个服务自己就有问题。
     */
    fun selfTest(ip: String, port: Int): Boolean = connect(ip, port, SELF_TEST_TIMEOUT_MS)

    /** 试一下用户给的那个地址现在连得上吗。同一个函数，超时宽一点。 */
    fun reachable(host: String, port: Int): Boolean = connect(host, port, REACH_TIMEOUT_MS)

    private fun connect(host: String, port: Int, timeoutMs: Int): Boolean {
        if (host.isBlank() || port !in 1..65535) return false
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * 给网卡打分。分数只用来排序，**不用来排除**任何一张网卡 ——
     * 排除就意味着在某种没见过的机型上「一个地址都读不到」，而读不到比读错更没法补救。
     */
    private fun scoreOf(nicName: String): Int {
        val name = nicName.lowercase(java.util.Locale.US)
        var score = 0
        if (name.startsWith("wlan") || name.contains("wifi") || name.contains("ap")) score += 4
        if (name.startsWith("eth")) score += 2
        if (name.contains("rmnet") || name.contains("ccmni") || name.contains("pdp")) score -= 2
        return score
    }

    /** 留着给排错用：把本机读到的所有地址与网卡名一次说清（界面不显示它）。 */
    fun describe(): String {
        val parts = ArrayList<String>()
        val list = runCatching { Collections.list(NetworkInterface.getNetworkInterfaces()) }.getOrDefault(emptyList())
        for (nic in list) {
            val addrs = runCatching { Collections.list(nic.inetAddresses) }
                .getOrDefault(emptyList())
                .filterIsInstance<InetAddress>()
                .map { it.hostAddress.orEmpty() }
            if (addrs.isNotEmpty()) parts.add(nic.name.orEmpty() + "=" + addrs.joinToString(","))
        }
        return parts.joinToString(" ")
    }
}
