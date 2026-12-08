package com.haut.assistant.net.api

import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.mapOk
import com.haut.assistant.net.netBody
import com.haut.assistant.net.netForm
import org.json.JSONObject

/**
 * 课表接口（需求文档第 2 节）。
 *
 * `POST /jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151`
 * 入参 `xnm`（学年）、`xqm`（学期），回 `kbList` 数组。
 *
 * ## 三条从正方接口上踩出来的规矩
 * 1. **`xnm`/`xqm` 必须原样传**教务给的值（`2023` / `3`），不要美化成 `2023-2024`；
 * 2. 返回的 `jcs` 是 `"3-4"` 这种**节次范围字符串**，不是数字。解析不出来时必须留空，
 *    界面上那一格显示「时间未知」，**绝不能默认成第 1 节**（会把课画错格）；
 * 3. `xqj` 超出 1..7 的行**整行丢掉**：教务偶尔会回 `8` 表示「时间待定」，
 *    把它塞进周课表的第 8 列会让整张表错位。
 */
class TimetableApi(private val session: SessionStore.Session) {

    /** 发请求时才建；纯解析（[parse]/[periodRange]）不碰它 */
    private val http: ZfHttp get() = ZfHttp(session)

    companion object {
        const val PATH = "/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151"

        /**
         * 课表查询的**表单页**（用户手点的那个页面，上面有学年/学期两个下拉框）。
         * 教务认的当前学期就写在它选中的 `<option>` 上，见 [fetchCurrentSemester]。
         */
        const val FORM_PATH = "/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151"
    }

    /** 拉一学期的课表。返回的 Course 已经按课程名合并好了多段安排。 */
    fun fetch(semester: Semester): NetResult<List<Course>> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH)
        val form = mapOf(
            "xnm" to semester.xnm,
            "xqm" to semester.xqm,
            "kzlx" to "ck"
        )
        // ⚠️ 见 net/NetMap.kt：既不能用裸的 http.postForm（目标类型会把 T 推歪成 List<Course>），
        // 也不能先强转外壳再读 r.data（is 检查不细化类型实参，data 会是 Any）。
        // 唯一稳的写法是 netForm + mapOk。
        return http.netForm(
            url = url,
            form = form,
            referer = "${session.baseUrl}/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151"
        ).mapOk { parse(it, semester) }
    }

    /** 把接口回的 JSON 变成课程列表。做成 public 是为了能在单测里直接喂字符串。 */
    fun parse(body: String, semester: Semester): NetResult<List<Course>> {
        val root = ZfJson.parse(body)
            ?: return NetResult.Failed("课表接口回的不是 JSON，可能需要重新登录或学校换版了")
        if (!ZfJson.success(root) && ZfJson.arr(root, "kbList").length() == 0) {
            val msg = ZfJson.message(root)
            return if (msg.isNotBlank()) NetResult.reject(200, msg) else NetResult.ok(emptyList())
        }
        val rows = ZfJson.rows(ZfJson.arr(root, "kbList"))
        val byName = LinkedHashMap<String, MutableList<CourseSection>>()
        val meta = LinkedHashMap<String, JSONObject>()
        for (row in rows) {
            val name = ZfJson.str(row, "kcmc", "courseName")
            if (name.isBlank()) continue
            val day = ZfJson.int(row, "xqj", "xingqi")
            if (day !in 1..7) continue
            val periodsRaw = ZfJson.str(row, "jcs", "jc", "jcor")
            val (s, e) = periodRange(periodsRaw)
            if (s <= 0 || e < s) continue
            val sec = CourseSection(
                day = day,
                startPeriod = s,
                endPeriod = e,
                weeks = WeekParser.normalize(ZfJson.str(row, "zcd", "zcmc")),
                periodsRaw = periodsRaw,
                room = ZfJson.str(row, "cdmc", "cdmcShow", "jsmc", "jxdd"),
                teacher = ZfJson.str(row, "xm", "jsxm", "teacherName")
            )
            byName.getOrPut(name) { ArrayList() }.add(sec)
            meta.putIfAbsent(name, row)
        }
        val out = byName.map { (name, secs) ->
            val row = meta[name]
            Course(
                id = 0,
                name = name,
                code = ZfJson.str(row, "kch", "kch_id"),
                teacher = ZfJson.str(row, "xm", "jsxm"),
                credit = ZfJson.str(row, "xf", "xfinfo"),
                sections = mergeSections(secs),
                semester = semester
            )
        }
        return NetResult.ok(out)
    }

    /**
     * 合并同一门课里完全重复的安排。
     * 教务的 `kbList` 对「同一门课分两个老师上」会给出两行**除了老师以外完全一样**的记录，
     * 不合并的话课表上会画两层一模一样的色块，用户以为界面坏了。
     */
    private fun mergeSections(list: List<CourseSection>): List<CourseSection> {
        val seen = LinkedHashMap<String, CourseSection>()
        for (s in list) {
            // 老师不同的**不合并**（那真是两段），所以键里带上老师
            val k = "${s.day}|${s.startPeriod}|${s.endPeriod}|${s.weeks}|${s.room}|${s.teacher}"
            val old = seen[k]
            if (old == null) seen[k] = s else if (old.teacher.isBlank() && s.teacher.isNotBlank()) seen[k] = s
        }
        return seen.values.sortedWith(compareBy({ it.day }, { it.startPeriod }))
    }

    /** `"3-4"` → (3,4)；`"3"` → (3,3)；认不出 → (0,0) */
    fun periodRange(raw: String): Pair<Int, Int> {
        val t = raw.trim()
        if (t.isEmpty()) return 0 to 0
        val parts = t.split('-', '~', '—').map { it.trim() }
        val a = parts.getOrNull(0)?.toIntOrNull() ?: return 0 to 0
        val b = if (parts.size > 1) parts[1].toIntOrNull() ?: a else a
        if (a <= 0) return 0 to 0
        return if (b < a) a to a else a to b
    }

    /**
     * 教务的「当前学期」：从**课表查询那张表单页**上读它自己选中的 `xnm`/`xqm`。
     *
     * 2026-10-13 真账号实测的两条事实（决定了这个函数只能这么写）：
     * 1. 首页的「区域五」（`index_cxAreaFive.html`）回的是**校历的 HTML**，不是 JSON ——
     *    原来照着 JSON 读 `xnm`/`xqm` 的写法永远读不到，等于这个函数一直是坏的；
     * 2. 表单页上写着教务认的当前学期（`<option value="2026" selected>2026-2027</option>`），
     *    而且它和接口要的值**逐字一致** —— 直接用它就不会出现「界面说这个学期没课」。
     *
     * 读不到就回 [fallback]（调用方的本地猜测），**绝不拼一个半截的学期出来**。
     */
    fun fetchCurrentSemester(fallback: Semester): Semester {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, FORM_PATH)
        val r = http.netBody(url, referer = url)
        if (r !is NetResult.Ok) return fallback
        return SemesterForm.selectedSemester(r.data, fallback) ?: fallback
    }
}
