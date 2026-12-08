package com.haut.assistant.timetable

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import org.json.JSONArray
import org.json.JSONObject

/**
 * **课表导出 / 导入 JSON**（2026-11-30 用户要求「课表支持导出为 json 支持导入 json」）。
 *
 * ## 为什么另造一份格式，而不是直接导数据库
 * 要能在**两台手机之间搬**、也要能在聊天里发一段文本。数据库导出带着
 * 自增 id、账号 id、时间戳这些「这台手机专用」的字段，搬过去只会打架。
 * 这里只留**课本身**：名字、老师、学分、分段（周几 / 第几节 / 周次 / 教室）、
 * 颜色、提醒、备注，加一个学期标记。
 *
 * ## 导入时的两条规矩
 * 1. **一律按「本地课」导入**（`isLocal = true`）：从教务重新拉课表时不会把它们删掉，
 *    否则导完一次、拉一次教务就白导了；
 * 2. **坏的条目跳过并计数**，不因为一条脏数据把整份导入废掉，也不假装全导进来了。
 *
 * ## 幂等
 * 同一次导入用 [keyOf] 去重（名字 + 老师 + 分段签名）—— 重复导入同一份文件
 * 不会变成两份课表。
 */
object TimetableJson {

    /** 格式标记。**认这个字段**，不靠扩展名判断是不是我们的文件。 */
    const val FORMAT = "haut-timetable"

    /** 格式版本。以后字段变了就加，读到不认识的版本要如实说。 */
    const val VERSION = 1

    // ────────────────────────── 导出 ──────────────────────────

