package com.haut.assistant.net.api

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * 教务那些「没有接口、只有一张网页」的页面（需求文档第 6 节）的解析器。
 *
 * 正方教务的信息页（学生信息 / 学业预警 / 旷课预警 / 公选学分）**全是服务端直出的 HTML**：
 * 一个 `<div class="panel-body">` 里塞几张 `<table>`，外加一个学生照片 `<img>`。
 * 没有 JSON 可用，所以只能解析 DOM。
 *
 * ## 三条取舍
 * 1. **用 jsoup 而不是正则**。这些表格有嵌套（tr 里套 table 的情况真实存在），
 *    正则一遇到嵌套就会把「节次表」的格子当成主表的数据读出来；
 * 2. **表格按「行数最多」挑**，不按 class 名挑 —— 正方的 class 名（`#tabGrid`、`.formTable`）
 *    每版都不一样，而行数最多的那张一定就是主数据表（照片页除外）；
 * 3. **解析不到就回空**，由调用方决定是「这学期没有预警」还是「页面结构变了」。
 *    解析器自己**不猜**：宁可在界面上显示「这个页面没有表格」，也不要把
 *    「个人信息」的表格当成「学业预警」显示出去。
 */
object HtmlPage {

    /** 一张网页最多捡多少段散段（只是防爆内存的上限，不是「只显示这么多」） */
    private const val MAX_PARAGRAPHS = 200

    /** 一个页面的三段内容：标题 / 表头 / 行 / 纯文本 / 照片地址 */
    data class Parsed(
        val title: String = "",
        val headers: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList(),
        val paragraphs: List<String> = emptyList(),
        val photoUrl: String = "",
        /** 这个页面上所有能找到的键值对（学生信息页用它，比如「学号 → 202111010101」） */
        val pairs: List<Pair<String, String>> = emptyList()
    ) {
        val empty: Boolean get() = headers.isEmpty() && rows.isEmpty() && paragraphs.isEmpty() && pairs.isEmpty()
    }

    /** 解析一张教务页面。[baseUrl] 用于把相对的照片地址补全。 */
    fun parse(html: String, baseUrl: String = ""): Parsed {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return Parsed()
        val title = doc.title().trim()
        val tables = doc.select("table")
        val best = pickBestTable(tables)
        val (headers, rows) = readTable(best)
        val pairs = if (rows.isEmpty()) readPairs(doc) else emptyList()
        return Parsed(
            title = title,
            headers = headers,
            rows = rows,
            // 散段**页面上有就一定要读出来**：真账号的学籍卡是一张只写着打印表头
            // （「姓名 | 拼音」）的表 + 几十段没有标签的散段，内容全在散段里。
            // 以前这里 gate 着「没有表才读散段」，那张表一在，48 段就一起丢了。
            paragraphs = readParagraphs(doc),
            photoUrl = findPhoto(doc, baseUrl),
            pairs = pairs
        )
    }

    /**
     * 挑主数据表：**行数最多的那张**。
     * 反过来（按 class 挑）会在教务把 `tabGrid` 改名那天读到一张空表，
     * 用户看到的会是「你这学期没有任何记录」——最坏的那种错。
     */
    fun pickBestTable(tables: List<Element>): Element? {
        var best: Element? = null
        var bestRows = 0
        for (t in tables) {
            // 有嵌套表时，父表会把子表的行也算进来，所以按**直接子 tbody/tr**数
            val direct = t.select("> tbody > tr, > tr").size
            val n = if (direct > 0) direct else t.select("tr").size
            if (n > bestRows) {
                bestRows = n
                best = t
            }
        }
        return if (bestRows >= 1) best else null
    }

    /** 读一张表：第一行当表头，其余当数据。空单元格保留成空串（列不能错位）。 */
    fun readTable(table: Element?): Pair<List<String>, List<List<String>>> {
        if (table == null) return emptyList<String>() to emptyList()
        val trs = table.select("> tbody > tr, > tr").ifEmpty { table.select("tr") }
        if (trs.isEmpty()) return emptyList<String>() to emptyList()
        val head = cells(trs.first())
        val body = ArrayList<List<String>>()
        for (i in 1 until trs.size) {
            val c = cells(trs[i])
            // 整行都是空的（正方用来做分隔的 spacer 行）直接丢，不要当成一条数据
            if (c.all { it.isBlank() }) continue
            body.add(c)
        }
        // 表头那一行也可能其实是数据（没有 thead 的表）：只有一行时当数据
        if (body.isEmpty() && head.any { it.isNotBlank() }) {
            return emptyList<String>() to listOf(head)
        }
        return head to body
    }

