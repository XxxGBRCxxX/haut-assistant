package com.haut.assistant.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.io.File

/**
 * **把回答里提到的文件名还原成能真正打开/分享/另存的路径**（2026-12-01 用户反馈）。
 *
 * 问题：模型回答里常常只写文件名（`红旗颂.mp3`），卡片按这个名字去 `File(path)` 必然找不到，
 * 于是「打开 / 分享 / 另存为」全灰、复制出来也只有四个字。
 *
 * 三条还原路线（按可靠性排）：
 * 1. 本来就是绝对路径且存在 → 直接用；
 * 2. 工作区里的文件 → 用 SAF 树 id 反推真实路径（`primary:Download/hautws` → `/storage/emulated/0/…`），
 *    这条**不需要「所有文件访问」**；
 * 3. 还找不到 → 在几个常见目录里按文件名找一次（Download / Documents / Music / Pictures / DCIM 与 /sdcard 根），
 *    有「所有文件访问」时才能列这些目录；找不到**不编路径**，原样返回文件名。
 */
object Files {

    /**
     * 找文件时按顺序试的常见目录。
     *
     * **根目录从系统取**（2026-12-14）：写死 `/sdcard/…` 在个别 ROM 上是不存在的别名，
     * 而 `Environment.getExternalStorageDirectory()` 给的是这台机器真正的挂载点。
     * 最后留一条 `/storage/emulated/0/Download` 兜底（少数 ROM 上两者不一致时还能命中）。
     */
    private val COMMON: List<String> = run {
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath
        listOf(
            "$root/Download", "$root/Documents", "$root/Music",
            "$root/Pictures", "$root/DCIM", root, "/storage/emulated/0/Download"
        )
    }

    /**
     * 在 App 语境里解析（Composable 用）。
     *
     * **必须异步**（2026-12-01 修卡顿）：`resolve()` 会查工作区（SAF 查询很慢），
     * 以前直接在组合期调，一屏几条文件卡片就能让切会话卡住。
     * 现在先回原样、后台解析完再替换。
     */
    @Composable
    fun resolvedPath(raw: String): String {
        val ctx = LocalContext.current
        val state = androidx.compose.runtime.produceState(initialValue = raw, raw) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resolve(ctx, raw) }
        }
        return state.value
    }

    /** 真正干活的那个（纯函数式，界面与测试都能调）。 */
    fun resolve(ctx: Context, raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return t
        // ① 绝对路径且存在
        if (t.startsWith("/")) return if (File(t).exists()) t else t
        // ② 工作区：树 id → 真实路径
        val tree = com.haut.assistant.data.prefs.Prefs.agentWorkspaceUri(ctx)
        if (tree.isNotBlank()) {
            val guess = com.haut.assistant.ai.Workspace.realPathOf(ctx, tree, t)
            if (guess.isNotBlank() && File(guess).exists()) return guess
            // 子目录里呢（只找一层，避免遍历整盘）
            val dirs = runCatching { com.haut.assistant.ai.Workspace.listIn(ctx, tree, "") }.getOrDefault(emptyList())
            for (d in dirs.filter { it.endsWith("/") }.take(40)) {
                val sub = d.removeSuffix("/")
                val p = com.haut.assistant.ai.Workspace.realPathOf(ctx, tree, t, sub)
                if (p.isNotBlank() && File(p).exists()) return p
            }
        }
        // ③ 常见目录按名字找
        if (com.haut.assistant.files.AllFiles.can(ctx)) {
            for (dir in COMMON) {
                val f = File(dir, t)
                if (f.exists()) return f.absolutePath
            }
        }
        return t
    }
}
