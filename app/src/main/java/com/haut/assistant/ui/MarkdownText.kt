package com.haut.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * **AI 回答的富文本渲染**（2026-12-01 用户要求「支持输出 markdown/html 文本、代码块、文件卡片」）。
 *
 * 不引第三方 Markdown 库（工程里一直零依赖做这些），只认模型真正常用的那几样：
 * - ```` ```lang … ``` ```` → **代码块卡片**（等宽字体 + 浅底 + 行数 + 复制按钮）；
 * - `# 标题` → 大一号加粗；
 * - `- ` / `* ` / `1. ` → 保留符号但缩进对齐（不做真列表，Text 里排不了）；
 * - `**粗**` → 加粗；`` `行内代码` `` → 等宽 + 浅底提示色；
 * - `[文字](链接)` → 只显示文字（点开链接超出「气泡」的职责，直接用「复制」拿全文）；
 * - 回答里出现的文件路径 → 底部**文件卡片**（名字 + 类型角标 + 复制路径）。
 *
 * ## 为什么不用 WebView 渲染 HTML
 * 模型给的「HTML」多半是网页源码垃圾（用户截图里那屏 CSS 就是它）。真拿 WebView 渲染，
 * 既有脚本风险，也会把气泡变成一个网页。所以 HTML 一律先走 [com.haut.assistant.ai.AiText.plainAnswer]
 * 洗成纯文本，再按上面的 Markdown 规则排版。
 */
@Composable
fun MarkdownText(
    raw: String,
    modifier: Modifier = Modifier,
    /** 气泡里希望文字用什么颜色（AI 气泡与用户气泡不同）。 */
    color: Color = Color.Unspecified
) {
    // **切段**（2026-12-03 用户要求允许 Markdown 里嵌 HTML）：
    // 先把整条回答切成「Markdown 文字 / HTML 片段」，HTML 段交给 WebView 渲染，
    // 文字段再走原来的 Markdown 解析（围栏、表格、公式都在文字段里）。
    val parts = androidx.compose.runtime.remember(raw) {
        runCatching { com.haut.assistant.ai.AnswerClean.parts(raw) }
            .getOrElse { listOf(com.haut.assistant.ai.AnswerClean.Part.Md(raw)) }
    }
    Column(modifier) {
        for (p in parts) {
            androidx.compose.runtime.key(
                (p as? com.haut.assistant.ai.AnswerClean.Part.Html)?.html
                    ?: (p as? com.haut.assistant.ai.AnswerClean.Part.Md)?.text ?: ""
            ) {
                when (p) {
                    is com.haut.assistant.ai.AnswerClean.Part.Html -> {
                        HtmlPreview(p.html)
                        Spacer(Modifier.height(6.dp))
                    }
                    is com.haut.assistant.ai.AnswerClean.Part.Md -> {
                        // **保留 Markdown 记号**（2026-12-03 用户要求）：不再走 plainAnswer。
                        val clean = androidx.compose.runtime.remember(p.text) {
                            runCatching { com.haut.assistant.ai.AnswerClean.markdown(p.text) }
                                .getOrElse { p.text }
                        }
                        if (clean.isNotBlank()) {
                            val blocks = remember2Blocks(clean)
                            for (b in blocks) MdBlockView(b, color)
                        }
                    }
                }
            }
        }
        // **不再按正文里的路径自动出卡片**（2026-12-03 用户要求「AI 决定是否引用卡片」）：
        // 以前只要回答里出现一个像路径的词就渲染卡片，列举协议文档时冒出十几张、点开还是空的。
        // 现在由模型显式调 `card.show`，卡片作为消息附件画在气泡下面（见 ChatFiles）。
    }
}

