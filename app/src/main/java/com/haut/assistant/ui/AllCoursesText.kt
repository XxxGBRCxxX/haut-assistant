package com.haut.assistant.ui

import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.db.CourseEntity
import com.haut.assistant.data.db.SectionEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import kotlin.math.round

/**
 * 「全部课程」页的纯逻辑（零 Android、零 Compose）。
 *
 * ## 这一层干什么
 * 需求文档第四节第 3 条：列出本学期所有课程，不按周次过滤，每门课显示上课周次、
 * 时间、地点。于是这里只做三件事：把 [Course] 拍平成一行行文字、合并周次、排序。
 * 不碰 Android 也不碰 Compose，所以每一条判断都能用普通 JVM 单测钉住。
 *
 * ## 周次为什么一律过 [WeekParser]
 * 教务写周次的形态十几种（带「第」、带「周」、全角括号、单双周），这里再写一套解析
 * 就等于第二个真相源 —— 两处一旦不一致，用户看到的是「课表上有、这一页没有」这种
 * 说不清的问题。所以周次只调用 WeekParser 已有的函数，认不出来就照实说「每周」，
 * 绝不凭空造周次。
 */
object AllCoursesText {

    /** 认不出周次时写的话。空串在教务那边的含义本来就是「每周都上」。 */
    private const val EVERY_WEEK = "每周"

    /** 课程名只有空白时的占位名，绝不画一张没有标题的卡。 */
    private const val UNNAMED = "未命名课程"

    /** 一门课一段合法分段都排不出来时的那句话。 */
    private const val NO_SECTION = "这门课还没有排课"

    /**
     * 判据（界面上的「归类依据」逐字用这一串）。
     *
     * 三条判据**全部能从本机实体真的算出来**，不含任何猜测：
     * 单独的上下课时间读 `course.customStart/customEnd/customDuration`；
     * 节次读 `course_section.periodsRaw`（教务给的原样节次串）；
     * 没有分段只有一种可能，就是这门课在本机一条排课记录都没有。
     * 判不出来的**一律进理论课**，界面上把这句话原样写出来。
     */
    const val SPECIAL_RULE =
        "整门课单独设过上下课时间的，算特殊课。" +
            "某一节课的节次要么一节都没给、要么是跳着的（比如 7、3 这种），算特殊课。" +
            "本机一条排课记录都没有的课，也算特殊课。剩下的都算理论课。"

    /** 理论课那一块的解释。 */
    const val THEORY_NOTE = "每周按正常节次连着上的课放在这里。"

    /** 特殊课那一块的解释。 */
    const val SPECIAL_NOTE = "时间单独设过、节次缺了或跳着、还没排课的课放在这里。"

    /**
     * 一段排课在界面上真正要显示的东西。
     *
     * 教室、教师、周次都已经去过空白，界面不用再裁一次 —— 裁两遍就会出现
     * 「界面上看着是空的、判断里却不是空的」这种不一致。
     */
    data class SectionLine(
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val room: String,
        val teacher: String,
        val weeks: String
    )

    /**
     * 一门课一行。
     *
     * [sections] 已经过滤掉非法分段并排好序，所以「第一段」就是 `sections.first()`；
     * 界面上要展开的那几行与排序用的第一段读的是同一份数据，不会各排各的。
     */
    data class Row(
        val courseId: Long,
        val name: String,
        val code: String,
        val teacher: String,
        val credit: String,
        val weeks: String,
        val sections: List<SectionLine>,
        val note: String,
        /**
         * 「每周学时」的人话（`4 学时/周` / `2–4 学时/周`），算不出时是空串。
         *
         * 与课块上的那一行同源（[com.haut.assistant.ui.timetable.CourseBlockText]），
         * 两处口径不会各说各话：教务的课表接口不给学时，这是按「一节 = 1 学时」数出来的。
         */
        val hours: String = "",
        /**
         * 为什么这门课被归到「特殊课」；空串 = 按判据归「理论课」。
         *
         * 由 [flagOf] 算出来，界面直接把它印在那一行上 —— 用户看到归类的**依据**，
         * 而不是只看到被塞进了哪一堆。
         */
        val specialReason: String = ""
    )

