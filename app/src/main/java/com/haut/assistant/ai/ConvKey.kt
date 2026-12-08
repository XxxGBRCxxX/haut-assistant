package com.haut.assistant.ai

/**
 * **会话 key 是「服务端给的」还是「本机编的」**（2026-12-04）。
 *
 * ## 为什么这件事必须判定清楚
 * 服务端的上下文只认 `conversation_id`。本机会编两种 key：
 * - `""`：这一轮刚发出去，服务端还没分配 id；
 * - `fork-<毫秒>`：从某条消息「另开一条」时本机造的（把前文抄过来、服务端没有这条会话）。
 *
 * 这两种 key **一旦被当成 `conversation_id` 发出去**，服务端认不出来：轻则这条会话的
 * 历史读不回来（界面上一片空），重则每轮都新建一条会话 —— 用户看到的就是
 * 「上下文怎么又丢了」。所以发请求、读 parent_message_id、拉历史这三处都要先问这里。
 *
 * ## 判定规则
 * 服务端的 id 是 uuid（32 位十六进制，可能带 4 个横线）。这里按形状认：
 * 长度 16–40、只允许 `0-9 a-f A-F -`。**宁可认错成「本机 key」也不要认成服务端 id** ——
 * 认错成本不对称：认成本机 key 只是多带一段本机上文；认成服务端 id 会让整条会话失忆。
 */
object ConvKey {

    /** 本机分叉会话 key 的前缀（另开一条时用）。 */
    const val FORK_PREFIX = "fork-"

    /** 这个 key 是不是服务端真 id（可以安全地当 `conversation_id` 发出去）。 */
    fun isServerId(key: String): Boolean {
        val k = key.trim()
        if (k.length < 16 || k.length > 40) return false
        return k.all { it.isDigit() || (it in 'a'..'f') || (it in 'A'..'F') || it == '-' }
    }

    /** 这个 key 是本机编的（空串或 `fork-…`），服务端不认识。 */
    fun isLocal(key: String): Boolean = !isServerId(key)

    /** 造一个本机分叉 key；同一毫秒连点两次也不会撞（撞了就换个后缀）。 */
    fun fork(now: Long, taken: Set<String> = emptySet()): String {
        var id = FORK_PREFIX + now
        var n = 1
        while (taken.contains(id)) {
            n++
            id = FORK_PREFIX + now + "-" + n
        }
        return id
    }

    /**
     * 发请求时该带的 `conversation_id`：服务端认识的才带，本机 key 一律换成空串
     * （空串在协议里就是「开一条新的」）。
     */
    fun serverIdFor(key: String): String = if (isServerId(key)) key.trim() else ""
}
