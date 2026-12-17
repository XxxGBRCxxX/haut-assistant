package com.haut.assistant.privacy

/** 分享前统一脱敏：手机号保留首三位与末四位，长数字（学号/证件号）只保留头尾。 */
object Redact {
    private val phone = Regex("(?<!\\d)(1[3-9]\\d)(\\d{4})(\\d{4})(?!\\d)")
    private val longDigits = Regex("(?<!\\d)(\\d{5})\\d+(\\d{2})(?!\\d)")

    fun text(raw: String): String {
        var s = phone.replace(raw) { m -> m.groupValues[1] + "****" + m.groupValues[3] }
        s = longDigits.replace(s) { m -> m.groupValues[1] + "****" + m.groupValues[2] }
        return s
    }
}
