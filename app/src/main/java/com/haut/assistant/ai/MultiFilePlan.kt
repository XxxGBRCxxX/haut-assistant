package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **一次改多个文件**（2026-12-02 用户要求「支持 AI 同时编辑/删除/修改/创建多个文件」）。
 *
 * ## 为什么另起一层
 * 原来有三条路都能碰文件：`file.write`（一个）、`file.writeMany`（只会新建/覆盖）、
 * `file.batch`（把 op 原样转发给单文件工具，参数形状跟着单文件工具变，**不能改内容**）。
 * 「把 src 下五个文件的 `TODO` 全改成 `DONE`，再删掉两个临时文件」这种活，
 * 前者要来回十几次、后者改不了内容。这一层把**动作**（建/写/追加/改/删/移/复制/建目录）
 * 收成一张表，一次调用全做完，并逐条报结果。
 *
 * ## 三条边界
 * 1. **先校验、再动手**：解析与校验全在这里（纯逻辑），执行层只按 [Action] 干活；
 * 参数缺、条数超、find 为空这类问题**一条都不落盘**就退回去。
 * 2. **`edit` 只替换真找到的**：一处都没匹配上就报「没找到、没改」，不写回原文
 *    （写回原文会把 mtime 顶掉，也会让用户以为改过了）。
 * 3. **条数上限 50**：一次几十个文件已经是「批量重构」，再多应该分几次做，
 *    否则一次失败全要重来，报告也读不完。
 *
 * 纯逻辑，零 android 依赖。
 */
object MultiFilePlan {

    /** 能做的动作。 */
    enum class Op(val label: String) {
        CREATE("新建"), WRITE("写入"), APPEND("追加"), EDIT("改内容"),
        DELETE("删除"), MOVE("移动/改名"), COPY("复制"), MKDIR("建目录")
    }

    /** 一条动作（字段已归一化：`dir` + `name` 分开，路径里的 `/` 拆过）。 */
    data class Action(
        val op: Op,
        /** 所在子目录（工作区内，`/` 分隔，可为空）。 */
        val dir: String,
        /** 文件名（单层）。 */
        val name: String,
        /** 写入/追加/替换后的文本。 */
        val text: String = "",
        /** `edit` 要找的字符串（或正则）。 */
        val find: String = "",
        /** `edit` 的替换文本。 */
        val replace: String = "",
        val regex: Boolean = false,
        /** `edit` 是否替换全部（默认 true；false = 只换第一处）。 */
        val all: Boolean = true,
        /** move/copy 的目标目录与文件名。 */
        val toDir: String = "",
        val toName: String = "",
        /** 走绝对路径（`/sdcard/…`，需要「所有文件访问」）。 */
        val abs: Boolean = false,
        /** 原始 path（报错时给用户看，别只给拆开的两段）。 */
        val path: String = ""
    )

    /** 解析出来的一个条目：要么是动作，要么带一句为什么不行。 */
    data class Item(val index: Int, val action: Action?, val error: String = "")

    /** 一条执行结果。 */
    data class Outcome(val index: Int, val ok: Boolean, val line: String)

    const val MAX_OPS = 50

    /** 文本类操作一次最多写多少字（防模型一次灌 1 MB）。 */
    const val MAX_TEXT = 200_000

    /** `op` 的各种写法 → 枚举。认不出回 null（不猜）。 */
    fun opOf(raw: String): Op? = when (raw.trim().lowercase()) {
        "create", "new", "touch", "新建", "创建" -> Op.CREATE
        "write", "save", "写", "写入", "覆盖" -> Op.WRITE
        "append", "add", "追加" -> Op.APPEND
        "edit", "replace", "modify", "sub", "改", "修改", "替换", "编辑" -> Op.EDIT
        "delete", "remove", "rm", "del", "删", "删除" -> Op.DELETE
        "move", "rename", "mv", "移", "移动", "改名", "重命名" -> Op.MOVE
        "copy", "cp", "复制" -> Op.COPY
        "mkdir", "dir", "mkdirs", "建目录", "新建文件夹" -> Op.MKDIR
        else -> null
    }

