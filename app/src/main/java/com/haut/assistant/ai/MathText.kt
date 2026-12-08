package com.haut.assistant.ai

/**
 * **数学表达式渲染**（2026-12-01 用户要求「支持生成数学表达式等」）。
 *
 * ## 为什么不是"真排版"
 * 完整的 LaTeX 排版要引 `jlatexmath`（≈3 MB + 字体资源），离线构建也容易崩；
 * 而用户在聊天里要的多半是**看得懂**：`\frac{a}{b}` 显示成 `(a)/(b)`、
 * `x^{2}` 显示成 `x²`、`\sqrt{2}` 显示成 `√2`、`\alpha` 显示成 `α`。
 * 所以这里做的是**LaTeX → 可读文本**的转换，用 Unicode 数学符号，
 * 在等宽字体里对齐得还不错。**做不到的**（多行矩阵、积分上下限的精确位置、根号覆盖）如实写在下面。
 *
 * ## 支持的东西（都有单测）
 * - 分式 `\frac{a}{b}`、`\dfrac`、`\tfrac` → `(a)/(b)`
 * - 根号 `\sqrt{x}` → `√x`，`\sqrt[3]{x}` → `∛x`
 * - 上下标 `x^{2}` → `x²`、`a_{i}` → `aᵢ`（能映射到 Unicode 的才转，否则保留 `^`/`_`）
 * - 常见运算符与希腊字母：`\times \div \pm \le \ge \ne \approx \infty \sum \prod \int \pi \alpha …`
 * - `\left( \right)`、`\,` `\;` `\quad` 之类排版命令 → 去掉
 * - `\\` → 换行；`\text{中文}` → 中文
 *
 * ## 明确的限制
 * - **矩阵 / 分段函数**：`\begin{matrix}…` 只把内容摊平，不对齐；
 * - 上下标只对"能映射的字符"生效（汉字上标没有 Unicode 形式，会回退成 `^{…}`）；
 * - 不画分数线：`(a)/(b)` 是一行文本，不是上下两层。
 *
 * 纯逻辑，零 android 依赖。
 */
object MathText {

