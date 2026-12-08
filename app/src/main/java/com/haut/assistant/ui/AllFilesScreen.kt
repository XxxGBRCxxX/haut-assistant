package com.haut.assistant.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * **全部文件访问权限**（2026-11-30 用户要求「增加全部文件权限申请」）。
 *
 * ## 两件事分开申请，因为系统把它们分开了
 * | 权限 | 能读什么 | 申请方式 |
 * |---|---|---|
 * | `MANAGE_EXTERNAL_STORAGE`（所有文件访问） | 共享存储里的任意文件 | 跳系统设置页手动开（**没有运行时弹窗**） |
 * | `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO`（Android 13+） | 相册里的图片视频 | 运行时权限弹窗 |
 *
 * ## 一句实话写在页面上
 * 「所有文件访问」是**高权限**：开了之后本应用能看到你共享存储里几乎所有文件。
 * 这一页只在你要做「清理手机 / 整理文件夹」时才需要开，不开也不影响课表成绩这些。
 */
@Composable
fun AllFilesScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    var allFiles by remember { mutableStateOf(hasAllFiles()) }
    var media by remember { mutableStateOf(hasMedia(ctx)) }

    val mediaPerms = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        media = hasMedia(ctx)
        note = if (media) "相册读取权限已给。" else
            "相册读取权限没给（结果：" + result.entries.joinToString("、") { it.key.substringAfterLast('.') + "=" + it.value } + "）"
    }

    GdBackPage(nav = vm.nav, title = "全部文件访问") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "开了这个，本应用才能看你共享存储里的文件（下载、文档、照片那些）。" +
                    "不开也能正常用课表、成绩、学时——只是「清理手机 / 整理文件夹」这类活干不了。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            GdSection("所有文件访问（MANAGE_EXTERNAL_STORAGE）")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (allFiles) "已开启" else "未开启",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (allFiles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(2.dp))
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching {
                        ctx.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + ctx.packageName)
                            )
                        )
                    }.onFailure {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        note = "没直接跳到本应用，已在「所有文件访问」列表里，自己找一下。"
                    }
                } else {
                    note = "这个系统（Android 10 及以下）没有「所有文件访问」这一项，改用存储权限。"
                }
            }) { Text("去系统设置里开") }

            Spacer(Modifier.height(12.dp))
            GdSection("相册读取（READ_MEDIA_*）")
            Text(if (media) "已授权" else "未授权",
                style = MaterialTheme.typography.bodyMedium,
                color = if (media) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                mediaPerms.launch(perms)
            }) { Text("申请相册权限") }

            if (note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(note, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "「所有文件访问」没有运行时弹窗，只能去系统设置页手动开——这是系统的规定，不是这里偷懒。" +
                    "开了之后本应用能看到几乎全部共享存储，请自己想清楚再开。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 有没有「所有文件访问」。 */
fun hasAllFiles(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

/** 相册权限给没给。 */
fun hasMedia(ctx: android.content.Context): Boolean {
    val p = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    return androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
}
