package com.haut.assistant.express

/**
 * 一张运单的查询结果与它的时间线（2026-12-08）。
 *
 * ## 为什么统一成一个模型
 *
 * 五家平台的回包形状完全不同：快递100 是 `{state, data:[{time, context}]}`、
 * 快递鸟是 `{State, Traces:[{AcceptTime, AcceptStation}]}`、顺丰是 `routeResps[].routes[]`
 * 里的 `acceptTime`/`remark`、阿里云与极速数据又各一套。界面只需要一种东西：
 * **现在到哪一步了 + 按时间倒序的几条轨迹**。所以每家的解析都在平台里做完映射，
 * 这里只留统一模型。
 *
 * ## [Stage] 的取值来自哪
 *
 * 快递100 的 `state` 有 0~7 八个值（`0 在途 1 揽收 2 疑难 3 签收 4 退签 5 派件 6 退回 7 转投`），
 * 快递鸟的 `State` 是 0~4（没有「派件中」，用 `2 在途` 里再分）。统一成下面六档：
 * 只有「已签收」才算结束，其它的都还在路上 —— 说错这一步会让用户白等或白跑。
 */
enum class Stage(val label: String) {
    /** 已下单，还没揽收 */
    CREATED("已下单"),

    /** 快递员已收件 */
    PICKED("已揽收"),

    /** 在途 / 运输中 / 派送中 */
    IN_TRANSIT("在途"),

    /** 派送中（单独一档：校园里最常看的就是这一步） */
    DELIVERING("派送中"),

    /** 已签收 */
    DELIVERED("已签收"),

    /** 退签 / 退回 / 疑难 / 转投 —— 需要用户自己打电话 */
    PROBLEM("有问题");

    companion object {
        /**
         * 快递100 的 `state` → [Stage]。
         *
         * 数字以字符串给（它自己回的就是字符串）；认不出的一律当 [IN_TRANSIT] ——
         * 「在途」是唯一不会让用户误判的兜底（不会说成已签收，也不会说成有问题）。
         */
        fun ofKd100(state: String?): Stage = when (state?.trim()) {
            "0" -> IN_TRANSIT
            "1" -> PICKED
            "2" -> PROBLEM
            "3" -> DELIVERED
            "4" -> PROBLEM
            "5" -> DELIVERING
            "6" -> PROBLEM
            "7" -> PROBLEM
            else -> IN_TRANSIT
        }

        /** 快递鸟的 `State`（0 无 1 已揽收 2 疑难 3 已签收 4 退签 5 派件 6 退回）。 */
        fun ofKdniao(state: String?): Stage = when (state?.trim()) {
            "1" -> PICKED
            "2" -> PROBLEM
            "3" -> DELIVERED
            "4", "6" -> PROBLEM
            "5" -> DELIVERING
            else -> IN_TRANSIT
        }

        /**
         * 用轨迹文字兜底判断（顺丰、阿里云、极速数据这几家给的是纯文字）。
         *
         * 顺序有讲究：先判「问题」再判「签收」——「已签收，但因地址不详退回」这种
         * 同时含两个词的句子，说成已签收就是骗人。
         */
        fun ofText(text: String?): Stage {
            val t = text.orEmpty()
            if (t.isBlank()) return IN_TRANSIT
            val problem = listOf("退回", "退签", "拒收", "疑难", "无人接收", "地址不详", "转投", "丢失")
            if (problem.any { t.contains(it) }) return PROBLEM
            if (t.contains("已签收") || t.contains("签收")) return DELIVERED
            if (t.contains("派送") || t.contains("派件") || t.contains("正在投递")) return DELIVERING
            if (t.contains("揽收") || t.contains("已收件") || t.contains("已取件")) return PICKED
            if (t.contains("已下单") || t.contains("待揽收")) return CREATED
            return IN_TRANSIT
        }
    }
}

/** 一条轨迹。`time` 是平台给的原样字符串（各家的格式不一样，界面不重排）。 */
data class Track(val time: String, val text: String)

/**
 * 一张运单的结果。
 *
 * [stale] 表示「这条结果是上次查的」—— 平台挂了但本地有缓存时用它，界面必须标出来，
 * 不许拿旧结果冒充刚查到的。
 */
data class ExpressResult(
    val carrier: Carrier,
    val number: String,
    val stage: Stage,
    val tracks: List<Track>,
    val platform: String,
    val stale: Boolean = false
) {
    /** 最新一条轨迹（平台回的顺序不一定是倒序，这里按时间字符串比一次）。 */
    val latest: Track? get() = tracks.maxByOrNull { it.time }

    /** 界面上一句话状态。 */
    val headline: String
        get() {
            val tail = latest?.text?.takeIf { it.isNotBlank() }
            return if (tail == null) stage.label else "${stage.label}：$tail"
        }

    companion object {
        /**
         * 把轨迹按时间**倒序**排好，并去掉完全重复的行（多家平台都可能重复推同一条）。
         *
         * 时间字符串格式各家不同（`2026-12-08 10:00:00` / `2026/12/08 10:00` / 只有日期），
         * 所以只做字符串比较 —— 这是这一层唯一**不**追求精确的地方，理由：显示顺序错了
         * 也只是难看，而时间解析写错会把顺序彻底搞乱。
         */
        fun order(tracks: List<Track>): List<Track> =
            tracks.distinctBy { it.time + "|" + it.text }.sortedByDescending { it.time }
    }
}
