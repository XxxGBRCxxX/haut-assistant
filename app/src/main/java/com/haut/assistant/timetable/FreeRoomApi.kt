package com.haut.assistant.timetable

import com.haut.assistant.data.model.Semester
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import org.json.JSONArray
import org.json.JSONObject

/**
 * 教务「空闲教室查询」只读客户端（2026-12-17 新增）。
 *
 * 走强智教务的 `cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155`，按学年学期、
 * 星期与节次向教务要**全校**的空闲教室名单。与旧 [FreeRoom] 的「本机课表反推」不同，
 * 这里的数据由教务按全校排课算出来；接口失败时调用方必须继续退回本机反推并说明来源，
 * 不能把反推说成全校结果。
 */
class FreeRoomApi(private val session: SessionStore.Session) {

    private val http: ZfHttp get() = ZfHttp(session)

    /** 一间由教务返回的空闲教室。认不出的字段一律留空，不猜。 */
    data class Room(
        val name: String,
        val campus: String = "",
        val building: String = "",
        val capacity: String = "",
        val floor: String = ""
    )

    data class Result(val rooms: List<Room>, val total: Int, val pageCapped: Boolean = false)

    /**
     * @param startPeriod / [endPeriod] 节次闭区间；编码成 [FreeRoomApi.periodCode] 发给教务
     */
    fun query(
        semester: Semester,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        week: Int = 0
    ): NetResult<Result> {
        if (day !in 1..7 || startPeriod < 1 || endPeriod < startPeriod) {
            return NetResult.Rejected(-1, "星期或节次填得不对，结束节次不能小于开始节次。")
        }
        if (semester.xnm.isBlank() || semester.xqm.isBlank()) {
            return NetResult.Rejected(-1, "还没有当前学年学期，先在课表页同步一次再查全校空教室。")
        }
        val indexUrl = ZfHttp.businessUrl(
            session.baseUrl, session.route,
            "/jwglxt/cdjy/cdjy_cxKxcdlbIndex.html?gnmkdm=N2155"
        )
        // 从查询页的校区下拉里取 xqh_id；取不到就带空值请求一次，由教务决定是否接受“全部校区”。
        val campusPage = http.get(indexUrl)
        if (campusPage is NetResult.NeedLogin) return campusPage
        val ids = if (campusPage is NetResult.Ok) parseCampusIds(campusPage.data) else emptyList()
        val targets = ids.ifEmpty { listOf("") }
        val rooms = ArrayList<Room>()
        var total = 0
        var capped = false
        var firstError: NetResult<Result>? = null
        for (id in targets) {
            when (val r = queryCampus(semester, day, startPeriod, endPeriod, week, id, indexUrl)) {
                is NetResult.Ok -> {
                    rooms.addAll(r.data.rooms)
                    total += r.data.total
                    capped = capped || r.data.pageCapped
                }
                is NetResult.NeedLogin -> return r
                is NetResult.Rejected -> if (firstError == null) firstError = r
                is NetResult.Failed -> if (firstError == null) firstError = r
                else -> Unit
            }
        }
        if (rooms.isEmpty() && firstError != null) return firstError
        val merged = rooms.distinctBy { it.campus + "|" + it.name }
        return NetResult.ok(Result(merged, maxOf(total, merged.size), capped || total > merged.size))
    }

    /** 一所校区翻完所有页；若中间某页失败，保留已经拿到的结果并标记 pageCapped。 */
    private fun queryCampus(
        semester: Semester,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        week: Int,
        campusId: String,
        indexUrl: String
    ): NetResult<Result> {
        val all = ArrayList<Room>()
        var total = 0
        var capped = false
        var page = 1
        while (page <= MAX_PAGES) {
            when (val r = queryCampusPage(semester, day, startPeriod, endPeriod, week, campusId, indexUrl, page)) {
                is NetResult.Ok -> {
                    total = maxOf(total, r.data.total)
                    val rooms = r.data.rooms
                    all.addAll(rooms)
                    if (rooms.isEmpty() || all.size >= total || rooms.size < PAGE_SIZE) break
                    page++
                }
                is NetResult.NeedLogin -> return r
                is NetResult.Rejected, is NetResult.Failed -> {
                    if (all.isEmpty()) return r
                    capped = true
                    break
                }
                else -> break
            }
        }
        val distinct = all.distinctBy { it.name }
        if (distinct.isEmpty() && total == 0) return NetResult.Ok(Result(emptyList(), 0, false))
        return NetResult.Ok(Result(distinct, maxOf(total, distinct.size), capped || total > distinct.size || page > MAX_PAGES))
    }

