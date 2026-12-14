package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Weekday

/**
 * 课程详情页的纯逻辑（零 Android、零 Compose）。
 *
 * ## 这一层只做一件事：把真的有的东西说成人话
 * 页面上的每一个字都必须能追到本机的某一条数据（[Course] 及其分段，
 * 加上调用方从 `GradeEntity` 里读来的课程性质）。**这里没有任何默认值兜底** ——
 * 取不到就是取不到，函数回空串，让界面把那一行整个去掉或者如实写
 * [NOT_GIVEN]，绝不画一行看起来像真的的假信息。
 *
 * ## 为什么人话都写在这里
 * 「地点」「上课时间」「老师」要放在页首大字栏里，而详情的栏目里又要各出现一次。
 * 如果两处各自拼字符串，早晚会出现「页首写 教三楼305、下面写 教三楼 305」这种
 * 不一致。所以拼接规则只有这一处，页面只负责挑字号。
 */
object CourseDetailText {

    /**
     * 教务真的没给这一项时说的话。
     *
     * 「本机也读不到」与「教务没给」在本工程里是同一句：课表是一次性从教务拉回来
     * 落进本机 Room 的，本机没有的字段就是教务没给过的字段。所以这里只有一句，
     * 不编第二种说法让用户以为换个地方就有。
     */
    const val NOT_GIVEN = "教务那边没给这一项"

    /** 一个分段都没有时说的话（与全部课程页同一句，用户两页看到的是一回事）。 */
    const val NO_SECTION = "这门课还没有排课"

    /** 一节课算不出时刻时说的话。 */
    const val NO_TIME = "时刻算不出"

    /** 这门课的时间单独设过时的落款。 */
    const val CUSTOM_RULE = "这门课的时间是单独设的，不跟全局作息走"

    /** 跟随全局作息时的落款。 */
    const val GLOBAL_RULE = "时刻按全局时间规则算的，不是教务给的；改规则会跟着变"

    /** 节次与时刻之间那个全角空格的分隔（页面上两栏对齐用）。 */
    private const val GAP = "　"

    /**
     * 页首大字栏要用的东西。
     *
     * @param overrideEmpty 这门课有没有单独设过时间（取 `course.override.empty`）。
     *   用来决定 [ruleNote] 说哪一句。
     */
    data class Facts(
        val name: String,
        val teacher: String,
        val code: String,
        val overrideEmpty: Boolean
    )

    /** 一节课在页首栏里的一行：星期几、第几节到第几节、几点开始几点结束。 */
    data class SlotLine(
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val start: String,
        val end: String,
        val room: String
    )

    /** 详情栏目里的一行。 */
    data class Field(val label: String, val value: String)

    /** 一门课的详情用得到的全部人话。 */
    data class Detail(
        val facts: Facts,
        val lines: List<SlotLine>,
        val countText: String,
        val ruleNote: String,
        val fields: List<Field>,
        val weekdayCount: Int,
        val weekSet: Set<Int>
    )

    /**
     * 页首那三样「最要紧的」。
     *
     * 只做三件事：名字为空时给一个**能看出是缺的**名字（而不是空标题）、
     * 教师和课程代码去空白。
     */
    fun factsOf(course: Course): Facts = Facts(
        name = course.name.trim().ifBlank { "教务没给课程名" },
        teacher = course.teacher.trim(),
        code = course.code.trim(),
        overrideEmpty = course.override.empty
    )

