package com.haut.assistant.export

/**
 * 排版的纯逻辑：**折行、算列宽、分页、拼纯文本**。
 *
 * 零 Android 依赖，全部能在 JVM 单测里跑 —— 导出的东西是要发出去给人看的，
 * 折行错一格、列宽少一列，图片上就少一块字，这类毛病只能靠单测钉住。
 *
 * ## 一条硬约定：中文按两个字宽算
 *
 * 教务返回的全是中文（课程名、教师、教室、成绩）。若按「一个字符 = 一个字宽」
 * 折行，一张中文表格会挤成左窄右宽、列与列对不上。所以这里统一按
 * **东亚宽字符 = 2、其余 = 1** 计算宽度（[widthOf]），折行与列宽都走它。
 *
 * ## 另一条：宁可挤，不许越界
 *
 * [columnWidths] 的返回值之和**恒等于**调用方给的 `total`。装不下时先牺牲列宽
 * （内容会被折行），绝不会返回一个总和超标的列宽数组让渲染层把字画到纸外面去。
 */
object ExportLayout {

    /** 一列最少留这么宽，否则一个破折号都放不下。 */
    const val MIN_COLUMN = 3

    // ------------------------------------------------------------------ 宽度

    /**
     * 这个字符占几个字宽：东亚宽字符与全角标点算 2，其余算 1。
     *
     * 用的是 Unicode 的东亚宽度区间表，不是「`c.code > 127` 就算两格」——
     * 后者会把 Cyrillic、希腊字母、音标也当成两格（进而算错列宽）。
     * 控制字符按 0 算（不占位）。
     *
     * ## emoji 为什么也正好是 2
     *
     * emoji 在 UTF-16 里是**两个代理码元**，而代理码元（0xD800..0xDFFF）不在下面
     * 任何一段宽区间里，于是各算 1，合起来正好 2 个字宽 —— 与它们在终端与浏览器
     * 里的表现一致。所以下面的表**刻意不写** 0x1F300 那些区间：那些码点在 `Char`
     * 上永远匹配不到（`Char` 是 UTF-16 码元，装不下它们），写了只是误导。
     */
    fun charWidth(c: Char): Int = when {
        c == '\n' || c == '\r' -> 0
        c.code < 0x20 -> 0
        c.code < 0x7F -> 1
        c.isWide() -> 2
        else -> 1
    }

    private fun Char.isWide(): Boolean {
        val c = code
        return c in 0x1100..0x115F ||
            c in 0x2E80..0x303E ||
            c in 0x3041..0x33FF ||
            c in 0x3400..0x4DBF ||
            c in 0x4E00..0x9FFF ||
            c in 0xA000..0xA4CF ||
            c in 0xAC00..0xD7A3 ||
            c in 0xF900..0xFAFF ||
            c in 0xFE10..0xFE19 ||
            c in 0xFE30..0xFE6F ||
            c in 0xFF00..0xFF60 ||
            c in 0xFFE0..0xFFE6
    }

    /** 整串占几个字宽。 */
    fun widthOf(text: String): Int {
        var w = 0
        for (c in text) w += charWidth(c)
        return w
    }

    private fun widthOfSlice(text: String, from: Int, to: Int): Int {
        var w = 0
        for (i in from until to) w += charWidth(text[i])
        return w
    }

    // ------------------------------------------------------------------ 折行

