package com.haut.assistant.ui

import android.content.Context
import java.io.File

/**
 * **清除本机缓存**（2026-11-30 用户要求）。
 *
 * 只删三类东西：`cacheDir` 里的临时文件、`share/` 里的分享中转文件、日志文件。
 * **不删**账号、课表、成绩、学时记录 —— 那些是用户真正的数据，
 * 要删得走「数据重置」那条路（那里有二次确认）。
 *
 * @return 删掉的条目数（给界面说一句话）
 */
object ClearCache {

    fun run(ctx: Context): Int {
        var n = 0
        n += wipe(ctx.cacheDir)
        // 分享中转目录在 cacheDir 下，上面已经覆盖；日志在 filesDir
        for (name in listOf("xxt_log.jsonl", "run_log.jsonl", "net_log.jsonl")) {
            val f = File(ctx.filesDir, name)
            if (f.exists() && f.delete()) n++
        }
        // 网络日志可能分天存在子目录里
        val logDir = File(ctx.filesDir, "netlog")
        if (logDir.isDirectory) n += wipe(logDir)
        return n
    }

    private fun wipe(dir: File): Int {
        if (!dir.isDirectory) return 0
        var n = 0
        dir.listFiles()?.forEach { f ->
            n += if (f.isDirectory) wipe(f) + if (f.delete()) 1 else 0
            else if (f.delete()) 1 else 0
        }
        return n
    }
}
