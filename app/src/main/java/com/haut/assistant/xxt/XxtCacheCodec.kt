package com.haut.assistant.xxt

import com.haut.assistant.net.api.XxtApi
import org.json.JSONArray
import org.json.JSONObject

/** 学习通只读数据的本地缓存编解码；缓存文件统一由 HourlyCache 管理。 */
object XxtCacheCodec {
    fun coursesKey(uname: String): String = "xxt_courses_v1_$uname"
    fun activeKey(uname: String, courseId: String, classId: String): String = "xxt_act_v1_${uname}_${courseId}_$classId"
    fun detailKey(uname: String, courseId: String, classId: String): String = "xxt_detail_v1_${uname}_${courseId}_$classId"
    fun inboxKey(uname: String): String = "xxt_inbox_v1_$uname"
    fun workKey(uname: String): String = "xxt_work_v1_$uname"

    fun encodeCourses(list: List<XxtApi.Course>): String {
        val arr = JSONArray()
        for (c in list) {
            arr.put(JSONObject().put("courseId", c.courseId).put("classId", c.classId)
                .put("name", c.name).put("teacher", c.teacher).put("cpi", c.cpi))
        }
        return arr.toString()
    }

    fun decodeCourses(text: String): List<XxtApi.Course>? = runCatching {
        val arr = JSONArray(text)
        val out = ArrayList<XxtApi.Course>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cid = o.optString("courseId")
            val clid = o.optString("classId")
            if (cid.isBlank() || clid.isBlank()) continue
            out.add(XxtApi.Course(cid, clid, o.optString("name"), o.optString("teacher"), o.optString("cpi")))
        }
        out
    }.getOrNull()

    fun encodeNoticePage(page: XxtNoticeList.Page): String {
        val arr = JSONArray()
        for (n in page.notices) {
            arr.put(JSONObject().put("id", n.id).put("title", n.title).put("kind", n.kind)
                .put("time", n.time).put("read", n.read).put("course", n.course)
                .put("url", n.url).put("deadline", n.deadline).put("content", n.content))
        }
        return JSONObject().put("notices", arr).put("lastId", page.lastId).put("lastPage", page.lastPage).toString()
    }

    fun decodeNoticePage(text: String): XxtNoticeList.Page? = runCatching {
        val root = JSONObject(text)
        val arr = root.optJSONArray("notices") ?: return@runCatching null
        val out = ArrayList<XxtNoticeList.Notice>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(XxtNoticeList.Notice(
                id = o.optString("id"), title = o.optString("title"), kind = o.optString("kind"),
                time = o.optString("time"), read = o.optBoolean("read"), course = o.optString("course"),
                url = o.optString("url"), deadline = o.optString("deadline"), content = o.optString("content")
            ))
        }
        XxtNoticeList.Page(out, root.optString("lastId"), root.optBoolean("lastPage"))
    }.getOrNull()

    fun encodeTasks(list: List<XxtWorkText.Task>): JSONArray {
        val arr = JSONArray()
        for (t in list) {
            arr.put(JSONObject().put("name", t.name).put("status", t.status).put("workId", t.workId)
                .put("answerId", t.answerId).put("url", t.url))
        }
        return arr
    }

    fun decodeTasks(arr: JSONArray?): List<XxtWorkText.Task>? {
        if (arr == null) return null
        val out = ArrayList<XxtWorkText.Task>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(XxtWorkText.Task(o.optString("name"), o.optString("status"), o.optString("workId"),
                o.optString("answerId"), o.optString("url")))
        }
        return out
    }

    fun encodePointScan(scan: XxtWorkText.PointScan): JSONObject {
        val arr = JSONArray()
        for (p in scan.points) {
            val o = JSONObject().put("chapter", p.chapter).put("name", p.name).put("kind", p.kind)
            o.put("passed", p.passed ?: JSONObject.NULL)
            arr.put(o)
        }
        return JSONObject().put("chapters", scan.chapters).put("failedChapters", scan.failedChapters).put("points", arr)
    }

    fun decodePointScan(o: JSONObject?): XxtWorkText.PointScan? {
        if (o == null) return null
        val arr = o.optJSONArray("points") ?: return null
        val pts = ArrayList<XxtWorkText.Point>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val passed = if (!p.has("passed") || p.isNull("passed")) null else p.optBoolean("passed")
            pts.add(XxtWorkText.Point(p.optString("chapter"), p.optString("name"), p.optString("kind"), passed))
        }
        return XxtWorkText.PointScan(pts, o.optInt("chapters"), o.optInt("failedChapters"))
    }
}
