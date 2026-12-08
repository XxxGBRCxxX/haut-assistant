package com.haut.assistant.timetable

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * **课表二维码分享**（2026-11-30 用户要求）。
 *
 * ## 为什么不是「把 JSON 塞进二维码」
 * 一份 18 门课的 JSON 约 30 KB，而二维码（最大版本 40、最低纠错）最多装约 2.9 KB。
 * 所以走三步压缩：
 * 1. **只留必要的字段**（课名 / 老师 / 每段的星期、节次、周次、教室）——
 *    导入时会重新分配 id、按本地课存，颜色与提醒属于「这台手机」的东西，不带；
 * 2. **字段名换成单字母**，`sections` 用数组不用对象；
 * 3. **gzip + Base64URL**。
 *
 * 实测：18 门课的典型课表压完约 900–1300 字符，二维码装得下；
 * 装不下就**直说太长**，让用户改用「导出 JSON 发文件」——不偷偷砍掉几门课。
 *
 * ## 导入侧
 * 扫到的字符串可能被人截断或改过，所以解不开就回 null，**不猜**。
 */
object QrShare {

    /** 格式标记（`haut timetable qr` 的缩写）。 */
    const val MARK = "htq1"

    /** 一个二维码最多建议装多少字符（再长手机扫起来会糊）。 */
    const val MAX_CHARS = 2000

    /** 打包结果。 */
    data class Packed(val text: String, val courses: Int) {
        val tooLong: Boolean get() = text.length > MAX_CHARS
    }

    /** 课表 → 二维码文本。 */
    fun pack(courses: List<Course>): Packed {
        val arr = JSONArray()
        for (c in courses) {
            val secs = JSONArray()
            for (s in c.sections) {
                if (!s.valid) continue
                secs.put(
                    JSONArray().apply {
                        put(s.day)
                        put(s.startPeriod)
                        put(s.endPeriod)
                        put(s.weeks)
                        put(s.room)
                    }
                )
            }
            if (secs.length() == 0) continue
            arr.put(
                JSONObject().apply {
                    put("n", c.name.trim())
                    put("t", c.teacher.trim())
                    put("s", secs)
                }
            )
        }
        val root = JSONObject().apply {
            put("f", MARK)
            put("c", arr)
        }
        val raw = root.toString().toByteArray(Charsets.UTF_8)
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(raw) }
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(gz.toByteArray())
        return Packed(MARK + ":" + b64, arr.length())
    }

    /** 解包。认不出 / 解不开回 null。 */
    fun unpack(text: String): List<Course>? {
        val t = text.trim()
        if (!t.startsWith(MARK + ":")) return null
        val b64 = t.substring(MARK.length + 1)
        val bytes = runCatching { Base64.getUrlDecoder().decode(b64) }.getOrNull() ?: return null
        val raw = runCatching {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        }.getOrNull() ?: return null
        val root = runCatching { JSONObject(String(raw, Charsets.UTF_8)) }.getOrNull() ?: return null
        if (root.optString("f") != MARK) return null
        val arr = root.optJSONArray("c") ?: return null
        val out = ArrayList<Course>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("n").trim()
            if (name.isEmpty()) continue
            val sections = ArrayList<CourseSection>()
            val sa = o.optJSONArray("s")
            if (sa != null) {
                for (k in 0 until sa.length()) {
                    val a = sa.optJSONArray(k) ?: continue
                    if (a.length() < 5) continue
                    val sec = CourseSection(
                        day = a.optInt(0, 0),
                        startPeriod = a.optInt(1, 0),
                        endPeriod = a.optInt(2, 0),
                        weeks = a.optString(3),
                        room = a.optString(4)
                    )
                    if (sec.valid) sections.add(sec)
                }
            }
            if (sections.isEmpty()) continue
            out.add(
                Course(
                    id = 0,
                    name = name,
                    teacher = o.optString("t"),
                    sections = sections,
                    // 扫码导入的一律按本地课存：从教务重拉课表时不会被删
                    isLocal = true,
                    note = "扫码导入"
                )
            )
        }
        return out
    }

    /** 一句人话：能不能装进二维码。 */
    fun hint(p: Packed): String =
        if (p.tooLong)
            "压缩后 " + p.text.length + " 字符，超过二维码能装的上限（" + MAX_CHARS +
                "）。改用「导出课表 JSON」发文件更稳，别指望二维码。"
        else
            "压缩后 " + p.text.length + " 字符（" + p.courses + " 门课），二维码装得下。"
}