/** 一个 Markdown 块的渲染（从 [MarkdownText] 里拆出来，供"文字段"循环复用）。 */
@Composable
private fun MdBlockView(b: MdBlock, color: Color) {
    when (b) {
        is MdBlock.Math -> {
            // 独立公式：`$$…$$` / `\[…\]`
            MathCard(b.latex)
            Spacer(Modifier.height(6.dp))
        }
        is MdBlock.Code -> {
            val lang = b.lang.trim().lowercase()
            // ```html 围栏里的**完整 HTML**：直接渲染（2026-12-03），不必再切源码
            if ((lang == "html" || lang == "htm") &&
                com.haut.assistant.ai.AnswerClean.looksLikeHtmlDocument(b.code)
            ) {
                HtmlPreview(b.code)
            } else if (com.haut.assistant.ai.MathText.isMathLang(b.lang)) {
                // ```math / ```latex 的块不按代码画，转成可读文本单独排版
                MathCard(b.code)
            } else {
                CodeCard(b.code, b.lang)
            }
            Spacer(Modifier.height(6.dp))
        }
        is MdBlock.Table -> {
            MdTable(b.head, b.rows, color)
            Spacer(Modifier.height(6.dp))
        }
        is MdBlock.Text -> {
            Text(
                mdAnnotated(b.text, color),
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** 一段 Markdown 块：普通文字 / 代码块。 */
sealed interface MdBlock {
    data class Text(val text: String) : MdBlock
    data class Code(val code: String, val lang: String) : MdBlock
    /** 表格（2026-12-01 用户要求「支持制表」）：第一行是表头，其余是数据。 */
    data class Table(val head: List<String>, val rows: List<List<String>>) : MdBlock

    /**
     * **独立公式**（2026-12-02 用户报的「不显示 LaTeX 公式」）。
     *
     * 模型写 `$$\int \ln x\,dx = x\ln x - x + C$$` 时，以前整串原样显示（`$$` 与反斜杠都在），
     * 看着像没渲染。现在把它切成独立的公式块，交给 [MathCard] 转成可读文本。
     */
    data class Math(val latex: String) : MdBlock
}

/** 一段回答里最多渲染几个独立公式（再多就当普通文字，见 [splitMathBlocks]）。 */
const val MAX_MATH_BLOCKS = 40

/** `$$…$$` 与 `\[…\]` 独立公式（预编译：以前每块都 new 一个 Regex）。 */
private val RE_MD_MATH_BLOCK = runCatching {
    Regex("\\$\\$([\\s\\S]{1,600}?)\\$\\$|\\\\\\[([\\s\\S]{1,600}?)\\\\\\]")
}.getOrElse { Regex("(?!)") }

/** 把整段文本切成「文字块 / 代码块」（纯逻辑，单测能钉）。 */
fun mdBlocks(raw: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    var i = 0
    while (i < raw.length) {
        val open = raw.indexOf("```", i)
        if (open < 0) {
            // 没有围栏：退而求其次，认出「看起来就是代码」的一串行（2026-12-01：
            // 模型经常把代码直接缩进写出来、根本不给围栏，用户却要代码块卡片）
            for ((code, text) in splitCodeRuns(raw.substring(i))) {
                addTextOrTables(out, text)
                if (code.isNotBlank()) out.add(MdBlock.Code(code.trimEnd(), ""))
            }
            break
        }
        for ((code, text) in splitCodeRuns(raw.substring(i, open))) {
            addTextOrTables(out, text)
            if (code.isNotBlank()) out.add(MdBlock.Code(code.trimEnd(), ""))
        }
        val afterOpen = raw.indexOf('\n', open)
        if (afterOpen < 0) break
        val lang = raw.substring(open + 3, afterOpen).trim()
        val close = raw.indexOf("```", afterOpen)
        if (close < 0) {
            out.add(MdBlock.Code(raw.substring(afterOpen + 1), lang))
            return out
        }
        out.add(MdBlock.Code(raw.substring(afterOpen + 1, close), lang))
        i = close + 3
    }
    return out
}

/** 一行是不是表格行（`| a | b |`）。 */
fun isTableRow(line: String): Boolean {
    val t = line.trim()
    return t.length >= 3 && t.startsWith("|") && t.endsWith("|")
}

/** 是不是表格的分隔行（`|---|---|`、`| :-- | --: |`）。 */
fun isTableSeparator(line: String): Boolean =
    isTableRow(line) && line.trim().replace("|", "").replace(":", "").replace("-", "").replace(" ", "").isEmpty()

/** 把一行表格拆成单元格。 */
fun tableCells(line: String): List<String> =
    line.trim().trim('|').split("|").map { it.trim() }

/**
 * 把一段文字拆成「普通文字」与「表格」两种块（2026-12-01 用户要求「支持制表」）。
 *
 * 认的是 GFM 那套：`| 表头 | 表头 |` 紧跟一行 `|---|---|`，之后连续的 `|…|` 都是数据行。
 * 表头与分隔行的列数不一致、或者没有分隔行，就**当普通文字**（模型偶尔只是拿竖线画分隔）。
 */
fun addTextOrTables(out: MutableList<MdBlock>, text: String) {
    if (text.isBlank()) return
    val lines = text.split("\n")
    val prose = StringBuilder()
    var i = 0

    fun flush() {
        if (prose.isNotBlank()) out.add(MdBlock.Text(prose.toString().trim()))
        prose.setLength(0)
    }

    while (i < lines.size) {
        val head = lines[i]
        if (isTableRow(head) && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
            val headCells = tableCells(head)
            val sepCells = tableCells(lines[i + 1])
            if (headCells.size >= 2 && headCells.size == sepCells.size) {
                val rows = ArrayList<List<String>>()
                var j = i + 2
                while (j < lines.size && isTableRow(lines[j]) && !isTableSeparator(lines[j])) {
                    rows.add(tableCells(lines[j]))
                    j++
                }
                flush()
                out.add(MdBlock.Table(headCells, rows))
                i = j
                continue
            }
        }
        prose.append(head).append('\n')
        i++
    }
    flush()
}

/** 这一行像不像代码（纯函数，单测钉得住）。 */
fun looksLikeCodeLine(line: String): Boolean {
    val t = line.trim()
    if (t.isEmpty()) return false
    if (line.startsWith("    ") || line.startsWith("\t")) return true
    val codeStart = Regex(
        "^(def |class |import |from \\w+ import |return |yield |if |elif |else|for |while |try|except|finally|" +
            "with |print\\(|#|//|/\\*|\\*|@|\\}|\\{|</|function |const |let |var |public |private |async |await |" +
            "[A-Za-z_][A-Za-z0-9_]*\\s*=\\s*[^=])"
    )
    if (codeStart.containsMatchIn(t)) return true
    if (t.endsWith(":") || t.endsWith(";") || t.endsWith("{") || t.endsWith("}")) return true
    if (t.contains("()") || t.contains(");") || t.contains("=>") || t.contains("==")) return true
    return false
}

/**
 * 把一段文字拆成「代码行组」与「普通文字」。
 *
 * 判据：连续 ≥3 行都像代码（[looksLikeCodeLine]）才算一组 —— 一句中文里出现 `=` 或 `:`
 * 不算，用户要的是"一整段代码"，不是"一句话里有个等号"。
 */
fun splitCodeRuns(text: String): List<Pair<String, String>> {
    val lines = text.split("\n")
    val out = ArrayList<Pair<String, String>>()
    val prose = StringBuilder()
    var k = 0
    while (k < lines.size) {
        if (looksLikeCodeLine(lines[k])) {
            var j = k
            var codeLines = 0
            while (j < lines.size && (looksLikeCodeLine(lines[j]) || lines[j].isBlank())) {
                if (lines[j].isNotBlank()) codeLines++
                j++
            }
            if (codeLines >= 3) {
                out.add(lines.subList(k, j).joinToString("\n") to prose.toString())
                prose.setLength(0)
                k = j
                continue
            }
        }
        prose.append(lines[k]).append('\n')
        k++
    }
    out.add("" to prose.toString())
    return out
}

/** `**粗**` / `` `代码` `` / `# 标题` 这几样变成 AnnotatedString。 */
// ── 行内 Markdown 的预编译正则（2026-12-02：原来在逐字符循环里 new，见 mdAnnotated 注释）──
//
// 全部用 [rx] 构造：**一个写错的正则不许把整个类初始化搞崩**。
// 这不是多余的防御 —— 之前 `\\(…\\)` 那条在 JVM 上抛 PatternSyntaxException，
// 类初始化失败，整个聊天页 `NoClassDefFoundError` 闪退。
private fun rx(pattern: String): Regex =
    runCatching { Regex(pattern) }.getOrElse { Regex("(?!)") }   // 失败就永不匹配

private val RE_MD_BOLD = rx("^\\*\\*([^*]+)\\*\\*")
/** 斜体 `*文字*`（2026-12-03；不碰 `**加粗**`，负向断言挡掉相邻的星号）。 */
private val RE_MD_ITALIC = rx("^\\*(?!\\*)([^*\\n]{1,200})\\*(?!\\*)")
private val RE_MD_CODE = rx("^`([^`]+)`")
private val RE_MD_HEADING = rx("^(#{1,6})\\s+")
private val RE_MD_LINK = rx("^https?://[^\\s，。；）)]+")
/** `[文字](https://…)`：点击用系统浏览器打开（2026-12-02）。 */
private val RE_MD_MD_LINK = rx("^\\[([^\\]]{1,80})]\\((https?://[^)\\s]+)\\)")
private val RE_MD_PATH = rx(
    "^(/(?:sdcard|storage|data)/[^\\s，。；、）)]+|[A-Za-z0-9_\\u4e00-\\u9fa5.-]+" +
        "\\.(?:txt|md|json|js|kt|java|py|html|css|xml|zip|apk|pdf|docx?|xlsx?|csv|png|jpe?g))"
)

/** 行内公式的一次命中：正文与**吃掉的原串长度**。 */
private data class InlineMath(val body: String, val length: Int)

/**
 * 认出位置 0 处的行内公式（`$…$` 或 `\(…\)`）。
 *
 * 为什么手写而不用正则：`\(` 这种字面量在 Kotlin 字符串里要写四个反斜杠，
 * 之前那条正则在 JVM 上直接抛 PatternSyntaxException（类初始化失败 → 闪退）。
 * 手写 indexOf 既没有转义陷阱，也比正则快。
 */
private fun inlineMathAt(rest: String): InlineMath? {
    if (rest.startsWith("\\(")) {
        val end = rest.indexOf("\\)", 2)
        if (end in 3..202) return InlineMath(rest.substring(2, end), end + 2)
    }
    if (rest.startsWith("$") && !rest.startsWith("$$")) {
        val end = rest.indexOf('$', 1)
        if (end in 2..201 && rest.substring(1, end).indexOf('\n') < 0) {
            return InlineMath(rest.substring(1, end), end + 1)
        }
    }
    return null
}

@Composable
private fun mdAnnotated(text: String, color: Color): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surface
    val accent = MaterialTheme.colorScheme.primary
    return androidx.compose.runtime.remember(text, color) {
        buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val rest = text.substring(i)
                // **正则全部预编译**（2026-12-02 修闪退）：原来在 while 里每字符 new 六个 Regex，
                // 一段 3000 字的公式回答就是 18000 个 Regex / 每次重组 —— 流式一刷就内存打爆。
                val bold = RE_MD_BOLD.find(rest)
                val italic = RE_MD_ITALIC.find(rest)
                val inline = RE_MD_CODE.find(rest)
                val heading = RE_MD_HEADING.find(rest)
                // 路径 / 链接高亮（2026-12-01 用户要求「支持路径高亮」）：
                // 长按能选中，主题色一眼看得出这是文件或网址
                val mdLink = RE_MD_MD_LINK.find(rest)
                val link = RE_MD_LINK.find(rest)
                val path = RE_MD_PATH.find(rest)
                // 行内公式（2026-12-02）：`$…$` 与 `\(…\)` 都认，转成可读符号并换成强调色
                val mathInline = inlineMathAt(rest)
                when {
                    mathInline != null -> {
                        // 公式渲染失败绝不能让界面崩：退回原始 LaTeX 文本
                        val shown = runCatching {
                            com.haut.assistant.ai.MathText.render(mathInline.body)
                        }.getOrElse { mathInline.body }
                        withStyle(SpanStyle(color = accent, fontFamily = FontFamily.Monospace)) {
                            append(shown)
                        }
                        i += mathInline.length
                    }
                    // `[文字](url)`：显示文字、点开走系统浏览器（2026-12-02 用户要求）
                    mdLink != null -> {
                        val text = mdLink.groupValues[1]
                        val url = mdLink.groupValues[2]
                        withLink(linkStyles(accent, url)) { append(text) }
                        i += mdLink.range.last + 1
                    }
                    link != null -> {
                        // 裸 URL：标蓝、下划线、可点（Text 里的 LinkAnnotation 会交给系统打开）
                        withLink(linkStyles(accent, link.value)) { append(link.value) }
                        i += link.value.length
                    }
                    path != null -> {
                        withStyle(SpanStyle(color = accent, background = codeBg)) { append(path.value) }
                        i += path.value.length
                    }
                    heading != null -> {
                        val line = rest.substring(heading.range.last + 1).substringBefore('\n')
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = color)) {
                            append(line)
                        }
                        i += heading.range.last + 1 + line.length
                    }
                    bold != null -> {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = color)) {
                            append(bold.groupValues[1])
                        }
                        i += bold.range.last + 1
                    }
                    italic != null -> {
                        withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) {
                            append(italic.groupValues[1])
                        }
                        i += italic.range.last + 1
                    }
                    inline != null -> {
                        withStyle(
                            SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, color = accent)
                        ) { append(inline.groupValues[1]) }
                        i += inline.range.last + 1
                    }
                    else -> {
                        withStyle(SpanStyle(color = color)) { append(text[i]) }
                        i++
                    }
                }
            }
        }
    }
}

