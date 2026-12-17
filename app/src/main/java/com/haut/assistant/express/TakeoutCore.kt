package com.haut.assistant.express

import android.content.Context

/** 一条本地外卖跟进：来自短信识别，只保存在本机。 */
data class TakeoutOrder(
    val id: Long,
    val platform: String,
    val eta: String,
    val place: String,
    val rider: String,
    val body: String,
    val at: Long
) {
    /** 卡片主行：优先预计时间，其次送达状态。 */
    val status: String get() = eta.ifBlank { if (body.contains("送达")) "已送达" else "配送中" }
}

object TakeoutCore {
    const val MAX = 30

    fun create(p: ParsedSms, now: Long, id: Long = now): TakeoutOrder = TakeoutOrder(
        id = id,
        platform = p.platform.ifBlank { "外卖" },
        eta = p.eta.take(20),
        place = p.takeoutPlace.take(60),
        rider = p.rider.take(80),
        body = p.body.take(300),
        at = now
    )

    fun nextId(list: List<TakeoutOrder>, now: Long): Long {
        val max = list.maxOfOrNull { it.id } ?: 0L
        return if (now > max) now else max + 1L
    }

    /**
     * 同一平台的同一条短信（正文相同）只留最新的一条；否则 2 分钟后送达短信会刷两行。
     * 新记录在前，超过 [MAX] 从旧记录开始丢。
     */
    fun add(list: List<TakeoutOrder>, item: TakeoutOrder): List<TakeoutOrder> =
        (listOf(item) + list.filterNot { it.platform == item.platform && it.body == item.body }).take(MAX)

    fun remove(list: List<TakeoutOrder>, id: Long): List<TakeoutOrder> = list.filterNot { it.id == id }

    private fun esc(s: String): String = s
        .replace("%", "%25").replace("\t", "%09").replace("\n", "%0A").replace("\r", "%0D")

    private fun unesc(s: String): String = s
        .replace("%0D", "\r").replace("%0A", "\n").replace("%09", "\t").replace("%25", "%")

    fun encode(list: List<TakeoutOrder>): String = list.joinToString("\n") { o ->
        listOf(o.id.toString(), o.platform, o.eta, o.place, o.rider, o.body, o.at.toString())
            .joinToString("\t") { esc(it) }
    }

    fun decode(text: String): List<TakeoutOrder> {
        if (text.isBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val f = line.split('\t')
            if (f.size != 7) return@mapNotNull null
            val id = f[0].toLongOrNull() ?: return@mapNotNull null
            val at = f[6].toLongOrNull() ?: return@mapNotNull null
            if (id <= 0L) return@mapNotNull null
            TakeoutOrder(
                id, unesc(f[1]).take(20), unesc(f[2]).take(20), unesc(f[3]).take(60),
                unesc(f[4]).take(80), unesc(f[5]).take(300), at
            )
        }.take(MAX).toList()
    }
}

object TakeoutStore {
    private const val PREF = "haut_takeout"
    private const val KEY = "orders"

    fun load(ctx: Context): List<TakeoutOrder> =
        TakeoutCore.decode(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())

    fun save(ctx: Context, list: List<TakeoutOrder>) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, TakeoutCore.encode(list)).apply()
    }

    fun add(ctx: Context, item: TakeoutOrder): List<TakeoutOrder> {
        val next = TakeoutCore.add(load(ctx), item)
        save(ctx, next)
        return next
    }

    fun remove(ctx: Context, id: Long): List<TakeoutOrder> {
        val next = TakeoutCore.remove(load(ctx), id)
        save(ctx, next)
        return next
    }
}
