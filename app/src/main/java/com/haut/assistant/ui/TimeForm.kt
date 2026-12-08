package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine

/**
 * 上课时间表单的纯逻辑层。
 *
 * ## 为什么单开一个文件
 * 两个页面（全局规则页、单门课的时间页）都在做同一件事：把用户敲进去的几行文本
 * 变成一条 [TimeEngine.TimeRule] 或 [TimeEngine.CourseOverride]，并且在文本认不出来时
 * **不替他做主**。这件事从头到尾只有字符串与整数运算，不碰 Compose、不碰 Android，
 * 所以放在这里就能用 JVM 单测钉住，界面那一层只管把返回值画出来。
 *
 * ## 三条口径（单测里有对应用例）
 *   1. **时间字符串原样进规则**：认不出、甚至空着，都原封不动留着。
 *      [TimeEngine.toMinutes] 在使用时会自己回 null 并跳过这条，
 *      而界面拿到 `sane == false` 才能把「哪里不对」指给用户。
 *      悄悄换成 08:30 的后果是用户以为自己的输入被接受了 —— 这是本页最不该犯的错。
 *   2. **数字只在这一层回落**：认不出才用默认值；认得出（哪怕 999）一律照留，
 *      越界由 [numberProblem] 说出来，不悄悄夹回范围内。
 *   3. [issues] 里的每一句都说清「现在会怎么算」，而不是只说一句格式错误。
 */
object TimeForm {

    // ---------------------------------------------------------------- 口径常量

    /** 这一页列出多少个节次的输入框（也是预览表画到第几节）；与 [TimeEngine.PERIOD_COUNT] 是同一个数 */
    const val MAX_PERIOD = TimeEngine.PERIOD_COUNT

    const val DURATION_MIN = 20
    const val DURATION_MAX = 120
    const val BREAK_IN_MIN = 0
    const val BREAK_IN_MAX = 30
    const val BREAK_BETWEEN_MIN = 0
    const val BREAK_BETWEEN_MAX = 60
    const val TAIL_MIN = 0
    const val TAIL_MAX = 60

    /** 这四个数与 `Prefs.DEFAULT_TIME_RULE` 的出厂值一致 */
    const val DEFAULT_DURATION = 45
    const val DEFAULT_BREAK_IN = 5
    const val DEFAULT_BREAK_BETWEEN = 20
    const val DEFAULT_TAIL_GAP = 15

    // ---------------------------------------------------------------- 表单到规则

    /**
     * 把表单上的八组文本变成一条规则。
     *
     * @param morning 上午基准时间，用户敲的原文
     * @param afternoon 下午基准时间
     * @param evening 晚上基准时间
     * @param duration 单节时长（分钟）的文本
     * @param breakIn 连堂课间休息（分钟）的文本
     * @param breakBetween 大课间（分钟）的文本：第 2-3 节、第 6-7 节之间
     * @param tailGap 晚上第 10-11 节之间的间隔（分钟）的文本
     * @param slots 节次号 -> 该节次的绝对开始时间；**留空表示用基准时间推算**，
     *   这里的空串会被丢掉，不写进 [TimeEngine.TimeRule.fixedSlots]。
     *   时间文本认不出时原样保留（[TimeEngine] 用到时会跳过它）。
     */
    fun ruleOf(
        morning: String,
        afternoon: String,
        evening: String,
        duration: String,
        breakIn: String,
        breakBetween: String,
        tailGap: String,
        slots: Map<Int, String>
    ): TimeEngine.TimeRule {
        val fixed = LinkedHashMap<Int, String>()
        for ((period, text) in slots) {
            // 节次号认不出的整条丢掉：猜成第 1 节会把用户设的「第 3 节 9:50」画到早八上
            if (period < 1) continue
            if (text.isBlank()) continue
            fixed[period] = text
        }
        return TimeEngine.TimeRule(
            baseMorning = morning,
            baseAfternoon = afternoon,
            baseEvening = evening,
            durationMinutes = minutesOr(duration, DEFAULT_DURATION),
            breakInCourse = minutesOr(breakIn, DEFAULT_BREAK_IN),
            breakBetweenCourses = minutesOr(breakBetween, DEFAULT_BREAK_BETWEEN),
            eveningTailGap = minutesOr(tailGap, DEFAULT_TAIL_GAP),
            fixedSlots = fixed
        )
    }

    /**
     * 数字文本 -> 分钟。**只在这一步回落**：压根不是数字才用 [fallback]，
     * 认得出的一律照留（含负数与超大的数），越界由 [numberProblem] 讲清楚。
     * 悄悄夹到范围内的后果是「界面上写着 200、库里存着 120」，两边对不上。
     */
    fun minutesOr(text: String, fallback: Int): Int = text.trim().toIntOrNull() ?: fallback

    // ---------------------------------------------------------------- 表单到单课覆盖

