package com.haut.assistant.ai

/**
 * **工大 AI 的「思考块」约定**（2026-12-14 按实测协议整理）。
 *
 * ## 为什么要在客户端自己拆
 * 学校这台 Dify 的网页口 `/api/chat-messages` **没有独立的 reasoning 通道**：模型的
 * 「思考」就是回答正文里的一段文字，形状有两种（都实测见过）：
 *
 * ```
 * 【思考】先算个加法，直接写答案。\n1 + 1 等于 2。
 * 【思考】用户要求只回答四个字，直接照做。\n\n桥已就绪
 * ```
 *
 * 也就是：**开头标记有，收尾标记【/思考】经常不写**；思考可能只有一行、也可能多行
 * （多行与正文之间用空行分开）；偶尔还有正文写到一半再插一块的形态。桥（haut-ai-bridge）
 * 把它翻成 `reasoning_content`，助手这边直接显示正文，所以要在流式收字的时候拆成两路：
 *
 * - 思考 → [Stream] 的 `onThink`（调用方接到思考轨迹里）；
 * - 正文 → `onContent`（才是用户看到的回答，也才该拿去解析工具围栏）。
 *
 * ## 规则（与桥 `src/tools.mjs` 的 `splitThink` / `makeThinkStream` 逐条对齐）
 * 1. 认两种标记：`【思考】…【/思考】` 与 `<思考>…</思考>`，可出现在正文任意位置、可多块；
 * 2. 有收尾标记就切到收尾为止（中间可以多行）；
 * 3. **没收尾**时依证据切（模型实测常省略收尾）：
 *    - 想完直接吐工具块 → 工具块之前算思考（工具块 ` ```tool ` 围栏、` [[tool]] `、`<tool_call>`）；
 *    - 有空行 → 空行之前都算思考（多行思考）；
 *    - 只有单换行 → 换行前算思考（单行思考，换行前空着就不切）；
 *    - 都没有 → **一个字都不动**，标记连同原文当正文（宁可不显示思考，也不能吞回答）；
 * 4. 流式会扣住末尾像「标记前半截」的字，等下一片到了再判断；收尾后先吃掉正文开头的空白；
 *    没收尾又没证据时一直攒到流结束（[Stream.flush]）或攒满 [STREAM_MAX]，到时按单行规则切。
 */
object ThinkBlock {

    /** 开头 / 收尾标记（全角方括号，模型实测写的就是这组）。 */
    const val OPEN = "【思考】"
    const val CLOSE = "【/思考】"

    /** 流式思考块最多攒多少字还判不出来就不当思考（宁可少一个思考块，不能吞回答）。 */
    const val STREAM_MAX = 1200

    /** 非流式拆分结果：[think] 是思考（多块以换行相连），[text] 是剩下的正文。 */
    data class Split(val think: String, val text: String)

    /** 找到的开头标记：位置 [at]、开头 [open]、配对的收尾 [close]。 */
    data class Mark(val at: Int, val open: String, val close: String)

    private val MARKS: List<Pair<String, String>> = listOf(
        OPEN to CLOSE,
        "<思考>" to "</思考>"
    )

    /** 工具块起点（没收尾的思考后面常常直接接工具围栏）。 */
    private val TOOL_FENCE = Regex("```[A-Za-z]*tool|```[A-Za-z]*\\s*\\{\\s*\"")
    private val TOOL_XML = Regex("<(?:tool_call|function_call)>")

    /** 思考与正文之间的空行（中间可夹空格 / TAB）。 */
    private val BLANK_LINE = Regex("\\r?\\n[ \\t]*\\r?\\n")

    /** 从 [from] 起最早出现的开头标记（两种都认），没有回 null。 */
    private fun earliestOpen(text: String, from: Int): Mark? {
        var best: Mark? = null
        for ((open, close) in MARKS) {
            val i = text.indexOf(open, from)
            if (i >= 0 && (best == null || i < best.at)) best = Mark(i, open, close)
        }
        return best
    }

