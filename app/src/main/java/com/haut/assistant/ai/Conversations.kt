package com.haut.assistant.ai

/**
 * **多会话管理**（2026-11-30 用户要求「支持分对话、删除修改对话」）。
 *
 * ## 为什么存本机而不是只信 Dify 的会话列表
 * Dify 那边 `/v1/conversations` 要联网、要凭据、还可能被限流；
 * 而「我这一小时问过哪几件事」这种信息**离线也该能看到**。
 * 所以本地存一份轻量索引（id + 标题 + 时间），换会话就是换 `conversation_id`。
 *
 * ## 标题怎么来
 * 第一条问题截前 16 个字当标题（去掉换行）；用户也可以改名。
 * 没起过名、又被删了首条问题的会话，标题显示「未命名」——不猜内容。
 */
object Conversations {

    /** 一个会话。 */
    data class Item(
        /** Dify 侧的 conversation_id；本地新建但还没问过时为空串。 */
        val id: String,
        val title: String,
        /** 创建/最后使用时间（毫秒）。 */
        val atMs: Long
    ) {
        val display: String get() = title.trim().ifBlank { "未命名" }
    }

    /** 上限：太多了列表没法用，也占偏好空间。 */
    const val MAX = 60

    /** 从第一条问题生成标题。 */
    fun titleOf(question: String): String {
        val head = question.trim().lineSequence().firstOrNull().orEmpty()
        val cut = head.take(16)
        return if (head.length > 16) cut + "…" else cut
    }

    /** 编码：`id\u0001title\u0001atMs` 一行一条。 */
    fun encode(list: List<Item>): String =
        list.joinToString("\n") { it.id + "\u0001" + it.title.replace("\u0001", " ") + "\u0001" + it.atMs }

    fun parse(raw: String): List<Item> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Item>()
        for (line in raw.split("\n")) {
            val f = line.split("\u0001")
            if (f.size < 3) continue
            val at = f[2].toLongOrNull() ?: continue
            val id = f[0].trim()
            // 本地还没问过的会话 id 为空，靠标题与时间区分：这是合法的
            if (id.isEmpty() && f[1].isBlank()) continue
            out.add(Item(id, f[1], at))
        }
        return out.sortedByDescending { it.atMs }
    }

    /**
     * 插入或更新：同一个 id 存在就更新标题与时间并提到最前。
     *
     * 超过 [MAX] 时**丢最旧的**（列表按时间倒序，取前 MAX 条）。
     */
    fun upsert(list: List<Item>, item: Item, max: Int = MAX): List<Item> {
        val rest = list.filter { !(item.id.isNotEmpty() && it.id == item.id) }
        val merged = (listOf(item) + rest).sortedByDescending { it.atMs }
        return merged.take(max)
    }

    /** 删除。按 id；本地未命名的会话（id 空）按时间删。 */
    fun remove(list: List<Item>, item: Item): List<Item> =
        list.filterNot { it.atMs == item.atMs && it.id == item.id }

    /** 改名；空名回「未命名」（不保留空白标题）。 */
    fun rename(list: List<Item>, item: Item, newTitle: String): List<Item> = list.map {
        if (it.atMs == item.atMs && it.id == item.id) it.copy(title = newTitle.trim()) else it
    }
}
