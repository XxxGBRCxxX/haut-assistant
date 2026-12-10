package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AuditLog
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection

/**
 * **操作审计日志页**（2026-12-01 用户要求）。
 *
 * 只读：列出 AI 干过的**写操作**（工具、参数脱敏摘要、结果、时间），可按"只看失败"筛。
 * 能做的事只有两件：清空、复制一条。**不提供"撤销"** —— 真撤销得每个工具自己实现，现在没有。
 */
@Composable
fun AuditScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var onlyFailed by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val all = remember(tick) { AuditLog.decode(Prefs.auditLog(ctx)) }
    val shown = remember(tick, onlyFailed) { AuditLog.filter(all, onlyFailed) }

    GdPage(title = "操作审计", onBack = { vm.nav.back() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp, vertical = 8.dp)) {
            GdSection("记录", divider = false)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("只看失败", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.padding(4.dp))
                GdSwitch(checked = onlyFailed, onCheckedChange = { onlyFailed = it })
                Spacer(Modifier.weight(1f))
                Text(all.size.toString() + " 条", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "记的是 AI 做过的写操作（参数里的密码/票据已打码）。最近 200 条。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 按工具聚合（E3）：谁最常失败一眼看到
            val stats = remember(tick) { AuditLog.stats(all, 4) }
            if (stats.isNotEmpty()) {
                Text(
                    "最常失败：" + stats.joinToString(" · ") {
                        it.tool + " " + it.fail + "/" + it.count
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            if (shown.isEmpty()) {
                Text(
                    if (all.isEmpty()) "还没有记录。让 AI 动一次手（比如整理文件）就会有了。"
                    else "没有符合条件的记录。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(shown) { e ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(
                            (if (e.ok) "✓ " else "✗ ") + e.tool,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (e.ok) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.error
                        )
                        Text(
                            java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
                                .format(java.util.Date(e.at)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (e.args.isNotBlank()) Text(
                            "参数：" + e.args,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(e.result, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            GdSection("导出与清理")
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    Prefs.setAuditLog(ctx, "")
                    tick++
                }) { Text("清空") }
                // CSV 导出（2026-12-02 H7）：给排查/存档用；参数里的密码与票已打码
                OutlinedButton(onClick = {
                    val csv = AuditLog.csv(shown)
                    val name = "审计日志-" + java.text.SimpleDateFormat(
                        "yyyyMMdd-HHmm", java.util.Locale.ROOT
                    ).format(java.util.Date()) + ".csv"
                    val path = com.haut.assistant.ui.common.LogExport.writeText(ctx, name, csv)
                    if (path != null) {
                        com.haut.assistant.ui.common.LogExport.shareFile(
                            ctx, java.io.File(path), "text/csv", "审计日志"
                        )
                    } else {
                        android.widget.Toast.makeText(ctx, "导出失败", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("导出 CSV") }
            }
        }
    }
}
