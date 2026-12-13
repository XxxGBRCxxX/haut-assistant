package com.haut.assistant.campus

import java.lang.StringBuilder

/**
 * 题干里的公式整理（2026-12-13，用户要求「题干别是 lim_(x→0) 这种原文」）。
 *
 * 只做**不改变含义的排版**，不做计算、不猜公式：
 * - 反斜杠命令换成符号（`\times` → ×、`\pi` → π、`\le` → ≤ …）；
 * - `x^2` / `x_{n}` 一类上下标，能一一对上 Unicode 的才换（²、ₙ），
 *   对不上就**去掉花括号写成 `^(...)`**，绝不吞掉字符；
 * - `\frac{a}{b}` → `a/b`，`\sqrt{x}` → `√(x)`；
 * - `lim_(x→0)` 这种「下标里带箭头」的，去掉下划线写成 `lim(x→0)` ——
 *   下标字符表里没有 →，硬塞成 `₍ₓ→₀₎` 反而更难读。
 *
 * 输入里有中文、有 Markdown 的 `**`、有行内公式混排，所以所有替换都是
 * **就地扫一遍**，不整段改写，也不引入第三方渲染器（APK 不涨体积）。
 */
object MathText {

    private val SUB = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'o' to 'ₒ', 'x' to 'ₓ', 'i' to 'ᵢ',
        'j' to 'ⱼ', 'n' to 'ₙ', 'm' to 'ₘ', 'k' to 'ₖ'
    )

    private val SUP = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ'
    )

    private val COMMANDS = listOf(
        "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
        "\\pi" to "π", "\\alpha" to "α", "\\beta" to "β", "\\theta" to "θ",
        "\\infty" to "∞", "\\pm" to "±", "\\leq" to "≤", "\\le" to "≤",
        "\\geq" to "≥", "\\ge" to "≥", "\\neq" to "≠", "\\ne" to "≠",
        "\\approx" to "≈", "\\to" to "→", "\\rightarrow" to "→",
        "\\Rightarrow" to "⇒", "\\Leftrightarrow" to "⇔",
        "\\left" to "", "\\right" to "", "\\," to " ", "\\!" to "",
        "\\quad" to " ", "\\qquad" to "  ", "\\%" to "%"
    )

    /** 把一段题干/选项/答案里的公式整理成能直接读的样子。 */
    fun pretty(src: String): String {
        if (src.isBlank()) return src
        var s = src
        for ((k, v) in COMMANDS) s = s.replace(k, v)
        s = frac(s)
        s = sqrt(s)
        s = scripts(s, '_', SUB)
        s = scripts(s, '^', SUP)
        // 收尾：反斜杠命令认不出就只去掉反斜杠，别把命令名留在屏幕上
        s = s.replace("\\", "")
        return s
    }

    /** `\frac{a}{b}` → `a/b`；嵌套太深（找不到配对花括号）就原样留着。 */
    private fun frac(s: String): String {
        val tag = "\\frac"
        if (!s.contains(tag)) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s.startsWith(tag, i)) {
                val a = group(s, i + tag.length)
                val b = if (a == null) null else group(s, a.second)
                if (a != null && b != null) {
                    out.append(fracTop(a.first)).append('/').append(fracBottom(b.first))
                    i = b.second
                    continue
                }
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    /** 分子：带空格、加减号、斜杠就加括号，`sin 3x` 不能写成 `sin 3x/2x`。 */
    private fun fracTop(x: String): String =
        if (x.any { it == '/' || it == '+' || it == '-' || it.isWhitespace() }) "($x)" else x

    /**
     * 分母：只有「一个数」或「一个字母」才不加括号。
     * `2x` 必须写成 `(2x)` —— 不写的话 `(sin 3x)/2x` 会被读成「除以 2 再乘 x」。
     */
    private fun fracBottom(x: String): String {
        val simple = x.length == 1 && (x[0].isLetterOrDigit()) ||
            (x.isNotEmpty() && x.all { it.isDigit() })
        return if (simple) x else "($x)"
    }

    /** 从 `i` 开始找 `{...}`，返回内容与「右花括号之后」的位置。 */
    private fun group(s: String, i: Int): Pair<String, Int>? {
        if (i >= s.length || s[i] != '{') return null
        var depth = 0
        for (j in i until s.length) {
            when (s[j]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return s.substring(i + 1, j) to j + 1
                }
            }
        }
        return null
    }

    /** 从 `i`（指向 `(`）找配对的 `)`，返回括号内的内容与「右括号之后」的位置。 */
    private fun paren(s: String, i: Int): Pair<String, Int>? {
        if (i >= s.length || s[i] != '(') return null
        var depth = 0
        for (j in i until s.length) {
            when (s[j]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return s.substring(i + 1, j) to j + 1
                }
            }
        }
        return null
    }

    private fun sqrt(s: String): String {
        val tag = "\\sqrt"
        if (!s.contains(tag)) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s.startsWith(tag, i)) {
                val g = group(s, i + tag.length)
                if (g != null) {
                    out.append('√').append('(').append(g.first).append(')')
                    i = g.second
                    continue
                }
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    /**
     * 处理 `^` / `_`：
     * 单字符或 `{...}` 且字符全在映射表里 → 换成 Unicode 上下标；
     * 否则去掉花括号、把内容包进括号（`^(x→0)`），保持可读且不丢字符。
     */
    private fun scripts(s: String, mark: Char, table: Map<Char, Char>): String {
        if (!s.contains(mark)) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != mark || i + 1 >= s.length) {
                out.append(c)
                i++
                continue
            }
            val (body, next) = when (s[i + 1]) {
                '{' -> group(s, i + 1) ?: ("" to i + 1)
                '(' -> paren(s, i + 1) ?: (s[i + 1].toString() to i + 2)
                else -> s[i + 1].toString() to i + 2
            }
            if (body.isEmpty()) {
                out.append(c)
                i++
                continue
            }
            val mapped = body.map { table[it] }
            if (mapped.all { it != null }) {
                mapped.forEach { out.append(it) }
            } else if (body.length == 1) {
                // 单个字符又没得映射（比如 `x_e` 里的 e 不在表里）：原样留着
                out.append(c).append(body)
            } else {
                out.append('(').append(body).append(')')
            }
            i = next
        }
        return out.toString()
    }
}
