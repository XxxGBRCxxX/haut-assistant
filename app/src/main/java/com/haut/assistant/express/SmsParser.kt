package com.haut.assistant.express

/**
 * 本地短信解析（2026-12-17）：只认快递取件码、快递单号与三家外卖的到件文案。
 *
 * 所有字段都从短信原文提取，识别不出就留空；不根据号码段编快递公司，
 * 也不把一段验证码当取件码。纯逻辑，不读系统短信、不联网，便于单测。
 */
enum class SmsKind(val label: String) {
    PICKUP("取件码"),
    EXPRESS("快递单号"),
    TAKEOUT("外卖"),
    UNKNOWN("其它")
}

data class ParsedSms(
    val kind: SmsKind,
    val provider: String = "",
    val pickupCode: String = "",
    val pickupPlace: String = "",
    val parcelTail: String = "",
    val trackingNo: String = "",
    val platform: String = "",
    val eta: String = "",
    val takeoutPlace: String = "",
    val rider: String = "",
    val body: String = ""
) {
    val useful: Boolean get() = kind != SmsKind.UNKNOWN
}

object SmsParser {

    private val PICKUP = Regex("(?:取件码|取货码|出库码|提货码)\\s*(?:为|是)?\\s*[:：]?\\s*([A-Za-z0-9][A-Za-z0-9-]{1,24})")
    private val TAIL = Regex("尾号\\s*[:：]?\\s*(\\d{4,6})")
    private val TRACK = Regex("(?:快递单号|运单号)\\s*(?:为|是)?\\s*[:：]?\\s*([A-Za-z]{0,3}\\d{8,20})")
    /** 没有写「快递单号」四个字时的候选项；只有整条短信确实在讲快递才采用，见 [fallbackTracking]。 */
    private val TRACK_BARE = Regex("(?<![A-Za-z0-9])([A-Za-z]{0,4}\\d{9,20})(?![A-Za-z0-9])")
    private val EXPRESS_CONTEXT = listOf(
        "快递", "快件", "包裹", "物流", "派送", "派件", "签收", "驿站", "快递柜", "取件", "寄件"
    )
    private val PHONE = Regex("1[3-9]\\d{9}")
    private val LINK = Regex("(?:https?://|mt\\.cn/)[^\\s，,。；;]+")

    private val EXPRESS_NAMES = listOf(
        "京东" to "京东", "菜鸟" to "菜鸟驿站", "妈妈驿站" to "妈妈驿站", "兔喜" to "兔喜生活",
        "丰巢" to "丰巢柜", "中通" to "中通", "圆通" to "圆通", "申通" to "申通",
        "韵达" to "韵达", "顺丰" to "顺丰", "极兔" to "极兔", "邮政" to "邮政", "EMS" to "邮政",
        "德邦" to "德邦"
    )

    fun parse(body: String, address: String = ""): ParsedSms {
        val text = body.trim()
        if (text.isEmpty()) return ParsedSms(SmsKind.UNKNOWN)
        val provider = providerOf(text + " " + address)
        val code = PICKUP.find(text)?.groupValues?.getOrNull(1).orEmpty()
            .trim('-').uppercase().takeIf { PickupCore.validCode(it) }.orEmpty()
        val tail = TAIL.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val tracking = TRACK.find(text)?.groupValues?.getOrNull(1).orEmpty().uppercase()
            .ifEmpty { fallbackTracking(text) }
        val platform = takeoutPlatform(text)
        val pickupPlace = pickupPlaceOf(text)
        val isTakeout = platform.isNotEmpty()

        if (isTakeout) {
            return ParsedSms(
                kind = SmsKind.TAKEOUT,
                provider = provider,
                pickupCode = code,
                pickupPlace = pickupPlace,
                parcelTail = tail,
                trackingNo = tracking,
                platform = platform,
                eta = etaOf(text),
                takeoutPlace = takeoutPlaceOf(text),
                rider = riderOf(text),
                body = text
            )
        }
        val kind = when {
            code.isNotEmpty() -> SmsKind.PICKUP
            tracking.isNotEmpty() -> SmsKind.EXPRESS
            else -> SmsKind.UNKNOWN
        }
        return ParsedSms(
            kind = kind,
            provider = provider,
            pickupCode = code,
            pickupPlace = pickupPlace,
            parcelTail = tail,
            trackingNo = tracking,
            body = text
        )
    }

