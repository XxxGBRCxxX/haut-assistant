package com.haut.assistant.export

/**
 * 把一份 [ExportData.Doc] 切成「一页一页的等宽文本行」。
 *
 * ## 为什么要单独切页，而不是让渲染层自己数行
 *
 * PDF 与图片两个出口必须**切出一模一样的分页** —— 同一份成绩单导成 PDF 是 2 页、
 * 导成图片是 1 张塞不下的长图，用户会以为这两条路的数据不一样。所以分页在这里
 * 定死，渲染层只负责把给定的行画到给定的页上。
 *
 * ## 容量是怎么定的
 *
 * 一份 A4 竖版、左右各留 12.7mm 页边距、字号 11pt 的文档，一行大约放得下
 * [ExportLayout.TEXT_TOTAL] 个半角字宽、一页大约 50 行。第一页容量比后续页
 * **多一点**，因为文档标题与副标题已经在前几行里了：续页要多画一行
 * 「（续）」标头与一个页码，那一行必须从容量里扣掉。
 *
 * ## 零 Android 依赖
 *
 * 只有数字与字符串的加减，全部能在 JVM 单测里跑。
 */
object ExportPages {

    /** 一行的字宽预算，与 [ExportLayout.plain] 里表格用的总宽**必须一致**，否则会错位。 */
    const val WIDTH = ExportLayout.TEXT_TOTAL

    /** 第一页最多画几行（标题已包含在正文里）。 */
    const val LINES_FIRST_PAGE = 52

    /** 第二页起每页最多画几行（比首页少，因为要给「（续）」与页码留位置）。 */
    const val LINES_PER_PAGE = 48

    /** 续页标头后缀。用中文括号，避免与文件名里的半角字符混淆。 */
    const val CONTINUATION = "（续）"

    /**
     * 文档的全部行。
     *
     * 换行符统一按 `\n` 切，并把 `\r` 去掉 —— 教务返回的段落里混着 `\r\n`
     * 时，`\r` 会被当成一个可见字符画出来（在图片上表现为行尾的小方块）。
     */
    fun lines(doc: ExportData.Doc): List<String> =
        ExportLayout.plain(doc)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')

    /**
     * 切成每页一段。
     *
     * 空文档（一行都没有）返回**空列表**而不是「一页空白」：调用方据此就能
     * 如实说「没东西可导出」，而不是导出一张什么都没有的纸。
     */
    fun pages(doc: ExportData.Doc): List<List<String>> {
        val all = lines(doc)
        if (all.isEmpty()) return emptyList()
        val ranges = ExportLayout.paginate(
            total = all.size,
            firstPage = LINES_FIRST_PAGE,
            otherPages = LINES_PER_PAGE
        )
        return ranges.map { r -> all.subList(r.first, r.last + 1).toList() }
    }

    /**
     * 第 [index] 页（从 0 起）的页眉文字。
     *
     * 首页返回空串（标题就在正文第一行，再画一遍会重复）；续页返回
     * 「`标题（续）`」，标题为空时退回「`（续）`」而不是画一个空的括号。
     */
    fun headerOf(doc: ExportData.Doc, index: Int): String {
        if (index <= 0) return ""
        val t = doc.title.trim()
        return if (t.isEmpty()) CONTINUATION else t + CONTINUATION
    }

    /**
     * 文件名：`标题-时间戳.扩展名`。
     *
     * 制表符/换行/路径分隔符一律换成 `_` —— 课程名里带 `/`（「计算机/网络」）
     * 是常事，而 `/` 在文件名里是路径分隔符，能直接让写文件失败或写到别的目录去。
     * 还要防两个具体坑：全是非法字符时不能得到空名字；超长名字在文件系统上限
     * （多数是 255 字节，中文占 3 字节）之前截断。
     */
    fun fileName(title: String, stamp: String, extension: String): String {
        val safe = sanitize(title).ifEmpty { "导出" }
        val s = sanitize(stamp)
        val base = if (s.isEmpty()) safe else "$safe-$s"
        // 中文按 3 字节算，留出 "-.pdf" 与去重后缀的位置，60 字足够且远在上限之内。
        val clipped = if (base.length > 60) base.substring(0, 60) else base
        return "$clipped.$extension"
    }

    /** 去掉文件名里所有不安全字符；空白压成一个 `_`；首尾的 `_` 与 `.` 去掉。 */
    fun sanitize(raw: String): String {
        val sb = StringBuilder()
        var lastSpace = false
        for (c in raw.trim()) {
            val bad = c == '/' || c == '\\' || c == ':' || c == '*' || c == '?' ||
                c == '"' || c == '<' || c == '>' || c == '|' || c == '\n' ||
                c == '\r' || c == '\t' || c.code < 0x20
            if (bad) {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append('_')
                    lastSpace = true
                }
                continue
            }
            if (c == ' ' || c == '\u3000') {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append('_')
                    lastSpace = true
                }
                continue
            }
            sb.append(c)
            lastSpace = false
        }
        return sb.toString().trim('_', '.', ' ')
    }
}
