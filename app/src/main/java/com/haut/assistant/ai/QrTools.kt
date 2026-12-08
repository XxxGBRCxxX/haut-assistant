package com.haut.assistant.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * **二维码工具**（2026-12-02，D16）：生成与识别（相机扫码是另一个页面，不在这里）。
 *
 * 与 `draw.image` 的分工：那边画统计图；这边只出/读码。
 */
object QrTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = withContext(Dispatchers.IO) {
        when (tool) {
            "qr.make" -> make(ctx, args)
            "qr.decode" -> decode(ctx, args)
            else -> null
        }
    }

    private fun make(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "要编码什么？给 text")
        val size = args.optInt("size", 512).coerceIn(128, 2048)
        val m = QrDecodeCore.encode(text, size) ?: return AgentTools.Result(false, "编码失败（文本太长？）")
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(QrDecodeCore.pixelsOf(m), 0, m.width, 0, 0, m.width, m.height)
        val name = args.optString("name").trim().ifBlank {
            "qr-" + System.currentTimeMillis() + ".png"
        }
        val tree = Prefs.agentWorkspaceUri(ctx)
        val bos = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        bmp.recycle()
        if (tree.isBlank()) {
            return AgentTools.Result(
                false,
                "还没选工作区：二维码画好了但没地方放。去「工大 AI → 设置 → 工作区」选一个目录。"
            )
        }
        return if (Workspace.writeBytesIn(ctx, tree, "", name, bos.toByteArray())) {
            AgentTools.Result(true, "二维码已生成：" + name + "（" + m.width + "×" + m.height + "，" + bos.size() / 1024 + " KB）")
        } else {
            AgentTools.Result(false, "二维码写不进工作区（" + name + "）")
        }
    }

    private fun decode(ctx: Context, args: JSONObject): AgentTools.Result {
        val path = args.optString("path").trim()
        val name = args.optString("name").trim()
        if (path.isEmpty() && name.isEmpty()) {
            return AgentTools.Result(false, "给 path（绝对路径）或 name（工作区里的图片）")
        }
        val bytes = if (path.isNotEmpty()) {
            if (!com.haut.assistant.files.AllFiles.can(ctx)) {
                return AgentTools.Result(false, com.haut.assistant.files.AllFiles.deniedHint())
            }
            runCatching { java.io.File(path).readBytes() }.getOrNull()
        } else {
            val tree = Prefs.agentWorkspaceUri(ctx)
            if (tree.isBlank()) return AgentTools.Result(false, "还没选工作区")
            Workspace.readBytesIn(ctx, tree, args.optString("dir").trim(), name, 16 * 1024 * 1024)
        } ?: return AgentTools.Result(false, "读不到这张图")

        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
            ?: return AgentTools.Result(false, "这张图打不开（格式不支持或文件坏了）")
        val w = bmp.width
        val h = bmp.height
        // 太大就缩到长边 1600（识别不需要原分辨率，还能省内存）
        val scaled = if (maxOf(w, h) > 1600) {
            val s = 1600f / maxOf(w, h)
            Bitmap.createScaledBitmap(bmp, (w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1), true)
        } else bmp
        val px = IntArray(scaled.width * scaled.height)
        scaled.getPixels(px, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        val hit = QrDecodeCore.decode(scaled.width, scaled.height, px)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        return if (hit == null) {
            AgentTools.Result(false, "这张图里没认出二维码/条码（可能太小、太糊，或不是码）")
        } else {
            AgentTools.Result(true, "识别到 " + hit.format + "：\n" + hit.text.take(2000))
        }
    }
}