    /**
     * 把课的分段配上**已经算好的时刻**。
     *
     * @param slots 调用方用 [com.haut.assistant.ui.timetable.WeekLayout.slotsOf]
     *   一次算全的那一份（**本函数绝不自算时间**：同一天两段时逐段算会让两段
     *   都从本半天段的基准时间起算，页面上就会出现「第 1 节和第 3 节都是 08:30」）。
     *   按 `课程 id#分段 key` 取；取不到的那一段只写节次。
     *
     * 返回的顺序原样保留 [Course.sections] 的顺序（仓库已经按星期、开始节次排过），
     * 不在这里再排一次，免得两处的次序不一样。
     */
    fun linesOf(course: Course, slots: List<TimeEngine.Slot>): List<SlotLine> {
        val byKey = slots.associateBy { it.key }
        val prefix = course.id.toString() + "#"
        return course.sections.map { s ->
            val slot = byKey[prefix + s.slotKey]
            SlotLine(
                day = s.day,
                startPeriod = s.startPeriod,
                endPeriod = s.endPeriod,
                start = slot?.start.orEmpty(),
                end = slot?.end.orEmpty(),
                room = s.room.trim()
            )
        }
    }

    /** 一门课一共几段、每周几节、每周上几天。一段都没有时如实说没排课。 */

    /**
     * **今天在哪上课**（2026-11-30 用户要求）。
     *
     * 用户原话：「根据今天是周几显示今天的上课位置，如一些课周一在 A 教室，周二在 B 教室」。
     * 所以这里按**今天这个星期几**从分段里挑，而不是把整门课的教室糊成一句。
     *
     * 三种情况分开说：
     * 1. 今天有、这周也上 → `今天 3-4 节 · 08:30–10:00 · 教三楼305`
     * 2. 今天有、但这一周不上（周次没覆盖）→ 如实说「这周不上」，并给出它的周次
     * 3. 今天没有这门课 → `今天（周四）没这门课`
     *
     * @param today 1..7；传 0 或越界就回空串（调用方本来也不该画那一行）
     */
    fun todayLine(course: Course, today: Int, week: Int, slots: List<TimeEngine.Slot>): String {
        if (today !in 1..7) return ""
        val lines = linesOf(course, slots).filter { it.day == today }
        if (lines.isEmpty()) {
            val name = Weekday.of(today)?.label ?: ("第 " + today + " 天")
            return "今天（" + name + "）没这门课"
        }
        // 今天有课：看这一周上不上
        val hit = lines.firstOrNull { isOnWeek(course, it, week) }
        if (hit != null) {
            val period = periodsText(hit.startPeriod, hit.endPeriod)
            val span = if (hit.start.isNotBlank() && hit.end.isNotBlank())
                spanText(hit.start, hit.end) else ""
            return listOf(
                "今天 " + period, span,
                hit.room.ifBlank { "教室" + NOT_GIVEN }
            ).filter { it.isNotBlank() }.joinToString(" · ")
        }
        // 今天有安排但这周不上：把它的周次说出来，别只说「没课」
        val weeks = course.sections.filter { it.day == today }
            .map { it.weeks.trim() }.filter { it.isNotBlank() }.distinct()
        val weekText = if (weeks.isEmpty()) "每周" else weeks.joinToString("、")
        return "今天有这门课，但第 " + week + " 周不上（安排在第 " + weekText + " 周）"
    }

    /** 这一段在这一周上不上（空周次按「每周」，与课表网格同一口径）。 */
    private fun isOnWeek(course: Course, line: SlotLine, week: Int): Boolean {
        if (week <= 0) return true
        val sec = course.sections.firstOrNull {
            it.day == line.day && it.startPeriod == line.startPeriod && it.endPeriod == line.endPeriod
        } ?: return true
        // 空串 = 每周；**认不出的写法按会上算**（宁可多报一次，不许把学生的课说没了）
        return com.haut.assistant.core.time.WeekParser.mayOccur(sec.weeks, week)
    }

    fun countText(lines: List<SlotLine>): String {
        if (lines.isEmpty()) return NO_SECTION
        var periods = 0
        val days = LinkedHashSet<Int>()
        for (l in lines) {
            days.add(l.day)
            periods += l.endPeriod - l.startPeriod + 1
        }
        return "共 " + lines.size + " 段排课 / 每周 " + periods + " 节 / 每周上 " + days.size + " 天"
    }

    /** 有没有哪一段算不出时刻。有一段落款要改成「有 n 段算不出时刻」，不能只说好听的。 */
    fun missingTimeCount(lines: List<SlotLine>): Int =
        lines.count { it.start.trim().isEmpty() || it.end.trim().isEmpty() }

