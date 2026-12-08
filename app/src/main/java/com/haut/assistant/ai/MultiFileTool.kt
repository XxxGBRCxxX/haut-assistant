package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * **`file.multi`：一次调用里改多个文件**（2026-12-02 用户要求「同时编辑/删除/修改/创建多个文件」）。
 *
 * 解析与校验在 [MultiFilePlan]（纯逻辑），这一层只负责**真的动手**：
 * - 工作区内（SAF）：走 `Workspace` 那几个函数，**按顺序**做（SAF 建目录不是线程安全的）；
 * - 绝对路径（要「所有文件访问」）：走 `java.io.File`，`MultiFilePlan.canRunParallel`
 *   为真时**并行**做（用户说的「同时」在这里是真并行）。
 *
 * 每条都单独报结果：成功几条、失败几条、失败那句是什么。**失败不隐藏、成功不夸大** ——
 * `edit` 一处都没匹配上会说「没找到、没改」，而不是「已修改」。
 *
 * @param args `ops` 数组，元素见 `MultiFilePlan.parse`；`dryRun=true` 只预览不动手。
 */
object MultiFileTool {

    suspend fun run(ctx: Context, args: JSONObject): AgentTools.Result = withContext(Dispatchers.IO) {
        val arr = args.optJSONArray("ops") ?: return@withContext AgentTools.Result(
            false,
            "给 ops 数组，每项一个动作：{op:\"write\", path:\"a/b.txt\", text:\"...\"}；" +
                "op 可选 create/write/append/edit/delete/move/copy/mkdir。"
        )
        val items = MultiFilePlan.parse(arr)
        MultiFilePlan.validate(items)?.let { return@withContext AgentTools.Result(false, it) }

        if (args.optBoolean("dryRun", false)) {
            val sb = StringBuilder("只预览、不动手（dryRun），共 " + items.size + " 项：\n")
            for (it in items) sb.append(MultiFilePlan.previewLine(it)).append("\n")
            sb.append("\n确认没问题就把 dryRun 去掉，我再真做。")
            return@withContext AgentTools.Result(true, sb.toString().trim())
        }

        val tree = Prefs.agentWorkspaceUri(ctx)
        val actions = items.mapNotNull { it.action }
        val needsWorkspace = actions.any { !it.abs }
        if (needsWorkspace && tree.isBlank()) {
            return@withContext AgentTools.Result(
                false,
                "还没有选工作区（设置 → 工作区）。要改的是绝对路径就把 path 写成 /sdcard/… 并打开「所有文件访问」。"
            )
        }

        val outcomes = if (MultiFilePlan.canRunParallel(actions)) {
            coroutineScope {
                items.map { item ->
                    async(Dispatchers.IO) { one(ctx, tree, item) }
                }.awaitAll()
            }
        } else {
            items.map { one(ctx, tree, it) }
        }
        val text = MultiFilePlan.summary(outcomes)
        AgentTools.Result(outcomes.any { it.ok }, text)
    }

    /** 做一条，并把结果变成一行字。 */
    private fun one(ctx: Context, tree: String, item: MultiFilePlan.Item): MultiFilePlan.Outcome {
        val a = item.action
            ?: return MultiFilePlan.Outcome(item.index, false, item.index.toString() + ". ✗ " + item.error)
        val where = if (a.dir.isBlank()) a.name else a.dir + "/" + a.name
        return try {
            if (a.abs) oneAbs(item, a, where) else oneWorkspace(ctx, tree, item, a, where)
        } catch (t: Throwable) {
            MultiFilePlan.Outcome(
                item.index, false,
                item.index.toString() + ". ✗ " + a.op.label + " " + where + "：" + (t.message ?: t.javaClass.simpleName)
            )
        }
    }

    // ────────────────────────── 工作区（SAF） ──────────────────────────