    /**
     * 导出成 JSON 文本。
     *
     * @param exportedAt 给人看的时间串（`2026-11-30 18:20`）；空串就不写这一项
     */
    fun encode(
        courses: List<Course>,
        semester: Semester,
        exportedAt: String = ""
    ): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        if (exportedAt.isNotBlank()) root.put("exportedAt", exportedAt)
        root.put("semester", JSONObject().apply {
            put("xnm", semester.xnm)
            put("xqm", semester.xqm)
            put("startDate", semester.startDate)
        })
        val arr = JSONArray()
        for (c in courses) {
            arr.put(JSONObject().apply {
                put("name", c.name)
                put("code", c.code)
                put("teacher", c.teacher)
                put("credit", c.credit)
                put("note", c.note)
                if (c.colorOverride != 0) put("color", c.colorOverride)
                put("remindEnabled", c.remindEnabled)
                put("remindMinutes", c.remindMinutes)
                put("override", JSONObject().apply {
                    put("startTime", c.override.startTime)
                    put("durationMinutes", c.override.durationMinutes)
                    put("breakInCourse", c.override.breakInCourse)
                })
                val sa = JSONArray()
                for (s in c.sections) {
                    sa.put(JSONObject().apply {
                        put("day", s.day)
                        put("startPeriod", s.startPeriod)
                        put("endPeriod", s.endPeriod)
                        put("weeks", s.weeks)
                        put("periodsRaw", s.periodsRaw)
                        put("room", s.room)
                        put("teacher", s.teacher)
                    })
                }
                put("sections", sa)
            })
        }
        root.put("courses", arr)
        return root.toString(2)
    }

    // ────────────────────────── 导入 ──────────────────────────

    /**
     * 导入结果。
     *
     * @param courses 读出来的课（`id = 0`、`isLocal = true`，直接交给 `repo.upsert`）
     * @param semester 文件里带的学期（没有就 null）
     * @param skipped 跳过几条（没名字 / 分段全非法）
     */
    data class Parsed(
        val courses: List<Course> = emptyList(),
        val semester: Semester? = null,
        val skipped: Int = 0,
        /** 给用户的一句话；读不出结构时这里写原因。 */
        val note: String = ""
    )

    /** 从 JSON 文本读。**任何结构错误都回 [Parsed] 带原因**，不抛。 */
    fun decode(text: String): Parsed {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return Parsed(note = "这不是一个 JSON 文件（或者内容不完整）")
        val format = root.optString("format")
        if (format != FORMAT) {
            return Parsed(
                note = if (format.isBlank())
                    "这个 JSON 里没有课表标记，看起来不是从本应用导出的课表。"
                else
                    "这个 JSON 的格式标记是「" + format + "」，不是课表文件。"
            )
        }
        val version = root.optInt("version", 0)
        if (version > VERSION) {
            return Parsed(note = "这份课表是更新的版本（v" + version + "）导出的，这个版本的应用读不了。")
        }

        val semester = root.optJSONObject("semester")?.let { s ->
            Semester(
                xnm = s.optString("xnm"),
                xqm = s.optString("xqm"),
                startDate = s.optString("startDate")
            ).takeIf { it.xnm.isNotBlank() || it.xqm.isNotBlank() || it.startDate.isNotBlank() }
        }

        val arr = root.optJSONArray("courses") ?: return Parsed(
            semester = semester,
            note = "这个文件里没有 courses 这一项"
        )
        val out = ArrayList<Course>(arr.length())
        var skipped = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: run { skipped++; null } ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) { skipped++; continue }
            val sections = ArrayList<CourseSection>()
            val sa = o.optJSONArray("sections")
            if (sa != null) {
                for (k in 0 until sa.length()) {
                    val so = sa.optJSONObject(k) ?: continue
                    val s = CourseSection(
                        day = so.optInt("day", 0),
                        startPeriod = so.optInt("startPeriod", 0),
                        endPeriod = so.optInt("endPeriod", 0),
                        weeks = so.optString("weeks"),
                        periodsRaw = so.optString("periodsRaw"),
                        room = so.optString("room"),
                        teacher = so.optString("teacher")
                    )
                    // 非法分段丢掉（与 Mappers.sectionEntities 同口径），不让脏数据进库
                    if (s.valid) sections.add(s)
                }
            }
            if (sections.isEmpty()) { skipped++; continue }
            val ov = o.optJSONObject("override")
            out.add(
                Course(
                    id = 0,
                    name = name,
                    code = o.optString("code"),
                    teacher = o.optString("teacher"),
                    credit = o.optString("credit"),
                    sections = sections,
                    // **一律按本地课导入**：从教务重拉课表时不会把它删掉
                    isLocal = true,
                    override = com.haut.assistant.core.time.TimeEngine.CourseOverride(
                        startTime = ov?.optString("startTime").orEmpty(),
                        durationMinutes = ov?.optInt("durationMinutes", 0) ?: 0,
                        breakInCourse = ov?.optInt("breakInCourse", 0) ?: 0
                    ),
                    remindEnabled = o.optBoolean("remindEnabled", false),
                    remindMinutes = o.optInt("remindMinutes", 15),
                    colorOverride = o.optInt("color", 0),
                    note = o.optString("note")
                )
            )
        }
        val note = if (out.isEmpty())
            "这个文件里没有能用的课（" + arr.length() + " 条都缺名字或没有合法分段）"
        else
            "从 JSON 读到 " + out.size + " 门课" + (if (skipped > 0) "，跳过 " + skipped + " 条" else "")
        return Parsed(courses = out, semester = semester, skipped = skipped, note = note)
    }

    // ────────────────────────── 去重 ──────────────────────────

    /** 一门课的业务键：名字 + 老师 + 分段签名。用来判断「这门课已经在了」。 */
    fun keyOf(c: Course): String {
        val sig = c.sections
            .map { it.day.toString() + "/" + it.startPeriod + "-" + it.endPeriod + "@" + it.weeks + "#" + it.room }
            .sorted()
            .joinToString(",")
        return c.name.trim() + "|" + c.teacher.trim() + "|" + sig
    }

    /** 从 [existing] 里去掉已经存在的那几门，回剩下的。 */
    fun freshOnly(existing: List<Course>, incoming: List<Course>): List<Course> {
        val seen = existing.map { keyOf(it) }.toHashSet()
        return incoming.filter { seen.add(keyOf(it)) }
    }
}
