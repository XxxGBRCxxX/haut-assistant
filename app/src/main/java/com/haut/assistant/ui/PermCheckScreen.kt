package com.haut.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.PermAudit
import com.haut.assistant.files.AllFiles
import com.haut.assistant.service.AgentA11yService
import com.haut.assistant.ui.common.GdPage

/**
 * **权限体检**（2026-12-01 用户要求「首次引导与权限体检」）。
 *
 * 每一项都显示：是否就绪 + **怎么开**（可复制的一句话路径）+ 需要时一键跳到对应系统页。
 * 判断逻辑在 `ai/PermAudit`（纯逻辑），这里只负责取值与画。
 */
@Composable
fun PermCheckScreen(vm: RootViewModel) {
    val ctx = LocalContext.current

    fun granted(key: String): Boolean = when (key) {
        "record" -> ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        "camera" -> ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        "a11y" -> AgentA11yService.get() != null
        "notify" -> if (Build.VERSION.SDK_INT >= 33)
            ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
        else true
        "overlay" -> Settings.canDrawOverlays(ctx)
        "allfiles" -> AllFiles.can(ctx)
        "battery" -> runCatching {
            (ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                .isIgnoringBatteryOptimizations(ctx.packageName)
        }.getOrDefault(false)
        "dnd" -> runCatching {
            (ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE)
                as android.app.NotificationManager).isNotificationPolicyAccessGranted
        }.getOrDefault(false)
        else -> false
    }

    val results = PermAudit.ALL.map { PermAudit.Result(it, granted(it.key)) }

    GdPage(title = "权限体检", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).padding(16.dp).verticalScroll(rememberScrollState())
        ) {
            Text(PermAudit.summary(results), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "缺哪一项，对应的功能就是「点了没反应」——不是坏了。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            for (r in results) {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (r.granted) "✓ " else "✗ ") + r.item.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (r.granted) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.error
                        )
                        if (r.item.critical && !r.granted) {
                            Spacer(Modifier.padding(4.dp))
                            Text("关键", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text(r.item.why, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "怎么开：" + r.item.how,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                // 一把梭：直接跳系统无障碍设置（语音/操作手机最常缺的那项）
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("去开无障碍服务") }
        }
    }
}
