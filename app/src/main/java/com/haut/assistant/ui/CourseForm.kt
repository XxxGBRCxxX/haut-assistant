package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.model.Weekday

/**
 * 「手动加课 / 改课」表单的校验与转换。**纯逻辑，零 Android 依赖**，可以在 JVM 单测里直接跑。
 *
 * ## 为什么单独抽一层
 * 表单里几乎全是文本（节次是一个输入框、周次是一行自由文本），而 [Course] 里
 * 全是结构化字段。这段「文本 ↔ 结构」的翻译散在 Composable 里就没法单测，
 * 而它恰恰是最容易出错的地方：节次打歪、周次认不出、学分被吞掉 ——
 * 这几样都不会崩，只会安静地存成一门错的课。
 *
 * ## 与领域模型有关的一条取舍
 * 表单上**只有一处周次输入框**，所以一份表单里所有分段共用同一个周次：
 * [toCourse] 把它写到每一段上，[toForm] 反过来取所有分段的并集。
 * 教务拉回来的课若真有「周三 1-8 周、周五 9-16 周」这种各段不同的排法，
 * 进过这一页再保存会被并成一段连续周次 —— 这是表单本身的样子，不是这里算错了。
 */
object CourseForm {

    /**
     * 一天最多这么多节。界面上的校验与「添加一段」的默认值都用它。
     * **就是 [TimeEngine.PERIOD_COUNT]**：能填到第几节、课表能画到第几节是同一件事。
     */
    const val MAX_PERIODS = TimeEngine.PERIOD_COUNT

    /**
     * 表单里的一段安排。
     *
     * 节次存的是**文本框里的原文**（用户可以打「3」也可以打「三」），
     * 校验与转换时才去解析；这样用户没填完之前界面不会自己改他的输入。
     *
     * @param teacher 界面上不编辑这一项。教务拉回来的分段自带老师（同一门课分两个老师上
     *   是很常见的两行），摊到这里是为了编辑这门课时不把它弄丢；界面新加的一段留空，
     *   保存时自动用课程那一栏的教师。
     */
    data class SectionInput(
        val day: Int,
        val startPeriodText: String,
        val endPeriodText: String,
        val room: String = "",
        val teacher: String = ""
    ) {
        val startPeriod: Int? get() = startPeriodText.trim().toIntOrNull()
        val endPeriod: Int? get() = endPeriodText.trim().toIntOrNull()
    }

    /**
     * 一份表单的全部文本字段。
     *
     * 覆盖项里两个「时刻」在领域模型里本来就是文本，照原样放；
     * 三个分钟数是 `Int?`，**故意不摊成文本** —— 摊开就要再解析一次，
     * 而那个解析一旦认不出来就只能回 null，等于悄悄把用户设过的覆盖项抹掉。
     */
    data class Form(
        val name: String = "",
        val teacher: String = "",
        val credit: String = "",
        val note: String = "",
        val weeksRaw: String = "",
        val sections: List<SectionInput> = emptyList(),
        val overrideStart: String = "",
        val overrideEnd: String = "",
        val overrideDuration: Int? = null,
        val overrideBreakInCourse: Int? = null,
        val overrideBreakBetween: Int? = null
    )

    /** 一处时段冲突：候选课的一段和已有课的一段，在同一天占了重叠的节次 */
    data class Clash(
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val otherName: String,
        val otherStartPeriod: Int,
        val otherEndPeriod: Int,
        /** 撞上的周次；空集 = 每周都撞（两边的周次都认不出来时只能这么算） */
        val weeks: Set<Int>
    )

    // ------------------------------------------------------------------ 校验

