package com.haut.assistant.xxt

import org.json.JSONArray
import org.json.JSONObject

/**
 * **学习通的作业 / 考试 / 成绩解析**（2026-11-30，规则取自 `LIXIYAN01/chaoxing-api`）。
 *
 * ## 为什么是「解析 HTML」而不是「调 JSON 接口」
 * 那个项目实测下来：学习通的作业与考试列表**只给 HTML 片段**（`<li data="…" aria-label="…">`），
 * 成绩页也是一整页 HTML（~58KB）。没有 JSON 版本可调，所以只能按结构抠。
 *
 * ## 关键的三处隐式参数（不抠出来后面全打不动）
 * 课程主页里有三个隐藏域：
 * - `courseid` / `clazzid` —— 作业与考试接口都要
 * - `workEnc` / `examEnc` —— 每次进入课程都会变，**不能缓存**
 * 作业入口是个 `data-url="…"`（`<li title="作业" data-url="…">`），
 * 拼成 `data-url?courseId=&classId=&enc=` 才是列表地址。
 *
 * ## 三条不糊弄
 * 1. **认不出就回空**（不回一个「假的已完成」）：教务/学习通改版时这一步最常坏；
 * 2. **状态原样透出**（已完成 / 未交 / 未完成 / 待批阅），不自己归纳成「已完成/未完成」两档；
 * 3. 抠 `aria-label` 时把 `&nbsp;` 与实体都还原，否则分类里会出现「未交 」这种带空格的对不上。
 */
object XxtWorkText {

    /** 课程主页里抠出来的、后面要用的一组参数。 */
    data class CourseParams(
        val courseId: String = "",
        val classId: String = "",
        val cpi: String = "",
        val workEnc: String = "",
        val examEnc: String = "",
        /** 作业入口的 `data-url`（含 `work` 的那个）。 */
        val workUrl: String = "",
        /** 考试入口的 `data-url`。 */
        val examUrl: String = "",
        /** 课程页里的时间戳、stuenc 和旧 enc，供新版 mooc2 列表接口做兜底。 */
        val t: String = "",
        val stuenc: String = "",
        val enc: String = ""
    ) {
        val usable: Boolean get() = courseId.isNotBlank() && classId.isNotBlank()
    }

    /** 一条作业/考试。 */
    data class Task(
        val name: String,
        /** 原样状态：已完成 / 未交 / 未完成 / 待批阅 / 未知 */
        val status: String,
        val workId: String = "",
        val answerId: String = "",
        /** 详情页地址（列表里那条 data）。 */
        val url: String = ""
    ) {
        /** 还没交的（未交 + 未完成）。 */
        val todo: Boolean get() = status == "未交" || status == "未完成"
    }

    // ────────────────────────── 课程主页 ──────────────────────────

    /** 从课程主页 HTML 抠参数。认不出就回空字段，不猜。 */
    fun parseCourseParams(html: String): CourseParams {
        if (html.isBlank()) return CourseParams()
        fun attrs(tag: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            Regex("""([A-Za-z0-9_:-]+)\s*=\s*("[^"]*"|'[^']*')""").findAll(tag).forEach { m ->
                val key = m.groupValues[1].lowercase()
                val raw = m.groupValues[2].trim().trim('"', '\'')
                out[key] = unescape(raw)
            }
            return out
        }
        val tags = Regex("""<[^>]+>""").findAll(html).map { it.value }.toList()
        fun hidden(name: String): String {
            val target = name.lowercase()
            for (tag in tags) {
                val a = attrs(tag)
                if (a["name"].orEmpty().equals(target, true) || a["id"].orEmpty().equals(target, true)) {
                    val v = a["value"].orEmpty().trim()
                    if (v.isNotBlank()) return v
                }
            }
            return ""
        }
        fun dataUrlFor(title: String, contains: String): String {
            for (tag in tags) {
                val a = attrs(tag)
                if (a["title"].orEmpty().contains(title)) {
                    val url = a["data-url"].orEmpty().trim()
                    if (url.isNotBlank()) return url
                }
            }
            for (tag in tags) {
                val url = attrs(tag)["data-url"].orEmpty().trim()
                if (url.contains(contains, true)) return url
            }
            return ""
        }
        fun scriptValue(vararg names: String): String {
            for (n in names) {
                Regex("""(?:var\s+|let\s+|const\s+|window\.)?""" + Regex.escape(n) + """\s*=\s*['"]([^'"]+)['"]""")
                    .find(html)?.let { return it.groupValues[1] }
            }
            return ""
        }
        val t = hidden("t").ifBlank {
            scriptValue("t", "_t").takeIf { v -> v.length >= 10 && v.all { c -> c.isDigit() } }.orEmpty()
        }
        val stuenc = hidden("stuenc").ifBlank { hidden("stuEnc").ifBlank { scriptValue("stuenc", "stuEnc") } }
        val enc = hidden("enc").ifBlank { scriptValue("enc", "courseEnc") }
        return CourseParams(
            courseId = hidden("courseid").ifBlank { hidden("courseId") },
            classId = hidden("clazzid").ifBlank { hidden("classId") },
            cpi = hidden("cpi"),
            workEnc = hidden("workEnc").ifBlank { hidden("workenc") },
            examEnc = hidden("examEnc").ifBlank { hidden("examenc") },
            workUrl = dataUrlFor("作业", "work"),
            examUrl = dataUrlFor("考试", "exam"),
            t = t,
            stuenc = stuenc,
            enc = enc
        )
    }

