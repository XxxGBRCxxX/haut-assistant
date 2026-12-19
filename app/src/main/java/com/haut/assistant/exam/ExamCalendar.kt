package com.haut.assistant.exam

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 考证日历的纯数据与规则。
 *
 * 重要：这里的“全国统一时间”只有少数考试有官方固定窗口，而且每年会变；
 * 内置日期一律标 [Event.estimated] = true，界面统一显示“参考时间、以官方通知为准”。
 * 真正可靠的节点是用户自己添加的日期（驾校预约、学校测试站通知等）。
 */
object ExamCalendar {
    enum class Cat(val key: String, val label: String, val url: String, val note: String) {
        MANDARIN("mandarin", "普通话", "https://bm.cltt.org/",
            "普通话由各测试站自行组织，报名、考试、成绩时间以当地测试站和学校通知为准。"),
        NCRE("ncre", "计算机等级", "https://ncre-bm.neea.cn/",
            "全国计算机等级考试（NCRE）每年 3 月、9 月两次，报名时间以省考试院通知为准。"),
        TEACHER("teacher", "教师资格", "https://ntce.neea.edu.cn/",
            "中小学教师资格考试笔试/面试每年上下半年各一次，各省报名截止时间不同。"),
        POSTGRAD("postgrad", "考研", "https://yz.chsi.com.cn/",
            "全国硕士研究生招生考试报名、网上确认、准考证、初试时间以研招网公告为准。"),
        ACCOUNTING("accounting", "会计", "https://kzp.mof.gov.cn/",
            "初级会计职称与注册会计师（CPA）每年各一次，具体以财政部/中注协公告为准。"),
        DRIVING("driving", "驾照", "https://www.122.gov.cn/",
            "驾照考试由驾校和当地车管所安排，没有全国统一报名时间；请添加自己的科目日期。"),
        COMPETITION("competition", "学科竞赛", "https://cy.ncss.cn/",
            "这里收集省级以上学科竞赛的常见节点（以官方通知为准）；校级赛事请自定义。"),
        CUSTOM("custom", "自定义", "", "自己添加的日期，例如普通话测试站报名、驾校科目一或校级竞赛。")
    }

    enum class Stage(val label: String) {
        SIGNUP("报名"), ADMISSION("准考证"), EXAM("考试"), SCORE("成绩"), OTHER("安排")
    }

    data class Event(
        val id: String,
        val cat: Cat,
        val title: String,
        val stage: Stage,
        val date: LocalDate,
        val url: String,
        val note: String,
        val estimated: Boolean,
        val custom: Boolean = false
    )

    fun cat(key: String): Cat = Cat.entries.firstOrNull { it.key == key } ?: Cat.CUSTOM