    /**
     * 时刻的落款：单独设过、全局规则，都是两种都要说清的口径。
     *
     * **这里不再追加「有 n 段算不出时刻」**：页首那一栏已经用
     * [missingTimeCount] 把这件事说了一遍，落款里再说一次是同一件事说两遍
     * （用户这一批专门要求精简）。本函数只管「作息从哪来」这一件事。
     */
    fun ruleNote(overrideEmpty: Boolean, missing: Int): String {
        if (overrideEmpty) return GLOBAL_RULE
        return CUSTOM_RULE
    }

    /** 课表的作息是从哪来的（全局规则）。 */
    const val RULE_SOURCE = "全校作息在设置里，不在这门课上"

    /**
     * 页首栏的一行：`周三　第 3-4 节　08:30—10:00`，地点另外给（页首要它单独一行）。
     *
     * 时刻缺一个就只写有的那一个，两个都缺就只写节次；节次也说不清时写
     * [NOT_GIVEN] —— **不留一个空的破折号**给用户猜。
     */
    fun slotLineText(line: SlotLine): String {
        val day = Weekday.of(line.day)?.label ?: "第 " + line.day + " 天（教务给的星期号认不出）"
        val period = periodsText(line.startPeriod, line.endPeriod)
        val span = spanText(line.start, line.end)
        val parts = ArrayList<String>(3)
        parts.add(day)
        if (period.isNotEmpty()) parts.add(period)
        if (span.isNotEmpty()) parts.add(span)
        if (parts.size == 1) return day + GAP + NOT_GIVEN
        return parts.joinToString(GAP)
    }

    /** `第 3-4 节` / `第 3 节`；节次不成立时回空串。 */
    fun periodsText(start: Int, end: Int): String {
        if (start <= 0) return ""
        if (end < start) return "第 " + start + " 节"
        if (start == end) return "第 " + start + " 节"
        return "第 " + start + "-" + end + " 节"
    }

    /** `08:30—10:00`；只有一个时回那一个 + 说明，两个都没有时回空串。 */
    fun spanText(start: String, end: String): String {
        val s = start.trim()
        val e = end.trim()
        if (s.isEmpty() && e.isEmpty()) return ""
        if (s.isEmpty()) return "上到 " + e
        if (e.isEmpty()) return s + " 开始"
        return s + "—" + e
    }

    /**
     * 这门课的地点。
     *
     * 只认本机分段上的教室：[Course] 没有单独的「缺教室」信息，分段里的空串
     * 就是教务没填。所有分段都是同一间时回那一间；分段各有各的教室时**全列出来**
     * 并带上节次 —— 只写第一间会让用户以为整门课都在那间教室。
     */
    /**
     * 一天一行：周几 / 第几节 / 时刻 / 这天的教室（2026-12-01 用户要求）。
     *
     * 「信息只显示一遍」：页首地点只写唯一那间；分段各有各的教室时，
     * 教室跟着这一天走，不再单列一行。
     */
    fun dayLine(line: SlotLine): String {
        val base = slotLineText(line)
        val r = line.room.trim()
        return if (r.isEmpty()) base else base + " · " + r
    }