    /** 上标映射（能转成 Unicode 的字符）。 */
    private val SUP = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶',
        '7' to '⁷', '8' to '⁸', '9' to '⁹', '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽',
        ')' to '⁾', 'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ', 'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ',
        'd' to 'ᵈ', 'e' to 'ᵉ', 'k' to 'ᵏ', 'm' to 'ᵐ', 'o' to 'ᵒ', 'p' to 'ᵖ', 't' to 'ᵗ'
    )

    /** 下标映射。 */
    private val SUB = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆',
        '7' to '₇', '8' to '₈', '9' to '₉', '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍',
        ')' to '₎', 'a' to 'ₐ', 'e' to 'ₑ', 'h' to 'ₕ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ',
        'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ',
        't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ'
    )

    /** 符号表（LaTeX 命令 → Unicode）。 */
    private val SYMBOLS: Map<String, String> = mapOf(
        "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓",
        "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
        "approx" to "≈", "equiv" to "≡", "sim" to "∼", "propto" to "∝",
        "infty" to "∞", "partial" to "∂", "nabla" to "∇", "sum" to "∑", "prod" to "∏",
        "int" to "∫", "iint" to "∬", "oint" to "∮", "forAll" to "∀", "exists" to "∃",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "supset" to "⊃", "cup" to "∪", "cap" to "∩",
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "Rightarrow" to "⇒",
        "Leftarrow" to "⇐", "leftrightarrow" to "↔", "iff" to "⇔",
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε",
        "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "iota" to "ι",
        "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π",
        "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ", "phi" to "φ",
        "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
        "Pi" to "Π", "Sigma" to "Σ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        "angle" to "∠", "perp" to "⊥", "parallel" to "∥", "degree" to "°", "circ" to "∘",
        "therefore" to "∴", "because" to "∵", "ldots" to "…", "cdots" to "⋯",
        // 2026-12-03 补：集合/逻辑/定界符（模型写离散数学时常用）
        "emptyset" to "∅", "varnothing" to "∅", "subseteq" to "⊆", "supseteq" to "⊇",
        "vee" to "∨", "wedge" to "∧", "neg" to "¬", "forall" to "∀",
        "langle" to "⟨", "rangle" to "⟩", "mid" to "|", "Vert" to "‖",
        "oplus" to "⊕", "otimes" to "⊗", "star" to "⋆", "ast" to "∗",
        "sin" to "sin", "cos" to "cos", "tan" to "tan", "log" to "log", "ln" to "ln",
        "lim" to "lim", "max" to "max", "min" to "min", "exp" to "exp"
    )

    /** 这条代码块语言标签是不是数学（`math`/`latex`/`tex`）。 */
    fun isMathLang(lang: String): Boolean =
        lang.trim().lowercase() in setOf("math", "latex", "tex", "katex")

    /**
     * 一段文本里是不是有行内公式（`$…$` 或 `\(…\)`）。
     * 判据保守：`$` 成对、且中间不含裸换行（避免把价格 `$5` 当公式）。
     */
    fun hasInlineMath(text: String): Boolean =
        Regex("\\$[^$\\n]{1,200}\\$").containsMatchIn(text) ||
            Regex("\\\\\\([^\\n]{1,200}\\\\\\)").containsMatchIn(text)

    /**
     * **LaTeX → 可读文本**。
     *
     * 顺序很重要：先处理 `\frac`/`\sqrt`（它们带花括号参数），再处理上下标，
     * 最后才把剩下的命令换成符号 —— 顺序反了会把参数吃掉。
     */
    /** 一段公式最多处理多少字符（再长就是模型写嗨了；截断比崩掉强）。 */
    const val MAX_INPUT = 5000

    /**
     * **绝不抛异常的入口**（2026-12-02 修闪退）：界面在 Compose 的重组里直接调它，
     * 一旦这里抛出去就是整个页面闪退。所以：超长先截断，内部任何异常都退回原文。
     */
    fun render(latex: String): String {
        val input = if (latex.length <= MAX_INPUT) latex else latex.take(MAX_INPUT) + "…"
        return runCatching { renderUnsafe(input) }.getOrElse { input }
    }

    /** 真正的转换（[render] 的安全包装）。 */
    private fun renderUnsafe(latex: String): String {
        var t = latex.trim()
        if (t.isEmpty()) return ""
        // 1) 行内/块级定界符去掉
        t = t.removePrefix("$$").removeSuffix("$$").removePrefix("$").removeSuffix("$")
            .replace("\\(", "").replace("\\)", "").replace("\\[", "").replace("\\]", "")
        // 2) 分式（支持嵌套一层：先处理内层）
        repeat(3) {
            t = Regex("\\\\(?:d|t)?frac\\s*\\{([^{}]*)\\}\\s*\\{([^{}]*)\\}").replace(t) { m ->
                "(" + m.groupValues[1].trim() + ")/(" + m.groupValues[2].trim() + ")"
            }
        }
        // 3) 根号
        t = Regex("\\\\sqrt\\s*\\[([^]]{1,4})]\\s*\\{([^{}]*)\\}").replace(t) { m ->
            val idx = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            when (idx) {
                "3" -> "∛(" + body + ")"
                "4" -> "∜(" + body + ")"
                else -> "√(" + body + ")"
            }
        }
        t = Regex("\\\\sqrt\\s*\\{([^{}]*)\\}").replace(t) { m -> "√(" + m.groupValues[1].trim() + ")" }
        // 3.5) 重音/向量（2026-12-03）：能合成就合成，合不了保留原样
        for (cmd in listOf("overline", "bar")) {
            t = Regex("\\\\" + cmd + "\\s*\\{([^{}]*)\\}").replace(t) { m ->
                combine(m.groupValues[1].trim(), '\u0304')
            }
        }
        t = Regex("\\\\vec\\s*\\{([^{}]*)\\}").replace(t) { m ->
            combine(m.groupValues[1].trim(), '\u20D7')
        }
        t = Regex("\\\\hat\\s*\\{([^{}]*)\\}").replace(t) { m ->
            combine(m.groupValues[1].trim(), '\u0302')
        }
        // 3.6) 环境（cases / matrix …）：去掉 \begin/\end，& 当分隔
        t = Regex("\\\\begin\\{[^}]*\\}").replace(t, "")
        t = Regex("\\\\end\\{[^}]*\\}").replace(t, "")
        t = t.replace("&", " ; ")
        // 4) 上下标（只转能映射的字符；转不了就保留 ^{} / _{}
        t = Regex("\\^\\{([^{}]{1,12})\\}").replace(t) { m -> toSup(m.groupValues[1]) }
        t = Regex("_\\{([^{}]{1,12})\\}").replace(t) { m -> toSub(m.groupValues[1]) }
        t = Regex("\\^\\(([^)]{1,12})\\)").replace(t) { m -> toSup(m.groupValues[1]) }
        // 不带花括号的：`x^2`、`a_i`（模型经常这么写）
        t = Regex("\\^([0-9nixabckedmopt+\\-])").replace(t) { m -> toSup(m.groupValues[1]) }
        t = Regex("_([0-9aehijklmnoprstuvx])").replace(t) { m -> toSub(m.groupValues[1]) }
        // 5) \text{…} / \mathrm{…} 等：只留花括号里的内容
        for (cmd in listOf("text", "mathrm", "mathbf", "mathit", "operatorname", "mbox")) {
            t = Regex("\\\\" + cmd + "\\s*\\{([^{}]*)\\}").replace(t) { m -> m.groupValues[1] }
        }
        // 6) 排版类命令直接删（间距、左右定界）
        t = Regex("\\\\(left|right|big|Big|bigg|Bigg)\\b\\.?").replace(t, "")
        // ⚠️ 顺序坑（2026-12-01 单测抓到）：`\\`（换行）必须在「`\` + 空格」那条间距规则**之前**处理，
        // 否则 `\\ y` 会被"反斜杠+空格"先吃掉一半，变成 `\ y`，换行就丢了。
        t = t.replace("\\\\", "\n")
        t = Regex("\\\\[,;:!]").replace(t, " ")
        t = t.replace("\\quad", "  ").replace("\\qquad", "    ")
        // 7)（已并入上面）换行
        // 8) 剩下的命令：认识的换符号，不认识的把名字留下来（不静默吞掉，用户能看出"这里有个命令没渲染"）
        t = Regex("\\\\([A-Za-z]{2,20})").replace(t) { m ->
            SYMBOLS[m.groupValues[1]] ?: m.groupValues[1]
        }
        // 9) 花括号本身不留（内容已处理完）
        t = t.replace("{", "").replace("}", "")
        // 9.5) 运算符两边不留空格（α × β → α×β）；普通词间空格保留
        // 只压"乘除/箭头"两边的空格；`=` `≤` 这类关系符号两侧留一个空格更像"式子"
        t = Regex("\\s*([×·÷→⇒])\\s*").replace(t, "$1")
        // 10) 收尾空白
        return t.lines().joinToString("\n") { it.trim() }.trim()
    }

    private fun toSup(s: String): String {
        val mapped = s.map { SUP[it] ?: return "^(" + s + ")" }.joinToString("")
        return mapped
    }

    /** 把组合符号（上划线/向量箭头/帽子）加到最后一个字符上。 */
    private fun combine(s: String, mark: Char): String =
        if (s.isEmpty()) "" else s.dropLast(1) + s.last() + mark

    private fun toSub(s: String): String {
        val mapped = s.map { SUB[it] ?: return "_(" + s + ")" }.joinToString("")
        return mapped
    }

    /**
     * 把一段带行内公式的文字拆成「普通/公式」片段，供界面分别着色。
     * 认 `$…$` 与 `\(…\)`；没成对就当普通文字（不猜）。
     */
    fun splitInline(text: String): List<Pair<String, Boolean>> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, Boolean>>()
        val re = Regex("\\$([^$\\n]{1,200})\\$|\\\\\\(([^\\n]{1,200})\\\\\\)")
        var last = 0
        for (m in re.findAll(text)) {
            if (m.range.first > last) out.add(text.substring(last, m.range.first) to false)
            val body = m.groupValues[1].ifBlank { m.groupValues[2] }
            out.add(render(body) to true)
            last = m.range.last + 1
        }
        if (last < text.length) out.add(text.substring(last) to false)
        return out.ifEmpty { listOf(text to false) }
    }
}