    /**
     * 校验表单，返回人类可读的中文错误列表。**空列表 = 通过**。
     *
     * 这里只报错、**不改数据**：不做「13 悄悄夹成 12」这种事 ——
     * 静默修正会让用户以为自己填的生效了，等发现课时对不上时更查不出来。
     *
     * @param credit 非空时必须是纯数字（`2`、`2.5`、`2.0`）。**不合法要报出来**：
     *   [parseCredit] 认不出的原样返回（不吞掉用户写的东西），但「原样存下来」和
     *   「告诉用户填错了」是两件事，后者在这里做。
     * @param weeksRaw 周次原文（如 `1-16周`）。认不出时把 [WeekParser] 给的原因原样报出来，
     *   不换成「格式不对」这种没法照做的说法。
     * @param teacher 目前不会产生错误（教师可以留空）。留着这个参数是为了调用方能
     *   一次把整张表单传进来，日后要加「教师名太长」这类规则时不必改调用点。
     */
    fun validate(
        name: String,
        teacher: String,
        credit: String,
        weeksRaw: String,
        sections: List<SectionInput>
    ): List<String> {
        val errors = ArrayList<String>()

        if (name.trim().isEmpty()) errors.add("课程名不能为空")
        if (sections.isEmpty()) errors.add("至少要有一段上课时间：点下面的「添加一段」")

        for ((i, s) in sections.withIndex()) {
            val no = i + 1
            if (Weekday.of(s.day) == null) {
                errors.add("第 ${no} 段的星期几不在 1 到 7 之间（现在是 ${s.day}）")
            }
            val start = s.startPeriod
            val end = s.endPeriod
            when {
                start == null -> errors.add("第 ${no} 段的起始节次「${s.startPeriodText}」不是数字")
                start !in 1..MAX_PERIODS ->
                    errors.add("第 ${no} 段的起始节次要在 1 到 ${MAX_PERIODS} 之间（现在是 ${start}）")
            }
            when {
                end == null -> errors.add("第 ${no} 段的结束节次「${s.endPeriodText}」不是数字")
                end !in 1..MAX_PERIODS ->
                    errors.add("第 ${no} 段的结束节次要在 1 到 ${MAX_PERIODS} 之间（现在是 ${end}）")
            }
            if (start != null && end != null &&
                start in 1..MAX_PERIODS && end in 1..MAX_PERIODS && start > end
            ) {
                errors.add("第 ${no} 段的起始节次比结束节次晚：第 ${start} 节排到了第 ${end} 节后面")
            }
        }

        val weekText = weeksRaw.trim()
        if (weekText.isEmpty()) {
            errors.add("周次不能为空：写成 1-16周 或者 1-8,10-16 这样")
        } else {
            val parsed = WeekParser.parse(weekText)
            if (!parsed.ok) errors.add("周次认不出来：${parsed.reason}（原文「${weekText}」）")
        }

        val creditText = credit.trim()
        if (creditText.isNotEmpty() && !CREDIT_RE.matches(creditText)) {
            errors.add("学分「${creditText}」不是数字：填 2 或者 2.5 这样，留空也行")
        }

        errors.addAll(intraClashes(sections))
        return errors
    }

