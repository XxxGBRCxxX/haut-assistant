package com.haut.assistant.ai

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **花括号守卫**（2026-12-03）。
 *
 * 同一个坑已经踩过两次：`Regex("\\{[^{}]*}")` 这种「开括号转义、闭括号不转义」的写法在
 * JVM 上跑得好好的（java.util.regex 容忍它），但**手机上会抛 PatternSyntaxException**
 * ——Android 的 `java.util.regex` 底下是 ICU，它要求字面花括号两边都转义。
 *
 * 第一次是公式渲染（`MathText` 里十条正则），界面静默退回原文；
 * 第二次是朗读（`HtmlClean.forSpeech`），**点一下就闪退**（真机堆栈：
 * `PatternSyntaxException near index 9 → HtmlClean.kt:103 → Voice.speak`）。
 *
 * JVM 单测永远抓不到这种差异，所以这里退一步：**扫源码里的正则字面量**，
 * 只要出现「未转义的字面花括号」，就当场判红。量词 `{2,4}` 与字符类 `[{}]` 不算。
 */
class IcuRegexGuardTest {

    @Test
    fun 正则里的字面花括号必须两边都转义() {
        val root = File("src/main/java")
        assertTrue("找不到源码目录：" + root.absolutePath, root.isDirectory)
        val bad = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                val lit = literalOf(line) ?: return@forEachIndexed
                val why = problem(lit)
                if (why != null) bad.add(f.name + ":" + (i + 1) + " → " + why + "（正则：" + lit + "）")
            }
        }
        assertTrue("这些正则里有未转义的字面花括号（ICU 会抛 PatternSyntaxException）：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 取出这一行 `Regex("…")` 里的**正则原文**；不是字面量（变量、拼接）就回 null。 */
    private fun literalOf(line: String): String? {
        val s = line.trim()
        val i = s.indexOf("Regex(")
        if (i < 0) return null
        var p = i + "Regex(".length
        var raw = false
        if (s.startsWith("\"\"\"", p)) { raw = true; p += 3 } else if (s.startsWith("\"", p)) p += 1 else return null
        val sb = StringBuilder()
        while (p < s.length) {
            val c = s[p]
            if (raw) {
                if (s.startsWith("\"\"\"", p)) return kotlinUnescape(sb.toString())
                sb.append(c); p++
            } else {
                if (c == '"') return kotlinUnescape(sb.toString())
                if (c == '\\' && p + 1 < s.length) { sb.append(c).append(s[p + 1]); p += 2 } else { sb.append(c); p++ }
            }
        }
        return null
    }

    /** Kotlin 源码里的 `\\{` 到正则里是 `\{`，`\\\\` 是 `\\`。 */
    private fun kotlinUnescape(src: String): String = src.replace("\\\\", "\\")

    private val QUANT = Regex("^\\{\\d+(,\\d*)?}")

    /** 返回第一个问题描述；没问题回 null。 */
    private fun problem(re: String): String? {
        var i = 0
        var inClass = false
        while (i < re.length) {
            val c = re[i]
            when {
                c == '\\' -> i += 2
                c == '[' -> { inClass = true; i++ }
                c == ']' -> { inClass = false; i++ }
                inClass -> i++
                c == '{' -> {
                    val m = QUANT.find(re.substring(i))
                    if (m != null) i += m.value.length else return "位置 " + i + " 的 '{' 没转义"
                }
                c == '}' -> return "位置 " + i + " 的 '}' 没转义（量词请写成 {2} / {2,} / {2,4}）"
                else -> i++
            }
        }
        return null
    }
}
