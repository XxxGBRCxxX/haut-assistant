package com.haut.assistant.data.model

/**
 * 学期标识：「学年 + 学期」。这两个值就是正方教务接口的 xnm / xqm 入参，
 * 所以它们必须原样保存 —— 不要在这里做「2023-2024 学年」这种美化，
 * 美化过的字符串再拼回去经常差一格（教务用的是 2023 而不是 2023-2024）。
 */
data class Semester(
    val xnm: String,
    val xqm: String,
    /** 这一个学期的第一周周一，yyyy-MM-dd。用户第一次拉到课表时按当天推算，可手改。 */
    val startDate: String = ""
) {
    /**
     * 界面上显示用的人话。**两个字段都空时说「未设置学年学期」而不是拼出空括号**：
     * 没登录 / 还没选过学期时，拼出来的 `学年 学期()` 里那个空括号看着像程序坏了，
     * 而且用户不知道该干什么 —— 「未设置学年学期」至少是一句能读懂的状态。
     */
    val label: String
        get() = if (xnm.isBlank() && xqm.isBlank()) {
            "未设置学年学期"
        } else {
            "${Semester.yearLabel(xnm)} ${Semester.termLabel(xqm)}"
        }

    val shortLabel: String get() = Semester.termLabel(xqm)

    /**
     * 课表顶部那颗「学期」按钮上写的短名。
     *
     * 全称（`2026-2027 学年 第一学期`）在那一栏里放不下 —— 那颗按钮封顶 104dp、字是 11sp，
     * 大约只放得下 9 个汉字，全称会被截成 `2026-2027 学年 第…`，看着像坏了一半。
     * 这里把学年收成两位、去掉「学年」两字（`26-27 第一学期`，实测能完整放下），
     * 全称在下拉菜单里一点就能看见。
     */
    val chipLabel: String
        get() {
            if (xnm.isBlank() && xqm.isBlank()) return label
            val years = Semester.shortYears(xnm)
            val term = Semester.termLabel(xqm)
            return if (years.isBlank()) term else "$years $term"
        }

    /** 接口按这个 key 缓存 */
    val key: String get() = "$xnm-$xqm"

    companion object {
        /** 教务的 xqm 编码：3=第一学期，12=第二学期，16=第三学期（小学期） */
        fun termLabel(xqm: String): String = when (xqm.trim()) {
            "" -> "学期"          // 空串不能拼成「学期()」，见 Semester.label 的说明
            "3" -> "第一学期"
            "12" -> "第二学期"
            "16" -> "第三学期"
            else -> "学期($xqm)"
        }

        /**
         * 学年的人话写法。
         *
         * 接口认的 `xnm` 是**单年**（`2026`，见 [guess] 的实测记录），页面上的人话是
         * 跨年写法（`2026-2027`）。两种写法都可能传进来（老偏好里存过带横杠的），
         * 所以这里两种都要能显示成人话：带横杠的原样用，单年的补成跨年。
         */
        fun yearLabel(xnm: String): String {
            val t = xnm.trim()
            if (t.isEmpty()) return "学年"
            if (t.contains("-")) return "$t 学年"
            val y = t.toIntOrNull() ?: return "$t 学年"
            return "$y-${y + 1} 学年"
        }

        /**
         * 「2026-2027 学年」与单年写法「2026」都收成两位写法 `26-27`（[chipLabel] 用）。
         *
         * 四位年一个都认不出来时回**空串**，不猜：调用方会退成只显示学期，
         * 而不是拼一个假年份出来。
         */
        fun shortYears(xnm: String): String {
            val t = xnm.trim()
            val span = Regex("""(\d{4})\D+(\d{4})""").find(t)
            if (span != null) {
                return span.groupValues[1].takeLast(2) + "-" + span.groupValues[2].takeLast(2)
            }
            val one = Regex("""\d{4}""").find(t) ?: return ""
            val y = one.value.toInt()
            return one.value.takeLast(2) + "-" + (y + 1).toString().takeLast(2)
        }

        /**
         * 按当前日期猜一个默认学期（9 月之后算秋季，其余算春季）。
         *
         * **`xnm` 必须是单年**（`2026`），这是 2026-10-13 用真账号在教务上量出来的：
         * `xnm=2026&xqm=3` 回 33316 字节、21 门课；`xnm=2026-2027&xqm=3` 只回 **4 字节 `null`**。
         * 也就是说带横杠的跨年写法**查不到东西**，而界面上只会显示「这个学期没有课」——
         * 把「查错了」说成「没有课」是最气人的错，所以这里绝不能再回带横杠的写法。
         *
         * 真正可靠的来源是从教务页面上读（[com.haut.assistant.net.api.SemesterForm]），
         * 这里只是「还没连上教务」时的最后兜底。
         */
        fun guess(now: java.util.Calendar = java.util.Calendar.getInstance()): Semester {
            val y = now.get(java.util.Calendar.YEAR)
            val m = now.get(java.util.Calendar.MONTH) + 1
            return if (m in 8..12) Semester("$y", "3") else Semester("${y - 1}", "12")
        }

        /** 教务下拉框里常见的近几学年，供用户手选。值同样是**单年**（接口要的写法）。 */
        fun recentYears(now: java.util.Calendar = java.util.Calendar.getInstance()): List<String> {
            val y = now.get(java.util.Calendar.YEAR)
            return (0..3).map { "${y - it}" }
        }

        val TERMS: List<Pair<String, String>> = listOf(
            "3" to "第一学期",
            "12" to "第二学期",
            "16" to "第三学期"
        )
    }
}

