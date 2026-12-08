package com.haut.assistant.ui

/**
 * **代码块的轻量语法着色**（2026-12-01 用户给的官方界面截图里有彩色代码，本工程零依赖自己写）。
 *
 * ## 只认六类，不多做
 * 关键字 / 字符串 / 注释 / 数字 / 函数名 / 其它。够看清结构就行 ——
 * 写一个完整 parser 不值当，也不该在手机上跑。
 *
 * ## 为什么按"行"返回
 * 界面是逐行画的（行号一列 + 代码一列）。跨行的块注释 `/* … */` 会按行切开、每行各自标成注释，
 * 这是有意的：视觉上一样，代码也简单。
 *
 * 本文件**不 import 任何 Compose 类型**，纯字符串进、纯数据出，单测能钉住。
 */
object CodeHighlight {

    /** 一行的着色结果：每段文本 + 类型。 */
    data class Span(val text: String, val kind: Kind)

    enum class Kind { PLAIN, KEYWORD, STRING, COMMENT, NUMBER, FUNC }

    private val PY = setOf(
        "def", "class", "return", "if", "elif", "else", "for", "while", "in", "not", "and", "or",
        "import", "from", "as", "with", "try", "except", "finally", "raise", "yield", "lambda",
        "pass", "break", "continue", "global", "nonlocal", "assert", "del", "is", "None", "True",
        "False", "print", "len", "range", "str", "int", "float", "list", "dict", "set", "tuple",
        "open", "enumerate", "zip", "sorted", "sum", "min", "max", "any", "all"
    )
    private val JS = setOf(
        "function", "const", "let", "var", "return", "if", "else", "for", "while", "do", "switch",
        "case", "break", "continue", "new", "this", "class", "extends", "super", "import", "export",
        "default", "from", "async", "await", "try", "catch", "finally", "throw", "typeof",
        "instanceof", "null", "undefined", "true", "false", "of", "in", "delete", "void", "yield",
        "console", "require", "module", "exports"
    )
    private val KT = setOf(
        "fun", "val", "var", "class", "object", "interface", "data", "enum", "sealed", "return",
        "if", "else", "when", "for", "while", "do", "break", "continue", "try", "catch", "finally",
        "throw", "import", "package", "is", "as", "in", "out", "null", "true", "false", "this",
        "super", "override", "private", "public", "internal", "protected", "companion", "init",
        "suspend", "inline", "const", "lateinit", "by", "lazy", "it", "println", "listOf", "mapOf"
    )
    private val SH = setOf(
        "if", "then", "else", "fi", "for", "in", "do", "done", "while", "case", "esac", "function",
        "return", "echo", "cd", "ls", "cat", "grep", "sed", "awk", "mkdir", "rm", "cp", "mv",
        "chmod", "export", "local", "read", "exit", "sudo"
    )
    private val SQL = setOf(
        "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create",
        "table", "index", "drop", "alter", "join", "left", "right", "inner", "on", "group", "by",
        "order", "having", "limit", "offset", "and", "or", "not", "null", "as", "distinct", "count"
    )

    /** 按语言名挑关键字表（认不出就当纯文本，只标字符串/注释/数字）。 */
    fun keywordsOf(lang: String): Set<String> = when (lang.trim().lowercase()) {
        "py", "python", "python3" -> PY
        "js", "javascript", "ts", "typescript", "jsx", "tsx", "node" -> JS
        "kt", "kotlin", "kts", "java", "groovy", "gradle" -> KT
        "sh", "bash", "shell", "zsh", "console" -> SH
        "sql", "mysql" -> SQL
        else -> emptySet()
    }

    /** 这种语言用 `#` 当行注释（其它语言用 `//`）。 */
    fun hashComment(lang: String): Boolean = when (lang.trim().lowercase()) {
        "py", "python", "python3", "sh", "bash", "shell", "zsh", "yml", "yaml", "toml", "ini", "r" -> true
        else -> false
    }

    /**
     * 把**一行**代码切成带类型的片段。
     *
     * 规则（按优先级）：注释 → 字符串 → 数字 → 标识符（关键字/函数调用/普通）→ 其它字符。
     * 认不出的字符一律 [Kind.PLAIN]，绝不丢字 —— 拼接回去必须与输入逐字相等（单测钉着）。
     */
    fun spansOfLine(line: String, lang: String): List<Span> {
        val out = ArrayList<Span>()
        val kws = keywordsOf(lang)
        val hash = hashComment(lang)
        var i = 0
        var plain = StringBuilder()

        fun flush() {
            if (plain.isNotEmpty()) {
                out.add(Span(plain.toString(), Kind.PLAIN))
                plain = StringBuilder()
            }
        }

        while (i < line.length) {
            val c = line[i]
            // ① 注释：`#` 或 `//`（到行尾）
            if ((hash && c == '#') || (!hash && c == '/' && i + 1 < line.length && line[i + 1] == '/')) {
                flush()
                out.add(Span(line.substring(i), Kind.COMMENT))
                return out
            }
            // ② 字符串：单/双引号（支持反斜杠转义），三引号 `"""` 也认
            if (c == '"' || c == '\'') {
                flush()
                val triple = i + 2 < line.length && line[i + 1] == c && line[i + 2] == c
                val quote = if (triple) c.toString().repeat(3) else c.toString()
                var j = i + quote.length
                while (j < line.length) {
                    if (line[j] == '\\') { j += 2; continue }
                    if (line.startsWith(quote, j)) { j += quote.length; break }
                    j++
                }
                out.add(Span(line.substring(i, minOf(j, line.length)), Kind.STRING))
                i = minOf(j, line.length)
                continue
            }
            // ③ 数字：连续的 0-9 . x a-f A-F _
            if (c.isDigit()) {
                var j = i
                while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '.' || line[j] == '_')) j++
                flush()
                out.add(Span(line.substring(i, j), Kind.NUMBER))
                i = j
                continue
            }
            // ④ 标识符：关键字 / 函数调用（后面紧跟括号）/ 普通
            if (c.isLetter() || c == '_') {
                var j = i
                while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                val word = line.substring(i, j)
                val kind = when {
                    kws.contains(word) -> Kind.KEYWORD
                    j < line.length && line[j] == '(' -> Kind.FUNC
                    else -> Kind.PLAIN
                }
                flush()
                out.add(Span(word, kind))
                i = j
                continue
            }
            plain.append(c)
            i++
        }
        flush()
        return out
    }

    /** 整段代码逐行切（行的顺序不变，行数不变）。 */
    fun spansOf(code: String, lang: String): List<List<Span>> =
        code.split("\n").map { spansOfLine(it, lang) }
}
