package com.haut.assistant.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/**
 * **「所有文件访问权限」**（2026-12-01 用户要求：像 MT 管理器那样直接读写整个 `/sdcard/`）。
 *
 * ## 为什么要它
 * Android 10 起分了「分区存储」：应用只能在自己的目录与用户手动授权的目录（SAF）里读写。
 * 想**任意路径**读写（`/sdcard/Download/…`、`/sdcard/DCIM/…` 里别人的文件），
 * 只有一条正路 —— 申请 `MANAGE_EXTERNAL_STORAGE`（系统设置里那一项「所有文件访问权限」）。
 * MT 管理器这类工具走的就是它，不是"提权"也不是 root。
 *
 * ## 三条规矩
 * 1. **必须用户自己在系统设置里开**：应用不能弹系统授权框，只能 `startActivity` 把他送过去；
 *    回来用 [can] 复核，绝不假装已开。
 * 2. **不申请就照旧只用 SAF 工作区**：工具层拿到绝对路径时先问 [can]。
 * 3. Android 11 以下没有这项（`isExternalStorageManager` 是 30 才有的），直接判「能」。
 */
object AllFiles {

    /** 现在能不能读写整个外部存储。 */
    fun can(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) true
        else runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    /** 送用户去「所有文件访问权限」设置页（按包名直达本应用）。 */
    fun intent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + ctx.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            // 老系统没有这一项，退回存储设置页
            Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** 界面上一句话状态（不许说假话）。 */
    fun statusText(enabled: Boolean, can: Boolean): String = when {
        !enabled -> "没开：AI 只能动「工作区」里的文件（SAF 授权的那一个目录）。"
        can -> "已开启：AI 可以直接读写 /sdcard 下任意路径（Download、DCIM、Documents…）。"
        else -> "开关是开的，但系统还没授权：点「去授权」在系统里打开「所有文件访问权限」。"
    }

    /** 这条路径是不是「要整盘权限」的那类（绝对路径）。 */
    fun needsAllFiles(path: String): Boolean =
        path.trim().startsWith("/") && !path.trim().startsWith("/data/data/")

    /** 读写成败的通用提示（失败时用）。 */
    fun deniedHint(): String =
        "系统不让读写这个路径：去设置里开「所有文件访问权限」（设置 → AI 设置 → 所有文件访问 → 去授权）。"
}