    /** 作业列表地址；参数不全就回空串（调用方据此跳过这门课，而不是打一个必然 404 的地址）。 */
    fun workListUrl(p: CourseParams): String {
        if (!p.usable || p.workEnc.isBlank() || p.workUrl.isBlank()) return ""
        return p.workUrl + "?courseId=" + p.courseId + "&classId=" + p.classId + "&enc=" + p.workEnc
    }

    /** 考试列表地址。 */
    fun examListUrl(p: CourseParams): String {
        if (!p.usable || p.examEnc.isBlank() || p.examUrl.isBlank()) return ""
        return p.examUrl + "?courseId=" + p.courseId + "&classId=" + p.classId + "&enc=" + p.examEnc
    }

    /** 作业列表的所有候选地址：旧版 data-url 优先，再用新版 mooc2 兜底。 */
    fun workListUrls(p: CourseParams, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (!p.usable) return emptyList()
        val out = ArrayList<String>()
        val old = workListUrl(p)
        if (old.isNotBlank()) out.add(old)
        val enc = p.workEnc.ifBlank { p.enc }
        if (enc.isNotBlank()) {
            val t = p.t.ifBlank { nowMs.toString() }
            out.add(
                "https://mooc1.chaoxing.com/mooc2/work/list?courseId=" + p.courseId +
                    "&classId=" + p.classId + "&cpi=" + p.cpi.ifBlank { "0" } +
                    "&ut=s&t=" + t + "&stuenc=" + p.stuenc + "&enc=" + enc
            )
        }
        return out.distinct()
    }

    /** 考试列表的所有候选地址。 */
    fun examListUrls(p: CourseParams, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (!p.usable) return emptyList()
        val out = ArrayList<String>()
        val old = examListUrl(p)
        if (old.isNotBlank()) out.add(old)
        val enc = p.examEnc.ifBlank { p.enc }
        if (enc.isNotBlank()) {
            val t = p.t.ifBlank { nowMs.toString() }
            out.add(
                "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?courseid=" + p.courseId +
                    "&clazzid=" + p.classId + "&cpi=" + p.cpi.ifBlank { "0" } +
                    "&ut=s&t=" + t + "&stuenc=" + p.stuenc + "&enc=" + enc
            )
        }
        return out.distinct()
    }

    // ────────────────────────── 列表 ──────────────────────────

