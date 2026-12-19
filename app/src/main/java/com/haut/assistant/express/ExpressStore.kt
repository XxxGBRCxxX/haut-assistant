package com.haut.assistant.express

import android.content.Context
import com.haut.assistant.OpenRoute
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore

/** 一条本地查询历史。只存单号、公司、时间、状态与上次轨迹签名，不存手机号。 */
data class ExpressHistory(
    val number: String,
    val com: String,
    val comName: String,
    val at: Long,
    val state: String,
    val signature: String
)

object ExpressStore {
    private const val PREF = "haut_express"
    private const val KEY = "history"
    const val MAX = 20

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ")

    fun encode(list: List<ExpressHistory>): String = list.joinToString("\n") { h ->
        listOf(h.number, h.com, h.comName, h.at.toString(), h.state, h.signature).joinToString("\t") { esc(it) }
    }

    fun decode(text: String): List<ExpressHistory> {
        if (text.isBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 6) return@mapNotNull null
            val at = f[3].toLongOrNull() ?: return@mapNotNull null
            ExpressHistory(f[0], f[1], f[2], at, f[4], f.drop(5).joinToString("\t"))
        }.toList()
    }

    fun add(list: List<ExpressHistory>, item: ExpressHistory): List<ExpressHistory> =
        (listOf(item) + list.filterNot { it.number == item.number }).take(MAX)

    fun load(ctx: Context): List<ExpressHistory> =
        decode(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())

    fun save(ctx: Context, list: List<ExpressHistory>) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, encode(list)).apply()
    }

    fun remove(ctx: Context, number: String) {
        save(ctx, load(ctx).filterNot { it.number == number })
    }
}

/**
 * 快递 100 的公开单号查询（不填 key）。
 *
 * 手机号查件在这个公开接口上没有免 key 的入口：它需要官方的短信验证。
 * 所以手机号由界面引导到官方查件页，绝不拿手机号去冒名单号。
 */
object ExpressGateway {
    const val PHONE_OFFICIAL = "https://www.kuaidi100.com/"

    fun lookup(
        ctx: Context,
        raw: String,
        companyCode: String = "auto",
        notifyOnChange: Boolean = true
    ): com.haut.assistant.net.NetResult<ExpressShipment> {
        val number = ExpressCore.normalize(raw)
        if (ExpressCore.isPhone(number)) {
            return com.haut.assistant.net.NetResult.Rejected(
                0,
                "手机号查件需要短信验证；请改用短信扫描查看取件信息，或用快递单号查询。"
            )
        }
        if (!ExpressCore.validNumber(number)) {
            return com.haut.assistant.net.NetResult.Rejected(0, "快递单号一般是 8 到 24 位字母或数字，手机号是 11 位")
        }
        val company = companyCode.trim()
        val customer = com.haut.assistant.data.prefs.Prefs.express100Customer(ctx)
        val key = com.haut.assistant.data.prefs.Prefs.express100Key(ctx)
        val res = if (company.isNotEmpty() && company != "auto") {
            ExpressApi.query(number, company, customer, key)
        } else {
            ExpressApi.auto(number, customer, key)
        }
        if (res !is com.haut.assistant.net.NetResult.Ok) return res
        val s = res.data
        val old = ExpressStore.load(ctx)
        val prev = old.firstOrNull { it.number == s.number }
        val changed = prev == null || prev.signature != s.signature || prev.com != s.com
        ExpressStore.save(ctx, ExpressStore.add(old, ExpressHistory(
            s.number, s.com, s.comName, System.currentTimeMillis(), s.stateText, s.signature
        )))
        if (notifyOnChange && changed) {
            val latest = s.latest
            val body = buildString {
                append(s.stateText)
                if (latest != null) {
                    if (latest.time.isNotBlank()) append("　").append(latest.time)
                    append("\n").append(latest.detail)
                }
            }
            runCatching {
                MessageStore.post(
                    ctx,
                    MessageFeed.Kind.EXPRESS,
                    "快递动了 · ${s.comName}",
                    body = body.take(240),
                    target = OpenRoute.EXPRESS,
                    push = prev != null
                )
            }
        }
        return res
    }
}