    private fun cells(tr: Element): List<String> {
        val out = ArrayList<String>(8)
        for (td in tr.select("> th, > td")) {
            out.add(td.text().replace('\u00A0', ' ').trim())
        }
        return out
    }

    /**
     * 键值对读法：正方把「学号：202111010101」写成
     * `<th>学号</th><td>202111010101</td>`，或者 `<label>学号</label><span>…</span>`。
     * 两种都认。
     */
    fun readPairs(doc: Document): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(16)
        for (tr in doc.select("tr")) {
            val ths = tr.select("> th")
            val tds = tr.select("> td")
            if (ths.size == 1 && tds.size == 1) {
                val k = ths[0].text().trim().trimEnd('：', ':')
                val v = tds[0].text().trim()
                if (k.isNotBlank() && v.isNotBlank()) out.add(k to v)
                continue
            }
            // 同一行里多组「标签 + 值」：**标签格必须是 th**。
            // 不然数据表里一串 td（`张三 | 男 | 计算机`）会被配成「张三 → 男」这种
            // 垃圾「栏目名」—— 贴错比不贴更糟，用户会把编出来的栏目名当成教务给的。
            val cells = tr.select("> th, > td")
            var i = 0
            while (i + 1 < cells.size) {
                val k = cells[i].text().trim().trimEnd('：', ':')
                val v = cells[i + 1].text().trim()
                if (cells[i].tagName() == "th" && k.isNotBlank() && v.isNotBlank() && k.length <= 12) {
                    out.add(k to v)
                    i += 2
                } else {
                    i++
                }
            }
        }
        // `<label>学号</label><span>202111010101</span>` 这一支（上面的 KDoc 一直写着要认）
        for (lab in doc.select("label")) {
            val k = lab.text().trim().trimEnd('：', ':')
            if (k.isBlank() || k.length > 12) continue
            val v = lab.nextElementSibling()?.text()?.trim() ?: ""
            if (v.isBlank()) continue
            out.add(k to v)
        }
        return out.distinctBy { it.first }
    }

    /** 没有表格时的兜底：把 panel 里的段落文字捡出来 */
    fun readParagraphs(doc: Document): List<String> {
        val body = doc.selectFirst(".panel-body") ?: doc.body() ?: return emptyList()
        return body.select("p, div.alert, div.text, span.text").map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()
            // 上限只是防页面里上千段把内存吃光。真账号的学籍卡有 48 段，
            // 以前的 40 会把最后几段（联系方式、考生号…）直接切掉。
            .take(MAX_PARAGRAPHS)
    }

    /**
     * 学生照片。正方 XSB 照片的地址形态（都见过）：
     *   `/jwglxt/xtgl/xsxxx_cxXsxx.html?doType=downloadZp&xh=2021...`
     *   `<img src="/jwglxt/xtgl/xsxxx_cxXsxx.html?doType=downloadZp...">`
     * 找 `<img>` 里带 `downloadZp` 或 `Zp` 的那个，补成绝对地址。
     */
    fun findPhoto(doc: Document, baseUrl: String): String {
        val imgs = doc.select("img")
        for (img in imgs) {
            val src = img.attr("src").trim()
            if (src.isBlank()) continue
            val low = src.lowercase()
            if (low.contains("downloadzp") || low.contains("zp") || low.contains("photo")) {
                return absolutize(src, baseUrl)
            }
        }
        return ""
    }

    fun absolutize(src: String, baseUrl: String): String {
        if (src.startsWith("http://") || src.startsWith("https://")) return src
        val b = baseUrl.trimEnd('/')
        if (b.isBlank()) return src
        return if (src.startsWith("/")) "$b$src" else "$b/$src"
    }

    /**
     * 学分统计：公选课学分页上是一张「模块 / 要求学分 / 已获学分」的表，
     * 这里把「已获」列求和，用于个人主页那个「公选学分 6/8」的小字。
     * 认不出来回 null —— 界面上显示「—」，**不要显示 0**（0 会被当成「一分没修」）。
     */
    fun sumEarned(rows: List<List<String>>, headers: List<String>): Double? {
        val idx = headers.indexOfFirst { it.contains("已获") || it.contains("已得") || it.contains("获得") }
        if (idx < 0) return null
        var sum = 0.0
        var any = false
        for (r in rows) {
            val v = r.getOrNull(idx)?.toDoubleOrNull() ?: continue
            sum += v
            any = true
        }
        return if (any) sum else null
    }
}