    /**
     * 把单门课那一页的五组文本变成一条 [TimeEngine.CourseOverride]。
     *
     * **空串 = 用全局**（回 null），这正是 [TimeEngine.CourseOverride.empty] 的含义：
     * 五个字段全 null 就是「这门课没有单独设置」，与用户按「清空覆盖」是同一种状态。
     *
     * 时间字符串在这里**不留原文**：`CourseOverride` 只能存算得出来的时间，
     * 把认不出的原文写进去，使用时会被 TimeEngine 跳过，用户看到的就是
     * 「我设了但没生效」。所以认不出的这一项回 null，而**界面必须先看
     * [overrideIssues]**：有问题就标红并挡住保存，绝不替用户把他敲的东西丢掉。
     */
    fun overrideOf(
        startTime: String,
        endTime: String,
        duration: String,
        breakIn: String,
        breakBetween: String
    ): TimeEngine.CourseOverride {
        return TimeEngine.CourseOverride(
            startTime = timeOrNull(startTime),
            endTime = timeOrNull(endTime),
            durationMinutes = numberOrNull(duration, DURATION_MIN, DURATION_MAX),
            breakInCourse = numberOrNull(breakIn, BREAK_IN_MIN, BREAK_IN_MAX),
            breakBetweenCourses = numberOrNull(breakBetween, BREAK_BETWEEN_MIN, BREAK_BETWEEN_MAX)
        )
    }

    /**
     * 单课那一页挡保存的问题清单，空清单才允许保存。
     *
     * 这里与全局页的 [issues] 口径不同：这一页每一项都能清空（清空 = 用全局），
     * 所以「认不出」没有任何借口 —— 用户要么改好、要么清空这一项。
     * 空串一律不算问题，也正是「留空 = 用全局」那条约定。
     */
    fun overrideIssues(
        startTime: String,
        endTime: String,
        duration: String,
        breakIn: String,
        breakBetween: String
    ): List<String> {
        val out = ArrayList<String>()
        if (badTime(startTime)) out.add(timeProblem("开始时间", startTime).orEmpty())
        if (badTime(endTime)) out.add(timeProblem("结束时间", endTime).orEmpty())
        overrideNumberIssue("单节时长", duration, DURATION_MIN, DURATION_MAX)?.let { out.add(it) }
        overrideNumberIssue("连堂课间休息", breakIn, BREAK_IN_MIN, BREAK_IN_MAX)?.let { out.add(it) }
        overrideNumberIssue("不同课程之间休息", breakBetween, BREAK_BETWEEN_MIN, BREAK_BETWEEN_MAX)?.let { out.add(it) }
        val startMin = TimeEngine.toMinutes(startTime)
        val endMin = TimeEngine.toMinutes(endTime)
        if (startMin != null && endMin != null && endMin <= startMin) {
            out.add("结束时间不晚于开始时间：这样这门课算出来的长度是零或者负数，请改一下")
        }
        return out
    }

    /**
     * 单课页数字输入的问题；没问题回 null。
     *
     * 与 [numberProblem] 的唯一区别在空串：这一页空着是**用全局值**，
     * 不是「按默认值算」，所以空串必须回 null，不能吓唬用户说漏填了。
     */
    fun overrideNumberIssue(label: String, text: String, min: Int, max: Int): String? {
        if (!badNumber(text, min, max)) return null
        val t = text.trim()
        val n = t.toIntOrNull()
        if (n == null) {
            return label + "认不出「" + t + "」：只认数字。不想单独设这一项就清空它，那样会用全局值"
        }
        return label + "填的是 " + n + " 分钟，超出常用范围 " + min + " 到 " + max +
            " 分钟；请改到范围内，或者清空这一项用全局值"
    }

    /** 空串回 null（用全局），认不出也回 null（由 [overrideIssues] 拦保存） */
    private fun timeOrNull(text: String): String? =
        if (text.isBlank() || TimeEngine.toMinutes(text) == null) null else text.trim()

    /** 空串、认不出、越界都回 null（各自由标红与 [overrideIssues] 负责说明） */
    private fun numberOrNull(text: String, min: Int, max: Int): Int? {
        val n = text.trim().toIntOrNull() ?: return null
        return if (n in min..max) n else null
    }

    // ---------------------------------------------------------------- 一句话摘要

