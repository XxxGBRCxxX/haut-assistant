package com.haut.assistant.data.repo

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.data.db.CourseEntity
import com.haut.assistant.data.db.GradeEntity
import com.haut.assistant.data.db.InfoPageEntity
import com.haut.assistant.data.db.SectionEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.data.model.Semester
import org.json.JSONArray
import org.json.JSONObject

/**
 * Entity <-> 领域模型 的映射。集中放一处的原因：
 * 字段一多，散在各处的 copy() 迟早漏掉一个，而漏掉的表现是「设置没保存」这种最难查的问题。
 */
object Mappers {

    fun accountId(host: String, studentNo: String): String = "$host|$studentNo"

    fun semesterKey(s: Semester): String = if (s.xnm.isBlank() && s.xqm.isBlank()) "" else "${s.xnm}@${s.xqm}"

    fun semesterOf(key: String): Semester {
        if (key.isBlank()) return Semester("", "")
        val parts = key.split('@')
        return Semester(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" })
    }

    fun course(e: CourseEntity, sections: List<SectionEntity>): Course = Course(
        id = e.id,
        accountId = e.accountId,
        name = e.name,
        code = e.code,
        teacher = e.teacher,
        credit = e.credit,
        sections = sections.filter { it.courseId == e.id }.map { section(it) }.sortedWith(
            compareBy({ it.day }, { it.startPeriod })
        ),
        isLocal = e.isLocal,
        override = overrideOf(e),
        remindEnabled = e.remindEnabled,
        remindMinutes = e.remindMinutes,
        colorOverride = e.colorOverride,
        semester = semesterOf(e.semesterKey),
        note = e.note
    )

    /**
     * 只要「自定义时间覆盖」这一块。
     * 单独抽出来是给冲突检测用的：那里每门课只需要覆盖项，
     * 却要为此拼一个完整的 [Course]（还要再过滤一遍分段）不划算。
     */
    fun overrideOf(e: CourseEntity): TimeEngine.CourseOverride = TimeEngine.CourseOverride(
        startTime = e.customStart,
        endTime = e.customEnd,
        durationMinutes = e.customDuration,
        breakInCourse = e.customBreakInCourse,
        breakBetweenCourses = e.customBreakBetween
    )

    fun section(e: SectionEntity): CourseSection = CourseSection(
        day = e.day,
        startPeriod = e.startPeriod,
        endPeriod = e.endPeriod,
        weeks = e.weeks,
        periodsRaw = e.periodsRaw,
        room = e.room,
        teacher = e.teacher
    )

    fun courseEntity(c: Course, accountId: Long, now: Long): CourseEntity = CourseEntity(
        id = if (c.id == 0L) 0L else c.id,
        accountId = accountId,
        name = c.name,
        code = c.code,
        teacher = c.teacher,
        credit = c.credit,
        semesterKey = semesterKey(c.semester),
        isLocal = c.isLocal,
        customStart = c.override.startTime,
        customEnd = c.override.endTime,
        customDuration = c.override.durationMinutes,
        customBreakInCourse = c.override.breakInCourse,
        customBreakBetween = c.override.breakBetweenCourses,
        remindEnabled = c.remindEnabled,
        remindMinutes = c.remindMinutes,
        colorOverride = c.colorOverride,
        note = c.note,
        updatedAt = now
    )

    fun sectionEntities(c: Course, courseId: Long, accountId: Long): List<SectionEntity> =
        c.sections.filter { it.valid }.map {
            SectionEntity(
                courseId = courseId,
                accountId = accountId,
                day = it.day,
                startPeriod = it.startPeriod,
                endPeriod = it.endPeriod,
                weeks = it.weeks,
                periodsRaw = it.periodsRaw,
                room = it.room,
                teacher = it.teacher
            )
        }

    fun grade(e: GradeEntity): Grade = Grade(
        kch = e.kch,
        kcmc = e.kcmc,
        xf = e.xf,
        cj = e.cj,
        jd = e.jd,
        xfjd = e.xfjd,
        kcxz = e.kcxz,
        kclb = e.kclb,
        xnm = e.xnm,
        xqm = e.xqm,
        kslx = e.kslx,
        details = jsonToMap(e.detailsJson)
    )

    fun gradeEntity(g: Grade, accountId: Long): GradeEntity = GradeEntity(
        accountId = accountId,
        kch = g.kch,
        xnm = g.xnm,
        xqm = g.xqm,
        kcmc = g.kcmc,
        xf = g.xf,
        cj = g.cj,
        jd = g.jd,
        xfjd = g.xfjd,
        kcxz = g.kcxz,
        kclb = g.kclb,
        kslx = g.kslx,
        detailsJson = mapToJson(g.details)
    )

    fun infoPage(e: InfoPageEntity): InfoPage = InfoPage(
        key = e.pageKey,
        title = e.title,
        path = e.path,
        headers = jsonToList(e.headersJson),
        rows = jsonToRows(e.rowsJson),
        paragraphs = jsonToList(e.paragraphsJson),
        fetchedAt = e.fetchedAt
    )

    fun infoPageEntity(p: InfoPage, accountId: Long): InfoPageEntity = InfoPageEntity(
        accountId = accountId,
        pageKey = p.key,
        title = p.title,
        path = p.path,
        headersJson = listToJson(p.headers),
        rowsJson = rowsToJson(p.rows),
        paragraphsJson = listToJson(p.paragraphs),
        fetchedAt = p.fetchedAt
    )

    // ------------------------------------------------------------ JSON 小工具

    /**
     * 把字符串字典序列化成 JSON。**空字典回空串**（存进数据库就是一个空列，
     * 比存 `{}` 干净，读回来同样是空字典）。
     *
     * ## 为什么是「数组套数组」而不是 JSON 对象
     * `JSONObject` 底下是哈希表，**键的先后顺序不保证**（同一份数据在 Android 与
     * JVM 单测里顺序还不一样）。成绩明细「总评 / 平时 / 期末」、时间规则里的
     * 固定节次这些都靠顺序读起来才顺，用 JSON 对象会出现「这次打开是这个顺序、
     * 下次变成另一个顺序」的界面。所以这里写成有序的 `[["键","值"], …]`。
     *
     * 空的键值对不写（读回来就是没有这一项）。
     */
    fun mapToJson(m: Map<String, String>): String {
        if (m.isEmpty()) return ""
        val a = JSONArray()
        for ((k, v) in m) {
            val pair = JSONArray()
            pair.put(k)
            pair.put(v)
            a.put(pair)
        }
        return a.toString()
    }

    /**
     * 读字符串字典。**两种形态都认**：
     *   · `[["键","值"], …]`：现在写的形态，顺序保留；
     *   · `{"键":"值", …}`：旧的形态（也还有人手工写这种），顺序不保证但不丢数据。
     *
     * 认不出来一律回空字典 —— 半截 JSON 不能猜。
     */
    fun jsonToMap(s: String): Map<String, String> {
        if (s.isBlank()) return emptyMap()
        return try {
            val t = s.trim()
            val out = LinkedHashMap<String, String>()
            if (t.startsWith("[")) {
                val a = JSONArray(t)
                for (i in 0 until a.length()) {
                    val pair = a.optJSONArray(i) ?: continue
                    val k = pair.optString(0, "")
                    if (k.isEmpty()) continue
                    out[k] = pair.optString(1, "")
                }
            } else {
                val o = JSONObject(t)
                for (k in o.keys()) out[k] = o.optString(k, "")
            }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /**
     * 字符串数组 → JSON。空数组回**空串**（与 [mapToJson] 一致：空列比 `[]` 干净，
     * 读回来 [jsonToList] 同样得空数组）。
     */
    fun listToJson(list: List<String>): String {
        if (list.isEmpty()) return ""
        val a = JSONArray()
        for (s in list) a.put(s)
        return a.toString()
    }

    fun jsonToList(s: String): List<String> {
        if (s.isBlank()) return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { a.optString(it, "") }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun rowsToJson(rows: List<List<String>>): String {
        val a = JSONArray()
        for (r in rows) {
            val inner = JSONArray()
            for (c in r) inner.put(c)
            a.put(inner)
        }
        return a.toString()
    }

    fun jsonToRows(s: String): List<List<String>> {
        if (s.isBlank()) return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { i ->
                val inner = a.optJSONArray(i) ?: JSONArray()
                (0 until inner.length()).map { j -> inner.optString(j, "") }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun accountLabel(a: AccountEntity): String = a.label
}