    /**
     * 按字宽把一段文字折成若干行，每行不超过 `limit` 个字宽。
     *
     * 规则（都有单测钉着）：
     * - `limit <= 0` ⇒ 原样回一行（**不切成空表**，那会让内容凭空消失）。
     * - 串里本来就有 `\n` ⇒ 它是**强制换行**，不会被合并成一行。
     * - 一行里装得下就一行；装不下时优先在**空格**处断（英文与网址不会被切成
     *   半截单词），窗口后 1/3 内有空格才认；没有就按宽度硬断（中文没有空格）。
     * - 无论如何**每次至少吃掉一个字符**，绝不出现死循环或空行。
     */
    fun wrap(text: String, limit: Int): List<String> {
        if (limit <= 0) return listOf(text)
        if (text.isEmpty()) return listOf("")
        val out = ArrayList<String>()
        for (hard in text.split('\n')) {
            if (hard.isEmpty()) {
                out.add("")
                continue
            }
            var i = 0
            while (i < hard.length) {
                var w = 0
                var end = i
                while (end < hard.length) {
                    val cw = charWidth(hard[end])
                    if (w + cw > limit) break
                    w += cw
                    end++
                }
                if (end >= hard.length) {
                    out.add(hard.substring(i))
                    break
                }
                if (end == i) {
                    // 单个字符就比整列还宽（比如列宽被压到 1 而字是 2 字宽的汉字）：
                    // 吃掉它，避免原地打转。
                    end = i + 1
                } else {
                    // 窗口后 1/3 内有空格就在空格处断，让英文不破词。
                    val window = end - i
                    val floor = i + (window * 2) / 3
                    var cut = -1
                    for (k in end - 1 downTo floor) {
                        if (hard[k] == ' ') {
                            cut = k
                            break
                        }
                    }
                    if (cut > i) end = cut
                }
                out.add(hard.substring(i, end).trimEnd())
                i = end
                while (i < hard.length && hard[i] == ' ') i++
            }
        }
        return if (out.isEmpty()) listOf("") else out
    }

    // ------------------------------------------------------------------ 列宽

    /**
     * 按内容给每一列分宽度，**总和恒等于 `total`**。
     *
     * 分配方式：每列先拿 [MIN_COLUMN]，剩下的按「该列最长内容」的比例分，
     * 除不尽的零头从权重最大的列开始一列加一（同权重按列序），保证结果稳定 ——
     * 同一份成绩两次导出必须长得一模一样，否则用户会以为数据变了。
     */
    fun columnWidths(headers: List<String>, rows: List<List<String>>, total: Int): List<Int> {
        val cols = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
        if (cols <= 0) return emptyList()
        if (total <= 0) return List(cols) { 0 }
        val weights = IntArray(cols) { c ->
            var w = widthOf(headers.getOrElse(c) { "" })
            for (r in rows) w = maxOf(w, widthOf(r.getOrElse(c) { "" }))
            w.coerceAtLeast(MIN_COLUMN)
        }
        if (total <= cols * MIN_COLUMN) {
            // 挤到连最小列宽都给不起：平均分，零头给前面的列。
            val each = total / cols
            val extra = total % cols
            return List(cols) { each + if (it < extra) 1 else 0 }
        }
        val rest = total - cols * MIN_COLUMN
        val weightSum = weights.sum().toDouble()
        val share = IntArray(cols) {
            if (weightSum <= 0.0) 0 else Math.floor(weights[it] * rest / weightSum).toInt()
        }
        var left = rest - share.sum()
        // 零头按权重降序发（同权重按列序），保证稳定
        val order = (0 until cols).sortedWith(compareByDescending<Int> { weights[it] }.thenBy { it })
        var idx = 0
        while (left > 0 && order.isNotEmpty()) {
            share[order[idx % cols]]++
            left--
            idx++
        }
        return List(cols) { MIN_COLUMN + share[it] }
    }

    /** 右侧补空格到 `width` 个字宽（已经超了就原样回，**不截断**）。 */
    fun pad(text: String, width: Int): String {
        val w = widthOf(text)
        if (w >= width) return text
        return text + " ".repeat(width - w)
    }

    // ------------------------------------------------------------------ 表格

    /**
     * 把一张表折成「一行一个字符串列表」的形式：每个单元格已经按列宽折好，
     * 一个逻辑行占 `maxOf(各格行数)` 条输出。
     *
     * 返回值里 `null` 表示**分隔线**（表头下面那条），渲染层照自己的容器画
     * （PDF 画线、纯文本画 `-`）。用 `List<String>?` 而不是塞一串 `---`
     * 是为了让图片出口不必把 `-` 当成内容画出来。
     */
    fun tableLines(table: ExportData.Table, widths: List<Int>): List<List<String>?> {
        val out = ArrayList<List<String>?>()
        val header = wrapRow(table.headers, widths)
        out.addAll(header)
        out.add(null)
        for (r in table.rows) out.addAll(wrapRow(r, widths))
        return out
    }

