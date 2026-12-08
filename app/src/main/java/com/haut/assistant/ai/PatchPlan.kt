package com.haut.assistant.ai

/**
 * **unified diff 的解析与应用**（2026-12-02，B1/B2）。
 *
 * ## 为什么要有它
 * 现在改文件只有两条路：整篇重写（容易丢内容）和 find/replace（一次只能改一处）。
 * 模型其实最擅长**写 diff**：`@@ -12,3 +12,4 @@` 加几行 `-` / `+`。
 * 这一层把 diff 应用成新文本，并在动手前告诉用户「+3 行 / −2 行、第几段对不上」。
 *
 * ## 支持的形态
 * - 标准 unified diff（带 `---`/`+++` 头也行，没有也能用）；
 * - 多个 hunk；`@@ -a,b +c,d @@` 与省略数量的 `@@ -a +c @@`；
 * - 行首 ` `（上下文）/ `-`（删）/ `+`（加），`\\ No newline at end of file` 忽略。
 *
 * ## 不做什么
 * - 不支持二进制补丁、不支持 `*** Begin Patch` 那种自定义格式；
 * - **上下文对不上就整段拒绝**（不猜着挪位置）——猜错会改坏文件，比失败更糟。
 *
 * 纯逻辑，零 android 依赖。
 */
object PatchPlan {

    data class Hunk(val oldStart: Int, val oldCount: Int, val newStart: Int, val newCount: Int,
                    val lines: List<String>)

    data class Parsed(val hunks: List<Hunk>, val added: Int, val removed: Int) {
        val ok: Boolean get() = hunks.isNotEmpty()
        /** 确认框里那一行：`+3 行 / −2 行，2 段`。 */
        fun summary(): String = "+" + added + " 行 / −" + removed + " 行，" + hunks.size + " 段"
    }

    data class Applied(val ok: Boolean, val text: String, val appliedHunks: Int, val error: String = "")

    /** 解析 diff 文本。认不出任何 hunk 就回空表（调用方如实说「这不是 diff」）。 */
    fun parse(diff: String): Parsed {
        val hunks = ArrayList<Hunk>()
        var added = 0
        var removed = 0
        var cur: MutableList<String>? = null
        var header: MatchResult? = null
        val re = Regex("^@@\\s*-(\\d+)(?:,(\\d+))?\\s*\\+(\\d+)(?:,(\\d+))?\\s*@@")

        fun flush() {
            val h = header ?: return
            val body = cur ?: return
            if (body.isEmpty()) return
            hunks.add(
                Hunk(
                    oldStart = h.groupValues[1].toIntOrNull() ?: 1,
                    oldCount = h.groupValues[2].ifBlank { "1" }.toIntOrNull() ?: 1,
                    newStart = h.groupValues[3].toIntOrNull() ?: 1,
                    newCount = h.groupValues[4].ifBlank { "1" }.toIntOrNull() ?: 1,
                    lines = body.toList()
                )
            )
        }

        // 末尾那个空串是 split 的产物，不是「最后一行是空行」：丢掉，
        // 否则每一段都会多算一行上下文，打补丁时报「内容不一致」
        val lines = diff.replace("\r\n", "\n").split("\n").let {
            if (it.isNotEmpty() && it.last().isEmpty()) it.dropLast(1) else it
        }
        for (raw in lines) {
            val m = re.find(raw)
            if (m != null) {
                flush()
                header = m
                cur = ArrayList()
                continue
            }
            val c = cur ?: continue
            when {
                raw.startsWith("---") || raw.startsWith("+++") || raw.startsWith("diff ") ||
                    raw.startsWith("index ") || raw.startsWith("\\") -> Unit
                raw.startsWith("+") -> { c.add(raw); added++ }
                raw.startsWith("-") -> { c.add(raw); removed++ }
                raw.startsWith(" ") || raw.isEmpty() -> c.add(" " + raw.removePrefix(" "))
                else -> Unit   // 认不出的行丢掉
            }
        }
        flush()
        return Parsed(hunks, added, removed)
    }

