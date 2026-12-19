package com.haut.assistant.express

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.haut.assistant.OpenRoute
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import java.security.MessageDigest

/**
 * 把一条短信落进本机的取件码、外卖跟进与消息中心。
 *
 * 只存原文里的取件码/状态/地点，不保存发件人号码，不上传。
 * 同一条短信按 SHA-256 记住，重复扫描不会一行行刷通知。
 */
object SmsIngest {
    private const val PREF = "haut_sms_seen"
    private const val KEY = "hashes"
    private const val MAX_SEEN = 200

    private fun fingerprint(text: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(24)
    }

    @Synchronized
    private fun seen(ctx: Context, fp: String): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .split('\n').any { it == fp }

    @Synchronized
    private fun remember(ctx: Context, fp: String) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val old = p.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }
        val next = (listOf(fp) + old.filterNot { it == fp }).take(MAX_SEEN).joinToString("\n")
        p.edit().putString(KEY, next).apply()
    }

    /** 处理一条短信；返回解析结果（未知短信也会原样返回，只是不落盘）。 */
    fun ingest(ctx: Context, body: String, address: String = "", at: Long = System.currentTimeMillis()): ParsedSms {
        val parsed = SmsParser.parse(body, address)
        if (!parsed.useful) return parsed
        val fp = fingerprint(parsed.kind.name + "|" + parsed.body)
        if (seen(ctx, fp)) return parsed
        remember(ctx, fp)
        when (parsed.kind) {
            SmsKind.PICKUP -> ingestPickup(ctx, parsed, at)
            SmsKind.TAKEOUT -> ingestTakeout(ctx, parsed, at)
            SmsKind.EXPRESS -> MessageStore.post(
                ctx,
                MessageFeed.Kind.EXPRESS,
                "收到快递单号 · " + parsed.provider.ifBlank { "快递" },
                "单号 " + parsed.trackingNo + (if (parsed.parcelTail.isNotBlank()) "，尾号 " + parsed.parcelTail else "") +
                    "。点开可查物流轨迹。",
                target = OpenRoute.EXPRESS
            )
            SmsKind.UNKNOWN -> Unit
        }
        return parsed
    }

    private fun ingestPickup(ctx: Context, p: ParsedSms, at: Long) {
        val code = p.pickupCode
        if (!PickupCore.validCode(code)) return
        val old = PickupStore.load(ctx)
        if (old.any { PickupCore.normalizeCode(it.code) == PickupCore.normalizeCode(code) }) return
        val provider = p.provider.ifBlank { "其他" }
        val note = buildString {
            append("短信自动识别")
            if (p.parcelTail.isNotBlank()) append(" · 尾号").append(p.parcelTail)
        }
        val item = PickupCore.create(provider, code, p.pickupPlace, note, at, PickupCore.nextId(old, at))
        PickupStore.add(ctx, item)
        val place = p.pickupPlace.ifBlank { "短信未写入具体驿站" }
        MessageStore.post(
            ctx,
            MessageFeed.Kind.EXPRESS,
            "取件码 $code · $provider",
            place + (if (p.parcelTail.isNotBlank()) "\n快件尾号 " + p.parcelTail else "") + "\n已记入「取件 / 出库码」，可一键大图打开。",
            target = OpenRoute.EXPRESS
        )
    }

    private fun ingestTakeout(ctx: Context, p: ParsedSms, at: Long) {
        val old = TakeoutStore.load(ctx)
        if (old.any { it.platform == p.platform && it.body == p.body }) return
        val item = TakeoutCore.create(p, at, TakeoutCore.nextId(old, at))
        TakeoutStore.add(ctx, item)
        val title = p.platform + " · " + if (p.eta.isBlank()) "状态更新" else p.eta
        val body = buildString {
            if (p.takeoutPlace.isNotBlank()) append("送到：").append(p.takeoutPlace)
            if (p.rider.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append("骑手：").append(p.rider)
            }
        }.ifBlank { p.body.take(120) }
        MessageStore.post(ctx, MessageFeed.Kind.TAKEOUT, title, body, target = OpenRoute.TAKEOUT)
    }
}