    /** 参考节点（2026、2027 年）。全部 estimated，不伪装为官方精确日期。 */
    fun builtIn(): List<Event> {
        val out = ArrayList<Event>()
        fun add(cat: Cat, y: Int, m: Int, d: Int, stage: Stage, title: String, url: String? = null) {
            var date = LocalDate.of(y, m, d)
            out.add(Event(
                id = cat.key + "-" + title.hashCode().toString(16) + "-" + date,
                cat = cat,
                title = title,
                stage = stage,
                date = date,
                url = url ?: cat.url,
                note = cat.note,
                estimated = true
            ))
        }
        for (y in 2026..2027) {
            // 普通话：上下半年各一批，实际各测试站差异很大
            add(Cat.MANDARIN, y, 3, 1, Stage.SIGNUP, "普通话水平测试 上半年批次")
            add(Cat.MANDARIN, y, 4, 1, Stage.ADMISSION, "普通话水平测试 上半年批次")
            add(Cat.MANDARIN, y, 4, 12, Stage.EXAM, "普通话水平测试 上半年批次")
            add(Cat.MANDARIN, y, 5, 20, Stage.SCORE, "普通话水平测试 上半年批次")
            add(Cat.MANDARIN, y, 9, 1, Stage.SIGNUP, "普通话水平测试 下半年批次")
            add(Cat.MANDARIN, y, 10, 1, Stage.ADMISSION, "普通话水平测试 下半年批次")
            add(Cat.MANDARIN, y, 10, 18, Stage.EXAM, "普通话水平测试 下半年批次")
            add(Cat.MANDARIN, y, 11, 25, Stage.SCORE, "普通话水平测试 下半年批次")

            // 计算机等级：3 月 / 9 月
            add(Cat.NCRE, y, 1, 5, Stage.SIGNUP, "全国计算机等级考试 上半年")
            add(Cat.NCRE, y, 3, 20, Stage.ADMISSION, "全国计算机等级考试 上半年")
            add(Cat.NCRE, y, 3, 28, Stage.EXAM, "全国计算机等级考试 上半年")
            add(Cat.NCRE, y, 5, 10, Stage.SCORE, "全国计算机等级考试 上半年")
            add(Cat.NCRE, y, 6, 25, Stage.SIGNUP, "全国计算机等级考试 下半年")
            add(Cat.NCRE, y, 9, 15, Stage.ADMISSION, "全国计算机等级考试 下半年")
            add(Cat.NCRE, y, 9, 26, Stage.EXAM, "全国计算机等级考试 下半年")
            add(Cat.NCRE, y, 11, 10, Stage.SCORE, "全国计算机等级考试 下半年")

            // 教师资格：上半年笔试+面试，下半年笔试+面试
            add(Cat.TEACHER, y, 1, 10, Stage.SIGNUP, "中小学教师资格考试 上半年笔试")
            add(Cat.TEACHER, y, 3, 4, Stage.ADMISSION, "中小学教师资格考试 上半年笔试")
            add(Cat.TEACHER, y, 3, 14, Stage.EXAM, "中小学教师资格考试 上半年笔试")
            add(Cat.TEACHER, y, 4, 21, Stage.SCORE, "中小学教师资格考试 上半年笔试")
            add(Cat.TEACHER, y, 4, 15, Stage.SIGNUP, "中小学教师资格考试 上半年面试")
            add(Cat.TEACHER, y, 5, 10, Stage.ADMISSION, "中小学教师资格考试 上半年面试")
            add(Cat.TEACHER, y, 5, 16, Stage.EXAM, "中小学教师资格考试 上半年面试")
            add(Cat.TEACHER, y, 6, 15, Stage.SCORE, "中小学教师资格考试 上半年面试")
            add(Cat.TEACHER, y, 7, 5, Stage.SIGNUP, "中小学教师资格考试 下半年笔试")
            add(Cat.TEACHER, y, 9, 8, Stage.ADMISSION, "中小学教师资格考试 下半年笔试")
            add(Cat.TEACHER, y, 9, 19, Stage.EXAM, "中小学教师资格考试 下半年笔试")
            add(Cat.TEACHER, y, 10, 20, Stage.SCORE, "中小学教师资格考试 下半年笔试")
            add(Cat.TEACHER, y, 11, 1, Stage.SIGNUP, "中小学教师资格考试 下半年面试")
            add(Cat.TEACHER, y, 12, 1, Stage.ADMISSION, "中小学教师资格考试 下半年面试")
            add(Cat.TEACHER, y, 12, 5, Stage.EXAM, "中小学教师资格考试 下半年面试")

            // 考研：10 月报名、11 月确认、12 月初试，次年 2 月成绩
            add(Cat.POSTGRAD, y, 10, 10, Stage.SIGNUP, "全国硕士研究生招生考试")
            add(Cat.POSTGRAD, y, 11, 5, Stage.OTHER, "全国硕士研究生招生考试 网上确认")
            add(Cat.POSTGRAD, y, 12, 10, Stage.ADMISSION, "全国硕士研究生招生考试")
            add(Cat.POSTGRAD, y, 12, 19, Stage.EXAM, "全国硕士研究生招生考试 初试")
            add(Cat.POSTGRAD, y + 1, 2, 24, Stage.SCORE, "全国硕士研究生招生考试 初试成绩")

            // 会计：初级 + CPA
            add(Cat.ACCOUNTING, y, 1, 5, Stage.SIGNUP, "初级会计专业技术资格考试")
            add(Cat.ACCOUNTING, y, 4, 25, Stage.ADMISSION, "初级会计专业技术资格考试")
            add(Cat.ACCOUNTING, y, 5, 16, Stage.EXAM, "初级会计专业技术资格考试")
            add(Cat.ACCOUNTING, y, 6, 25, Stage.SCORE, "初级会计专业技术资格考试")
            add(Cat.ACCOUNTING, y, 4, 6, Stage.SIGNUP, "注册会计师全国统一考试（CPA）")
            add(Cat.ACCOUNTING, y, 8, 10, Stage.ADMISSION, "注册会计师全国统一考试（CPA）")
            add(Cat.ACCOUNTING, y, 8, 21, Stage.EXAM, "注册会计师全国统一考试（CPA）")
            add(Cat.ACCOUNTING, y, 11, 20, Stage.SCORE, "注册会计师全国统一考试（CPA）")

            // 省级以上学科竞赛
            add(Cat.COMPETITION, y, 5, 1, Stage.SIGNUP, "中国国际大学生创新大赛（原互联网+）")
            add(Cat.COMPETITION, y, 7, 1, Stage.OTHER, "中国国际大学生创新大赛 省赛/校赛")
            add(Cat.COMPETITION, y, 10, 1, Stage.OTHER, "中国国际大学生创新大赛 国赛")
            add(Cat.COMPETITION, y, 6, 1, Stage.SIGNUP, "全国大学生数学建模竞赛")
            add(Cat.COMPETITION, y, 9, 10, Stage.EXAM, "全国大学生数学建模竞赛")
            add(Cat.COMPETITION, y, 11, 15, Stage.SCORE, "全国大学生数学建模竞赛")
            add(Cat.COMPETITION, y, 3, 1, Stage.SIGNUP, "挑战杯全国大学生课外学术科技作品竞赛")
            add(Cat.COMPETITION, y, 5, 1, Stage.OTHER, "挑战杯 省赛")
            add(Cat.COMPETITION, y, 10, 1, Stage.OTHER, "挑战杯 国赛")
            add(Cat.COMPETITION, y, 5, 1, Stage.SIGNUP, "全国大学生电子设计竞赛")
            add(Cat.COMPETITION, y, 8, 1, Stage.EXAM, "全国大学生电子设计竞赛")
            add(Cat.COMPETITION, y, 9, 15, Stage.SCORE, "全国大学生电子设计竞赛")
        }
        // 同一天同名不同 stage 的 id 仍唯一（stage 也拼进 id）
        return out.map { it.copy(id = it.id + "-" + it.stage.name.lowercase()) }
            .sortedBy { it.date }
    }