    private fun wrapRow(row: List<String>, widths: List<Int>): List<List<String>> {
        if (widths.isEmpty()) return emptyList()
        val cells = widths.indices.map { c -> wrap(row.getOrElse(c) { "" }, widths[c]) }
        val height = cells.maxOf { it.size }.coerceAtLeast(1)
        return (0 until height).map { line ->
            widths.indices.map { c -> cells[c].getOrElse(line) { "" } }
        }
    }

    /**
     * 纯文本版（给「导出图片」以外的出口与单测用）：ASCII 边框 + 补齐的表。
     */
    fun ascii(table: ExportData.Table, widths: List<Int>): List<String> {
        if (widths.isEmpty()) return emptyList()
        val sep = "+" + widths.joinToString("+") { "-".repeat(it + 2) } + "+"
        val out = ArrayList<String>()
        out.add(sep)
        for (line in tableLines(table, widths)) {
            if (line == null) {
                out.add(sep)
                continue
            }
            out.add("|" + line.mapIndexed { i, s -> " " + pad(s, widths[i]) + " " }.joinToString("|") + "|")
        }
        out.add(sep)
        return out
    }

    // ------------------------------------------------------------------ 分页

    /**
     * 按「每页最多几条」切页。
     *
     * `keepTogether` 里的下标是**不许被切开**的逻辑行（比如一张表的表头），
     * 它们会被整组挪到下一页，而不是从中间断开 —— 成绩单断在表头中间，
     * 第二页就成了没有列名的数字堆。
     */
    fun paginate(
        total: Int,
        firstPage: Int,
        otherPages: Int,
        keepTogether: (Int) -> Int = { 1 }
    ): List<IntRange> {
        if (total <= 0) return emptyList()
        val out = ArrayList<IntRange>()
        var i = 0
        var first = true
        while (i < total) {
            val cap = if (first) firstPage else otherPages
            if (cap <= 0) {
                // 给不出容量也不能死循环：至少放一条。
                out.add(i..i)
                i++
                first = false
                continue
            }
            var end = minOf(total, i + cap)
            // 别把 keepTogether 的组切开：往回退到组边界。
            val group = keepTogether(end - 1).coerceAtLeast(1)
            if (group > 1 && end < total) {
                val back = (end - i) % group
                if (back != 0) end -= back
                if (end <= i) end = minOf(total, i + group)
            }
            out.add(i until end)
            i = end
            first = false
        }
        return out
    }

    // ------------------------------------------------------------------ 纯文本

    /** 整份文档拼成纯文本（图片/PDF 之外的第三个出口，也是单测的主要抓手）。 */
    fun plain(doc: ExportData.Doc): String {
        val sb = StringBuilder()
        if (doc.title.isNotBlank()) sb.append(doc.title).append('\n')
        if (doc.subtitle.isNotBlank()) sb.append(doc.subtitle).append('\n')
        for (s in doc.sections) {
            if (s.heading.isNotBlank()) sb.append('\n').append(s.heading).append('\n')
            for (l in s.lines) sb.append(l).append('\n')
            val t = s.table
            if (t != null && (t.headers.isNotEmpty() || t.rows.isNotEmpty())) {
                val w = columnWidths(t.headers, t.rows, TEXT_TOTAL)
                for (l in ascii(t, w)) sb.append(l).append('\n')
            }
        }
        if (doc.footer.isNotBlank()) sb.append('\n').append(doc.footer).append('\n')
        return sb.toString().trimEnd('\n')
    }

    /** 纯文本出口用的总宽（终端/分享文本里大约这么宽）。 */
    const val TEXT_TOTAL = 78
}
