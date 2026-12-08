package com.haut.assistant.ai

/**
 * **把「上游把网页源码当正文吐出来」这件事兜住**（2026-12-03）。
 *
 * ## 为什么协议里会是 HTML
 * `/api/chat-messages` 的 `answer` 字段是**模型生成的文本**，不是"AI 已经渲染好的纯文本"。
 * 学校那个应用会做联网检索，工作流把网页正文拼进上下文，模型有时**整段照抄**：
 * `<div style="font-family:…">`、`margin: 0 auto`、甚至把 `docs.xxx` 的导航也抄进来。
 * 所以"按协议应该是纯 text"只是一种期望，客户端必须自己清。
 *
 * ## 与 [HtmlClean] 的分工
 * - [HtmlClean]：围栏**外**去标签 / 去 CSS 行（保守，代码块不动）；
 * - 这里多做一件：**判断用户是不是真要代码**。
 *   - 问「帮我写一段 HTML / 调 CSS」→ 代码块原样保留；
 *   - 问别的东西（例如「今天有啥课」）却收到一段网页源码 → 整块换成
 *     「（网页源码已隐藏）」，不再把 CSS 铺满一屏。
 *
 * 纯逻辑，单测钉着"要代码就留、不要就藏"。
 */
object AnswerClean {

    /** 用户是不是在要代码/网页（这类问题里出现标签是正常的）。 */
    fun wantsCode(question: String): Boolean {
        if (question.isBlank()) return false
        val words = listOf("代码", "html", "css", "网页", "前端", "样式", "脚本", "标签", "js", "javascript")
        return words.any { question.contains(it, true) }
    }

    /** 一段围栏内容像不像"网页源码"（而不是用户要的代码）。 */
    fun looksLikeWebSource(body: String): Boolean {
        if (body.isBlank()) return false
        val s = body.lowercase()
        val tags = listOf("<div", "<span", "<p ", "<p>", "<style", "</div", "<h1", "<h2", "<body", "<html")
        val tagHits = tags.count { s.contains(it) }
        val cssHits = Regex("(?m)^\\s*[a-z-]+\\s*:\\s*[^;{}]+;").findAll(s).count()
        return tagHits >= 2 || (tagHits >= 1 && cssHits >= 2) || s.contains("<style")
    }