    /** 末尾有多长像「某个开头标记的前半截」：分片边界要先扣住，等下一片到了再判断。 */
    private fun partialTail(text: String): Int {
        var keep = 0
        for ((open, _) in MARKS) {
            val maxN = minOf(open.length - 1, text.length)
            for (n in maxN downTo 1) {
                if (text.endsWith(open.substring(0, n))) {
                    if (n > keep) keep = n
                    break
                }
            }
        }
        return keep
    }

    /** 思考块没收尾时可能碰上的工具块起点；没有回 -1。 */
    private fun firstToolMarker(text: String): Int {
        val fence = TOOL_FENCE.find(text)?.range?.first ?: -1
        val compact = text.indexOf("[[tool]]")
        var at = when {
            fence < 0 -> compact
            compact < 0 -> fence
            else -> minOf(fence, compact)
        }
        val xml = TOOL_XML.find(text)?.range?.first ?: -1
        if (xml >= 0 && (at < 0 || xml < at)) at = xml
        return at
    }

    /**
     * 非流式：把整段回答拆成思考与正文（规则见类注释）。
     *
     * 一个思考块都没切出来时正文**按字节原样**返回（不去空白、不动标记）；
     * 切出来过才把正文两端修剪掉。
     */
    fun split(raw: String): Split {
        if (raw.isEmpty()) return Split("", "")
        val thinks = ArrayList<String>()
        val out = StringBuilder()
        var pos = 0
        var guard = 0

        fun addThink(s: String) {
            val t = s.trim()
            if (t.isNotEmpty()) thinks.add(t)
        }

        while (pos < raw.length && guard < 64) {
            guard++
            val hit = earliestOpen(raw, pos)
            if (hit == null) {
                out.append(raw.substring(pos))
                break
            }
            val start = hit.at + hit.open.length
            val end = raw.indexOf(hit.close, start)
            if (end >= 0) {
                out.append(raw.substring(pos, hit.at))
                addThink(raw.substring(start, end))
                pos = end + hit.close.length
                continue
            }
            val seg = raw.substring(start)
            val toolAt = firstToolMarker(seg)
            if (toolAt >= 0) {
                out.append(raw.substring(pos, hit.at))
                addThink(seg.substring(0, toolAt))
                out.append(seg.substring(toolAt))
                pos = raw.length
                break
            }
            val blank = BLANK_LINE.find(seg)
            if (blank != null && blank.range.first > 0) {
                out.append(raw.substring(pos, hit.at))
                addThink(seg.substring(0, blank.range.first))
                out.append(seg.substring(blank.range.last + 1))
                pos = raw.length
                break
            }
            val trimmed = seg.trimStart()
            val nl = trimmed.indexOf('\n')
            val line = if (nl > 0) trimmed.substring(0, nl).trim() else ""
            if (line.isNotEmpty()) {
                out.append(raw.substring(pos, hit.at))
                addThink(line)
                out.append(trimmed.substring(nl + 1))
                pos = raw.length
                break
            }
            // 切不开：标记连同这段原样保留，从标记后接着找
            out.append(raw.substring(pos, start))
            pos = start
        }

        val text = out.toString()
        return Split(thinks.joinToString("\n"), if (text == raw) raw else text.trim())
    }