/** 链接的统一外观：主题色 + 下划线；点击由系统浏览器接管。 */
private fun linkStyles(accent: Color, url: String): LinkAnnotation.Url = LinkAnnotation.Url(
    url = url,
    styles = TextLinkStyles(
        style = SpanStyle(
            color = accent,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
        )
    )
)

@Composable
private fun remember2Blocks(clean: String): List<MdBlock> =
    androidx.compose.runtime.remember(clean) {
        // 解析本身也不许把界面带崩：任何异常都退回「一整段普通文字」
        runCatching { splitMathBlocks(mdBlocks(clean)) }
            .getOrElse { listOf(MdBlock.Text(clean)) }
    }

/**
 * 把文字块里的 `$$…$$` 拆成独立公式块（纯逻辑，单测钉得住）。
 *
 * 为什么在块级做：行内 `$…$` 由 `mdAnnotated` 逐字着色；而 `$$` 是**整段公式**，
 * 要单独排一行、用等宽/大一号字体，混在正文里读不出来。
 */
fun splitMathBlocks(blocks: List<MdBlock>): List<MdBlock> {
    val out = ArrayList<MdBlock>(blocks.size + 2)
    for (b in blocks) {
        if (b !is MdBlock.Text) {
            out.add(b)
            continue
        }
        // 一段文字里几十上百个 `$$`（模型把整页公式都写进来）就不切了：
        // 切出来是几百个公式卡片，滚动与测量都吃力，直接当普通文字更稳。
        val marks = b.text.count { it == '$' }
        val found = RE_MD_MATH_BLOCK.findAll(b.text).count()
        if (found > MAX_MATH_BLOCKS || marks > MAX_MATH_BLOCKS * 4) {
            out.add(b)
            continue
        }
        var last = 0
        for (m in RE_MD_MATH_BLOCK.findAll(b.text)) {
            if (m.range.first > last) out.add(MdBlock.Text(b.text.substring(last, m.range.first)))
            val body = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            if (body.isNotEmpty()) out.add(MdBlock.Math(body))
            last = m.range.last + 1
        }
        if (last < b.text.length) out.add(MdBlock.Text(b.text.substring(last)))
        // 全是公式时没有残留文字，正好
    }
    return out.ifEmpty { blocks }
}

