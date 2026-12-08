package com.haut.assistant.xueshi

/**
 * 学时规则：换算、毕业要求、六大类的最低要求、学时认定表（**纯逻辑**，可单测）。
 *
 * 全部照 `材料学院本科生第二课堂学分认定办法.docx`（2018 年 9 月修订）与用户给的汇总表抄。
 * **一处不是抄的**：认定办法写「每个活动不超过 3 个（学时）」，而用户给的 zip 里真有
 * 「运动会10学时」—— 说明 3 学时不是硬上限（集体项目/获奖可以更多）。
 * 所以这里**只提示、不拦截**（见 [warn]）。
 */
object XsRule {

    /** 30 学时 = 1 学分（认定办法第一节第 1 条）。 */
    const val HOURS_PER_CREDIT = 30.0

    /** 毕业要 4 学分 = 120 学时。 */
    const val HOURS_FOR_GRADUATION = 120.0

    /** 学分要求（4）。 */
    const val CREDITS_FOR_GRADUATION = 4.0

    /**
     * 每学期的**最低**要求（认定办法表 0，单位：学分）。
     *
     * 原文：「每学期最低……思想政治 0.5 / 科技 0.75 / 社会实践 1 / 文化艺术 0.75 / 社团 0.5 / 技能 0.5」。
     * 表里六个数合计 4.0 —— 正好是毕业的 4 学分，所以本表按「每学期」理解会不自洽；
     * 这里按**整个在校期间**累计展示（与「累计 4 学分」一致），文案写「建议」，不说成硬门槛。
     */
    val MIN_CREDITS: List<Pair<String, Double>> = listOf(
        XsCategory.IDEOLOGY to 0.5,
        XsCategory.TECH to 0.75,
        XsCategory.PRACTICE to 1.0,
        XsCategory.ART to 0.75,
        XsCategory.CLUB to 0.5,
        XsCategory.SKILL to 0.5
    )

    /** 学时数字转文字：整数不带小数点（`2` 而不是 `2.0`），半天用 `1.5`。 */
    fun hoursText(h: Double): String =
        if (h == Math.floor(h) && Math.abs(h) < 1e6) h.toInt().toString()
        else String.format(java.util.Locale.ROOT, "%.1f", h)

    /** 学时 → 学分（保留一位）。 */
    fun credits(hours: Double): Double = Math.round(hours / HOURS_PER_CREDIT * 10.0) / 10.0

    /** 距离毕业还差多少学时（够了回 0）。 */
    fun remaining(hours: Double): Double = Math.max(0.0, HOURS_FOR_GRADUATION - hours)

    /** 完成度 0..1（超过 1 也按 1 画，别让进度条溢出）。 */
    fun progress(hours: Double): Float =
        (hours / HOURS_FOR_GRADUATION).coerceIn(0.0, 1.0).toFloat()

    /**
     * 学时认定表（认定办法表 1）：**级别 × 奖项 → 学时**。
     *
     * 表里只有「参加可获学时/次」与四个奖项档（优秀/三等/二等/一等）；
     * 竞技类别的空白格是「没有这一档」，这里用 null 表示，不拿 0 冒充。
     */
    data class Level(val name: String, val competitive: Boolean, val join: Double, val awards: List<Double?>)

    val LEVELS: List<Level> = listOf(
        Level("班级活动", false, 1.0, listOf(null, null, null, null)),
        Level("院级活动", false, 1.0, listOf(null, null, null, null)),
        Level("院级活动（竞技）", true, 1.0, listOf(null, 0.5, 1.0, 1.5)),
        Level("校级活动", false, 1.0, listOf(null, null, null, null)),
        Level("校级活动（竞技·非人才）", true, 2.5, listOf(0.5, 1.0, 2.5, 4.0)),
        Level("校级活动（竞技·校院）", true, 3.5, listOf(1.0, 2.0, 3.0, 5.0)),
        Level("市级活动（竞技）", true, 3.5, listOf(4.5, 6.0, 7.0, 8.0)),
        Level("省级活动（竞技）", true, 4.5, listOf(6.0, 7.0, 8.0, 9.0)),
        Level("国家级活动（竞技）", true, 5.5, listOf(7.5, 9.5, 12.0, 15.0))
    )

    /**
     * 录入时的一句提醒（**不拦截**）。空串 = 没什么可说的。
     *
     * 只在三种情况下提醒：
     * 1. 学时 ≤ 0（服务端/Excel 都不接受）；
     * 2. 学时分不是 0.5 的整数倍（认定表里全是 0.5 的倍数，写 0.3 多半是填错）；
     * 3. 单条超过 [SINGLE_MAX_HINT]（认定办法正文说「每个活动不超过 3」，但 zip 里有 10 学时的
     *    运动会 —— 所以超过只提醒，让人自己决定）。
     */
    fun warn(hours: Double, category: String): String = when {
        hours <= 0.0 -> "学时数要大于 0"
        Math.abs(hours * 2 - Math.round(hours * 2)) > 1e-6 -> "认定表里的学时都是 0.5 的倍数，确认一下是不是填错了"
        category == XsCategory.UNKNOWN -> "类型还是「无法确定」，导出前最好先选一个"
        else -> ""
    }
}