/** 系统短信广播：只有真的收到新短信才触发，不常驻、不轮询。 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        val bySender = LinkedHashMap<String, StringBuilder>()
        for (m in msgs) {
            val key = m.originatingAddress.orEmpty()
            bySender.getOrPut(key) { StringBuilder() }.append(m.messageBody.orEmpty())
        }
        for ((sender, sb) in bySender) {
            runCatching { SmsIngest.ingest(context, sb.toString(), sender) }
        }
    }
}

/** 手动扫一遍收件箱（最近 [limit] 条），补上安装 App 前收到的短信。 */
object SmsScanner {
    /** 扫描范围：快递页只收快递/取件码，外卖页只收外卖，互不串页面。 */
    enum class Mode {
        ALL, EXPRESS, TAKEOUT;

        fun accepts(kind: SmsKind): Boolean = when (this) {
            ALL -> kind != SmsKind.UNKNOWN
            EXPRESS -> kind == SmsKind.PICKUP || kind == SmsKind.EXPRESS
            TAKEOUT -> kind == SmsKind.TAKEOUT
        }
    }

    /** 一条识别到的短信摘要：扫描结束后直接显示在页面下方，不只给个数。 */
    data class Hit(
        val kind: SmsKind,
        val title: String,
        val detail: String,
        val body: String
    )

    data class Result(
        val scanned: Int,
        val matched: Int,
        val error: String = "",
        val hits: List<Hit> = emptyList()
    )

    private fun hitOf(p: ParsedSms): Hit {
        val title = when (p.kind) {
            SmsKind.PICKUP -> "取件码 " + p.pickupCode.ifBlank { "（未识别）" }
            SmsKind.EXPRESS -> "快递单号 " + p.trackingNo.ifBlank { "（未识别）" }
            SmsKind.TAKEOUT -> p.platform.ifBlank { "外卖" } + " · " + p.eta.ifBlank { "状态更新" }
            SmsKind.UNKNOWN -> "其它"
        }
        val detail = when (p.kind) {
            SmsKind.PICKUP -> listOf(
                p.provider,
                p.pickupPlace,
                if (p.parcelTail.isNotBlank()) "尾号 " + p.parcelTail else ""
            ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { p.body.take(80) }
            SmsKind.EXPRESS -> listOf(
                p.provider,
                if (p.parcelTail.isNotBlank()) "尾号 " + p.parcelTail else ""
            ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { p.body.take(80) }
            SmsKind.TAKEOUT -> listOf(
                p.provider,
                p.takeoutPlace,
                if (p.rider.isNotBlank()) "骑手 " + p.rider else ""
            ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { p.body.take(80) }
            SmsKind.UNKNOWN -> p.body.take(80)
        }
        return Hit(p.kind, title, detail, p.body.take(300))
    }

    @SuppressLint("MissingPermission")
    fun scan(ctx: Context, limit: Int = 200, mode: Mode = Mode.ALL): Result {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return Result(0, 0, "还没给读取短信权限")
        }
        var scanned = 0
        var matched = 0
        val hits = ArrayList<Hit>()
        return runCatching {
            ctx.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                null, null, Telephony.Sms.DATE + " DESC"
            )?.use { c ->
                while (c.moveToNext() && scanned < limit) {
                    scanned++
                    val addr = c.getString(1).orEmpty()
                    val body = c.getString(2).orEmpty()
                    val date = c.getLong(3).coerceAtLeast(1L)
                    val parsed = SmsParser.parse(body, addr)
                    if (!mode.accepts(parsed.kind)) continue
                    val p = SmsIngest.ingest(ctx, body, addr, date)
                    if (p.useful) {
                        matched++
                        if (hits.size < 30) hits.add(hitOf(p))
                    }
                }
            }
            Result(scanned, matched, hits = hits)
        }.getOrElse { Result(scanned, matched, "读取短信失败：" + (it.message ?: "系统拒绝"), hits) }
    }
}