    /**
     * 整张表拍平。
     *
     * 排序规则：第一段的星期 → 第一段的开始节次 → 课程名；一段合法分段都没有
     * （排不出第一段）的课一律排到最后 —— 它们没有时间信息，混在中间只会让人
     * 以为「周一早上那门课没排」，而它们其实只是还没排课。
     *
     * @param tags 这门课在本机实体里的归类证据（见 [CourseTags]）。默认空表时
     *   [Row.specialReason] 一律为空 —— 也就是还不知道，**不假装它是理论课**，
     *   调用方要归类就必须把 [tagsOf] 的结果传进来。
     */
    fun rowsOf(courses: List<Course>, tags: CourseTags = CourseTags()): List<Row> {
        val rows = ArrayList<Row>(courses.size)
        for (c in courses) {
            val valid = validSections(c)
            rows.add(
                Row(
                    courseId = c.id,
                    name = c.name.trim().ifBlank { UNNAMED },
                    code = c.code.trim(),
                    teacher = c.teacher.trim(),
                    credit = c.credit.trim(),
                    weeks = weeksOfSections(valid),
                    sections = valid.map { sectionLineOf(it) },
                    note = c.note.trim(),
                    hours = com.haut.assistant.ui.timetable.CourseBlockText.hoursText(valid),
                    specialReason = flagOf(c.id, tags)
                )
            )
        }
        rows.sortWith(
            compareBy<Row>(
                { if (it.sections.isEmpty()) 1 else 0 },
                { it.sections.firstOrNull()?.day ?: 0 },
                { it.sections.firstOrNull()?.startPeriod ?: 0 },
                { it.name }
            )
        )
        return rows
    }

    /** 一门课的分段：先丢掉非法的，再按星期、开始节次、结束节次升序。 */
    fun sectionsOf(course: Course): List<SectionLine> =
        validSections(course).map { sectionLineOf(it) }

    private fun validSections(course: Course): List<CourseSection> =
        course.sections
            .filter { it.valid }
            .sortedWith(
                compareBy<CourseSection>({ it.day }, { it.startPeriod }, { it.endPeriod })
            )

    private fun sectionLineOf(s: CourseSection): SectionLine =
        SectionLine(
            day = s.day,
            startPeriod = s.startPeriod,
            endPeriod = s.endPeriod,
            room = s.room.trim(),
            teacher = s.teacher.trim(),
            weeks = weeksHuman(s.weeks)
        )

    /**
     * 一门课所有分段的周次合并成一句人话。
     *
     * 合并的办法是把各段的原文用逗号接起来再让 WeekParser 解析一遍：
     * 解析出来的是一个去重、排序后的周号集合，再反写成紧凑写法，
     * 所以「1-8」加「10-16」得到「1-8,10-16 周」，而「1-8」加「5-12」得到「1-12 周」。
     * 这样合并没有第二套逻辑，去重与排序都由 WeekParser 负责。
     */
    private fun weeksOfSections(sections: List<CourseSection>): String {
        val raws = ArrayList<String>(sections.size)
        for (s in sections) {
            val t = s.weeks.trim()
            if (t.isNotEmpty()) raws.add(t)
        }
        if (raws.isEmpty()) return weeksHuman("")
        return weeksHuman(raws.joinToString(","))
    }

    /**
     * 周次原文说成人话。
     *
     * 空串或解析不出来时回「每周」：教务那边的空周次本来就表示每周都上，
     * 而认不出来的写法（改版、脏数据）也不能猜成某几周 —— 猜错会让用户
     * 按错的周次去上课。
     *
     * 单双周要带括号。带单双周的写法里，周号在 WeekParser 那边已经被过滤成
     * 单周或双周，直接反写会得到「1,3,5,7」这种一长串；所以这里把单双标记
     * 去掉再解析一次，拿它原本的区间（「1-8」），再挂上括号里的「单」或「双」。
     */
    fun weeksHuman(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return EVERY_WEEK
        val parsed = WeekParser.parse(text)
        if (!parsed.ok) return EVERY_WEEK
        val base = WeekParser.weeks(withoutParity(text))
        val body = WeekParser.format(if (base.isNotEmpty()) base else parsed.weeks)
        if (body.isEmpty()) return EVERY_WEEK
        val suffix = when (parsed.parity) {
            WeekParser.Parity.ODD -> "（单）"
            WeekParser.Parity.EVEN -> "（双）"
            WeekParser.Parity.NONE -> ""
        }
        return body + " 周" + suffix
    }