    /**
     * 把 `a/b/c.txt` 拆成 (`a/b`, `c.txt`)。
     *
     * 名字清洗不调 `Workspace.safeName`：这一层要能在纯 JVM 单测里跑，
     * 规则与它保持一致（`\/:*?"<>|` 和控制字符换成 `_`，结尾的点去掉）。
     */
    fun split(path: String): Pair<String, String> {
        val raw = path.trim().replace('\\', '/').trimStart('/')
        val segs = raw.split("/").filter { it.isNotEmpty() && it != "." }
        if (segs.isEmpty()) return "" to ""
        val name = cleanSegment(segs.last())
        val dir = segs.dropLast(1).joinToString("/") { cleanSegment(it) }
        return dir to name
    }

    private fun cleanSegment(raw: String): String = raw.map { ch ->
        if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch
    }.joinToString("").trim().trimEnd('.')

    /** 解析 `ops` 数组。**不抛异常**：每条自己带错误。 */
    fun parse(arr: JSONArray): List<Item> {
        val out = ArrayList<Item>(arr.length())
        for (i in 0 until arr.length()) {
            if (i >= MAX_OPS) {
                out.add(Item(i + 1, null, "一次最多 " + MAX_OPS + " 个操作，后面的没做"))
                break
            }
            val o = arr.optJSONObject(i)
            if (o == null) {
                out.add(Item(i + 1, null, "第 " + (i + 1) + " 项不是对象"))
                continue
            }
            out.add(parseOne(i + 1, o))
        }
        return out
    }

    private fun parseOne(index: Int, o: JSONObject): Item {
        val opRaw = o.optString("op")
        val op = opOf(opRaw) ?: return Item(index, null, "不认识的动作「" + opRaw + "」")
        val path = o.optString("path").ifBlank {
            o.optString("name").ifBlank { o.optString("file") }
        }.trim()
        val from = o.optString("from").trim().ifBlank { path }
        val abs = o.optBoolean("abs", false) || from.startsWith("/") || path.startsWith("/")
        if (from.isBlank()) return Item(index, null, "第 " + index + " 项没给 path")
        val text = if (o.has("text")) o.optString("text") else o.optString("content")
        if (text.length > MAX_TEXT) return Item(index, null, "第 " + index + " 项文本太长（上限 " + MAX_TEXT + " 字）")

        if (op == Op.EDIT) {
            val find = o.optString("find")
            if (find.isEmpty()) return Item(index, null, "第 " + index + " 项是改内容，但要给 find（找什么）")
            val (d, n) = split(from)
            return Item(
                index,
                Action(
                    op = op, dir = d, name = n, find = find,
                    replace = o.optString("replace"), regex = o.optBoolean("regex", false),
                    all = o.optBoolean("all", true), abs = abs, path = from
                )
            )
        }

        if (op == Op.MOVE || op == Op.COPY) {
            val to = o.optString("to").trim().ifBlank {
                val td = o.optString("toPath").trim()
                td
            }
            if (to.isBlank()) return Item(index, null, "第 " + index + " 项要把 to 给出来（移到/复制到哪）")
            val (d, n) = split(from)
            val (td, tn) = split(to)
            return Item(index, Action(op, d, n, toDir = td, toName = tn, abs = abs, path = from))
        }

        val (d, n) = split(if (op == Op.MKDIR) from.trimEnd('/') else from)
        if (n.isBlank()) return Item(index, null, "第 " + index + " 项的 path 认不出文件名")
        return Item(
            index,
            Action(
                op = op, dir = d, name = n, text = text, abs = abs, path = from,
                regex = o.optBoolean("regex", false), all = o.optBoolean("all", true)
            )
        )
    }