    /**
     * 把 diff 应用到 [text]。
     *
     * 每个 hunk 先按行号尝试；行号对不上时在**附近 ±50 行**找同样的上下文首行，
     * 找不到就整段失败（回 [Applied.error]，里面写明第几段、要的是什么）。
     */
    fun apply(text: String, diff: String): Applied {
        val parsed = parse(diff)
        if (!parsed.ok) return Applied(false, text, 0, "这不是 unified diff（没有 @@ 段）")
        val src = text.replace("\r\n", "\n").split("\n").toMutableList()
        var offset = 0
        var applied = 0
        for ((idx, h) in parsed.hunks.withIndex()) {
            val expect = h.oldStart - 1 + offset
            val at = locate(src, h, expect)
            if (at < 0) {
                return Applied(false, text, applied, "第 " + (idx + 1) + " 段对不上（找不到上下文首行）")
            }
            val oldLines = ArrayList<String>()
            val newLines = ArrayList<String>()
            for (line in h.lines) {
                when {
                    line.startsWith(" ") -> { oldLines.add(line.drop(1)); newLines.add(line.drop(1)) }
                    line.startsWith("-") -> oldLines.add(line.drop(1))
                    line.startsWith("+") -> newLines.add(line.drop(1))
                }
            }
            // 上下文必须逐行匹配（不猜）
            for ((i, old) in oldLines.withIndex()) {
                if (at + i >= src.size || src[at + i] != old) {
                    return Applied(false, text, applied, "第 " + (idx + 1) + " 段第 " + (i + 1) + " 行内容不一致")
                }
            }
            for (i in oldLines.indices) src.removeAt(at)
            src.addAll(at, newLines)
            offset += newLines.size - oldLines.size
            applied++
        }
        return Applied(true, src.joinToString("\n"), applied)
    }

    /** 按行号找位置；找不到就在 ±50 行里找上下文首行相同的位置；都不行回 -1。 */
    private fun locate(src: List<String>, h: Hunk, expect: Int): Int {
        val firstContext = h.lines.firstOrNull { it.startsWith(" ") }?.drop(1)
            ?: h.lines.firstOrNull { it.startsWith("-") }?.drop(1)
            ?: return expect.coerceIn(0, src.size)
        if (expect in 0..src.size && src.getOrNull(expect) == firstContext) return expect
        val from = (expect - 50).coerceAtLeast(0)
        val to = (expect + 50).coerceAtMost(src.size - 1)
        for (i in from..to) if (src[i] == firstContext) return i
        return -1
    }

    /**
     * 没 diff 时的「差量摘要」：给确认框用（B2）。
     * 只数新增/删除行，不做完整 diff 渲染。
     */
    fun diffSummary(old: String, new: String): String {
        val a = old.replace("\r\n", "\n").split("\n")
        val b = new.replace("\r\n", "\n").split("\n")
        val common = lcsLen(a, b)
        val add = (b.size - common).coerceAtLeast(0)
        val del = (a.size - common).coerceAtLeast(0)
        return if (add == 0 && del == 0) "没有变化" else "+" + add + " 行 / −" + del + " 行"
    }

    /**
     * 最长公共子序列长度（只用来数「加了几行、删了几行」）。
     *
     * 超过 [LCS_CAP] 行就退回「按长度差估算」—— 值只给确认框看，
     * 真要精确 diff 让用户去看补丁本身，没必要为它吃掉几十 MB 内存。
     */
    private fun lcsLen(a: List<String>, b: List<String>): Int {
        if (a.size > LCS_CAP || b.size > LCS_CAP) {
            return minOf(a.size, b.size)
        }
        var prev = IntArray(b.size + 1)
        var cur = IntArray(b.size + 1)
        for (i in 1..a.size) {
            for (j in 1..b.size) {
                cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            }
            val t = prev
            prev = cur
            cur = t
            java.util.Arrays.fill(cur, 0)
        }
        return prev[b.size]
    }

    const val LCS_CAP = 1200
}