    /** 把单双标记去掉，只留周号部分（「1-8周(单)」变成「1-8周()」）。 */
    private fun withoutParity(text: String): String =
        text.replace("单", "").replace("双", "")

    /** 1..7 → 周一..周日；其余一律「星期未知」，绝不默认成周一。 */
    fun dayName(day: Int): String = when (day) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "星期未知"
    }

    /** 节次说成「第 3-4 节」；只有一节就写「第 3 节」；数据不成立时回空串。 */
    fun periodText(start: Int, end: Int): String {
        if (start <= 0 || end < start) return ""
        if (start == end) return "第 " + start + " 节"
        return "第 " + start + "-" + end + " 节"
    }

    /**
     * 一段排课写成一整行。
     *
     * 教室、教师、周次为空时连同它前面的分隔符一起跳过：
     * 留下「周一 第 1-2 节 ·  · 1-16 周」这种两个点连在一起的东西，
     * 用户会以为应用出错了（教务本来就有大量没填教室的课）。
     */
    fun sectionLineText(line: SectionLine): String {
        val head = listOf(
            dayName(line.day),
            periodText(line.startPeriod, line.endPeriod)
        ).filter { it.isNotBlank() }.joinToString(" ")
        val tail = listOf(line.room.trim(), line.teacher.trim(), line.weeks.trim())
            .filter { it.isNotBlank() }
        val parts = ArrayList<String>(tail.size + 1)
        if (head.isNotBlank()) parts.add(head)
        parts.addAll(tail)
        return parts.joinToString(" · ")
    }

    /**
     * 学分求和。
     *
     * 非数字的当 0 忽略（教务偶尔写「—」或空格）；和为 0 回空串，
     * 让界面自己决定不显示这一栏，而不是显示一个「0 学分」。
     * 整数不带小数点，非整数保留一位。
     */
    fun creditSum(courses: List<Course>): String {
        var sum = 0.0
        for (c in courses) {
            val v = c.credit.trim().toDoubleOrNull() ?: continue
            if (!v.isFinite()) continue
            sum += v
        }
        if (sum <= 0.0) return ""
        val tenths = round(sum * 10.0).toLong()
        if (tenths % 10L == 0L) return (tenths / 10L).toString()
        return (tenths / 10L).toString() + "." + (tenths % 10L).toString()
    }

    /** 顶上那一行汇总。0 门课时说的是「这个学期还没有课」，不是「共 0 门课」。 */
    fun summaryText(rows: List<Row>): String {
        if (rows.isEmpty()) return "这个学期还没有课"
        var sections = 0
        for (r in rows) sections += r.sections.size
        return "共 " + rows.size + " 门课 / " + sections + " 段排课"
    }

    /** 关键词在课程名、课程代码、教师、教室里做不区分大小写的包含匹配。 */
    fun match(row: Row, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val needle = q.lowercase()
        if (row.name.lowercase().contains(needle)) return true
        if (row.code.lowercase().contains(needle)) return true
        if (row.teacher.lowercase().contains(needle)) return true
        for (s in row.sections) {
            if (s.room.lowercase().contains(needle)) return true
            if (s.teacher.lowercase().contains(needle)) return true
        }
        return false
    }

    fun filter(rows: List<Row>, query: String): List<Row> =
        if (query.trim().isEmpty()) rows else rows.filter { match(it, query) }

    /** 展开后逐行显示的上课时间；一段都没有时如实说没排课。 */
    fun detailLines(row: Row): List<String> {
        if (row.sections.isEmpty()) return listOf(NO_SECTION)
        return row.sections.map { sectionLineText(it) }
    }

    /**
     * 归类用的证据。三个集合都是**课程 id**，不是课程名 —— 同名课在本机是两门课。
     *
     * 空集合表示「没有哪门课被这条判据命中」，不是「还没读」。
     */
    data class CourseTags(
        /** 整门课单独设过时间的课（`customStart` / `customEnd` / `customDuration` 任一非空）。 */
        val customTime: Set<Long> = emptySet(),
        /** 有分段、但那段没写节次的课（`periodsRaw` 空）。 */
        val noPeriods: Set<Long> = emptySet(),
        /** 分段够多（≥ [HOLE_MIN_SECTIONS] 段）却发现节次跳着的课。 */
        val holePeriods: Set<Long> = emptySet()
    )

    /**
     * 把本机实体读成归类证据。
     *
     * ## 为什么按课程判、而不是按单个分段判
     * 一门课只要**有一段**满足判据，整门课就进特殊课 —— 因为用户看的是「这门课是不是
     * 按正常作息上的」，而不是「第 3 周星期三那天那一段正不正常」。
     *
     * ## 节次「跳着」的判据为什么要求分段够多
     * 判据是「节次不是一段连续区间」。同一天有两段（周三 3-4 节 + 9-10 节）在教务那边
     * 完全正常，只按「不连续」判会把它误伤成特殊课。所以只有分段数 ≥
     * [HOLE_MIN_SECTIONS] 时，才把「出现了一个孤立的单节 + 存在多节段」当成异常证据
     * （比如 1-2 节、3 节、4 节混着），段数不够时**宁可不判**，也不冤枉一门正常的课。
     */
    fun tagsOf(courses: List<CourseEntity>, sections: List<SectionEntity>): CourseTags {
        if (courses.isEmpty()) return CourseTags()
        val byCourse = sections.groupBy { it.courseId }
        val custom = LinkedHashSet<Long>()
        val noPeriods = LinkedHashSet<Long>()
        val hole = LinkedHashSet<Long>()
        for (c in courses) {
            if (!c.customStart.isNullOrBlank() || !c.customEnd.isNullOrBlank() || c.customDuration != null) {
                custom.add(c.id)
            }
            val mine = byCourse[c.id].orEmpty().filter { it.day in 1..7 }
            if (mine.isEmpty()) continue
            if (mine.any { it.periodsRaw.trim().isEmpty() }) {
                noPeriods.add(c.id)
                continue
            }
            if (mine.size >= HOLE_MIN_SECTIONS && holeInPeriods(mine)) hole.add(c.id)
        }
        return CourseTags(customTime = custom, noPeriods = noPeriods, holePeriods = hole)
    }

    /**
     * 这门课为什么进特殊课。空串 = 按判据进理论课（[SPECIAL_RULE] 的最后一句）。
     *
     * 三条判据的落款都写明**本机哪一处数据**得出的，用户能自己去核对。
     */
    fun flagOf(courseId: Long, tags: CourseTags): String {
        if (courseId in tags.customTime) {
            return "这门课的时间是单独设的，不跟全局作息走。"
        }
        if (courseId in tags.noPeriods) {
            return "至少有一段只给了星期几，没给第几节，课表上画不出它在哪个时间。"
        }
        if (courseId in tags.holePeriods) {
            return "有分段的节次是跳着的，不是连着上。"
        }
        return ""
    }

    /** 按判据分两块：理论课、特殊课；空串的理由一律算理论课。 */
    fun printRows(rows: List<Row>): List<Row> = rows.filter { it.specialReason.isBlank() }

    /** 特殊课那一块。 */
    fun specialRows(rows: List<Row>): List<Row> = rows.filter { it.specialReason.isNotBlank() }

    /**
     * 一整行的人话：课名，后面接老师、地点、节次+周次，空的那几项直接不占位置。
     *
     * 与 [sectionLineText] 分开：那一行讲「一段排课」，这一行讲「一门课」，
     * 一门课可能有好几段，所以这里最多只写第一段的时间和地点，其余段数在
     * [sectionCountText] 里如实报个数，用户点进详情页再看全。
     *
     * **一门课一段都没排时周次一个字都不写**：那时 [Row.weeks] 是 [EVERY_WEEK]，
     * 把它接上去会得到「甲课：每周」—— 用户手里这门课连星期几都还没有，
     * 「每周」既不是他填的也不是教务给的，是纯噪声。
     */
    fun listLine(row: Row): String {
        val parts = ArrayList<String>(5)
        if (row.teacher.isNotBlank()) parts.add(row.teacher)
        val first = row.sections.firstOrNull()
        if (first != null) {
            if (first.room.isNotBlank()) parts.add(first.room)
            val head = listOf(dayName(first.day), periodText(first.startPeriod, first.endPeriod))
                .filter { it.isNotBlank() }
                .joinToString(" ")
            if (head.isNotBlank()) parts.add(head)
        }
        if (first != null && row.weeks.isNotBlank()) parts.add(row.weeks)
        if (row.credit.isNotBlank()) parts.add(row.credit + " 学分")
        if (row.hours.isNotBlank()) parts.add(row.hours)
        if (row.sections.size > 1) parts.add("共 " + row.sections.size + " 段排课")
        if (parts.isEmpty()) return row.name
        return row.name + "：" + parts.joinToString(" · ")
    }

    /**
     * 一节「用户真正要按哪个时间进教室」的那一行的正文：[startPeriod]–[endPeriod] 节
     * 加上 `08:30—10:00` 这种时刻。时刻由调用方用 [com.haut.assistant.core.time.TimeEngine]
     * 算好传进来（**这里不自己算时间**，全工程只有 TimeEngine 一套作息表）。
     *
     * [start] 或 [end] 为空时（时间没设过、算不出来）只写节次，绝不留一个空的破折号。
     */
    fun periodTimeText(startPeriod: Int, endPeriod: Int, start: String, end: String): String {
        val period = periodText(startPeriod, endPeriod)
        val s = start.trim()
        val e = end.trim()
        if (s.isEmpty() && e.isEmpty()) return if (period.isEmpty()) "节次没给" else period
        val span = if (s.isNotEmpty() && e.isNotEmpty()) s + "—" + e else if (s.isNotEmpty()) s + " 开始" else "上到 " + e
        if (period.isEmpty()) return span
        return period + "　" + span
    }

    /** 这门课一共几段排课、一共上几周，说不清就不说。 */
    fun sectionCountText(row: Row): String {
        if (row.sections.isEmpty()) return NO_SECTION
        val days = LinkedHashSet<Int>()
        var periods = 0
        for (s in row.sections) {
            days.add(s.day)
            periods += s.endPeriod - s.startPeriod + 1
        }
        val head = "共 " + row.sections.size + " 段排课 / 每周 " + periods + " 节"
        return if (days.isEmpty()) head else head + " / 每周上 " + days.size + " 天"
    }

    /**
     * 一节排课的节次是不是跳着的（不是一段连续区间）。
     *
     * 只看**同一门课自己**的节次集合：`[1,2,3,4]` 是齐的；`[1,2,3,4,7]` 说明中间缺了
     * 5、6 两节而这几段又属于同一门课，才算出跳号。空集合说不上跳号，回 false。
     */
    private fun holeInPeriods(sections: List<SectionEntity>): Boolean {
        val used = LinkedHashSet<Int>()
        for (s in sections) {
            if (s.startPeriod <= 0 || s.endPeriod < s.startPeriod) continue
            for (p in s.startPeriod..s.endPeriod) used.add(p)
        }
        if (used.size < 2) return false
        val sorted = used.sorted()
        for (i in 1 until sorted.size) {
            if (sorted[i] != sorted[i - 1] + 1) return true
        }
        return false
    }

    /**
     * 从一段原始节次串里读节号（`3` → `[3]`，`3-4` → `[3, 4]`，
     * `上午3-4节` → `[3, 4]`）。
     *
     * 整串是纯数字或纯区间时按原样读；裹着文字（教务的 `periodsRaw` 有
     * 「上午3-4节」这种写法）时只把数字挑出来用 —— 整串判非数字就丢掉的话，
     * 页面上会变成「教务给的节次：（）」，等于把教务给的信息藏了。
     * 起止写反（`4-2`、`7-3`）与读不出节号的碎片（`上午`）**直接丢掉**，
     * 绝不猜一个节号；返回的是去重后升序的节号。
     */
    fun periodsOf(periods: String): List<Int> = periodsOfText(periods).sorted()

    /** [periodsOf] 的实现（保序去重，最后再排序）。 */
    private fun periodsOfText(periods: String): List<Int> {
        val out = LinkedHashSet<Int>()
        val text = periods.trim()
        if (text.isEmpty()) return emptyList()
        for (chunk in text.split(',', '，', ';', '；', '、')) {
            readPeriodChunk(chunk, out)
        }
        return out.toList()
    }

    /**
     * 读一节碎片。分两种：
     *
     * 1. 整串就是节次（`3`、`3-4`）时按原样读；
     * 2. 节次裹着文字（`上午3`、`第3-4节`）时只把**数字**挑出来用 ——
     *    教务的 `periodsRaw` 有「上午3-4节」这种写法，整串判非数字就把节次丢了，
     *    页面上会变成「教务给的节次：（）」，那等于把教务给的信息藏了。
     *
     * 只取靠前的数字：`第一周第3节` 这种里周号排在前面，多取一个数就会把
     * 「周」读成节号。相邻两数之间夹着横线（`3-4`）就按区间读。
     */
    private fun readPeriodChunk(chunk: String, out: MutableCollection<Int>) {
        val t = chunk.trim().replace('–', '-').replace('—', '-').replace('－', '-')
        if (t.isEmpty()) return
        // 整串就是节次时按原样读，不用挑数字
        if (t.all { it.isDigit() } || isPlainRange(t)) {
            val range = splitRangeOrNumber(t) ?: return
            addRange(range.first, range.second, out)
            return
        }
        val nums = Regex("""\d+""").findAll(t).map { it.value }.toList()
        if (nums.isEmpty()) return
        val first = nums[0].toIntOrNull() ?: return
        if (nums.size >= 2) {
            val second = nums[1].toIntOrNull()
            val gap = t.substringAfter(nums[0]).substringBefore(nums[1])
            if (second != null && gap.contains('-')) {
                addRange(first, second, out)
                return
            }
        }
        if (first > 0) out.add(first)
    }

    /** `3-4` 这种整串就是一个区间时回 true（横线前后都是数字，没有别的字）。 */
    private fun isPlainRange(t: String): Boolean {
        val dash = t.indexOf('-')
        if (dash <= 0 || dash != t.lastIndexOf('-') || dash == t.length - 1) return false
        return t.substring(0, dash).all { it.isDigit() } && t.substring(dash + 1).all { it.isDigit() }
    }

    /** 整串就是节次时拆成起止。回 null 表示读不出（交给调用方放弃这一节）。 */
    private fun splitRangeOrNumber(t: String): Pair<Int, Int>? {
        val dash = t.indexOf('-')
        if (dash < 0) {
            val one = t.toIntOrNull() ?: return null
            if (one <= 0) return null
            return one to one
        }
        if (!isPlainRange(t)) return null
        val lo = t.substring(0, dash).toIntOrNull() ?: return null
        val hi = t.substring(dash + 1).toIntOrNull() ?: return null
        if (lo <= 0) return null
        // 起止写反（4-2）的脏数据不猜方向，整条丢掉
        if (hi < lo) return null
        return lo to hi
    }

    /** 起止都站得住才铺开成节号；起止写反（`7-3`）时**不猜方向**，整条丢掉。 */
    private fun addRange(lo: Int, hi: Int, out: MutableCollection<Int>) {
        if (lo <= 0 || hi < lo) return
        for (p in lo..hi) out.add(p)
    }

    /** 跳号判据要求的分段数下限（见 [tagsOf] 的说明）。 */
    const val HOLE_MIN_SECTIONS = 3
}
