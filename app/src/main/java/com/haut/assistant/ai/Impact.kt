package com.haut.assistant.ai

import android.annotation.SuppressLint
import org.json.JSONObject

/**
 * **写操作的影响面摘要**（2026-12-02，H4）与**路径策略**（H2）。
 *
 * H4：确认框里不该只有一串参数 JSON —— 要告诉用户「将删除 3 个文件 / 约 12 MB」
 * 「将覆盖 1 个文件」。这里按工具名与参数算一句人话，**算不准就说算不准**。
 *
 * H2：AI 有「全部文件访问」时，也不该让它往系统目录、密钥目录里写。这里给一张
 * 拒绝表（只读也拦），由 `file.abs` 等绝对路径工具在动手前查一次。
 */
object Impact {

    /** 一句话影响面；认不出的工具回空串（调用方就不显示这一行）。 */
    fun summary(tool: String, args: JSONObject): String = when (tool) {
        "file.delete" -> "将删除：" + (args.optString("name").ifBlank { args.optString("path") })
        "file.trash" -> "将移入回收站（可恢复）：" + (args.optString("name").ifBlank { args.optString("path") })
        "file.write", "file.writeEnc" -> "将覆盖/新建：" + (args.optString("name").ifBlank { args.optString("path") }) +
            "（约 " + (args.optString("text").length + args.optString("content").length) + " 字）"
        "file.patch" -> "将按 diff 修改：" + (args.optString("name").ifBlank { args.optString("path") }) +
            (if (args.optBoolean("dryRun", false)) "（这次只是预览）" else "")
        "file.multi" -> {
            val ops = args.optJSONArray("ops")
            if (ops == null) "将批量改工作区文件" else "将批量执行 " + ops.length() + " 个文件操作"
        }
        "file.trashRestore", "file.restore" -> "将从备份恢复：" + args.optString("name")
        "checkpoint.restore" -> "将用检查点 " + args.optString("id") + " 覆盖当前文件"
        "phone.tap", "phone.type", "phone.swipe", "phone.longpress" -> "将操作屏幕（不是文件，但会真的点）"
        "app.install" -> "将安装应用：" + args.optString("path")
        "app.uninstall" -> "将卸载：" + args.optString("package").ifBlank { args.optString("name") }
        "shell.run", "shell.runFile" -> "将执行脚本"
        else -> ""
    }
}

/**
 * **路径策略**（H2）：哪些地方不许写。
 *
 * 只做「写」与「删除」的拦截；读不拦（读日志/配置有时是必要的）。
 * 认的是**规范化后的前缀**，`..` 先消掉再比，防绕过。
 */
object PathPolicy {

    /**
     * 一律不许写的前缀（系统区、密钥区、本应用私有数据区）。
     *
     * 这里**故意留着 `/sdcard/…` 这种别名**（lint SdCardPath 会报）：黑名单要比对用户
     * 真的可能输进来的写法，换成「系统给的根」反而漏掉 `/sdcard/Android/data` 这条。
     */
    @SuppressLint("SdCardPath")
    private val DENY = listOf(
        "/system", "/vendor", "/product", "/apex", "/proc", "/sys", "/dev", "/data",
        "/storage/emulated/0/Android/data", "/storage/emulated/0/Android/obb",
        "/sdcard/Android/data", "/sdcard/Android/obb",
        "/storage/emulated/0/.ssh", "/sdcard/.ssh", "/root"
    )

    /** 名字里带这些片段的也拦（`keys/`、`*.keystore`、`.git/`）。 */
    private val DENY_PARTS = listOf("/keys/", "/.git/", ".keystore", "/keystore/", "id_rsa", "id_ed25519")

    /** 规范化：折叠 `..` 与重复斜杠。 */
    fun normalize(path: String): String {
        val abs = path.trim().replace('\\', '/')
        val parts = ArrayList<String>()
        for (seg in abs.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        return "/" + parts.joinToString("/")
    }

    /** 这个路径允许写吗。 */
    fun canWrite(path: String): Boolean {
        val p = normalize(path)
        if (p == "/") return false
        if (DENY.any { p == it || p.startsWith("$it/") }) return false
        if (DENY_PARTS.any { p.contains(it) }) return false
        return true
    }

    /** 拒绝时给用户的一句。 */
    fun denyHint(path: String): String =
        "这个位置不许写：" + normalize(path) + "\n" +
            "系统区、密钥目录、本应用私有数据都不动；要改文件请放到 /sdcard 下自己的目录里。"
}
