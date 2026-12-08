package com.haut.assistant.xueshi

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把导出的汇总表 / 压缩包直接发出去（微信、QQ、邮箱都行）。
 *
 * ## 为什么要先拷一份
 * 导出的文件落在 `/sdcard/haut_assistant/学时/`（用户用文件管理器能直接找到），
 * 而 `res/xml/file_paths.xml` 那份白名单**只借出 `filesDir/exports`、`cache/exports`、
 * `external-files/downloads` 三处** —— 直接拿 `/sdcard/...` 的路径借 URI 会被 FileProvider 拒。
 *
 * 两个选择：放宽白名单（那三行是安全边界，不该为一个功能开口子），或者分享时拷一份。
 * 这里选**拷一份**：体积最多几十兆、一次性、而且拷进 `exports/xueshi/` 之后下次覆盖同名文件，
 * 不会越攒越多。
 *
 * ## 没有能接收的应用时
 * `startActivity` 会抛 `ActivityNotFoundException`。这里 catch 住并回 false，
 * 由界面说一句「这台手机上没找到能接收文件的应用」，而不是让整个页面崩掉。
 */
object XsShare {

    /** 分享时借用 FileProvider 的 authority（与 AndroidManifest 里一致）。 */
    private fun authorityOf(ctx: Context): String = ctx.packageName + ".files"

    /**
     * 分享一个已经写在磁盘上的文件。
     *
     * @param srcPath [XsExport.write] 返回的绝对路径
     * @param mime `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` 或 `application/zip`
     * @return 真的把选择器弹出来了就 true
     */
    fun share(ctx: Context, srcPath: String, mime: String, subject: String = "学时材料"): Boolean {
        val src = File(srcPath)
        if (!src.isFile || src.length() <= 0L) return false

        // ① 拷进 FileProvider 能借出的目录
        val dir = File(ctx.filesDir, "exports/xueshi").apply { mkdirs() }
        val copy = File(dir, XsZip.safeName(src.name))
        val copied = runCatching {
            src.inputStream().use { input -> copy.outputStream().use { out -> input.copyTo(out) } }
            copy.length() > 0
        }.getOrDefault(false)
        if (!copied) return false

        // ② 借 content:// 地址
        val uri: Uri = runCatching {
            FileProvider.getUriForFile(ctx, authorityOf(ctx), copy)
        }.getOrNull() ?: return false

        // ③ 发出去
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "把学时材料发到…").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            ctx.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /** 按扩展名给 MIME（认不出按 zip —— 分享压缩包是最常见的用法）。 */
    fun mimeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "xls" -> "application/vnd.ms-excel"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        else -> "application/zip"
    }
}