    /** 页首「地点」：只有所有分段同一间教室时才回它；各天不同回空串（让调用方提示「见上课时间」）。 */
    fun roomHead(lines: List<SlotLine>): String {
        val rooms = lines.map { it.room.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (rooms.size == 1) rooms.first() else ""
    }

    /** 各天教室不同时页首那一行的说明。 */
    const val ROOMS_VARY_HINT = "各天不同，见下面的上课时间"

    fun roomText(lines: List<SlotLine>): String {
        if (lines.isEmpty()) return ""
        val rooms = lines.map { it.room.trim() }.filter { it.isNotEmpty() }.distinct()
        if (rooms.isEmpty()) return ""
        if (rooms.size == 1) return rooms.first()
        return lines
            .filter { it.room.trim().isNotEmpty() }
            .joinToString("；") { slotLineText(it) + " 在 " + it.room.trim() }
    }

    /** 哪些分段压根没写教室 —— 页面上要能说清「这门课有 n 段没写地点」。 */
    fun missingRoomCount(lines: List<SlotLine>): Int = lines.count { it.room.trim().isEmpty() }

    /**
     * `1-8 周（单）` 这种；空串表示每周都上。
     *
     * 单双周要带括号。带单双周的写法里，周号在 [WeekParser] 那边已经被过滤成
     * 单周或双周，直接反写会得到「1,3,5,7」这种一长串；所以这里把单双标记
     * 去掉再解析一次，拿它原本的区间（「1-8」），再挂上括号里的「单」或「双」。
     * 用户要看的是「这门课哪几周上」，区间比逐个数字更容易一眼读懂。
     */
    fun weeksHuman(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "每周都上"
        val parsed = WeekParser.parse(text)
        if (parsed.weeks.isEmpty()) return "每周都上"
        val base = WeekParser.weeks(withoutParity(text))
        val body = WeekParser.format(if (base.isNotEmpty()) base else parsed.weeks)
        if (body.isEmpty()) return "每周都上"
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

    /**
     * 详情页上「这一串周次我没认出来」的写法。
     *
     * 与 [weeksHuman] 的差别只有一处：那个函数认不出时也回「每周都上」
     * （全部课程页要的是短句），而详情页把「没认出来」这件事**明说出来** ——
     * 详情页是用户拿来核对的地方，只说「每周都上」会让他以为自己填错了。
     */
    fun weeksDetail(raw: String): String {
        val text = raw.trim()
        val head = weeksHuman(text)
        if (text.isEmpty()) return head
        val normalized = WeekParser.normalize(text)
        if (normalized.isBlank()) return head
        if (WeekParser.parse(normalized).ok) return head
        return normalized + "（这一串没认出周次，课表上按每周都上处理）"
    }

    /** 页面顶部一句：这门课是什么样的课。只为提醒用户「详情都在下面」，不写广告词。 */
    const val PAGE_HEAD = "这门课的地点、上课时间、老师放在最上面，下面按栏目列完整信息。"

    /** 页首三栏的栏名。 */
    const val HEAD_ROOM = "地点"
    const val HEAD_TIME = "上课时间"
    const val HEAD_TEACHER = "老师"

    /** 页首那栏地点为空时的说明。 */
    const val NO_ROOM_HINT = "教务没填教室"

    /**
     * 课程性质。
     *
     * 课表接口**不给**这个字段（`CourseEntity` 上没有），只有成绩表
     * `GradeEntity.kcxz`（课程性质）/ `GradeEntity.kclb`（课程类别）里才有。
     * 所以调用方按课程代码去成绩表里找一条，找到就传进来，找不到就传空。
     *
     * 空串一律回 [NOT_GIVEN]，**绝不从课名里猜「这是选修还是必修」** ——
     * 猜错会让用户按错的类别去凑学分。
     */
    fun natureText(kcxz: String, kclb: String): String {
        val parts = ArrayList<String>(2)
        if (kcxz.isNotBlank()) parts.add(kcxz.trim())
        if (kclb.isNotBlank()) parts.add(kclb.trim())
        if (parts.isEmpty()) return NOT_GIVEN
        return parts.joinToString(" / ")
    }

    /**
     * 成绩表里那条记录是哪个学期的，给课程性质那句当落款用。
     *
     * 直接用成绩实体上那对 `xnm` / `xqm`，**不另写一套学年学期的说法**：
     * 界面别处（学期那一栏）用的是同一个 [com.haut.assistant.data.model.Semester]，
     * 两处口径必须一样。两个都空时只写「成绩表」。
     *
     * **两个都空时在进 Semester 之前就返回**：Semester 自己在两边都空时给的
     * label 是「未设置学年学期」，挂在「成绩表：」后面变成一句占位置的噪声。
     */
    fun natureSource(xnm: String, xqm: String): String {
        if (xnm.isBlank() && xqm.isBlank()) return "成绩表"
        val semester = com.haut.assistant.data.model.Semester(xnm.trim(), xqm.trim())
        val label = semester.label.trim()
        if (label.isEmpty()) return "成绩表"
        return "成绩表：" + label
    }

    /**
     * 课程性质那一行；成绩表里没有这门课的记录时回 null，界面据此把这一行整条去掉
     * （而不是在栏目里写一句大白话占位置 —— 「哪一栏没有」这件事用一句
     * [NATURE_NOTE] 统一说一次就够了）。
     */
    fun natureField(kcxz: String, kclb: String): Field? {
        val value = natureText(kcxz, kclb)
        if (value == NOT_GIVEN || value.isBlank()) return null
        return Field("课程性质", value)
    }

    /**
     * 作者按：课程性质这一栏为什么可能是空的 —— 这句必须写在页面上。
     *
     * 判据来自真实的数据面：教务的**课表接口不给课程性质**（`CourseEntity`
     * 上没有这个字段），它只出现在**成绩接口**的 `kcxz` / `kclb` 里。
     * 所以一门还没出成绩、或者成绩还没拉过的课，这一栏就是查不到 ——
     * 不是应用漏了，也不是教务没开这门课。
     */
    const val NATURE_NOTE =
        "课程性质教务的课表接口不给，它只出现在成绩记录里；没拉过成绩的课查不到这一项。"

    /**
     * 上课班级。
     *
     * 课表接口的字段里**没有任何一处写班级**（`CourseEntity` / `SectionEntity`
     * 都没有，教务的课表 JSON 里也没有），所以这里回 [NOT_GIVEN]。
     * 真想知道就让他们回教务系统看。
     */
    fun classText(): String = NOT_GIVEN

    /** 选了哪些班级在教务那边有，本机课表里没有 —— 这句要写出来，不是留白。 */
    const val CLASS_NOTE = "上课班级本机课表里没有这个字段，要看班级得回教务系统"

    /**
     * 备注里如果用户自己写了班级（含「班」字的那一段），把它挑出来。
     *
     * 判据只要一个：「备注里含「班」字」。这是**用户自己填的字**，
     * 挑出来时按原样显示并标出处（[NOTE_SOURCE]），不冒充教务给的班级。
     * 备注里没有就回空串，界面上连这一行都不出现。
     */
    fun classFromNote(note: String): String {
        val t = note.trim()
        if (t.isEmpty() || !t.contains("班")) return ""
        for (part in t.split('\n', '；', ';', '，', ',', '。')) {
            val f = part.trim()
            if (f.isNotEmpty() && f.contains("班")) return f
        }
        return ""
    }

    /** [classFromNote] 挑出来的那一段的出处。 */
    const val NOTE_SOURCE = "这条是从你自己写的备注里挑出来的，不是教务给的"

    /**
     * 完整信息那几栏。**只放本机真的有的东西**：算不出、没填的一律不进这个表，
     * 由界面自己决定是整行去掉还是写一句 [NOT_GIVEN]。
     *
     * 课程性质**故意不在这里**：它只可能来自成绩表（见 [NATURE_NOTE]），
     * 是调用方读了一次数据库才有的东西。由调用方用 [natureField] 单独拿一条，
     * 插到 [FORM_FIELDS] 里「课程性质」该在的位置上。
     *
     * 顺序是「用户最常问的先」：课程性质（若查到）→ 学分 → 学时 → 周次 → 班级。
     */
    fun fieldRows(course: Course, weekSet: Set<Int>): List<Field> {
        val out = ArrayList<Field>(8)
        if (course.code.trim().isNotEmpty()) out.add(Field("课程代码", course.code.trim()))
        // 2026-11-08：学分不再在「完整信息」里重复一遍 —— 详情页顶部的条目卡已经有了。
        val hours = com.haut.assistant.ui.timetable.CourseBlockText.hoursText(course.sections)
        if (hours.isNotEmpty()) out.add(Field("每周学时", hours))
        out.add(Field("上课周次", weeksHuman(weeksRaw(course))))
        if (weekSet.isNotEmpty()) out.add(Field("一共几周有课", weekSet.size.toString() + " 周"))
        out.add(Field("上课班级", classText()))
        return out
    }

    /**
     * 这一页会出现的栏目名，按显示顺序排好。
     *
     * 页面拿它决定**是不是要给没查到的那一栏留位置**：一个都没查到（比如手工加的
     * 临时课）时，这里一项都不用画，页面只在栏里写一句 [NOT_GIVEN] 说明。
     */
    val FORM_FIELDS: List<String> = listOf(
        "课程性质", "课程代码", "学分", "每周学时", "上课周次", "一共几周有课", "上课班级"
    )

    /**
     * 这门课所有分段的周次合成一句。
     *
     * 与全部课程页同一套办法：各段原文用逗号接起来交给 [WeekParser] 解析一遍，
     * 去重与排序都由它负责；一段都没写周次（或都认不出）时回「每周都上」——
     * 那正是课表本来的行为。
     */
    fun weeksRaw(course: Course): String {
        val raws = ArrayList<String>(course.sections.size)
        for (s in course.sections) {
            val t = s.weeks.trim()
            if (t.isNotEmpty()) raws.add(t)
        }
        if (raws.isEmpty()) return ""
        return raws.joinToString(",")
    }

    /**
     * 这一门课一共上到第几周。认不出周次时回**空集合**（界面就不显示这一栏），
     * 不把「每周都上」硬说成「一共 16 周」。
     */
    fun weekSetOf(course: Course): Set<Int> {
        val raw = weeksRaw(course)
        if (raw.trim().isEmpty()) return emptySet()
        val parsed = WeekParser.parse(raw)
        if (!parsed.ok) return emptySet()
        return parsed.weeks
    }

    /** 分段上写的老师（可能跟课程级教师不同）。取不到就回空表，不拿课程教师顶上。 */
    fun teachersOf(course: Course): List<String> =
        course.sections.map { it.teacher.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * 页首那栏「老师」怎么写。
     *
     * 课程级教师和分段级教师**都列**：教务有时把两处写成不同的人（换老师、
     * 主讲 + 助教），只显示一处就会漏掉另一个。两处都没有时回 [NOT_GIVEN]。
     */
    fun teacherText(course: Course, sectionTeachers: List<String>): String {
        val parts = ArrayList<String>(2)
        val top = course.teacher.trim()
        if (top.isNotEmpty()) parts.add(top)
        for (t in sectionTeachers) {
            if (t != top) parts.add(t)
        }
        if (parts.isEmpty()) return NOT_GIVEN
        return parts.joinToString(" / ")
    }

    /**
     * 详情整体的组装；页面拿它一次画完，不自己拼字符串。
     *
     * @param natureField 从成绩表里查到的课程性质那一行（见 [natureField]）；
     *   没查到就传 null，这一栏的位置留给页面统一说明（见 [NATURE_NOTE]）。
     * @param overrideEmpty 这门课有没有单独设过时间（`course.override.empty`）。
     */
    fun detailOf(
        course: Course,
        slots: List<TimeEngine.Slot>,
        natureField: Field?,
        weekSet: Set<Int>,
        overrideEmpty: Boolean
    ): Detail {
        val lines = linesOf(course, slots)
        val fields = ArrayList<Field>(8)
        if (natureField != null) fields.add(natureField)
        fields.addAll(fieldRows(course, weekSet))
        return Detail(
            facts = factsOf(course),
            lines = lines,
            countText = countText(lines),
            ruleNote = ruleNote(overrideEmpty, missingTimeCount(lines)),
            fields = fields,
            weekdayCount = lines.map { it.day }.distinct().size,
            weekSet = weekSet
        )
    }

    /** 分段上的节次原文（`3-4`），界面上要能核对教务给的到底是什么。 */
    fun periodsTextOf(section: CourseSection): String =
        periodsText(section.startPeriod, section.endPeriod)
}