    private fun oneWorkspace(
        ctx: Context,
        tree: String,
        item: MultiFilePlan.Item,
        a: MultiFilePlan.Action,
        where: String
    ): MultiFilePlan.Outcome {
        fun ok(msg: String) = MultiFilePlan.Outcome(item.index, true, item.index.toString() + ". ✓ " + msg)
        fun no(msg: String) = MultiFilePlan.Outcome(item.index, false, item.index.toString() + ". ✗ " + msg)

        return when (a.op) {
            MultiFilePlan.Op.CREATE,
            MultiFilePlan.Op.WRITE -> {
                val done = Workspace.writeTextIn(ctx, tree, a.dir, a.name, a.text, false)
                if (done) ok("已写入 " + where + "（" + a.text.length + " 字）")
                else no("写不进去：" + where + "（没权限，或名字带路径分隔符）")
            }
            MultiFilePlan.Op.APPEND -> {
                val done = Workspace.writeTextIn(ctx, tree, a.dir, a.name, a.text, true)
                if (done) ok("已追加到 " + where + "（+" + a.text.length + " 字）")
                else no("追加不进去：" + where)
            }
            MultiFilePlan.Op.EDIT -> {
                val old = Workspace.readTextIn(ctx, tree, a.dir, a.name)
                    ?: return no("读不到 " + where + "（不存在，或者是二进制）")
                val r = try {
                    MultiFilePlan.applyEdit(old, a.find, a.replace, a.regex, a.all)
                } catch (e: Exception) {
                    return no("正则写错了：" + (e.message ?: "解析不了"))
                } ?: return no(where + " 里没找到「" + a.find.take(24) + "」，没改")
                val (next, count) = r
                val done = Workspace.writeTextIn(ctx, tree, a.dir, a.name, next, false)
                if (done) ok("改了 " + where + "（替换 " + count + " 处）")
                else no("改完写不回去：" + where)
            }
            MultiFilePlan.Op.DELETE -> {
                val done = Workspace.deleteIn(ctx, tree, a.dir, a.name)
                if (done) ok("已删 " + where)
                else no("删不掉 " + where + "（不在这个目录里，或者是个文件夹）")
            }
            MultiFilePlan.Op.MOVE -> {
                if (a.toName.isBlank()) return no("移动要写清 to（移到哪）")
                if (a.toDir == a.dir) {
                    val done = Workspace.moveIn(ctx, tree, a.dir, a.name, a.toName)
                    if (done) ok("已改名为 " + a.toName)
                    else no("改名失败：" + where)
                } else {
                    val copied = Workspace.copy(ctx, tree, a.dir, a.name, a.toDir, a.toName)
                    if (!copied) return no("复制到目标失败：" + a.toDir + "/" + a.toName)
                    val removed = Workspace.deleteIn(ctx, tree, a.dir, a.name)
                    if (removed) ok("已移到 " + a.toDir + "/" + a.toName)
                    else no("复制过去了，但原文件删不掉：" + where)
                }
            }
            MultiFilePlan.Op.COPY -> {
                if (a.toName.isBlank()) return no("复制要写清 to（复制到哪）")
                val done = Workspace.copy(ctx, tree, a.dir, a.name, a.toDir, a.toName)
                if (done) ok("已复制到 " + a.toDir + "/" + a.toName)
                else no("复制失败：" + where + " → " + a.toDir + "/" + a.toName)
            }
            MultiFilePlan.Op.MKDIR -> {
                val parent = a.dir
                val done = Workspace.createDir(ctx, tree, parent, a.name)
                if (done) ok("已建目录 " + where)
                else no("建不了目录 " + where + "（已存在，或者父目录不在）")
            }
        }
    }

    // ────────────────────────── 绝对路径 ──────────────────────────

    private fun oneAbs(
        item: MultiFilePlan.Item,
        a: MultiFilePlan.Action,
        where: String
    ): MultiFilePlan.Outcome {
        fun ok(msg: String) = MultiFilePlan.Outcome(item.index, true, item.index.toString() + ". ✓ " + msg)
        fun no(msg: String) = MultiFilePlan.Outcome(item.index, false, item.index.toString() + ". ✗ " + msg)

        val src = File(a.path.trim())
        return when (a.op) {
            MultiFilePlan.Op.CREATE -> {
                src.parentFile?.mkdirs()
                if (src.exists() || src.createNewFile()) ok("已建文件 " + src.absolutePath)
                else no("建不了：" + src.absolutePath)
            }
            MultiFilePlan.Op.WRITE -> {
                src.parentFile?.mkdirs()
                src.writeText(a.text, Charsets.UTF_8)
                ok("已写入 " + src.absolutePath + "（" + a.text.length + " 字）")
            }
            MultiFilePlan.Op.APPEND -> {
                src.parentFile?.mkdirs()
                src.appendText(a.text, Charsets.UTF_8)
                ok("已追加到 " + src.absolutePath + "（+" + a.text.length + " 字）")
            }
            MultiFilePlan.Op.EDIT -> {
                if (!src.isFile) return no("读不到 " + src.absolutePath)
                val old = src.readText(Charsets.UTF_8)
                val r = try {
                    MultiFilePlan.applyEdit(old, a.find, a.replace, a.regex, a.all)
                } catch (e: Exception) {
                    return no("正则写错了：" + (e.message ?: "解析不了"))
                } ?: return no(src.absolutePath + " 里没找到「" + a.find.take(24) + "」，没改")
                val (next, count) = r
                src.writeText(next, Charsets.UTF_8)
                ok("改了 " + src.absolutePath + "（替换 " + count + " 处）")
            }
            MultiFilePlan.Op.DELETE -> {
                if (!src.exists()) return no("本来就没有：" + src.absolutePath)
                val done = if (src.isDirectory) src.deleteRecursively() else src.delete()
                if (done) ok("已删 " + src.absolutePath) else no("删不掉：" + src.absolutePath)
            }
            MultiFilePlan.Op.MOVE, MultiFilePlan.Op.COPY -> {
                val toPath = a.toDir.trimEnd('/') + "/" + a.toName
                if (a.toName.isBlank()) return no("要写清 to（目标路径）")
                val dst = File(toPath)
                dst.parentFile?.mkdirs()
                if (!src.exists()) return no("源文件不存在：" + src.absolutePath)
                if (a.op == MultiFilePlan.Op.COPY) {
                    src.copyTo(dst, overwrite = true)
                    ok("已复制到 " + dst.absolutePath)
                } else {
                    if (src.renameTo(dst)) ok("已移到 " + dst.absolutePath)
                    else {
                        src.copyTo(dst, overwrite = true)
                        if (src.deleteRecursively()) ok("已移到 " + dst.absolutePath)
                        else no("复制过去了，但原文件删不掉：" + src.absolutePath)
                    }
                }
            }
            MultiFilePlan.Op.MKDIR -> {
                if (src.isDirectory) ok("目录已经在了 " + src.absolutePath)
                else if (src.mkdirs()) ok("已建目录 " + src.absolutePath)
                else no("建不了目录：" + src.absolutePath)
            }
        }
    }
}
