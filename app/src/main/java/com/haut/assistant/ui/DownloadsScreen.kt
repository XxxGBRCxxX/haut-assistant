package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import com.haut.assistant.download.DownloadWatch
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.delay

/**
 * **下载管理器**（2026-11-30 用户要求：进度、速度）。
 *
 * 每秒刷一次系统下载表，速度用两次采样之差算（系统不给速度）。
 * 停在这一页才刷；退出就停 —— 不在后台空转。
 */
@Composable
fun DownloadsScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<DownloadWatch.Item>>(emptyList()) }
    var speeds by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        var prev = emptyMap<Long, Long>()
        while (true) {
            val now = DownloadWatch.list(ctx)
            val delta = prev.let { p ->
                val map = LinkedHashMap<Long, Long>()
                for (i in now) p[i.id]?.let { if (i.soFar >= it) map[i.id] = i.soFar }
                map
            }
            speeds = DownloadWatch.speeds(delta, now, 1000L)
            prev = now.associate { it.id to it.soFar }
            items = now
            delay(1000)
        }
    }

    GdBackPage(nav = vm.nav, title = "下载管理器") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            GdSection("下载（系统下载表）")
            if (items.isEmpty()) {
                Text("还没有下载记录。让 AI 下载文件、或者导出成绩/课表之后，这里会有一条。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (it in items) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(it.title.ifBlank { "（没有标题）" }, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(3.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(DownloadWatch.statusText(it), style = MaterialTheme.typography.bodySmall,
                            color = if (it.done) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            DownloadWatch.sizeText(it.soFar) +
                                (if (it.total > 0) " / " + DownloadWatch.sizeText(it.total) else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(DownloadWatch.speedText(speeds[it.id]), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (it.running && it.percent >= 0) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(progress = { it.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    if (it.done) {
                        OutlinedButton(onClick = { com.haut.assistant.download.DownloadWatch.remove(ctx, it.id) }) {
                            Text("移除记录")
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "速度是每秒采样差算出来的，所以第一次一定显示「—」。移除记录会连文件一起删（系统行为）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
