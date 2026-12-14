package com.haut.assistant.ai

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * **超长工具结果的落盘与分页读**（2026-12-14）。
 *
 * 为什么要有这一层：抓一个网页、跑一次日志，动辄十万字；直接截断等于把证据丢掉，
 * 全塞进上下文又会把窗口吃光。做法跟 DSH 一样 —— **超限就落盘，只回头部 + 路径**，
 * 模型要细节就用 `spill.read` 一页一页拿。
 *
 * 铁规矩：
 * - 只有**超过 [MAX]** 才落盘，短结果原样返回（别给每一次调用都造一个文件）。
 * - 落盘路径固定 `filesDir/spill/`，`spill.read` **只认这个目录**（防路径穿越）。
 * - 回给模型的说明里写清**总字数**与**怎么续读**，不说「已截断」这种没下文的话。
 */
object Spill {

    /** 超过这么多字就落盘。 */
    const val MAX = 20_000

    /** 单页默认多少字。 */
    const val PAGE = 4_000

    /** 落盘后仍然直接回给模型的开头字数。 */
    const val HEAD = 2_000

    private fun dir(ctx: Context): File = File(ctx.filesDir, "spill").apply { mkdirs() }

    /** 工具名变成文件名里安全的一段。 */
    fun safeTool(tool: String): String =
        tool.map { c -> if (c.isLetterOrDigit() || c == '.' || c == '_' || c == '-') c else '_' }.joinToString("")

    /**
     * 超限就落盘，返回「头部 + 续读说明」；没超限原样返回。
     */
    suspend fun fold(ctx: Context, tool: String, r: AgentTools.Result): AgentTools.Result {
        if (r.text.length <= MAX) return r
        val name = "spill_${System.currentTimeMillis()}_${safeTool(tool)}.txt"
        val f = File(dir(ctx), name)
        runCatching { f.writeText(r.text) }.onFailure {
            // 写不进去就老实说写不进去，别假装落盘成功
            return r.copy(text = r.text.take(HEAD) + "\n\n[结果共 ${r.text.length} 字，落盘失败（${it.message}），只有开头这么多]")
        }
        return r.copy(
            text = r.text.take(HEAD) + "\n\n" + notice(f.absolutePath, r.text.length)
        )
    }

    /** 给模型看的续读说明。 */
    fun notice(path: String, total: Int): String =
        "[结果太长：共 $total 字，全文已存到 $path。" +
            "用 spill.read(path=\"$path\", offset=0, limit=$PAGE) 分页读；offset 是字数位置，不是行号。]"

    /** 一页能装多少字（给界面/测试用）。 */
    fun pageCount(total: Int, limit: Int = PAGE): Int {
        if (total <= 0) return 0
        val l = if (limit <= 0) PAGE else limit
        return (total + l - 1) / l
    }

    /** 从整段文字里切一页（越界安全）。 */
    fun slice(text: String, offset: Int, limit: Int = PAGE): String {
        if (text.isEmpty()) return ""
        val l = if (limit <= 0) PAGE else limit
        val from = offset.coerceIn(0, text.length)
        val to = (from + l).coerceAtMost(text.length)
        return text.substring(from, to)
    }

    /**
     * `spill.read` / `spill.list` 的实现。
     *
     * @return null = 不是这两个工具（交回主分发链）
     */
    fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? {
        if (tool != "spill.read" && tool != "spill.list") return null
        val root = dir(ctx).canonicalFile
        if (tool == "spill.list") {
            val files = root.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
            if (files.isEmpty()) return AgentTools.Result(true, "还没有落盘的结果（单次超过 $MAX 字才会落盘）。")
            val sb = StringBuilder("落盘的结果（新的在上）：\n")
            files.take(20).forEach { f ->
                sb.append("- ").append(f.name).append(" · ").append(f.length()).append(" 字节\n")
            }
            if (files.size > 20) sb.append("…共 ${files.size} 个，只列前 20 个\n")
            return AgentTools.Result(true, sb.toString())
        }
        val raw = args.optString("path", "")
        if (raw.isBlank()) return AgentTools.Result(false, "spill.read 要一个 path（spill.list 能看到有哪些）")
        val f = runCatching { File(raw).canonicalFile }.getOrNull()
            ?: return AgentTools.Result(false, "路径看不懂：$raw")
        if (!f.path.startsWith(root.path + File.separator) || !f.isFile) {
            return AgentTools.Result(false, "spill.read 只读 spill 目录里的文件：$raw")
        }
        val text = runCatching { f.readText() }.getOrElse {
            return AgentTools.Result(false, "读不出来：${it.message}")
        }
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val limit = if (args.has("limit")) args.optInt("limit", PAGE) else PAGE
        if (offset >= text.length) {
            return AgentTools.Result(false, "offset=$offset 超出范围（全文 ${text.length} 字）")
        }
        val page = slice(text, offset, limit)
        val head = "第 ${offset}–${offset + page.length} 字 / 共 ${text.length} 字：\n"
        val tail = if (offset + page.length < text.length) {
            "\n\n[下一页：offset=${offset + page.length}]"
        } else {
            "\n\n[读完了]"
        }
        return AgentTools.Result(true, head + page + tail)
    }
}