    /** 整批能不能做（条数、空表）；返回 null = 可以做。 */
    fun validate(items: List<Item>): String? {
        if (items.isEmpty()) return "ops 是空的：要改哪些文件？"
        if (items.size > MAX_OPS) return "一次最多 " + MAX_OPS + " 个操作（现在 " + items.size + " 个）"
        val bad = items.count { it.action == null }
        if (bad == items.size) return "所有操作都认不出来，第一条是：" + items.first().error
        return null
    }

    /** 预览里的一行（`dryRun` 用）。 */
    fun previewLine(item: Item): String {
        val a = item.action ?: return (item.index).toString() + ". ✗ " + item.error
        val where = if (a.dir.isBlank()) a.name else a.dir + "/" + a.name
        return item.index.toString() + ". " + a.op.label + " " + where +
            when (a.op) {
                Op.EDIT -> "（找「" + a.find.take(20) + "」→「" + a.replace.take(20) + "」" +
                    (if (a.regex) "，正则" else "") + "）"
                Op.MOVE, Op.COPY -> " → " + (if (a.toDir.isBlank()) a.toName else a.toDir + "/" + a.toName)
                Op.WRITE, Op.APPEND -> "（" + a.text.length + " 字）"
                else -> ""
            }
    }

    /**
     * 文本替换（`edit` 的核心，纯函数）。
     *
     * @return `替换后的文本 to 替换处数`；**一处都没匹配回 null**（调用方据此说「没找到、没改」）
     * @throws IllegalArgumentException 正则写错（调用方要如实说是正则错了）
     */
    fun applyEdit(text: String, find: String, replace: String, regex: Boolean, all: Boolean): Pair<String, Int>? {
        if (find.isEmpty()) return null
        if (regex) {
            val re = Regex(find)
            val count = re.findAll(text).count()
            if (count == 0) return null
            val out = if (all) re.replace(text, replace) else re.replaceFirst(text, replace)
            return out to (if (all) count else 1)
        }
        val count = countOf(text, find)
        if (count == 0) return null
        val out = if (all) text.replace(find, replace) else replaceFirst(text, find, replace)
        return out to (if (all) count else 1)
    }

    /** 子串出现次数（不重叠，与 `String.replace` 的口径一致）。 */
    fun countOf(text: String, find: String): Int {
        if (find.isEmpty()) return 0
        var n = 0
        var i = text.indexOf(find)
        while (i >= 0) {
            n++
            i = text.indexOf(find, i + find.length)
        }
        return n
    }

    private fun replaceFirst(text: String, find: String, replace: String): String {
        val i = text.indexOf(find)
        if (i < 0) return text
        return text.substring(0, i) + replace + text.substring(i + find.length)
    }

    /** 逐条结果的总结（成功几条、失败几条、失败原因）。 */
    fun summary(outcomes: List<Outcome>): String {
        if (outcomes.isEmpty()) return "一个操作都没做。"
        val ok = outcomes.count { it.ok }
        val sb = StringBuilder("共 ").append(outcomes.size).append(" 个操作：成功 ").append(ok)
            .append("，失败 ").append(outcomes.size - ok).append("\n")
        for (r in outcomes) sb.append(r.line).append("\n")
        return sb.toString().trim()
    }

    /**
     * 多条操作能不能并行跑（给执行层用）。
     *
     * 只有「全部走绝对路径」或「全部在工作区根目录、且没有建目录/删目录」时才并行：
     * SAF 建子目录不是线程安全的（两个协程同时 `createDirectory("a")` 会撞车），
     * 这种情况下宁可慢一点、按顺序做。
     */
    fun canRunParallel(actions: List<Action>): Boolean {
        if (actions.size < 2) return false
        if (actions.any { it.dir.isNotBlank() && !it.abs }) return false
        if (actions.any { it.op == Op.MKDIR }) return false
        return true
    }
}
