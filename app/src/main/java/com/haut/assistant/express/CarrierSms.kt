package com.haut.assistant.express

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 运营商短信里最常用的四类信息。 */
enum class CarrierKind(val label: String) {
    BALANCE("话费余额"),
    DATA("流量"),
    PLAN("套餐订购"),
    REMIND("服务提醒")
}

data class CarrierSms(
    val operator: String,
    val kind: CarrierKind,
    val title: String,
    val detail: String,
    val body: String,
    val at: Long
) {
    fun timeText(): String = if (at <= 0L) "" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at))
}

/**
 * 纯文本解析：只认中国移动 / 联通 / 电信 / 广电的余额、流量、套餐与提醒短信。
 * 不根据号码段猜身份，所有金额和流量都来自原文。
 */
object CarrierSmsParser {
    private val OPERATORS = listOf("中国移动", "中国联通", "中国电信", "中国广电")
    private val CONTEXT = listOf(
        "话费", "余额", "流量", "套餐", "欠费", "停机", "积分", "账单", "月租", "资费", "订购", "用尽", "可用", "剩余"
    )
    private val BALANCE = Regex("(?:话费余额|可用余额|当前余额|余额)[^0-9]{0,8}([0-9]+(?:\\.[0-9]+)?)\\s*元?")
    private val ARREARS = Regex("(?:欠费|应缴|待缴)[^0-9]{0,8}([0-9]+(?:\\.[0-9]+)?)\\s*元?")
    private val DATA_NUM = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(GB|MB|G|M)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    private val USED = Regex("(?:已用|使用了|使用)[^0-9]{0,6}([0-9]+(?:\\.[0-9]+)?)\\s*(GB|MB|G|M)", RegexOption.IGNORE_CASE)

    fun operatorOf(address: String, body: String): String {
        val digits = address.filter { it.isDigit() }
        when {
            digits.endsWith("10086") -> return "中国移动"
            digits.endsWith("10010") || digits.endsWith("10015") -> return "中国联通"
            digits.endsWith("10000") || digits.endsWith("10001") -> return "中国电信"
            digits.endsWith("10099") -> return "中国广电"
        }
        return OPERATORS.firstOrNull { body.contains(it) }.orEmpty()
    }

    fun parse(body: String, address: String = "", at: Long = 0L): CarrierSms? {
        val text = body.trim()
        if (text.isEmpty()) return null
        val operator = operatorOf(address, text)
        if (operator.isEmpty()) return null
        if (CONTEXT.none { text.contains(it) }) return null
        val balance = BALANCE.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val arrears = ARREARS.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val numbers = DATA_NUM.findAll(text).map { it.groupValues[1] + it.groupValues[2].uppercase() }.toList()
        val used = USED.find(text)?.let { it.groupValues[1] + it.groupValues[2].uppercase() }.orEmpty()
        val kind = when {
            balance.isNotEmpty() || arrears.isNotEmpty() -> CarrierKind.BALANCE
            used.isNotEmpty() || text.contains("流量") || text.contains("GB") || text.contains("MB") -> CarrierKind.DATA
            text.contains("订购") || text.contains("套餐") || text.contains("流量包") -> CarrierKind.PLAN
            else -> CarrierKind.REMIND
        }
        val head = when (kind) {
            CarrierKind.BALANCE -> if (balance.isNotEmpty()) "余额 $balance 元" else if (arrears.isNotEmpty()) "欠费 $arrears 元" else "话费提醒"
            CarrierKind.DATA -> buildList {
                if (used.isNotEmpty()) add("已用 $used")
                if (numbers.isNotEmpty()) add("原文流量 " + numbers.joinToString(" / "))
                if (isEmpty()) add("流量提醒")
            }.joinToString(" · ")
            CarrierKind.PLAN -> "套餐 / 流量包"
            CarrierKind.REMIND -> "服务提醒"
        }
        val detail = listOf(
            if (balance.isNotEmpty()) "话费余额 $balance 元" else "",
            if (arrears.isNotEmpty()) "欠费 $arrears 元" else "",
            if (used.isNotEmpty()) "已用流量 $used" else "",
            numbers.joinToString(" / ")
        ).filter { it.isNotBlank() }.joinToString(" · ")
        return CarrierSms(operator, kind, "$operator · $head", detail, text, at)
    }
}

object CarrierScanner {
    data class Result(
        val scanned: Int,
        val matched: Int,
        val error: String = "",
        val items: List<CarrierSms> = emptyList()
    )

    @SuppressLint("MissingPermission")
    fun scan(ctx: Context, limit: Int = 200): Result {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return Result(0, 0, "还没给读取短信权限")
        }
        var scanned = 0
        var matched = 0
        val items = ArrayList<CarrierSms>()
        return runCatching {
            ctx.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                null, null, Telephony.Sms.DATE + " DESC"
            )?.use { c ->
                while (c.moveToNext() && scanned < limit) {
                    scanned++
                    val address = c.getString(1).orEmpty()
                    val body = c.getString(2).orEmpty()
                    val at = c.getLong(3).coerceAtLeast(0L)
                    val item = CarrierSmsParser.parse(body, address, at) ?: continue
                    matched++
                    if (items.size < 40) items.add(item)
                }
            }
            Result(scanned, matched, items = items)
        }.getOrElse { Result(scanned, matched, "读取短信失败：" + (it.message ?: "系统拒绝"), items) }
    }
}
