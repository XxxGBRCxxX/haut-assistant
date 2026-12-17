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
        val capacity: String = ""
    )

    data class Result(val rooms: List<Room>, val total: Int, val pageCapped: Boolean = false)

    /**
     * @param startPeriod / [endPeriod] 节次闭区间；编码成 [FreeRoomApi.periodCode] 发给教务
     */
    fun query(
        semester: Semester,
        day: Int,
        startPeriod: Int,
        endPeriod: Int
    ): NetResult<Result> {
        if (day !in 1..7 || startPeriod < 1 || endPeriod < startPeriod) {
            return NetResult.Rejected(-1, "星期或节次填得不对，结束节次不能小于开始节次。")
        }
        if (semester.xnm.isBlank() || semester.xqm.isBlank()) {
            return NetResult.Rejected(-1, "还没有当前学年学期，先在课表页同步一次再查全校空教室。")
        }
        val url = ZfHttp.businessUrl(
            session.baseUrl, session.route,
            "/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
        )
        val form = linkedMapOf(
            "xnm" to semester.xnm,
            "xqm" to semester.xqm,
            "xqh_id" to "",
            "xqj" to day.toString(),
            "jcd" to periodCode(startPeriod, endPeriod),
            "cdmc" to "",
            "queryModel.showCount" to PAGE_SIZE.toString(),
            "queryModel.currentPage" to "1",
            "queryModel.sortName" to "",
            "queryModel.sortOrder" to "asc"
        )
        return when (val r = http.postForm(
            url = url,
            form = form,
            referer = ZfHttp.businessUrl(
                session.baseUrl, session.route,
                "/jwglxt/cdjy/cdjy_cxKxcdlbIndex.html?gnmkdm=N2155"
            )
        )) {
            is NetResult.Ok -> parse(r.data)
            is NetResult.NeedLogin -> r
            is NetResult.Rejected -> r
            is NetResult.Failed -> r
        }
    }

    companion object {
        const val PAGE_SIZE = 100

        /** 强智的节次参数：两位一节，`1-2` 节写成 `0102`。 */
        fun periodCode(start: Int, end: Int): String =
            "%02d%02d".format(start, end)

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
                        capacity = first(o, "zws", "cdzrs", "rnrs", "capacity").trim()
                    )
                )
            }
            val total = root.optInt(
                "totalResult",
                root.optInt("total", root.optInt("totalCount", rooms.size))
            ).let { if (it < rooms.size) rooms.size else it }
            return NetResult.Ok(Result(rooms.distinctBy { it.name }, total, total > rooms.size))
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
