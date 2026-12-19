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
        val enc: String = "",
        /** 新版课程页的 openc，作业/章节接口要原样带回去。 */
        val openc: String = ""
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
        // 课程页里常直接嵌着 mooc2-ans…/mycourse/stu?…&cpi=…&enc=…&t=… 的链接；
        // hidden 域取不到时从这条链接补，避免拿空 enc 去拼作业/章节地址。
        fun queryOf(url: String): Map<String, String> {
            val q = unescape(url).substringAfter('?', "")
            if (q.isBlank()) return emptyMap()
            val out = HashMap<String, String>()
            for (pair in q.split('&')) {
                val key = pair.substringBefore('=').trim().lowercase()
                if (key.isBlank() || out.containsKey(key)) continue
                val value = runCatching {
                    java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                }.getOrDefault(pair.substringAfter('=', ""))
                out[key] = value
            }
            return out
        }
        val stuLink = Regex("""(?:https?:)?//[^"'\s<>]*?/mycourse/(?:stu|studentcourse)\?[^"'\s<>]+""")
            .find(html)?.value.orEmpty()
        val lq = queryOf(stuLink)
        val t = hidden("t").ifBlank {
            scriptValue("t", "_t").takeIf { v -> v.length >= 10 && v.all { c -> c.isDigit() } }
                .orEmpty().ifBlank { lq["t"].orEmpty() }
        }
        val stuenc = hidden("stuenc").ifBlank {
            hidden("stuEnc").ifBlank { scriptValue("stuenc", "stuEnc") }.ifBlank { lq["stuenc"].orEmpty() }
        }
        val enc = hidden("enc").ifBlank {
            scriptValue("enc", "courseEnc").ifBlank { lq["enc"].orEmpty() }
        }
        return CourseParams(
            courseId = hidden("courseid").ifBlank { hidden("courseId") }.ifBlank { lq["courseid"].orEmpty() },
            classId = hidden("clazzid").ifBlank { hidden("classId") }.ifBlank { lq["clazzid"].orEmpty() },
            cpi = hidden("cpi").ifBlank { lq["cpi"].orEmpty() },
            workEnc = hidden("workEnc").ifBlank { hidden("workenc") },
            examEnc = hidden("examEnc").ifBlank { hidden("examenc") },
            workUrl = dataUrlFor("作业", "work"),
            examUrl = dataUrlFor("考试", "exam"),
            t = t,
            stuenc = stuenc,
            enc = enc,
            openc = hidden("openc").ifBlank { scriptValue("openc") }
        )
    }

    /** 作业列表地址；参数不全就回空串（调用方据此跳过这门课，而不是打一个必然 404 的地址）。 */
    fun workListUrl(p: CourseParams): String {
        if (!p.usable || p.workEnc.isBlank() || p.workUrl.isBlank()) return ""
        val sep = if (p.workUrl.contains("?")) "&" else "?"
        return p.workUrl + sep + "courseId=" + p.courseId + "&classId=" + p.classId + "&enc=" + p.workEnc
    }

    /** 考试列表地址。 */
    fun examListUrl(p: CourseParams): String {
        if (!p.usable || p.examEnc.isBlank() || p.examUrl.isBlank()) return ""
        val sep = if (p.examUrl.contains("?")) "&" else "?"
        return p.examUrl + sep + "courseId=" + p.courseId + "&classId=" + p.classId + "&enc=" + p.examEnc
    }

    /**
     * 作业列表的所有候选地址。
     *
     * 主入口按学习通 mcp 实测的完整参数拼：
     * `courseId/classId/cpi/ut/openc/enc=workEnc/t/stuenc=页面enc/isdisplaytable=2`。
     * 作业的 `enc` 必须是课程页隐藏域里的 `workEnc`，页面上的 `enc` 只能当 `stuenc`；
     * 旧版 data-url 与只带 courseId/classId/enc 的入口留作兜底。
     */
    fun workListUrls(p: CourseParams, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (!p.usable) return emptyList()
        val out = ArrayList<String>()
        val old = workListUrl(p)
        if (old.isNotBlank()) out.add(old)
        if (p.workEnc.isNotBlank()) {
            // t 是请求时间戳（参考实现每次取当前毫秒），不是签名里必须沿用课程页旧值
            val t = nowMs.toString()
            val stuenc = p.enc.ifBlank { p.stuenc }
            out.add(
                "https://mooc1.chaoxing.com/mooc2/work/list?courseId=" + p.courseId +
                    "&classId=" + p.classId + "&cpi=" + p.cpi.ifBlank { "0" } +
                    "&ut=s&openc=" + p.openc + "&enc=" + p.workEnc +
                    "&t=" + t + "&stuenc=" + stuenc + "&isdisplaytable=2"
            )
            out.add(
                "https://mooc1.chaoxing.com/mooc2/work/list?courseId=" + p.courseId +
                    "&classId=" + p.classId + "&enc=" + p.workEnc
            )
        }
        return out.distinct()
    }

    /**
     * 考试列表的所有候选地址。
     *
     * 2026-12-10 实测：`exam-ans/mooc2/exam/exam-list?courseid=&clazzid=&cpi=`
     * 用**全小写**参数直接返回真列表页，不要求 enc；大驼峰会回 1KB 空壳。
     * 旧版 data-url 与带 enc 的变体留作兜底。
     */
    fun examListUrls(p: CourseParams, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (!p.usable) return emptyList()
        val out = ArrayList<String>()
        val cpi = p.cpi.ifBlank { "0" }
        out.add(
            "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?courseid=" + p.courseId +
                "&clazzid=" + p.classId + "&cpi=" + cpi + "&ut=s"
        )
        val old = examListUrl(p)
        if (old.isNotBlank()) out.add(old)
        val enc = p.examEnc.ifBlank { p.enc }
        if (enc.isNotBlank()) {
            val t = nowMs.toString()
            out.add(
                "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?courseid=" + p.courseId +
                    "&clazzid=" + p.classId + "&cpi=" + cpi +
                    "&ut=s&t=" + t + "&stuenc=" + p.stuenc + "&enc=" + enc
            )
        }
        return out.distinct()
    }

    // ────────────────────────── 列表 ──────────────────────────

    /**
     * 解析作业/考试列表。
     *
     * 兼容三种真实结构：
     * 1. 旧版 `<li data="…" aria-label="名称 ; 状态">`（第三方实测/现有单测）；
     * 2. 2026 新版作业页 `<li onclick="goTask(this);" data="…">` 里的
     *    `<p class="overHidden2 fl">标题</p>` 与 `<p class="status fl">状态</p>`；
     * 3. 考试页的 `onclick="viewExamAnswer('考试id','作答id')"` 加同一条目里的
     *    `overHidden2` / `status`（或 aria-label）。
     *
     * 认不出标题的条目一律跳过，不把导航项/普通脚本当作业。
     */
    fun parseList(html: String): List<Task> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<Task>()
        val seen = HashSet<String>()
        fun add(t: Task) {
            val key = listOf(t.name, t.status, t.workId, t.answerId, t.url).joinToString("|")
            if (seen.add(key)) out.add(t)
        }
        fun attrsOf(tag: String): Map<String, String> {
            val a = LinkedHashMap<String, String>()
            Regex("""([A-Za-z0-9_:-]+)\s*=\s*("[^"]*"|'[^']*')""").findAll(tag).forEach { m ->
                a[m.groupValues[1].lowercase()] = unescape(m.groupValues[2].trim().trim('"', '\''))
            }
            return a
        }
        fun paramOf(url: String, vararg names: String): String {
            for (n in names) {
                Regex("""(?i)(?:[?&]|^)""" + Regex.escape(n) + """=(\d+)""").find(url)?.let {
                    return it.groupValues[1]
                }
            }
            return ""
        }
        val tagStripper = Regex("""<[^>]+>""")
        fun clean(raw: String): String = unescape(raw.replace(tagStripper, " "))
            .replace(Regex("""\s+"""), " ").trim()
        fun classText(block: String, cls: String): String {
            val re = Regex(
                """(?is)<([a-zA-Z0-9]+)\b[^>]*\bclass\s*=\s*["'][^"']*""" +
                    Regex.escape(cls) + """[^"']*["'][^>]*>(.*?)</\1>"""
            )
            return re.find(block)?.let { clean(it.groupValues[2]) }.orEmpty()
        }

        // ① 旧版 aria-label（属性顺序与引号都宽松）
        for (tag in Regex("""<[^>]+>""").findAll(html)) {
            val a = attrsOf(tag.value)
            val url = a["data"].orEmpty().trim()
            val label = a["aria-label"].orEmpty().trim()
            if (url.isBlank() || label.isBlank()) continue
            val parts = label.split(";", "；").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            add(
                Task(
                    name = parts[0],
                    status = parts.getOrNull(1)?.trim().orEmpty().ifBlank { "未知" },
                    workId = paramOf(url, "workId", "workid", "work_id"),
                    answerId = paramOf(url, "answerId", "answerid", "answer_id"),
                    url = url
                )
            )
        }

        // ② 新版作业 / ③ 考试：都按 <li> 分块，避免把整页里别的条目的标题配错
        val blocks = Regex("""(?is)<li\b[^>]*>.*?</li>""").findAll(html).map { it.value }
        for (block in blocks) {
            val openTag = Regex("""(?is)^\s*<li\b[^>]*>""").find(block)?.value.orEmpty()
            val liAttrs = attrsOf(openTag)
            val aria = liAttrs["aria-label"].orEmpty().trim()
            val ariaParts = if (aria.isBlank()) emptyList() else {
                aria.split(";", "；").map { it.trim() }.filter { it.isNotEmpty() }
            }
            var url = liAttrs["data"].orEmpty().trim()
            if (url.isBlank()) {
                url = Regex("""(?is)<a\b[^>]*\bhref\s*=\s*["']([^"']+)["']""")
                    .find(block)?.groupValues?.get(1)?.trim().orEmpty()
            }

            // 考试：viewExamAnswer('考试 id','作答 id')
            val exam = Regex(
                """viewExamAnswer\s*\(\s*['"](\d+)['"]\s*,\s*['"](\d+)['"]"""
            ).find(block)
            if (exam != null) {
                val title = classText(block, "overHidden2").ifBlank { ariaParts.getOrNull(0).orEmpty() }
                if (title.isNotEmpty()) {
                    val status = classText(block, "status").ifBlank {
                        ariaParts.getOrNull(1).orEmpty().ifBlank { "未知" }
                    }
                    add(
                        Task(
                            name = title,
                            status = status,
                            workId = exam.groupValues[1],
                            answerId = exam.groupValues[2],
                            url = url
                        )
                    )
                }
                continue
            }

            // 作业：新版页面用 overHidden2 + status
            val title = classText(block, "overHidden2")
            if (title.isNotBlank() && url.isNotBlank()) {
                val status = classText(block, "status").ifBlank {
                    ariaParts.getOrNull(1).orEmpty().ifBlank { "未知" }
                }
                add(
                    Task(
                        name = title,
                        status = status,
                        workId = paramOf(url, "workId", "workid", "work_id"),
                        answerId = paramOf(url, "answerId", "answerid", "answer_id"),
                        url = url
                    )
                )
            }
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

    /** 章节页上的一条章节（`<div id="cur<knowledgeid>">`）。 */
    data class Chapter(
        val id: String,
        val title: String = "",
        val jobCount: Int = 1,
        val finished: Boolean = false,
        val needUnlock: Boolean = false
    )

    /**
     * 解析真实章节列表页（`chapter_unit -> li -> div#cur<数字>`）。
     * 标题取 `a.clicktitle`，任务数取 `input.knowledgeJobCount`，
     * 状态取 `span.bntHoverTips`（已完成/解锁）。认不出的条目直接跳过。
     */
    fun parseChapters(html: String): List<Chapter> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<Chapter>()
        val seen = HashSet<String>()
        val tagStripper = Regex("""<[^>]+>""")
        fun clean(raw: String): String = unescape(raw.replace(tagStripper, " "))
            .replace(Regex("""\s+"""), " ").trim()
        for (block in Regex("""(?is)<li\b[^>]*>.*?</li>""").findAll(html)) {
            val text = block.value
            val id = Regex("""(?is)\bid\s*=\s*["']cur(\d{1,20})["']""").find(text)
                ?.groupValues?.get(1) ?: continue
            if (!seen.add(id)) continue
            val title = Regex(
                """(?is)<a\b[^>]*\bclass\s*=\s*["'][^"']*clicktitle[^"']*["'][^>]*>(.*?)</a>"""
            ).find(text)?.let { clean(it.groupValues[1]) }.orEmpty()
                .ifBlank {
                    Regex("""(?is)<[^>]*\bclass\s*=\s*["'][^"']*clicktitle[^"']*["'][^>]*\btitle\s*=\s*["']([^"']+)["']""")
                        .find(text)?.groupValues?.get(1).orEmpty()
                }
            val countTag = Regex("""(?is)<input\b[^>]*knowledgeJobCount[^>]*>""")
                .find(text)?.value.orEmpty()
            val count = Regex("""value\s*=\s*["'](\d+)["']""").find(countTag)?.groupValues?.get(1)
                ?.toIntOrNull()?.coerceIn(1, 7) ?: 1
            out.add(
                Chapter(
                    id = id,
                    title = title,
                    jobCount = count,
                    finished = text.contains("已完成"),
                    needUnlock = text.contains("解锁") || text.contains("暂未开放")
                )
            )
        }
        return out
    }

    /** 从课程主页、章节树或 getTeacherAjax 调用里抠出章节 id。 */
    fun parseChapterIds(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        val patterns = listOf(
            Regex("""[?&](?:chapterId|chapterid)=(\d{3,})"""),
            Regex("""(?:[?&]|["'])(?:knowledgeid|knowledgeId)["']?\s*[:=]\s*["']?(\d{3,})"""),
            Regex("""getTeacherAjax\s*\([^)]*?,\s*[^)]*?,\s*["'](\d{3,})["']\s*\)"""),
            Regex("""chapterId["']?\s*[:=]\s*["']?(\d{3,})["']?"""),
            // 真实章节页：<div class="chapter_item" id="cur123456789">（偶尔单引号）
            Regex("""(?is)\bid\s*=\s*["']cur(\d{1,20})["']""")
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
        if (json.isBlank()) return emptyList()
        // 真实 knowledge/cards 是 HTML/JS，任务 JSON 在 `mArg={...};` 里；
        // 旧版单测/接口也可能直接给一段 JSON。两种都接，认不出回空。
        fun extractMArg(s: String): String? {
            val m = Regex("""mArg\s*=\s*""").find(s) ?: return null
            var i = m.range.last + 1
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length || s[i] != '{') return null
            var depth = 0
            var quote = '\u0000'
            var escaped = false
            for (j in i until s.length) {
                val c = s[j]
                if (quote != '\u0000') {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == quote) quote = '\u0000'
                } else {
                    when (c) {
                        '"', '\'' -> quote = c
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) return s.substring(i, j + 1)
                        }
                    }
                }
            }
            return null
        }
        val raw = json.trim()
        val root = if (raw.startsWith("{")) {
            runCatching { JSONObject(raw) }.getOrNull()
        } else {
            runCatching { extractMArg(raw)?.let { JSONObject(it) } }.getOrNull()
        } ?: return emptyList()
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
            val prop = o.optJSONObject("property")
            val raw = listOf(
                prop?.optString("type").orEmpty(),
                prop?.optString("resourceType").orEmpty(),
                o.optString("typeName"),
                o.optString("fileType"),
                o.optString("type")
            ).map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            val lower = raw.lowercase()
            return when {
                lower == "4" || lower == "video" -> "视频"
                lower == "3" || lower == "5" || lower == "document" -> "文档"
                lower == "6" || lower == "read" -> "阅读"
                lower == "2" || lower == "quiz" -> "测验"
                lower == "1" || lower == "work" || lower == "workid" -> "作业"
                lower.contains("live") || lower == "livestream" -> "直播"
                raw.isBlank() -> "任务点"
                else -> raw
            }
        }

        fun addPoint(o: JSONObject, chap: String) {
            val prop = o.optJSONObject("property")
            val name = listOf(
                prop?.optString("name").orEmpty(),
                prop?.optString("title").orEmpty(),
                o.optString("name"),
                o.optString("title"),
                o.optString("jobName"),
                o.optString("attribute")
            ).map { it.trim() }.firstOrNull { it.isNotBlank() } ?: return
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