    /** 同一门课自己的两段有没有占同一天的重叠节次 */
    private fun intraClashes(sections: List<SectionInput>): List<String> {
        val usable = sections.withIndex().filter { (_, s) ->
            val a = s.startPeriod
            val b = s.endPeriod
            s.day in 1..7 && a != null && b != null && a <= b
        }
        val out = ArrayList<String>()
        for (x in usable.indices) {
            for (y in x + 1 until usable.size) {
                val (ia, a) = usable[x]
                val (ib, b) = usable[y]
                if (a.day != b.day) continue
                val a1 = a.startPeriod ?: continue
                val a2 = a.endPeriod ?: continue
                val b1 = b.startPeriod ?: continue
                val b2 = b.endPeriod ?: continue
                if (a1 <= b2 && b1 <= a2) {
                    out.add(
                        "第 ${ia + 1} 段和第 ${ib + 1} 段在同一天同一时段重叠" +
                            "（${sectionLabel(a.day, a1, a2)}）—— 同一门课的两段不能撞在一起"
                    )
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ 小工具

    /** 周次文本 → 周号集合。认不出就是空集（要不要报错由 [validate] 决定） */
    fun parseWeeks(raw: String): Set<Int> = WeekParser.parse(raw).weeks

    /**
     * 学分文本归一化。
     *
     * - 空 / 全空格 → 空串（课程本来就可以不填学分）；
     * - 认得出的数字（`2`、`2.5`、`2.0`）去掉小数末尾多余的 0：`2.0` → `2`、`2.50` → `2.5`；
     * - **认不出的原样返回**（只去首尾空格）—— 绝不回空串把用户写的东西吞掉，
     *   那样用户看到的是「保存成功」，其实学分已经没了。
     */
    fun parseCredit(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        if (!CREDIT_RE.matches(t)) return t
        val dot = t.indexOf('.')
        if (dot < 0) return t
        var end = t.length
        while (end > dot + 1 && t[end - 1] == '0') end--
        val kept = t.substring(0, end)
        return if (kept.endsWith('.')) kept.dropLast(1) else kept
    }

    /** 星期几的人话。认不出（脏数据）不硬凑成周一，写成「星期8」让用户看出来 */
    fun dayLabel(day: Int): String = Weekday.of(day)?.label ?: "星期${day}"

    /** 一段安排的人话，如「周三第 3-4 节」「周日第 5 节」 */
    fun sectionLabel(day: Int, startPeriod: Int, endPeriod: Int): String =
        if (startPeriod == endPeriod) "${dayLabel(day)}第 ${startPeriod} 节"
        else "${dayLabel(day)}第 ${startPeriod}-${endPeriod} 节"

    /**
     * 周次的人话描述，给输入框旁边那行小字用。
     * 认不出时**返回 [WeekParser] 给的原因原文**（界面照原样显示成错误色），
     * 不自己编一句「格式不对」。
     */
    fun weeksSummary(raw: String): String {
        val parsed = WeekParser.parse(raw)
        if (!parsed.ok) return parsed.reason
        val weeks = parsed.weeks.sorted()
        val first = weeks.first()
        val last = weeks.last()
        val contiguous = last - first + 1 == weeks.size
        val base = when {
            parsed.parity == WeekParser.Parity.ODD -> "第 ${first} 到 ${last} 周的单周"
            parsed.parity == WeekParser.Parity.EVEN -> "第 ${first} 到 ${last} 周的双周"
            weeks.size == 1 -> "第 ${first} 周"
            contiguous -> "第 ${first} 到 ${last} 周"
            else -> "第 ${WeekParser.format(weeks).replace(',', '、')} 周"
        }
        return "${base}，共 ${weeks.size} 周"
    }

    /**
     * 「添加一段」按钮的默认值：接着最后一段往下排（同一天、下一节开始）。
     * 排到最后拿不出合法节次了（已经到第 11 节）就回周一第 1-2 节。
     */
    fun nextSection(sections: List<SectionInput>): SectionInput {
        val last = sections.lastOrNull() ?: return defaultSection()
        val day = if (Weekday.of(last.day) != null) last.day else 1
        val start = (last.endPeriod ?: 0) + 1
        if (start !in 1..MAX_PERIODS) return defaultSection()
        return SectionInput(
            day = day,
            startPeriodText = start.toString(),
            endPeriodText = minOf(MAX_PERIODS, start + 1).toString()
        )
    }

    private fun defaultSection(): SectionInput =
        SectionInput(day = 1, startPeriodText = "1", endPeriodText = "2")

    // ------------------------------------------------------------------ 转换

    /**
     * 表单 → 新课程。
     *
     * 每个分段的 `periodsRaw` 由节次数字重新生成（教务原文可能写成「3-4 节」，
     * 那只是显示用的原文；用户改过节次之后原文就不再对了，索性统一重生成）；
     * 分段自带老师的一律保留，界面新加的一段（老师为空）用课程那一栏的教师。
     */
    fun toCourse(
        id: Long,
        accountId: Long,
        name: String,
        teacher: String,
        credit: String,
        weeksRaw: String,
        sections: List<SectionInput>,
        note: String = "",
        semester: Semester = Semester("", ""),
        isLocal: Boolean = true,
        code: String = "",
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ): Course {
        val courseTeacher = teacher.trim()
        val weeks = WeekParser.normalize(weeksRaw)
        return Course(
            id = id,
            accountId = accountId,
            name = name.trim(),
            code = code,
            teacher = courseTeacher,
            credit = parseCredit(credit),
            sections = sections.map { s ->
                val start = s.startPeriod ?: 0
                val end = s.endPeriod ?: 0
                CourseSection(
                    day = s.day,
                    startPeriod = start,
                    endPeriod = end,
                    weeks = weeks,
                    periodsRaw = periodsText(start, end),
                    room = s.room.trim(),
                    teacher = s.teacher.trim().ifBlank { courseTeacher }
                )
            },
            isLocal = isLocal,
            override = override,
            semester = semester,
            note = note
        )
    }

    /** 编辑已有课程：把表单里改过的字段盖回去，表单上没有的东西（id、提醒、颜色、学期…）原样保留 */
    fun applyTo(base: Course, form: Form): Course = toCourse(
        id = base.id,
        accountId = base.accountId,
        name = form.name,
        teacher = form.teacher,
        credit = form.credit,
        weeksRaw = form.weeksRaw,
        sections = form.sections,
        note = form.note,
        semester = base.semester,
        isLocal = base.isLocal,
        code = base.code,
        override = overrideOf(form)
    ).copy(
        remindEnabled = base.remindEnabled,
        remindMinutes = base.remindMinutes,
        colorOverride = base.colorOverride
    )

    /** 把一门课摊回表单文本，供编辑页回显 */
    fun toForm(course: Course): Form = Form(
        name = course.name,
        teacher = course.teacher,
        credit = course.credit,
        note = course.note,
        weeksRaw = weeksFieldOf(course),
        sections = course.sections.map {
            SectionInput(
                day = it.day,
                startPeriodText = it.startPeriod.toString(),
                endPeriodText = it.endPeriod.toString(),
                room = it.room,
                teacher = it.teacher
            )
        },
        overrideStart = course.override.startTime.orEmpty(),
        overrideEnd = course.override.endTime.orEmpty(),
        overrideDuration = course.override.durationMinutes,
        overrideBreakInCourse = course.override.breakInCourse,
        overrideBreakBetween = course.override.breakBetweenCourses
    )

    /** 表单里的覆盖项 → 领域模型 */
    fun overrideOf(form: Form): TimeEngine.CourseOverride = TimeEngine.CourseOverride(
        startTime = form.overrideStart.trim().ifBlank { null },
        endTime = form.overrideEnd.trim().ifBlank { null },
        durationMinutes = form.overrideDuration,
        breakInCourse = form.overrideBreakInCourse,
        breakBetweenCourses = form.overrideBreakBetween
    )

    // ------------------------------------------------------------------ 与其它课的冲突

    /**
     * 候选课程与账号里已有课程的「同一时段」冲突。
     *
     * ## 为什么按节次算，而不是直接调 [TimeEngine.conflicts]
     * 本来打算直接复用它那条「绝对时间重叠」的判断，读源码之后发现它在本工程里
     * **报不出这类冲突**：[TimeEngine.buildDay] 把同一天的课一门一门往后排
     * （后一门的开始时间取「前一门结束 + 课间休息」与自然节次起点的较大值），
     * 于是同一天任意两门课的绝对时间永远不相交，只有课程自己指定了绝对开始时间
     * （`override.startTime`）才可能撞上。而用户说的冲突是「周一第 1-2 节已经有课了」——
     * 那是节次层面的重叠，只能在这里按节次算。
     *
     * 周次错开的排法（单周一门、双周一门）**不算**冲突：两边周次没有交集就跳过。
     * 某一段的周次认不出来（空串等）按「每周都上」处理 —— 空串在课表上的含义就是每周。
     *
     * @param existing 账号里已有的课。编辑时 [Course.id] 与候选相同的那一门会被跳过，
     *   否则它会和自己冲突。
     */
    fun clashes(existing: List<Course>, candidate: Course): List<Clash> {
        val out = ArrayList<Clash>()
        for (old in existing) {
            if (candidate.id != 0L && old.id == candidate.id) continue
            for (a in candidate.sections) {
                if (!a.valid) continue
                val aw = weeksOrNull(a.weeks)
                for (b in old.sections) {
                    if (!b.valid) continue
                    if (a.day != b.day) continue
                    if (a.startPeriod > b.endPeriod || b.startPeriod > a.endPeriod) continue
                    val bw = weeksOrNull(b.weeks)
                    val shared = sharedWeeks(aw, bw)
                    if (aw != null && bw != null && shared.isEmpty()) continue
                    out.add(
                        Clash(
                            day = a.day,
                            startPeriod = a.startPeriod,
                            endPeriod = a.endPeriod,
                            otherName = old.name,
                            otherStartPeriod = b.startPeriod,
                            otherEndPeriod = b.endPeriod,
                            weeks = shared
                        )
                    )
                }
            }
        }
        return out
    }

    /** 冲突的人话：「周一第 1-2 节和「高等数学」（周一第 1-4 节）撞上了（第 1-16 周）」 */
    fun clashLabel(clash: Clash): String {
        val mine = sectionLabel(clash.day, clash.startPeriod, clash.endPeriod)
        val other = sectionLabel(clash.day, clash.otherStartPeriod, clash.otherEndPeriod)
        val weeks = if (clash.weeks.isEmpty()) "每周" else "第 ${WeekParser.format(clash.weeks)} 周"
        return "${mine}和「${clash.otherName}」（${other}）撞上了（${weeks}）"
    }

    // ------------------------------------------------------------------ 私有

    /** 周次文本 → 周号集合；**null = 认不出来，按「每周都上」算** */
    private fun weeksOrNull(raw: String): Set<Int>? = WeekParser.weeks(raw).takeIf { it.isNotEmpty() }

    private fun sharedWeeks(a: Set<Int>?, b: Set<Int>?): Set<Int> {
        if (a == null) return b.orEmpty()
        if (b == null) return a
        return a intersect b
    }

    private fun periodsText(start: Int, end: Int): String = when {
        start <= 0 -> ""
        end <= start -> start.toString()
        else -> "${start}-${end}"
    }

    /**
     * 编辑页顶部那一行周次该显示什么。
     * 各段周次都一样（绝大多数情况）就用它自己的写法；不一样就退成并集的紧凑写法，
     * 并在 KDoc 里说明这是表单只有一处周次输入框带来的取舍。
     */
    private fun weeksFieldOf(course: Course): String {
        val raws = course.sections.map { it.weeks.trim() }.filter { it.isNotEmpty() }.distinct()
        if (raws.isEmpty()) return ""
        if (raws.size == 1) return raws[0]
        return WeekParser.format(course.allWeeks).ifBlank { raws.joinToString(",") }
    }

    private val CREDIT_RE = Regex("""^\d+(\.\d+)?$""")
}