    fun parseDate(text: String): LocalDate? =
        runCatching { LocalDate.parse(text.trim()) }.getOrNull()

    fun customEvent(title: String, dateText: String, cat: Cat): Event? {
        val t = title.trim()
        val d = parseDate(dateText) ?: return null
        if (t.isEmpty()) return null
        val c = if (cat == Cat.DRIVING || cat == Cat.COMPETITION || cat == Cat.CUSTOM) cat else cat
        return Event(
            id = "custom-" + d + "-" + t.hashCode().toString(16),
            cat = c,
            title = t,
            stage = Stage.OTHER,
            date = d,
            url = c.url,
            note = "我添加的日期（本地保存）",
            estimated = false,
            custom = true
        )
    }

    fun encodeCustom(events: List<Event>): String {
        val arr = JSONArray()
        events.filter { it.custom }.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("title", e.title)
                put("date", e.date.toString())
                put("cat", e.cat.key)
            })
        }
        return arr.toString()
    }

    fun decodeCustom(text: String): List<Event> {
        if (text.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Event>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optString("title", "").trim()
            val d = parseDate(o.optString("date", "")) ?: continue
            if (t.isEmpty()) continue
            val c = cat(o.optString("cat", "custom"))
            val id = o.optString("id", "").ifBlank { "custom-" + d + "-" + t.hashCode().toString(16) }
            out.add(Event(id, c, t, Stage.OTHER, d, c.url, "我添加的日期（本地保存）", false, true))
        }
        return out
    }

    fun encodeIds(ids: Set<String>): String = ids.filter { it.isNotBlank() }.joinToString("\n")
    fun decodeIds(text: String): Set<String> =
        text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** 只保留今天及以后、且在 daysAhead 天内的节点，按日期升序。 */
    fun upcoming(events: List<Event>, today: LocalDate, daysAhead: Long = 400): List<Event> {
        val end = today.plusDays(daysAhead)
        return events.filter { !it.date.isBefore(today) && !it.date.isAfter(end) }.sortedBy { it.date }
    }

    fun daysBetween(from: LocalDate, to: LocalDate): Long =
        java.time.temporal.ChronoUnit.DAYS.between(from, to)

    /** 某事件仍有效的提醒时刻：提前 7 天 9:00 与当天 9:00；已过去的点不排。 */
    fun reminderTimes(e: Event, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
        val out = ArrayList<Long>()
        val times = listOf(e.date.minusDays(7), e.date)
        for (d in times) {
            val ms = d.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
            if (ms > now + 60_000L) out.add(ms)
        }
        return out
    }
}