    /**
     * 解析作业/考试列表（`<li data="…" aria-label="名称 ; 状态">`）。
     *
     * 真实页面属性顺序并不固定，所以先拆每个标签的属性再取值，兼容单/双引号；
     * 没有 aria-label 的标签不当作任务（避免把普通导航项算进来）。
     */
    fun parseList(html: String): List<Task> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<Task>()
        for (tag in Regex("""<[^>]+>""").findAll(html)) {
            val a = LinkedHashMap<String, String>()
            Regex("""([A-Za-z0-9_:-]+)\s*=\s*("[^"]*"|'[^']*')""").findAll(tag.value).forEach { m ->
                a[m.groupValues[1].lowercase()] = unescape(m.groupValues[2].trim().trim('"', '\''))
            }
            val url = a["data"].orEmpty().trim()
            val label = a["aria-label"].orEmpty().trim()
            if (url.isBlank() || label.isBlank()) continue
            val parts = label.split(";", "；").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            fun param(vararg names: String): String {
                for (n in names) {
                    Regex("""(?i)(?:[?&]|^)""" + Regex.escape(n) + """=(\d+)""").find(url)?.let {
                        return it.groupValues[1]
                    }
                }
                return ""
            }
            out.add(
                Task(
                    name = parts[0],
                    status = parts.getOrNull(1)?.trim().orEmpty().ifBlank { "未知" },
                    workId = param("workId", "workid", "work_id"),
                    answerId = param("answerId", "answerid", "answer_id"),
                    url = url
                )
            )
        }
        return out
    }

    /** 按状态分组，**固定顺序**（未交在前，已完成在后）—— 界面上「要做的」永远在最上面。 */
    fun groupByStatus(tasks: List<Task>): List<Pair<String, List<Task>>> {
        val order = listOf("未交", "未完成", "待批阅", "已完成", "未知")
        val map = tasks.groupBy { it.status }
        val out = ArrayList<Pair<String, List<Task>>>()
        for (k in order) map[k]?.let { out.add(k to it) }
        // 学习通以后加了新状态也不丢：排在固定几档之后，按字典序
        for ((k, v) in map) if (k !in order) out.add(k to v)
        return out
    }

    /** 汇总一句：`共 12 项，其中 3 项还没交`。 */
    fun summary(tasks: List<Task>): String {
        if (tasks.isEmpty()) return "这门课没有作业/考试列表"
        val todo = tasks.count { it.todo }
        return "共 " + tasks.size + " 项" + if (todo > 0) "，其中 " + todo + " 项还没交" else "，都交了"
    }

    // ────────────────────────── 任务点扫描 ──────────────────────────

    /** 一个课程任务点（视频、文档、测验等）。[passed] 为 null 表示回包没给可识别的完成状态。 */
    data class Point(
        val chapter: String,
        val name: String,
        val kind: String,
        val passed: Boolean?
    )

    /** 一门课的任务点扫描结果；扫描失败的章节单独计数，不冒充已经查完。 */
    data class PointScan(
        val points: List<Point> = emptyList(),
        val chapters: Int = 0,
        val failedChapters: Int = 0
    )

    /** 从课程主页、章节树或 getTeacherAjax 调用里抠出章节 id。 */
    fun parseChapterIds(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        val patterns = listOf(
            Regex("""[?&](?:chapterId|chapterid)=(\d{3,})"""),
            Regex("""(?:[?&]|["'])(?:knowledgeid|knowledgeId)["']?\s*[:=]\s*["']?(\d{3,})"""),
            Regex("""getTeacherAjax\s*\([^)]*?,\s*[^)]*?,\s*["'](\d{3,})["']\s*\)"""),
            Regex("""chapterId["']?\s*[:=]\s*["']?(\d{3,})["']?""")
        )
        for (re in patterns) {
            for (m in re.findAll(html)) out.add(m.groupValues[1])
        }
        return out.toList()
    }

    /**
     * 解析章节任务点 JSON。学习通可能把附件放在 `attachments`、`cards[].attachments`
     * 或更深一层，所以递归找；只收带 `attachments` 的对象，认不出字段就留空。
     */
    fun parsePointCards(json: String, chapter: String): List<Point> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Point>()

        fun boolOf(o: JSONObject, vararg keys: String): Boolean? {
            for (k in keys) {
                if (!o.has(k) || o.isNull(k)) continue
                val v = o.opt(k)
                val b = when (v) {
                    is Boolean -> v
                    is Number -> v.toInt() != 0
                    is String -> when (v.trim().lowercase()) {
                        "true", "1", "yes", "已完成", "已通过" -> true
                        "false", "0", "no", "未完成", "未通过" -> false
                        else -> null
                    }
                    else -> null
                }
                if (b != null) return b
            }
            return null
        }

        fun kindOf(o: JSONObject): String {
            val raw = o.optString("typeName").ifBlank {
                o.optString("fileType").ifBlank { o.optString("type") }
            }
            return when (raw.trim()) {
                "4", "video" -> "视频"
                "3", "document" -> "文档"
                "5" -> "文档"
                "6", "read" -> "阅读"
                "2", "quiz" -> "测验"
                "1", "work" -> "作业"
                "" -> "任务点"
                else -> raw.trim()
            }
        }

        fun addPoint(o: JSONObject, chap: String) {
            val name = listOf("name", "title", "jobName", "attribute")
                .map { o.optString(it).trim() }
                .firstOrNull { it.isNotBlank() } ?: return
            out.add(
                Point(
                    chapter = chap,
                    name = unescape(name),
                    kind = kindOf(o),
                    passed = boolOf(o, "isPassed", "passed", "isPass", "finished", "isFinish", "finish", "status")
                )
            )
        }

        fun walk(v: Any?, chap: String) {
            when (v) {
                is JSONObject -> {
                    val cardName = v.optString("name").trim().takeIf { it.isNotBlank() && v.has("attachments") }
                    val here = cardName ?: chap
                    val arr = v.optJSONArray("attachments")
                    if (arr != null) {
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { addPoint(it, here) }
                    }
                    val keys = v.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val child = v.opt(k)
                        if (child is JSONObject || child is JSONArray) walk(child, here)
                    }
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i), chap)
            }
        }

        walk(root, chapter)
        return out.distinctBy { it.chapter + "|" + it.name + "|" + it.kind + "|" + it.passed }
    }

    // ────────────────────────── 成绩 ──────────────────────────

    /**
     * 从「统计-综合成绩」那一页抠综合得分。
     *
     * 这页很脏（58KB、表格套表格），所以只抠**一个数**：页面上
     * `综合成绩` 后面那个百分数或分数。抠不到回空串 —— 不拿 0 分糊。
     */
    fun parseOverallScore(html: String): String {
        if (html.isBlank()) return ""
        // ① 「综合成绩」后面紧跟的数字（可能隔着标签）
        val a = Regex("综合成绩[^0-9]{0,80}(\\d{1,3}(?:\\.\\d+)?)").find(html)?.groupValues?.get(1)
        if (a != null) return a
        // ② 常见的分数容器
        val b = Regex("class=\"[^\"]*score[^\"]*\"[^>]*>\\s*(\\d{1,3}(?:\\.\\d+)?)").find(html)
            ?.groupValues?.get(1)
        return b.orEmpty()
    }

    /** HTML 实体还原（只处理学习通真会出现的这几个）。 */
    fun unescape(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&amp;", "&")
}