    private fun queryCampusPage(
        semester: Semester,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        week: Int,
        campusId: String,
        indexUrl: String,
        page: Int
    ): NetResult<Result> {
        val url = ZfHttp.businessUrl(
            session.baseUrl, session.route,
            "/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
        )
        // 参数按强智网页版空闲教室查询表单补全；缺 fwzt/xqh_id/jyfs/zcd 等会让后端直接回 HTML。
        val form = linkedMapOf(
            "fwzt" to "cx",
            "xqh_id" to campusId,
            "xnm" to semester.xnm,
            "xqm" to semester.xqm,
            "cdlb_id" to "",
            "cdejlb_id" to "",
            "qszws" to "",
            "jszws" to "",
            "cdmc" to "",
            "lh" to "",
            "qssd" to "",
            "jssd" to "",
            "qssj" to "",
            "jssj" to "",
            "jyfs" to "0",
            "cdjylx" to "",
            "zcd" to if (week > 0) week.toString() else "",
            "xqj" to day.toString(),
            "jcd" to periodCode(startPeriod, endPeriod),
            "_search" to "false",
            "nd" to System.currentTimeMillis().toString(),
            "queryModel.showCount" to PAGE_SIZE.toString(),
            "queryModel.currentPage" to page.toString(),
            "queryModel.sortName" to "cdbh",
            "queryModel.sortOrder" to "asc",
            "time" to "1"
        )
        return when (val r = http.postForm(url = url, form = form, referer = indexUrl)) {
            is NetResult.Ok -> parse(r.data)
            is NetResult.NeedLogin -> r
            is NetResult.Rejected -> r
            is NetResult.Failed -> r
        }
    }

    companion object {
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 10

        /** 强智的节次参数：两位一节，`1-2` 节写成 `0102`。 */
        fun periodCode(start: Int, end: Int): String =
            "%02d%02d".format(start, end)

        /** 从空闲教室查询页的 `xqh_id` 下拉里取校区 id；取不到回空，不猜。 */
        fun parseCampusIds(html: String): List<String> {
            if (html.isBlank()) return emptyList()
            val block = Regex(
                "<select[^>]*xqh_id[^>]*>(.*?)</select>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.get(1) ?: return emptyList()
            val out = LinkedHashSet<String>()
            val re = Regex(
                "<option[^>]*value\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</option>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            for (m in re.findAll(block)) {
                val id = m.groupValues[1].trim()
                val label = m.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
                if (id.isBlank()) continue
                if (label.contains("全部") || label.contains("请选择")) continue
                out.add(id)
            }
            return out.toList()
        }

        /** 解析教务回包；**回网页、非 JSON 都是失败**，不许当成「今天没有空教室」。 */
        fun parse(body: String): NetResult<Result> {
            val root = runCatching { JSONObject(body.trim()) }.getOrNull()
                ?: return NetResult.Failed("教务没有返回空教室数据（可能是网页或登录页），这次没有查到。")
            val code = root.optInt("code", 0)
            if (code != 0 && code != 200) {
                val msg = root.optString("msg").ifBlank { root.optString("message") }
                return NetResult.Rejected(code, "教务拒绝了空教室查询" + if (msg.isNotBlank()) "：$msg" else "。")
            }
            val arr: JSONArray = root.optJSONArray("items")
                ?: root.optJSONArray("rows")
                ?: root.optJSONArray("data")
                ?: JSONArray()
            val rooms = ArrayList<Room>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = first(o, "cdmc", "cdm", "roomName", "name").trim()
                if (name.isBlank()) continue
                rooms.add(
                    Room(
                        name = name,
                        campus = first(o, "xqmc", "xqm", "campusName").trim(),
                        building = first(o, "jxlbmc", "jxlbm", "jxlmc", "buildingName").trim(),
                        capacity = first(o, "zws", "cdzrs", "rnrs", "capacity").trim(),
                        floor = first(o, "lc", "floor", "lcbmc", "ceng", "cdlc").trim()
                    )
                )
            }
            val total = root.optInt(
                "totalResult",
                root.optInt("total", root.optInt("totalCount", rooms.size))
            ).let { if (it < rooms.size) rooms.size else it }
            return NetResult.Ok(Result(rooms.distinctBy { it.name }, total, total > rooms.size))
        }

        /** 楼层展示：优先用接口给的楼层字段；没有时从常见教室名末尾数字推断，仅供筛选参考。 */
        fun floorOf(r: Room): String {
            val explicit = r.floor.trim()
            if (explicit.isNotEmpty()) {
                if (explicit.any { it.isDigit() }) {
                    val n = Regex("[0-9]+").find(explicit)?.value?.toIntOrNull()
                    return if (n != null) "$n 层" else explicit
                }
                return explicit
            }
            val tail = Regex("([0-9]+)\\s*$").find(r.name)?.groupValues?.get(1) ?: return ""
            return when {
                tail.length == 4 && tail.startsWith("0") -> tail.take(2).toIntOrNull()?.let { "$it 层" } ?: ""
                tail.length == 3 -> tail.take(1).toIntOrNull()?.let { "$it 层" } ?: ""
                tail.length == 4 -> tail.take(2).toIntOrNull()?.takeIf { it in 1..20 }?.let { "$it 层" } ?: ""
                else -> ""
            }
        }

        private fun first(o: JSONObject, vararg keys: String): String {
            for (k in keys) {
                val v = o.optString(k)
                if (v.isNotBlank() && v != "null") return v
            }
            return ""
        }
    }
}
