package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.haut.assistant.data.prefs.Prefs
import java.io.File

/**
 * **应用级操作**（2026-12-01 用户要求）：
 * 查安装包大小、卸载、提取安装包、安装本地 apk。
 *
 * 全部**走系统界面**（卸载/安装都弹系统确认框），不偷偷装、不偷偷删 ——
 * 免 root 下本来也不能静默做这些，与其假装，不如把话说清楚。
 */
object AppOps {

    /** 一个应用：包名 / 名字 / 版本 / 体积（字节，<0 表示没权限读）。 */
    data class AppEntry(val pkg: String, val label: String, val version: String, val bytes: Long, val system: Boolean)

    /** 列出已装应用（可按名字/包名过滤），按体积降序。 */
    fun apps(ctx: Context, filter: String = ""): List<AppEntry> {
        val pm = ctx.packageManager
        val ssm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ctx.getSystemService(android.app.usage.StorageStatsManager::class.java) else null
        val out = ArrayList<AppEntry>()
        val flags = PackageManager.GET_META_DATA
        val list = runCatching { pm.getInstalledApplications(flags) }.getOrNull().orEmpty()
        for (ai in list) {
            val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName)
            if (filter.isNotBlank() && !label.contains(filter, true) && !ai.packageName.contains(filter, true)) continue
            val v = runCatching { pm.getPackageInfo(ai.packageName, 0).versionName.orEmpty() }.getOrDefault("")
            var bytes = -1L
            if (ssm != null) {
                bytes = runCatching {
                    ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, android.os.Process.myUserHandle()).dataBytes
                }.getOrDefault(-1L)
            }
            out.add(AppEntry(ai.packageName, label, v, bytes, (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0))
        }
        return out.sortedByDescending { if (it.bytes > 0) it.bytes else 0L }
    }

    /** 人看体积（读不到时说清楚为什么）。 */
    fun sizeText(bytes: Long): String = when {
        bytes < 0 -> "读不到（缺「使用情况访问」权限）"
        bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /** 卸载：交给系统确认框（`ACTION_DELETE`）。 */
    fun uninstall(ctx: Context, pkg: String): String {
        if (pkg.isBlank()) return "要给包名（app.appsize 能查到）"
        val i = Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            ctx.startActivity(i)
            "已在系统弹窗里请求卸载「" + pkg + "」（要你点「确定」才真卸）"
        }.getOrElse { e -> "打不开卸载界面：" + (e.message ?: e.javaClass.simpleName) }
    }

    /**
     * 提取安装包（把 `base.apk` 拷到下载目录）。
     *
     * 没「所有文件访问」时写不了 `/sdcard/Download`，就落到应用自己的外部目录并**如实说路径**。
     */
    fun extractApk(ctx: Context, pkg: String): String {
        if (pkg.isBlank()) return "要给包名"
        val ai = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            ?: return "没有这个应用：" + pkg
        val src = File(ai.sourceDir)
        if (!src.isFile) return "读不到安装包文件"
        val safe = AiText.safeFileName((runCatching { ctx.packageManager.getApplicationLabel(ai).toString() }
            .getOrDefault(pkg)) + "-" + pkg + ".apk")
        val dirs = ArrayList<File>()
        if (com.haut.assistant.files.AllFiles.can(ctx)) {
            dirs.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
        }
        dirs.add(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "apk"))
        for (d in dirs) {
            val ok = runCatching {
                d.mkdirs()
                val dst = File(d, safe)
                src.inputStream().use { ins -> dst.outputStream().use { ins.copyTo(it) } }
                dst.isFile && dst.length() > 0
            }.getOrDefault(false)
            if (ok) return "已提取安装包：" + File(d, safe).absolutePath
        }
        return "提取失败（写不进去；开「所有文件访问」后能存到 Download）"
    }

    /** 安装本地 apk：交给系统安装器（`ACTION_VIEW` + FileProvider）。 */
    fun install(ctx: Context, path: String): String {
        val f = File(path)
        if (!f.isFile) return "没有这个文件：" + path
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        }.getOrNull() ?: return "文件在 FileProvider 白名单外，借不到可安装的 uri（把它放进 exports/ 或下载目录）"
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            ctx.startActivity(i)
            "已打开系统安装器（要你确认才装）：" + f.name
        }.getOrElse { e -> "打不开安装器：" + (e.message ?: e.javaClass.simpleName) }
    }

    /** 下载落点：开了「所有文件访问」就用 Download，否则用应用外部目录。 */
    fun downloadDir(ctx: Context): File =
        if (com.haut.assistant.files.AllFiles.can(ctx))
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        else File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "downloads").apply { mkdirs() }
}