/** 代码块卡片：等宽、浅底、右上角复制。 */
/**
 * 表格渲染（2026-12-01 用户要求「支持制表」）。
 *
 * 没有用真正的 `Table` —— Compose 里没有；这里用「每行一个 Row + 每格 weight(1f)」，
 * 表头加底色与加粗，行间画细线。列宽平均分，长内容自动换行（不做横向滚动：
 * 回答里的表一般 2–4 列，够用）。
 */
@Composable
private fun MdTable(head: List<String>, rows: List<List<String>>, color: Color) {
    val cols = head.size.coerceAtLeast(1)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 4.dp)
    ) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
            for (c in 0 until cols) {
                Text(
                    // 表头也走 mdAnnotated：行内公式/加粗在表格里也能渲染（2026-12-03）
                    mdAnnotated(head.getOrElse(c) { "" }, color),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = color,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
        for (r in rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until cols) {
                    Text(
                        mdAnnotated(r.getOrElse(c) { "" }, color),
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
            androidx.compose.material3.HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)
            )
        }
    }
}

@Composable
private fun CodeCard(code: String, lang: String) {
    val clip = LocalClipboardManager.current
    val allLines = code.trimEnd().lines()
    // 长代码先折起来（2026-12-01）：>20 行的块只画前 12 行，点开再看全部
    val foldOver = 20
    val expandedState = androidx.compose.runtime.remember(code) {
        androidx.compose.runtime.mutableStateOf(allLines.size <= foldOver)
    }
    val expanded = expandedState.value
    val lines = if (expanded) allLines else allLines.take(12)
    val label = (lang.ifBlank { "code" }).uppercase()
    val spans = androidx.compose.runtime.remember(code, lines.size) {
        com.haut.assistant.ui.CodeHighlight.spansOf(lines.joinToString("\n"), lang)
    }
    val kw = MaterialTheme.colorScheme.primary
    val str = MaterialTheme.colorScheme.tertiary
    val cmt = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val num = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
    val fn = MaterialTheme.colorScheme.secondary
    val body = MaterialTheme.colorScheme.onSurface

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        // 头部：语言标签 + 行数 + 复制（照官方界面：PYTHON + 右上角复制）
        Row(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(allLines.size.toString() + " 行", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f))
            TextButton(onClick = { clip.setText(AnnotatedString(code)) }) {
                Text("复制", style = MaterialTheme.typography.labelSmall)
            }
        }
        val width = allLines.size.toString().length.coerceAtLeast(2)
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                for ((i, lineSpans) in spans.withIndex()) {
                    Row {
                        Text(
                            (i + 1).toString().padStart(width),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = cmt
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                if (lineSpans.isEmpty()) append(" ")
                                for (sp in lineSpans) {
                                    withStyle(
                                        SpanStyle(
                                            color = when (sp.kind) {
                                                com.haut.assistant.ui.CodeHighlight.Kind.KEYWORD -> kw
                                                com.haut.assistant.ui.CodeHighlight.Kind.STRING -> str
                                                com.haut.assistant.ui.CodeHighlight.Kind.COMMENT -> cmt
                                                com.haut.assistant.ui.CodeHighlight.Kind.NUMBER -> num
                                                com.haut.assistant.ui.CodeHighlight.Kind.FUNC -> fn
                                                else -> body
                                            },
                                            fontWeight = if (sp.kind == com.haut.assistant.ui.CodeHighlight.Kind.KEYWORD)
                                                FontWeight.SemiBold else null
                                        )
                                    ) { append(sp.text) }
                                }
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }
                if (!expanded) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expandedState.value = true },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            "▾ 展开剩下 " + (allLines.size - lines.size) + " 行（共 " + allLines.size + " 行）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (allLines.size > foldOver) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expandedState.value = false },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text("▴ 收起", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/**
 * 回答里提到的文件：**统一尺寸的圆角卡片**（2026-12-01 用户要求）。
 *
 * 以前每张卡宽度跟着文件名走，长名字把一张挤成竖条（截图里那个「MP / 3 / 复制」）；
 * 现在一律 104×92dp、圆角 12dp，名字最多两行、超了省略号；
 * 点卡片弹出四个动作：分享 / 用推荐软件打开 / 另存为 / 复制路径。
 */
@Composable
private fun FileChip(path: String) {
    val clip = LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 卡片**只显示文件名**，完整路径只作为数据带着（复制/打开/另存都用它）——2026-12-01 用户要求
    val ext = path.substringAfterLast('.', "文件").uppercase().take(4)
    val name = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
    val menuState = androidx.compose.runtime.remember(path) { androidx.compose.runtime.mutableStateOf(false) }
    val menu = menuState.value
    val exists = com.haut.assistant.files.FileActions.exists(path)
    // 图片直接预览（2026-12-01 用户要求「照片可以直接预览」）
    val isImage = path.substringAfterLast('.', "").lowercase() in
        setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    val previewState = androidx.compose.runtime.remember(path) { androidx.compose.runtime.mutableStateOf(false) }
    val preview = previewState.value
    val thumb = if (isImage && exists) {
        androidx.compose.runtime.remember(path) {
            runCatching {
                android.graphics.BitmapFactory.decodeFile(
                    path,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                )?.asImageBitmap()
            }.getOrNull()
        }
    } else null
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
            com.haut.assistant.files.FileActions.mimeOf(path)
        )
    ) { target ->
        if (target == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.openOutputStream(target)?.use { out ->
                java.io.File(path).inputStream().use { ins -> ins.copyTo(out) }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .size(width = 104.dp, height = 92.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { if (isImage && exists) previewState.value = true else menuState.value = true }
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            if (thumb != null) {
                androidx.compose.foundation.Image(
                    bitmap = thumb,
                    contentDescription = name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(6.dp))
                )
            } else {
                Text(
                    ext,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }

    // 全屏看图（点图片卡片）
    if (preview) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { previewState.value = false }) {
            val full = androidx.compose.runtime.remember(path) {
                runCatching { android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.padding(10.dp)) {
                    if (full != null) {
                        androidx.compose.foundation.Image(
                            bitmap = full,
                            contentDescription = name,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        )
                    } else {
                        Text("这张图读不出来（可能已被删除）", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { clip.setText(AnnotatedString(path)) }) {
                            Text("复制路径")
                        }
                        TextButton(onClick = { previewState.value = false }) { Text("关闭") }
                    }
                }
            }
        }
    }

    if (menu) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuState.value = false },
            title = { Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1) },
            text = {
                Column {
                    Text(
                        if (exists) path else "这个文件现在找不到（只有路径）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    @androidx.compose.runtime.Composable
                    fun item(label: String, enabled: Boolean, run: () -> Unit) = TextButton(
                        onClick = { menuState.value = false; run() },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(label, modifier = Modifier.fillMaxWidth()) }

                    item("用推荐软件打开", exists) {
                        val ok = com.haut.assistant.files.FileActions.openWith(ctx, path)
                        if (!ok) clip.setText(AnnotatedString(path))
                    }
                    item("分享", exists) {
                        val ok = com.haut.assistant.files.FileActions.share(ctx, path)
                        if (!ok) clip.setText(AnnotatedString(path))
                    }
                    item("另存为…", exists) { runCatching { saver.launch(name) } }
                    item("复制路径", true) { clip.setText(AnnotatedString(path)) }
                    // **内建预览**（2026-12-01 用户要求）：图片走本卡自带的弹窗，其余进预览页
                    item("移到回收站", exists) {
                        val ok = com.haut.assistant.files.FileActions.trash(ctx, path)
                        clip.setText(AnnotatedString(if (ok) "已移到回收站：" + path else "移不走（文件可能已被占用）"))
                    }
                    item("预览", exists) {
                        if (isImage) previewState.value = true
                        else com.haut.assistant.ui.AppNav.requestPreview(path)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menuState.value = false }) { Text("关闭") } }
        )
    }
}


/**
 * **公式卡片**（2026-12-01）：把 LaTeX 转成可读文本，用等宽字体排版。
 *
 * 为什么不是真排版：完整 LaTeX 要引 jlatexmath（3 MB + 字体），离线构建也容易崩；
 * 而聊天里要的是"看得懂"。转换规则与限制全在 `ai/MathText` 的类头（含单测）。
 */
@Composable
private fun MathCard(latex: String) {
    // 公式卡片也不许把界面带崩：渲染失败就显示原始 LaTeX（2026-12-02）
    val text = androidx.compose.runtime.remember(latex) {
        runCatching { com.haut.assistant.ai.MathText.render(latex) }.getOrElse { latex }
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
        )
    }
}