    /**
     * 现在这套规则的一句话说明，给页面顶部显示。
     *
     * 例：上午 08:30 / 下午 14:30 / 晚上 19:30，单节 45 分钟，连堂课间 5 分钟，
     * 大课间 20 分钟（第 2-3、6-7 节），晚上第 10-11 节之间 15 分钟。
     *
     * 基准时间认不出时照样把它念出来（不美化、不换成默认值）——
     * 这句摘要的用处就是让用户看见自己填进去的到底是什么。
     */
    fun summary(rule: TimeEngine.TimeRule): String {
        val sb = StringBuilder()
        sb.append("上午 ").append(rule.baseMorning)
            .append(" / 下午 ").append(rule.baseAfternoon)
            .append(" / 晚上 ").append(rule.baseEvening)
            .append("，单节 ").append(rule.durationMinutes).append(" 分钟")
            .append("，连堂课间 ").append(rule.breakInCourse).append(" 分钟")
            .append("，大课间 ").append(rule.breakBetweenCourses).append(" 分钟（第 2-3、6-7 节）")
            .append("，晚上第 10-11 节之间 ").append(rule.eveningTailGap).append(" 分钟")
        if (rule.fixedSlots.isNotEmpty()) {
            sb.append("，另有 ").append(rule.fixedSlots.size).append(" 个节次单独指定了开始时间")
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- 单格判定

    /**
     * 这个时间输入该不该标红。
     *
     * **空串不算错**：空串在两个页面上的含义不同（全局页上空着是问题，单课页上空着是
     * 用全局值），由调用方自己决定要不要额外提示。这里只管「填了但认不出」。
     */
    fun badTime(text: String): Boolean = text.isNotBlank() && TimeEngine.toMinutes(text) == null

    /**
     * 这个数字输入该不该标红。空串同样不算错（含义由调用方解释），
     * 填了但不是数字、或者超出 [min] 到 [max] 就标红。
     */
    fun badNumber(text: String, min: Int, max: Int): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val n = t.toIntOrNull() ?: return true
        return n < min || n > max
    }

    // ---------------------------------------------------------------- 问题清单

    /**
     * 这个时间输入有什么问题；没问题回 null。空串回 null（含义由调用方解释）。
     */
    fun timeProblem(label: String, text: String): String? {
        if (text.isBlank()) return null
        if (TimeEngine.toMinutes(text) != null) return null
        return label + "认不出「" + text.trim() + "」：只认 08:30 或 8:30 这种写法，" +
            "算时间时会被当成 00:00"
    }

    /**
     * 这个数字输入有什么问题；没问题回 null。
     *
     * @param fallback 认不出时实际会用的值 —— 必须写进提示里，
     *   否则用户不知道「我填的东西没被采纳」这件事。
     */
    fun numberProblem(label: String, text: String, min: Int, max: Int, fallback: Int): String? {
        val t = text.trim()
        if (t.isEmpty()) return label + "没填：现在按默认的 " + fallback + " 分钟算"
        val n = t.toIntOrNull()
        if (n == null) {
            return label + "认不出「" + t + "」：只认数字，现在按默认的 " + fallback + " 分钟算"
        }
        if (n < min || n > max) {
            return label + "填的是 " + n + " 分钟，超出常用范围 " + min + " 到 " + max +
                " 分钟；保存后课表会照它算，请确认"
        }
        return null
    }

    /**
     * 全局规则页顶部要显示的问题清单。空清单表示这套规则可以正常用。
     *
     * 覆盖了 [TimeEngine.TimeRule.sane] 会判 false 的每一种情况：
     * 三个基准时间认不出，以及四个数字超出常用范围（常用范围比 sane 的范围窄，
     * 所以 sane 判过的这里一定也判得到）。
     */
    fun issues(
        morning: String,
        afternoon: String,
        evening: String,
        duration: String,
        breakIn: String,
        breakBetween: String,
        tailGap: String
    ): List<String> {
        val out = ArrayList<String>()
        baseIssue(out, "上午基准时间", morning)
        baseIssue(out, "下午基准时间", afternoon)
        baseIssue(out, "晚上基准时间", evening)
        numberProblem("单节时长", duration, DURATION_MIN, DURATION_MAX, DEFAULT_DURATION)?.let { out.add(it) }
        numberProblem("连堂课间休息", breakIn, BREAK_IN_MIN, BREAK_IN_MAX, DEFAULT_BREAK_IN)?.let { out.add(it) }
        numberProblem(
            "大课间", breakBetween,
            BREAK_BETWEEN_MIN, BREAK_BETWEEN_MAX, DEFAULT_BREAK_BETWEEN
        )?.let { out.add(it) }
        numberProblem(
            "晚上第 10-11 节之间的间隔", tailGap,
            TAIL_MIN, TAIL_MAX, DEFAULT_TAIL_GAP
        )?.let { out.add(it) }
        return out
    }

    /**
     * 基准时间为空时的说法与填错时不同：空着必然是用户还没写完，
     * 而「25:00」这种是写错了 —— 两种提示都告诉他会按 00:00 算。
     */
    private fun baseIssue(out: MutableList<String>, label: String, text: String) {
        if (text.isBlank()) {
            out.add(label + "还没填：算时间时会被当成 00:00，请写成 08:30 这样")
            return
        }
        timeProblem(label, text)?.let { out.add(it) }
    }
}