    /**
     * 没有标签的快递单号：短信里必须出现快递/包裹/派送等上下文词，
     * 候选号不能是手机号（11 位 1[3-9] 开头），也不能是验证码（同短信带「验证码」就不认）。
     * 宁可少认一个，也不把校验码、订单号、手机号当成快递单号交给查询页。
     */
    fun fallbackTracking(text: String): String {
        if (EXPRESS_CONTEXT.none { text.contains(it) }) return ""
        if (text.contains("验证码") || text.contains("校验码")) return ""
        for (m in TRACK_BARE.findAll(text)) {
            val raw = m.groupValues[1]
            if (PHONE.matches(raw)) continue
            return raw.uppercase()
        }
        return ""
    }

    /** 从快递/驿站短信里认公司；认不出回空串，由录入层落到「其他」。 */
    fun providerOf(text: String): String {
        EXPRESS_NAMES.firstOrNull { text.contains(it.first, ignoreCase = true) }?.let { return it.second }
        return ""
    }

    /** 美团、饿了么、京东外卖（含京东秒送）才认；普通「京东快递」不算外卖。 */
    fun takeoutPlatform(text: String): String = when {
        text.contains("美团外卖") || (text.contains("美团") && text.contains("骑手")) ||
            text.contains("mt.cn/") -> "美团外卖"
        text.contains("饿了么") || text.contains("ele.me") -> "饿了么"
        text.contains("京东外卖") || text.contains("京东秒送") ||
            (text.contains("京东") && text.contains("骑手")) -> "京东外卖"
        else -> ""
    }

    private fun pickupPlaceOf(text: String): String {
        val after = Regex("(?:已送达|已放至|已存放至|请到|地址[:：]?)\\s*([^，,。；;\\n]{2,60})")
            .find(text)?.groupValues?.getOrNull(1).orEmpty().trim()
        if (after.isNotEmpty()) return after.take(PickupCore.PLACE_MAX)
        val station = listOf("菜鸟驿站", "妈妈驿站", "兔喜生活", "丰巢柜", "服务站", "快递柜")
            .firstOrNull { text.contains(it) }.orEmpty()
        return station.take(PickupCore.PLACE_MAX)
    }

    private fun takeoutPlaceOf(text: String): String {
        val m = Regex("(?:送达至|送至|送到|地址)[:：]?\\s*([^，,。；;\\n]{2,80})").find(text)
        val raw = m?.groupValues?.getOrNull(1).orEmpty().trim()
        return raw.substringBefore("骑手").trim().take(60)
    }

    private fun etaOf(text: String): String {
        Regex("预计(?:将于)?\\s*([0-9]{1,3}\\s*分钟[内后]?)\\s*送达").find(text)?.let {
            return it.groupValues[1].replace(" ", "")
        }
        Regex("预计(?:将于)?\\s*([0-9]{1,2}[:：][0-9]{2})\\s*送达").find(text)?.let {
            return it.groupValues[1].replace("：", ":") + " 送达"
        }
        if (text.contains("已送达")) return "已送达"
        if (text.contains("已取餐") || text.contains("配送中")) return "配送中"
        return ""
    }

    private fun riderOf(text: String): String {
        Regex("骑手(?:电话|电话[:：]|联系方式)?[:：]?\\s*([^\\s，,。；;]{3,80})").find(text)?.let { m ->
            val raw = m.groupValues[1].trim()
            val phone = PHONE.find(raw)?.value.orEmpty()
            val link = LINK.find(raw)?.value.orEmpty()
            if (link.isNotEmpty()) return link
            if (phone.isNotEmpty()) return phone
            if (raw.isNotEmpty() && !raw.startsWith("已")) return raw.take(40)
        }
        LINK.find(text)?.value?.let { return it }
        PHONE.find(text)?.value?.let { return it }
        return ""
    }
}
