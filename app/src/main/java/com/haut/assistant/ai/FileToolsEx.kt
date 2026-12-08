package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * **文件编辑的进阶工具**（2026-12-02，B1/B4/B7/B9 + A4）：
 * diff 打补丁、回收站、检查点、带编码的读写、压缩包内改文本。
 *
 * 与 `ExtraTools3` 的分工：那边是「导航 / 平台 / 生成」，这边是「改文件」。
 * 认不出的名字回 null，让 AgentTools 继续往后走。
 */
object FileToolsEx {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? =
        withContext(Dispatchers.IO) {
            val tree = Prefs.agentWorkspaceUri(ctx)
            when (tool) {
                "file.patch" -> patch(ctx, tree, args)
                "file.trash" -> trash(ctx, tree, args)
                "file.trashList" -> trashList(ctx, tree)
                "file.trashRestore" -> trashRestore(ctx, tree, args)
                "checkpoint.save" -> checkpointSave(ctx, tree, args)
                "checkpoint.list" -> checkpointList(ctx)
                "checkpoint.restore" -> checkpointRestore(ctx, tree, args)
                "file.readEnc" -> readEnc(ctx, tree, args)
                "file.writeEnc" -> writeEnc(ctx, tree, args)
                "file.zipwrite" -> zipWrite(ctx, tree, args)
                "file.pdf" -> pdfInfo(ctx, tree, args)
                else -> null
            }
        }

    // ────────────────────────── diff 补丁（B1/B2）──────────────────────────

    private fun patch(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").ifBlank { args.optString("path") }.trim()
        val diff = args.optString("diff")
        if (name.isEmpty() || diff.isBlank()) {
            return AgentTools.Result(false, "要给 name 与 diff（标准 unified diff，带 @@ 段）")
        }
        val t = WorkspacePath.normalize(args.optString("dir").trim(), name)
        if (!t.ok) return AgentTools.Result(false, "文件名不合法")
        val oldBytes = Workspace.readBytesIn(ctx, tree, t.dir, t.name, 4 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 " + t.name)
        val old = TextCodec.decode(oldBytes)
            ?: return AgentTools.Result(false, t.name + " 不是文本（" + TextCodec.describe(TextCodec.detect(oldBytes)) + "）")
        val parsed = PatchPlan.parse(diff)
        if (!parsed.ok) return AgentTools.Result(false, "这不是 unified diff（没有 @@ 段）")
        val applied = PatchPlan.apply(old, diff)
        if (!applied.ok) return AgentTools.Result(false, "补丁没打上：" + applied.error)

        if (args.optBoolean("dryRun", false)) {
            return AgentTools.Result(
                true,
                "预览（未写入）：" + t.name + " · " + parsed.summary() + "\n" +
                    "打上之后：" + PatchPlan.diffSummary(old, applied.text) + "\n" +
                    "确认无误就把 dryRun 去掉。"
            )
        }
        // 打补丁前留一份检查点（失败可整批回滚）
        val snap = CheckpointStore.save(
            ctx, listOf(t.dir + (if (t.dir.isEmpty()) "" else "/") + t.name), "file.patch", tree
        )
        val enc = TextCodec.detect(oldBytes)
        val ok = Workspace.writeBytesIn(
            ctx, tree, t.dir, t.name,
            TextCodec.encode(applied.text, enc.charset.ifBlank { "UTF-8" }, enc.bom > 0)
        )
        if (!ok) return AgentTools.Result(false, "写不回去：" + t.name)
        return AgentTools.Result(
            true,
            "已打补丁：" + t.name + " · " + parsed.summary() +
                (if (snap != null) "\n（打之前存了检查点 " + snap.id + "，要撤销就说 checkpoint.restore{" +
                    "\"id\":\"" + snap.id + "\"}）" else "")
        )
    }

    // ────────────────────────── 回收站（B4）──────────────────────────

    private fun trash(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要删哪个？给 name")
        val moved = CheckpointStore.trash(ctx, tree, name)
            ?: return AgentTools.Result(false, "没删成：文件不存在、太大（>64MB），或者工作区不给写")
        return AgentTools.Result(true, "已移入回收站：" + moved + "\n（要恢复就说 file.trashRestore）")
    }

    private fun trashList(ctx: Context, tree: String): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val list = CheckpointStore.trashList(ctx, tree)
        if (list.isEmpty()) return AgentTools.Result(true, "回收站是空的。")
        return AgentTools.Result(
            true,
            "回收站里有 " + list.size + " 个：\n" + list.joinToString("\n") { "· " + SnapshotPlan.trashLine(it) } +
                "\n要恢复：file.trashRestore{dir,name}"
        )
    }