/** 星期几。教务的 xqj 字段是 1..7（周一..周日），这里原样保存。 */
enum class Weekday(val num: Int, val label: String, val short: String) {
    MON(1, "周一", "一"),
    TUE(2, "周二", "二"),
    WED(3, "周三", "三"),
    THU(4, "周四", "四"),
    FRI(5, "周五", "五"),
    SAT(6, "周六", "六"),
    SUN(7, "周日", "日");

    companion object {
        /** 认不出回 null —— **绝不默认成周一**，那会把周日的课画到周一那一列 */
        fun of(num: Int): Weekday? = entries.firstOrNull { it.num == num }
        /** 界面上课表固定的七列顺序 */
        val WEEK: List<Weekday> = listOf(MON, TUE, WED, THU, FRI, SAT, SUN)
        /** 周末高亮用 */
        val WEEKEND: Set<Weekday> = setOf(SAT, SUN)
    }
}

/**
 * 课程的一段安排（教务叫「课表行」）：某天、某几节、某几周、某个教室。
 * 一门课通常有多段（周三 3-4 节 + 周五 1-2 节）。
 */
data class CourseSection(
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    /** 周次，紧凑写法，如 "1-8,10-16" */
    val weeks: String = "",
    /** 节次原始值，如 "3-4"，解析不出来时留空，界面上不显示时间 */
    val periodsRaw: String = "",
    val room: String = "",
    val teacher: String = ""
) {
    val valid: Boolean
        get() = day in 1..7 && startPeriod >= 1 && endPeriod >= startPeriod

    val periodLabel: String get() = "$startPeriod-$endPeriod 节"

    /** 参与冲突判断的键：同一天同一节课才算可能冲突 */
    val slotKey: String get() = "$day@$startPeriod-$endPeriod"
}

/**
 * 课程。**这是本地真相**：从教务拉回来的课也同样存下来，
 * 用户改过的部分（自定义时间、颜色、提醒）绝不因为「重新拉取课表」被清掉。
 */
data class Course(
    val id: Long = 0,
    /** 归属账号；本地自己加的课也挂在当前账号下面 */
    val accountId: Long = 0,
    val name: String,
    /** 教务的课程代码 kch，手工加的课为空 */
    val code: String = "",
    val teacher: String = "",
    val credit: String = "",
    val sections: List<CourseSection> = emptyList(),
    /** 本地手加的课；重新拉取教务课表时**不动**它们 */
    val isLocal: Boolean = false,
    /** 自定义时间覆盖 */
    val override: com.haut.assistant.core.time.TimeEngine.CourseOverride = com.haut.assistant.core.time.TimeEngine.CourseOverride(),
    /** 课前提醒开关 */
    val remindEnabled: Boolean = false,
    /** 提前多少分钟提醒 */
    val remindMinutes: Int = 15,
    /** 用户手选的颜色（ARGB）；0 表示按课程名哈希自动取色 */
    val colorOverride: Int = 0,
    val semester: Semester = Semester("", ""),
    val note: String = ""
) {
    /** 这门课出现在哪几天 */
    val days: List<Int> get() = sections.map { it.day }.distinct().sorted()

    /** 所有安排里出现过的周次并集（认不出的周次串贡献不了周号，所以这里只能算「说得出来的」） */
    val allWeeks: Set<Int>
        get() = sections.flatMap { com.haut.assistant.core.time.WeekParser.weeks(it.weeks) }.toSortedSet()

    /**
     * 这一周会不会上。
     *
     * **周次写了但认不出时按「会上」算**（[com.haut.assistant.core.time.WeekParser.mayOccur]）：
     * 这个判据的用途是「本周有哪几门课」「下一节课是什么」，漏掉一门课的代价比多列一门高一档。
     * 反过来找空教室不能用这个 —— 那边未认出的必须按有课算，见 `timetable/FreeRoom.kt`。
     */
    fun occursInWeek(week: Int): Boolean =
        sections.any { com.haut.assistant.core.time.WeekParser.mayOccur(it.weeks, week) }
}