    /**
     * 流式思考块路由器：把一段段 `answer` 增量拆成思考 / 正文两路。
     *
     * 与 [split] 同一套规则，但跨分片累计、按需等待证据（见类注释第 3、4 条）：
     * 收尾标记、工具块、空行都没来之前先攒着；流结束调用 [flush] 按单行规则切，
     * 还是切不开就把「标记 + 攒着的字」原样交回正文。
     *
     * 两个回调都按调用 [push] / [flush] 的线程同步触发。
     */
    class Stream(
        private val onThink: (String) -> Unit = {},
        private val onContent: (String) -> Unit = {}
    ) {
        /** false = 正在正文里找思考块；true = 已见到开头标记、在攒思考。 */
        private var open = false
        private var buf = ""
        private var openMark = OPEN
        private var closeMark = CLOSE
        private var emittedAny = false
        private var skipLead = false

        private fun emitThink(s: String) {
            val t = s.trim()
            if (t.isEmpty()) return
            emittedAny = true
            onThink(t)
        }

        private fun emitContent(s: String) {
            if (s.isEmpty()) return
            var t = s
            if (skipLead) {
                t = t.trimStart()
                if (t.isEmpty()) return
                skipLead = false
            }
            emittedAny = true
            onContent(t)
        }

        /** 喂进一片新的 `answer` 增量。 */
        fun push(piece: String) {
            if (piece.isEmpty()) return
            buf += piece
            var guard = 0
            while (buf.isNotEmpty() && guard < 1000) {
                guard++
                if (!open) {
                    val hit = earliestOpen(buf, 0)
                    if (hit != null) {
                        val before = buf.substring(0, hit.at)
                        if (before.isNotEmpty() && (before.isNotBlank() || emittedAny)) emitContent(before)
                        openMark = hit.open
                        closeMark = hit.close
                        buf = buf.substring(hit.at + hit.open.length)
                        open = true
                        skipLead = false
                        continue
                    }
                    // 没有完整标记：扣住末尾可能是标记前半截的部分
                    val keep = partialTail(buf)
                    val headPart = buf.substring(0, buf.length - keep)
                    if (!emittedAny && headPart.isBlank() && (keep > 0 || buf.isBlank())) return
                    if (headPart.isEmpty()) return
                    emitContent(headPart)
                    buf = buf.substring(buf.length - keep)
                    return
                }
                val end = buf.indexOf(closeMark)
                if (end >= 0) {
                    emitThink(buf.substring(0, end))
                    buf = buf.substring(end + closeMark.length)
                    open = false
                    skipLead = true
                    continue
                }
                val toolAt = firstToolMarker(buf)
                if (toolAt >= 0) {
                    emitThink(buf.substring(0, toolAt))
                    buf = buf.substring(toolAt)
                    open = false
                    skipLead = false
                    continue
                }
                val blank = BLANK_LINE.find(buf)
                if (blank != null && blank.range.first > 0) {
                    emitThink(buf.substring(0, blank.range.first))
                    buf = buf.substring(blank.range.last + 1)
                    open = false
                    skipLead = true
                    continue
                }
                // 没收尾的单行/多行判断：多行思考（第一行\n第二行\n\n正文）要等到空行出现，
                // 收尾标记、工具块、空行都没来之前先攒着；流结束或攒到上限时再按单行规则切。
                if (buf.length > STREAM_MAX) {
                    val nl1 = buf.indexOf('\n')
                    val line1 = if (nl1 > 0) buf.substring(0, nl1).trim() else ""
                    if (line1.isNotEmpty()) {
                        emitThink(line1)
                        buf = buf.substring(nl1 + 1)
                        open = false
                        skipLead = true
                        continue
                    }
                    val text = buf
                    buf = ""
                    open = false
                    emitContent(text)
                    continue
                }
                return
            }
        }

        /** 流结束：把还攒着的字按规则切完（切不开就原样当正文）。 */
        fun flush() {
            if (!open) {
                val t = buf
                buf = ""
                emitContent(t)
                return
            }
            if (buf.isEmpty()) {
                open = false
                emitContent(openMark)
                return
            }
            val toolAt = firstToolMarker(buf)
            if (toolAt >= 0) {
                emitThink(buf.substring(0, toolAt))
                val rest = buf.substring(toolAt)
                buf = ""
                open = false
                skipLead = false
                emitContent(rest)
                return
            }
            val blank = BLANK_LINE.find(buf)
            if (blank != null && blank.range.first > 0) {
                emitThink(buf.substring(0, blank.range.first))
                val rest = buf.substring(blank.range.last + 1)
                buf = ""
                open = false
                skipLead = true
                emitContent(rest)
                return
            }
            val nl = buf.indexOf('\n')
            if (nl > 0) {
                val line = buf.substring(0, nl).trim()
                if (line.isNotEmpty()) {
                    emitThink(line)
                    val rest = buf.substring(nl + 1)
                    buf = ""
                    open = false
                    skipLead = true
                    emitContent(rest)
                    return
                }
            }
            // 切不开：标记连同内容原样回正文（与 split 的「一个字都不动」一致）
            val rawText = openMark + buf
            buf = ""
            open = false
            skipLead = false
            emitContent(rawText)
        }
    }
}
