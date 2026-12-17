package com.haut.assistant.ui.common

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 排查材料打包（2026-11-20）。
 *
 * ## 为什么要它
 * 用户报「跑不上去」时，开发者要的东西散在五处：网络日志、跑步日志、学习通日志、
 * 提交快照、设备信息。以前全靠用户一条条截图 —— 往往还漏掉最关键的那条回包。
 *
 * 现在**出错就自动打一个 zip**，里面齐了，用户只要把那个文件发过来。
 *
 * ## 包里放什么
 * ```
 * meta.txt          时间、App 版本、设备、Android 版本、出错环节
 * netlog.txt        网络日志（请求头/请求体/回包，手机号与 token 已打码）
 * runlog.txt        跑步日志
 * xxtlog.txt        学习通签到日志
 * snapshot.txt      最后一次提交的请求体快照
 * ```
 *
 * ## 不含什么（重要）
 * **不打包 `shared_prefs`、不打包 cookie 文件、不打包密码**。
 * 里面有登录态与加密密码，发出去等于把账号交出去。
 * 日志里的手机号本来就是打码的（[com.haut.assistant.net.NetLog] 干的），token 也是。
 */
object ErrorBundle {

    /**
     * 打一个排查包到 Download。
     *
     * @param tag 出错环节（如 `run-submit`、`xxt-sign`），会写进 meta.txt
     * @return 展示路径；失败 null（调用方据此提示，不假装成功）
     */
    fun create(ctx: Context, tag: String): String? = runCatching {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date())
        val name = "haut-bundle-" + tag + "-" + stamp + ".zip"

        val entries = linkedMapOf<String, ByteArray>()
        entries["meta.txt"] = metaText(ctx, tag).toByteArray(Charsets.UTF_8)
        runCatching {
            val t = com.haut.assistant.net.NetLog.export()
            if (t.isNotBlank()) entries["netlog.txt"] = t.toByteArray(Charsets.UTF_8)
        }
        runCatching {
            val list = com.haut.assistant.run.RunLogStore.all(ctx)
            if (list.isNotEmpty()) {
                entries["runlog.txt"] = list.joinToString("\n") {
                    com.haut.assistant.run.RunLog.encode(it)
                }.toByteArray(Charsets.UTF_8)
            }
        }
        runCatching {
            val list = com.haut.assistant.xxt.XxtLog.all(ctx)
            if (list.isNotEmpty()) {
                entries["xxtlog.txt"] = list.joinToString("\n") {
                    com.haut.assistant.xxt.XxtLog.encode(it)
                }.toByteArray(Charsets.UTF_8)
            }
        }
        runCatching {
            val f = File(ctx.getExternalFilesDir(null), "haut_assistant/submit-snapshot.txt")
            if (f.isFile) entries["snapshot.txt"] = f.readBytes()
        }

        // 打成 zip（内存里拼，不落中间文件）
        val bos = java.io.ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((entryName, bytes) in entries) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        val zipBytes = bos.toByteArray()

        // 落盘
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { it.write(zipBytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Download/" + name
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
            if (!dir.exists() && !dir.mkdirs()) return null
            File(dir, name).writeBytes(zipBytes)
            "Android/data/" + ctx.packageName + "/files/Download/" + name
        }
    }.getOrNull()

    /** meta.txt：出问题时开发者第一眼看的东西。 */
    private fun metaText(ctx: Context, tag: String): String = buildString {
        appendLine("HAUT · 排查材料")
        appendLine("出错环节：" + tag)
        appendLine("打包时间：" + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
            .format(java.util.Date()))
        appendLine("App 版本：" + runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pi.versionName + " (" + androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi) + ")"
        }.getOrDefault("未知"))
        appendLine("设备：" + Build.MANUFACTURER + " " + Build.MODEL)
        appendLine("系统：Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
        appendLine("A/B 机型：" + Build.SUPPORTED_ABIS.joinToString(","))
        appendLine("")
        appendLine("【说明】本包不含登录态、cookie、密码、偏好文件。")
        appendLine("       日志里的手机号与 token 已打码，可以安全发给别人。")
    }
}