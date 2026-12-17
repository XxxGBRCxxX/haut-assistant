package com.haut.assistant.ui.common

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 高风险自动功能的首次进入提示。
 * 只弹一次；用户点「我已了解」后把标记写进本机偏好。
 */
@Composable
fun FirstRunNotice(key: String) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("first_run_notice", Context.MODE_PRIVATE) }
    var show by remember(key) { mutableStateOf(!prefs.getBoolean(key, false)) }
    if (!show) return
    AlertDialog(
        onDismissRequest = { },
        title = { Text("使用提示") },
        text = {
            Text("本功能仅用于学习交流，不保证可用；使用过程中可能违反平台规则，出现账号受限、封号等情况。是否继续由你自行判断。")
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.edit().putBoolean(key, true).apply()
                show = false
            }) { Text("我已了解") }
        }
    )
}
