package com.haut.assistant.ai

/**
 * **失败分类**（2026-12-02，E6）：把一句错误翻成「是哪一类坏」。
 *
 * 为什么用户需要它：同一句「没成功」，可能是票过期（要重登）、网关拦（等一会/换网）、
 * 模型服务错（重试）、网络断（检查网络）、工具参数错（改参数）。分类错了，
 * 用户就会在错的方向上折腾。这里只做**保守分类**：认不出就归「其他」。
 *
 * 纯逻辑，零 android 依赖。
 */
object FailTaxonomy {

    enum class Kind(val label: String, val hint: String) {
        TICKET("票过期", "去「统一登录」重登一次"),
        GATEWAY("网关拦截", "等十几秒再发，或换成校园网/流量"),
        MODEL("模型服务", "稍后重试；一直这样看设置里的服务地址"),
        NETWORK("网络断", "检查网络与代理"),
        TOOL("工具用法", "改参数或换一个工具"),
        PERMISSION("权限不足", "去系统设置开对应权限"),
        OTHER("其他", "看下面的原始信息")
    }

    fun classify(message: String, code: Int = 0): Kind {
        val m = message.lowercase()
        if (code in 400..499) {
            if (m.contains("401") || m.contains("403") || m.contains("token") || m.contains("登录") ||
                m.contains("未授权") || m.contains("unauthorized") || m.contains("forbidden")
            ) return Kind.TICKET
        }
        val rules = listOf(
            Kind.TICKET to listOf("票", "token", "登录", "未登录", "会话过期", "401", "403", "unauthorized", "forbidden"),
            Kind.GATEWAY to listOf("waf", "网关", "拦截", "gateway", "502", "503", "504", "访问受限"),
            Kind.MODEL to listOf("模型", "model", "llm", "推理", "dify", "上游", "服务异常"),
            Kind.NETWORK to listOf("超时", "timeout", "connect", "连接", "eof", "reset", "断网", "网络", "dns", "unreachable"),
            Kind.PERMISSION to listOf("权限", "denied", "permission", "禁止访问", "无权限"),
            Kind.TOOL to listOf("参数", "argument", "缺少", "没给", "不合法", "invalid", "非法")
        )
        for ((k, words) in rules) if (words.any { m.contains(it) }) return k
        return Kind.OTHER
    }

    /** 一句人话：`票过期 —— 去「统一登录」重登一次`。 */
    fun line(message: String, code: Int = 0): String {
        val k = classify(message, code)
        return k.label + " —— " + k.hint
    }

    /** 最近若干条结果的分类计数（新在前）。 */
    fun counts(messages: List<String>): Map<Kind, Int> {
        val map = LinkedHashMap<Kind, Int>()
        for (m in messages) {
            val k = classify(m)
            map[k] = (map[k] ?: 0) + 1
        }
        return map
    }
}
