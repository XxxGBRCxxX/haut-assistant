package com.haut.assistant.xueshi

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * **极简 xlsx 读取**（2026-11-30，为「导入老师发的汇总表」而写）。
 *
 * ## 为什么不用 Apache POI
 * POI 一进来就是十几兆、还要拉一堆依赖；而我们只需要「读第一张表里的字符串与数字」，
 * xlsx 本身就是一个 zip + 两份 XML。自己读两百行够了，也免得为了一个导入功能
 * 把整个包撑大。
 *
 * ## 只认什么
 * - `<si>` 里的 `<t>`（含富文本分段，多段拼起来）；
 * - `<c r="A1" t="s"><v>3</v></c>` 这种共享字符串引用；
 * - 内联字符串（`t="inlineStr"`）与纯数字。
 *
 * ## 明确不认（读不到就当空，不猜）
 * 公式（`<f>`）只取它缓存的 `<v>`；日期序列号当数字原样给你，转换是调用方的事。
 */
object XsXlsxReader {

    /** 一张表：行号（0 起）→ 列号（0 起，A=0）→ 文本。空格子不出现。 */
    class Grid(val rows: List<Map<Int, String>>) {

        fun text(row: Int, col: Int): String = rows.getOrNull(row)?.get(col).orEmpty()

        /** 整行拼起来（判「这一行有没有内容」时用）。 */
        fun lineText(row: Int): String =
            rows.getOrNull(row)?.values?.joinToString("").orEmpty()

        val size: Int get() = rows.size
    }

    /** 读第一张表。读不出结构时回**空表**（不是抛异常 —— 导入失败要能提示，而不是崩）。 */
    fun read(bytes: ByteArray): Grid {
        val entries = unzip(bytes)
        val shared = entries["xl/sharedStrings.xml"]?.let { parseShared(String(it, Charsets.UTF_8)) }
            ?: emptyList()
        val sheet = entries.entries
            .firstOrNull { it.key == "xl/worksheets/sheet1.xml" }
            ?: entries.entries.firstOrNull { it.key.startsWith("xl/worksheets/sheet") && it.key.endsWith(".xml") }
            ?: return Grid(emptyList())
        return Grid(parseSheet(String(sheet.value, Charsets.UTF_8), shared))
    }

    /** 把 zip 里我们关心的几份 XML 取出来（其它一律跳过，不解压到内存）。 */
    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    val want = name == "xl/sharedStrings.xml" ||
                        (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
                    if (want) {
                        out[name] = zip.readBytes()
                    }
                    zip.closeEntry()
                }
            }
        }
        return out
    }

    /** `<si>…</si>` 里所有 `<t>` 拼起来（富文本会被拆成多段 `<r><t>`）。 */
    fun parseShared(xml: String): List<String> {
        val out = ArrayList<String>()
        for (si in Regex("<si>([\\s\\S]*?)</si>").findAll(xml)) {
            val sb = StringBuilder()
            for (t in Regex("<t[^>]*>([\\s\\S]*?)</t>").findAll(si.groupValues[1])) {
                sb.append(t.groupValues[1])
            }
            out.add(unescape(sb.toString()))
        }
        return out
    }

    /**
     * 表 XML → 行表。
     *
     * 单元格正则同时吃两种写法：`<c .../>`（空）与 `<c ...>…</c>`。
     * **按 `r` 属性里的列字母定位**，不按出现顺序 —— 空单元格是省略的，
     * 按顺序数会整体错位（这是手写 xlsx 解析最常踩的坑）。
     */
    fun parseSheet(xml: String, shared: List<String>): List<Map<Int, String>> {
        val rows = HashMap<Int, MutableMap<Int, String>>()
        var maxRow = -1
        val re = Regex("<c r=\"([A-Z]+)(\\d+)\"([^>]*?)(/>|>([\\s\\S]*?)</c>)")
        for (m in re.findAll(xml)) {
            val col = colIndex(m.groupValues[1])
            val row = m.groupValues[2].toIntOrNull() ?: continue
            if (col < 0) continue
            val attrs = m.groupValues[3]
            val inner = m.groupValues[5]
            val v = Regex("<v>([\\s\\S]*?)</v>").find(inner)?.groupValues?.get(1)
            val value: String? = when {
                v != null && attrs.contains("t=\"s\"") -> shared.getOrNull(v.toIntOrNull() ?: -1)
                v != null -> v
                else -> Regex("<t[^>]*>([\\s\\S]*?)</t>").find(inner)?.groupValues?.get(1)
            }
            if (value.isNullOrEmpty()) continue
            rows.getOrPut(row) { HashMap() }[col] = unescape(value)
            if (row > maxRow) maxRow = row
        }
        // **行号统一成 0 起**（2026-11-30 修）：XML 里的 `r="1"` 是第一行，
        // 如果直接把它当列表下标，索引 0 会空着、所有行整体错一位 ——
        // 单测 `共享字符串与单元格按列号定位` 就是这么红的。
        return (1..maxRow).map { rows[it] ?: emptyMap() }
    }

    /** `A` → 0，`AA` → 26。 */
    fun colIndex(letters: String): Int {
        if (letters.isEmpty()) return -1
        var n = 0
        for (c in letters) {
            if (c < 'A' || c > 'Z') return -1
            n = n * 26 + (c - 'A' + 1)
        }
        return n - 1
    }

    fun unescape(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
}