    private fun trashRestore(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val dir = args.optString("dir").trim()
        val name = args.optString("name").trim()
        if (dir.isEmpty() || name.isEmpty()) return AgentTools.Result(false, "要给 dir（.trash/…）与 name")
        return if (CheckpointStore.trashRestore(ctx, tree, dir, name))
            AgentTools.Result(true, "已恢复到工作区根目录：" + name)
        else AgentTools.Result(false, "恢复失败（回收站里没这个文件，或者工作区写不进去）")
    }

    // ────────────────────────── 检查点（A4/B5）──────────────────────────

    private fun checkpointSave(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val names = ArrayList<String>()
        args.optJSONArray("names")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { names.add(it) }
        }
        if (names.isEmpty()) {
            // 不给名字就存根目录下所有文件（最多 40 个）
            names.addAll(Workspace.listIn(ctx, tree, "").filter { !it.endsWith("/") }.take(CheckpointStore.MAX_FILES))
        }
        if (names.isEmpty()) return AgentTools.Result(false, "工作区里没有可存的文件")
        val snap = CheckpointStore.save(ctx, names, args.optString("reason").ifBlank { "手动检查点" }, tree)
            ?: return AgentTools.Result(false, "没存下来（文件读不到，或总大小超过 32MB）")
        return AgentTools.Result(
            true,
            "已存检查点 " + snap.id + "：" + snap.entries.size + " 个文件（" +
                (snap.entries.sumOf { it.bytes } / 1024) + " KB）。要还原：checkpoint.restore{\"id\":\"" + snap.id + "\"}"
        )
    }

    private fun checkpointList(ctx: Context): AgentTools.Result {
        val list = CheckpointStore.list(ctx)
        if (list.isEmpty()) return AgentTools.Result(true, "还没有检查点。")
        return AgentTools.Result(true, "最近 " + list.size + " 个检查点：\n" + list.joinToString("\n") { "· " + SnapshotPlan.line(it) })
    }

    private fun checkpointRestore(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val id = args.optString("id").trim()
        if (id.isEmpty()) return AgentTools.Result(false, "要给检查点 id（checkpoint.list 里那串）")
        val only = ArrayList<String>()
        args.optJSONArray("names")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { only.add(it) }
        }
        val n = CheckpointStore.restore(ctx, tree, id, only)
        return if (n > 0) AgentTools.Result(true, "已从检查点 " + id + " 还原 " + n + " 个文件")
        else AgentTools.Result(false, "还原失败：检查点不存在，或里面没有匹配的文件")
    }

    // ────────────────────────── 编码读写（B7/B8）──────────────────────────

    private fun readEnc(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要给 name")
        val t = WorkspacePath.normalize(args.optString("dir").trim(), name)
        if (!t.ok) return AgentTools.Result(false, "文件名不合法")
        val bytes = Workspace.readBytesIn(ctx, tree, t.dir, t.name, 2 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 " + t.name)
        val det = TextCodec.detect(bytes)
        val text = TextCodec.decode(bytes)
        if (text == null) {
            return AgentTools.Result(false, t.name + "：" + TextCodec.describe(det) + "，不按文本读")
        }
        return AgentTools.Result(
            true,
            t.name + "（" + TextCodec.describe(det) + "，共 " + bytes.size + " 字节）\n" +
                text.take(args.optInt("limit", 4000).coerceIn(200, 20000))
        )
    }

    private fun writeEnc(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        val text = if (args.has("text")) args.optString("text") else args.optString("content")
        if (name.isEmpty()) return AgentTools.Result(false, "要给 name")
        val t = WorkspacePath.normalize(args.optString("dir").trim(), name)
        if (!t.ok) return AgentTools.Result(false, "文件名不合法")
        val charset = args.optString("charset").ifBlank { "UTF-8" }
        if (charset.uppercase() !in setOf("UTF-8", "GBK", "GB18030", "UTF-16LE", "UTF-16BE")) {
            return AgentTools.Result(false, "charset 只支持 UTF-8 / GBK / GB18030 / UTF-16LE / UTF-16BE")
        }
        val bytes = TextCodec.encode(text, charset, args.optBoolean("bom", false))
        return if (Workspace.writeBytesIn(ctx, tree, t.dir, t.name, bytes)) {
            AgentTools.Result(true, "已写入 " + t.name + "（" + charset + "，" + bytes.size + " 字节）")
        } else {
            AgentTools.Result(false, "写不进去：" + t.name)
        }
    }

    // ────────────────────────── PDF（D5）──────────────────────────

    /**
     * `file.pdf`（2026-12-02 D5）：看 PDF 有几页、页面多大；可选把某一页渲染成 PNG 存回工作区。
     *
     * Android 自带的 `PdfRenderer` 只能渲染、取不了文字 —— 所以这里**不假装能取文字**：
     * 要文字得另接库或服务端（清单里标了 M/◐）。
     */
    private fun pdfInfo(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要给 name（工作区里的 pdf）")
        val t = WorkspacePath.normalize(args.optString("dir").trim(), name)
        if (!t.ok) return AgentTools.Result(false, "文件名不合法")
        val bytes = Workspace.readBytesIn(ctx, tree, t.dir, t.name, 64 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 " + t.name + "（或超过 64MB）")
        val tmp = java.io.File(ctx.cacheDir, "pdf-" + System.currentTimeMillis() + ".pdf")
        return runCatching {
            tmp.writeBytes(bytes)
            val fd = android.os.ParcelFileDescriptor.open(tmp, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            val r = android.graphics.pdf.PdfRenderer(fd)
            val pages = r.pageCount
            val p = (args.optInt("page", 1)).coerceIn(1, pages)
            val page = r.openPage(p - 1)
            val w = page.width
            val h = page.height
            val sb = StringBuilder(t.name + "：" + pages + " 页；第 " + p + " 页 " + w + "×" + h + " pt")
            if (args.optBoolean("render", true)) {
                val scale = (1600f / maxOf(w, h)).coerceAtMost(2f).coerceAtLeast(0.5f)
                val bmp = android.graphics.Bitmap.createBitmap(
                    (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1),
                    android.graphics.Bitmap.Config.ARGB_8888
                )
                val canvas = android.graphics.Canvas(bmp)
                canvas.drawColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val outName = t.name.substringBeforeLast('.') + "-p" + p + ".png"
                val bos = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos)
                bmp.recycle()
                if (Workspace.writeBytesIn(ctx, tree, "", outName, bos.toByteArray())) {
                    sb.append("\n已渲染成 ").append(outName).append("（").append(bos.size() / 1024).append(" KB）")
                }
            }
            page.close()
            r.close()
            fd.close()
            AgentTools.Result(true, sb.toString())
        }.getOrElse {
            AgentTools.Result(false, "打不开这个 PDF：" + (it.message ?: it.javaClass.simpleName))
        }.also { runCatching { tmp.delete() } }
    }

    // ────────────────────────── 压缩包内改文本（B9）──────────────────────────

    private fun zipWrite(ctx: Context, tree: String, args: JSONObject): AgentTools.Result {
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val zipName = args.optString("zip").ifBlank { args.optString("name") }.trim()
        val entry = args.optString("entry").trim()
        val text = if (args.has("text")) args.optString("text") else args.optString("content")
        if (zipName.isEmpty() || entry.isEmpty()) return AgentTools.Result(false, "要给 zip 与 entry")
        val zt = WorkspacePath.normalize("", zipName)
        if (!zt.ok || zt.dir.isNotBlank()) return AgentTools.Result(false, "压缩包要在工作区根目录")
        val bytes = Workspace.readBytesIn(ctx, tree, "", zt.name, 128 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 " + zipName)
        val un = com.haut.assistant.files.ArchiveTool.unzip(bytes)
        if (!un.ok) return AgentTools.Result(false, "不是 zip 或已损坏")
        val entries = un.entries.filter { !com.haut.assistant.ai.ZipPlan.isDirEntry(it.name) }
            .map { it.name to it.bytes }.toMutableList()
        val idx = entries.indexOfFirst { it.first == entry }
        if (idx < 0) return AgentTools.Result(false, "压缩包里没有「" + entry + "」这一条（先 file.ziplist 看一眼）")
        val old = entries[idx].second
        if (old.any { it == 0.toByte() }) return AgentTools.Result(false, "这条是二进制，不按文本改")
        entries[idx] = entry to text.toByteArray(Charsets.UTF_8)
        val out = com.haut.assistant.files.ArchiveTool.zip(entries)
        return if (Workspace.writeBytesIn(ctx, tree, "", zt.name, out)) {
            AgentTools.Result(true, "已改 " + entry + "（压缩包重新打包，" + out.size + " 字节）")
        } else {
            AgentTools.Result(false, "压缩包写不回去")
        }
    }
}
