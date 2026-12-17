package com.haut.assistant.express

import android.content.Context

/** 取件码只存本机 SharedPreferences；不上传，不写日志。 */
object PickupStore {
    private const val PREF = "haut_pickup_codes"
    private const val KEY = "codes"

    private fun esc(s: String): String = s
        .replace("%", "%25").replace("\t", "%09").replace("\n", "%0A").replace("\r", "%0D")

    private fun unesc(s: String): String = s
        .replace("%0D", "\r").replace("%0A", "\n").replace("%09", "\t").replace("%25", "%")

    fun encode(list: List<PickupCode>): String = list.joinToString("\n") { p ->
        listOf(p.id.toString(), p.provider, p.code, p.location, p.note, p.at.toString(), p.pickedAt.toString())
            .joinToString("\t") { esc(it) }
    }

    fun decode(text: String): List<PickupCode> {
        if (text.isBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val f = line.split('\t')
            if (f.size != 6 && f.size != 7) return@mapNotNull null
            val id = f[0].toLongOrNull() ?: return@mapNotNull null
            val at = f[5].toLongOrNull() ?: return@mapNotNull null
            val code = unesc(f[2])
            if (id <= 0L || !PickupCore.validCode(code)) return@mapNotNull null
            PickupCode(
                id = id,
                provider = PickupCore.providerOf(unesc(f[1])),
                code = PickupCore.normalizeCode(code),
                location = unesc(f[3]).take(PickupCore.PLACE_MAX),
                note = unesc(f[4]).take(80),
                at = at,
                pickedAt = f.getOrNull(6)?.toLongOrNull() ?: 0L
            )
        }.take(PickupCore.MAX).toList()
    }

    fun load(ctx: Context): List<PickupCode> =
        decode(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())

    fun save(ctx: Context, list: List<PickupCode>) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, encode(list)).apply()
    }

    fun add(ctx: Context, item: PickupCode): List<PickupCode> {
        val next = PickupCore.add(load(ctx), item)
        save(ctx, next)
        return next
    }

    fun remove(ctx: Context, id: Long): List<PickupCode> {
        val next = PickupCore.remove(load(ctx), id)
        save(ctx, next)
        return next
    }

    /** 标记已取走并回写；返回最新列表。 */
    fun markPicked(ctx: Context, id: Long, now: Long = System.currentTimeMillis()): List<PickupCode> {
        val next = PickupCore.pick(load(ctx), id, now)
        save(ctx, next)
        return next
    }
}
