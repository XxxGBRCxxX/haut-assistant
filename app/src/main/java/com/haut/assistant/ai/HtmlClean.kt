package com.haut.assistant.ai

/**
 * **把回答里混进来的 HTML/CSS 洗掉**（2026-12-02，用户截图：气泡里整段 `<div style="…">` 与 CSS）。
 *
 * 模型联网检索后常把网页源码粘进回答。界面按 Markdown 渲染，于是满屏标签和 `color:#666;`。
 *
 * 规则（保守）：
 * 1. **代码围栏里的内容一个字都不动**（用户可能是让 AI 写 HTML）；
 * 2. 围栏外：删 `<style>`/`<script>` 整块 → 去掉标签保留文字 → 解几个常见实体；
 * 3. 只剩 CSS 声明的行（`color: #666;`、`font-size:11px;`）整行丢掉；
 * 4. 去标签后只剩 CSS 声明的行整行丢掉。
 *
 * ## 2026-12-03 补的两个洞（用户图 13：气泡里 `</p><div style="margin-top: auto; padding-top:` 断在半行）
 * - **标签可能跨行**：`<div style="…` 换行之后才 `>`。以前按行处理，开标签那一行删不掉；
 *   现在先按「围栏 / 非围栏」切块，非围栏块整段去标签（`[^>]` 允许换行）。
 * - **`<style>` 里有 `>` 之外的 CSS 花括号**：整块先删掉；剩下的零散 `{ … }` 与
 *   `选择器 {` 这种行也当 CSS 丢掉。
 *
 * 纯逻辑，单测钉着「代码围栏不动」与「CSS 行要丢」。
 */
object HtmlClean {

    private val RE_STYLE = Regex("(?is)<style[^>]*>.*?</style>")
    private val RE_SCRIPT = Regex("(?is)<script[^>]*>.*?</script>")
    // 只认「< 后面紧跟字母 / 斜杠 / 感叹号」的标签，避免把 `a < b` 这种正文吃掉
    private val RE_TAG = Regex("(?s)<[a-zA-Z/!][^>]*>")
    private val RE_CSS_LINE = Regex(
        "^\\s*(?:[-a-zA-Z]+\\s*:\\s*[^;{}]+;?\\s*)+$"
    )
    /** 只剩花括号 / 选择器的行：`}`, `body {`, `@media (max-width:600px) {`。 */
    private val RE_CSS_NOISE = Regex("^\\s*[}{]\\s*$|^\\s*[^{}]*\\{\\s*$|^\\s*(?i:@media)[^{}]*\\{\\s*$")

    fun clean(raw: String): String {
        if (raw.isBlank()) return raw
        val out = StringBuilder()
        val buf = StringBuilder()
        var inFence = false

        fun flush() {
            if (buf.isEmpty()) return
            out.append(cleanChunk(buf.toString()))
            buf.setLength(0)
        }

        for (line in raw.split("\n")) {
            if (line.trimStart().startsWith("```")) {
                flush()
                out.append(line).append("\n")
                inFence = !inFence
                continue
            }
            if (inFence) out.append(line).append("\n") else buf.append(line).append("\n")
        }
        flush()
        return out.toString().trimEnd()
    }

    /** 一段**围栏外**的文本：先解实体、再整段去标签，最后逐行丢 CSS。 */
    private fun cleanChunk(s: String): String {
        var t = RE_STYLE.replace(s, "")
        t = RE_SCRIPT.replace(t, "")
        // **先解 HTML 实体，再去标签**（2026-12-03 用户图 1/2 的根因）：
        // 模型常把源码写成 `&lt;div style=…&gt;`，以前先删标签、后解实体，
        // 于是解码之后又冒出一段"真标签"留在正文里。顺序反过来就干净了。
        t = t.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
        // 整段去标签（允许跨行）；这样断在半行的 `<div style="…` 也一起没有
        t = RE_TAG.replace(t, "")
        // 断在末尾的半个标签（2026-12-03 图 4：正文最后一句变成「…写进一段很长的提</」）：
        // 从最后一个「< + 字母/斜杠」起、后面再也没有 `>` 的，全部剪掉。
        t = Regex("(?s)<[a-zA-Z/!][^>]*$").replace(t, "")
        val kept = ArrayList<String>(t.count { it == '\n' } + 1)
        for (line in t.split("\n")) {
            val s2 = line.trim()
            if (s2.isEmpty()) {
                kept.add(line)
                continue
            }
            if (RE_CSS_LINE.matches(s2)) continue
            if (RE_CSS_NOISE.matches(s2)) continue
            // `<!-- … -->` 残片、单独的 `*/` 之类
            if (s2 == "-->" || s2 == "<!--" || s2 == "*/" || s2 == "/*") continue
            kept.add(line)
        }
        return kept.joinToString("\n")
    }

    /**
     * **朗读用**：返回一段「念出来不尴尬」的纯文本。
     *
     * 与 [clean] 的区别：这里连 CSS 声明、行内的 `{ }` 也一并清掉，
     * 并把连续空行压平 —— 系统 TTS 念到 `margin-top` 会一个字母一个字母读出来。
     */
    fun forSpeech(raw: String): String {
        val c = clean(raw)
        val lines = ArrayList<String>()
        for (line in c.split("\n")) {
            val s = line.trim()
            if (s.isEmpty()) continue
            // 一行里既有正文又有 `{ … }`：只留花括号外面那段
            val noBrace = s.replace(Regex("\\{[^{}]*\\}"), " ").trim()
            if (noBrace.isEmpty()) continue
            if (RE_CSS_LINE.matches(noBrace)) continue
            lines.add(noBrace)
        }
        return lines.joinToString(" ")
    }
}