    /**
     * 回答里有没有**一段值得渲染的 HTML**（2026-12-03 用户要求「支持渲染 html」）。
     *
     * 认两种：```html 围栏里的内容，或正文本身就是一份 HTML 片段/文档。
     * 判据要够"重"才认（至少一个 `<style>`+结构标签，或者 `<html>/<body>`，且标签数 ≥3），
     * 免得把「1 < 2」这种正文当成 HTML。
     */
    fun htmlOf(raw: String): String? {
        if (raw.isBlank()) return null
        val fence = Regex("(?s)```(?:html|htm)\\s*\\n([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
            .find(raw)
        val body = fence?.groupValues?.get(1) ?: raw
        val t = body.trim()
        if (t.length > 200_000) return null
        if (!looksLikeHtmlDocument(t)) return null
        return t
    }

    /** 像不像一份能渲染的 HTML（而不是正文里带了个小于号）。 */
    fun looksLikeHtmlDocument(s: String): Boolean {
        if (s.isBlank()) return false
        val l = s.lowercase()
        val tags = Regex("<[a-zA-Z][^>]*>").findAll(l).count()
        if (tags < 3) return false
        val doc = l.contains("<html") || l.contains("<body") ||
            (l.contains("<style") && (l.contains("<div") || l.contains("<p") || l.contains("<table")))
        // 2026-12-03：模型给的是**一段 HTML UI**（没有 <html>/<style> 外壳）也认：
        // 标签 ≥4 且带 style= / 表格 / 列表 / section，就按 HTML 渲染。
        val ui = tags >= 3 && (
            l.contains("style=") || l.contains("<table") || l.contains("<ul") ||
                l.contains("<ol") || l.contains("<section") || l.contains("<button")
            )
        return doc || ui
    }

    /**
     * **给 Markdown 渲染器用的清洗**（2026-12-03 用户要求「保留 markdown」）。
     *
     * 以前气泡走 `AiText.plainAnswer`，它会把 `**`、反引号、行首 `#` **全删掉** ——
     * 于是模型写的好好的 Markdown 到了屏幕上成了纯文本。现在这里只做两件事：
     * 1. 删掉 ```` ```tool ```` 调用块（那是给解析器看的，不该显示）；
     * 2. 走 [HtmlClean] 去 HTML/CSS —— 它**不碰 markdown 记号**，围栏里的代码原样保留。
     */
    fun markdown(raw: String): String {
        if (raw.isBlank()) return raw
        var t = Regex("(?s)```tool\\s*\\n[\\s\\S]*?```").replace(raw, "")
        t = HtmlClean.clean(t)
        return t.trim()
    }

    /**
     * **把一条回答切成「Markdown 文字 / HTML 片段」**（2026-12-03 用户要求允许嵌套 HTML）。
     *
     * 只认**块级**标签开头、并且能找到闭合标签的一段；围栏里的内容一律当文字
     * （代码块里出现 `<div>` 是正常的）。切出来的 HTML 段交给 `HtmlPreview` 渲染，
     * 其余照旧走 Markdown。
     */
    sealed interface Part {
        data class Md(val text: String) : Part
        data class Html(val html: String) : Part
    }

    private val HTML_START = Regex(
        "^<(div|table|section|ul|ol|details|blockquote|article|figure|p|span)\\b",
        RegexOption.IGNORE_CASE
    )

    fun parts(raw: String): List<Part> {
        if (raw.isBlank()) return listOf(Part.Md(raw))
        val out = ArrayList<Part>()
        val sb = StringBuilder()
        val lines = raw.split("\n")
        var idx = 0
        var inFence = false
        fun flush() {
            if (sb.isNotBlank()) out.add(Part.Md(sb.toString()))
            sb.setLength(0)
        }
        while (idx < lines.size) {
            val line = lines[idx]
            if (line.trimStart().startsWith("```")) {
                inFence = !inFence
                sb.append(line).append("\n")
                idx++
                continue
            }
            val t = line.trimStart()
            if (!inFence && HTML_START.containsMatchIn(t)) {
                val tag = HTML_START.find(t)?.groupValues?.get(1).orEmpty()
                val block = StringBuilder()
                var j = idx
                while (j < lines.size && j < idx + 200) {
                    block.append(lines[j]).append("\n")
                    if (lines[j].contains("</" + tag, true)) {
                        j++
                        break
                    }
                    j++
                }
                val html = block.toString().trim()
                if (looksLikeHtmlDocument(html)) {
                    flush()
                    out.add(Part.Html(html))
                    idx = j
                    continue
                }
            }
            sb.append(line).append("\n")
            idx++
        }
        flush()
        if (out.isEmpty()) out.add(Part.Md(raw))
        return out
    }

    /**
     * **落库/显示前用的版本**（2026-12-03）：保留 HTML 片段（交给 MarkdownText 切成
     * `Part.Html` 渲染），只做两件保守的事：
     * 1. 删 ```tool 调用块；
     * 2. 不是要代码的问题里，把"像网页源码的代码块"换成「（网页源码已隐藏）」。
     */
    fun forDisplay(raw: String, question: String = ""): String {
        if (raw.isBlank()) return raw
        var t = Regex("(?s)```tool\\s*\\n[\\s\\S]*?```").replace(raw, "")
        if (!wantsCode(question)) {
            t = Regex("(?s)```[a-zA-Z0-9_-]*\\s*\\n([\\s\\S]*?)```").replace(t) { m ->
                if (looksLikeWebSource(m.groupValues[1])) "\n（网页源码已隐藏）\n" else m.value
            }
        }
        return t.trim()
    }

    /**
     * @param question 这一轮用户问的话（判断要不要保留代码块）
     */
    fun clean(raw: String, question: String = ""): String {
        if (raw.isBlank()) return raw
        var t = raw
        if (!wantsCode(question)) {
            // 整块网页源码（``` 或 ```html）→ 换成一句说明，别铺满屏幕
            t = Regex("(?s)```[a-zA-Z0-9_-]*\\s*\\n([\\s\\S]*?)```").replace(t) { m ->
                if (looksLikeWebSource(m.groupValues[1])) "\n（网页源码已隐藏）\n" else m.value
            }
        }
        // 围栏外再按 HtmlClean 的规则洗一遍
        return HtmlClean.clean(t)
    }
}
