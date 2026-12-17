package com.haut.assistant.ui

import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.haut.assistant.download.DownloadStore
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import java.io.File
import java.util.Locale

/**
 * 多线程下载器（2026-10-23，照 PCL2 CE 那套做的）。
 *
 * ## 它和 PCL2 那个下载器一致的地方
 * - 先探测 `Accept-Ranges`：支持就按 8 MiB 一段并发拉，不支持就单流；
 * - 小于 4 MiB 的文件直接单流（多段握手比下载本身还慢）；
 * - 慢连接会把剩下的段**拆成两半**塞回队列（8 秒 < 50 KB/s 且剩余 > 1 MiB）；
 * - 每段最多重试 2 次、退避 250–1000 ms；写完校验字节数，不完整就报错；
 * - 先写 `<目标>.part`，成功后改名 —— 取消/失败只删 `.part`，不冒充成品。
 *
 * ## 它和 PCL2 不一样的、故意的两处
 * 1. **默认存在应用自己的外部目录**（`Android/data/<包名>/files/downloads`）：
 *    不需要存储权限，卸载时一起清掉；想换目录在输入框里改绝对路径即可（同样不需要权限，
 *    只要这个目录 App 自己能写）。
 * 2. **只在页面开着时下载**：关掉页面任务会停。后台静默下大文件在流量/校园网下很容易出事，
 *    这一版先把「看得见、能取消」做对；要做后台下一步是前台服务，而不是偷偷跑。
 */
@Composable
fun DownloaderScreen(onBack: () -> Unit, onManager: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var threads by remember { mutableStateOf(8) }
    var note by remember { mutableStateOf<String?>(null) }
    val dir = remember { DownloadStore.defaultDir(ctx) }

    GdPage(title = "下载器", onBack = onBack) { inner ->
        Column(
            Modifier
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
        ) {
            GdSection("下载自定义文件")
            if (onManager != null) {
                OutlinedButton(onClick = onManager) { Text("打开系统下载记录") }
                Spacer(Modifier.height(6.dp))
            }
            Text(
                "支持 Range 的站点会分段并发；不支持的自动退化成单流。部分站点（网盘之类）会直接回 403。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("下载地址") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("文件名（留空按地址猜）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "保存到：" + dir.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 4, 8, 16).forEach { n ->
                    FilterChip(
                        selected = threads == n,
                        onClick = { threads = n },
                        label = { Text(if (n == 1) "1 线程" else "$n 线程") }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    val r = DownloadStore.start(ctx, url, dir.path, name, threads)
                    note = r.fold(
                        onSuccess = { t -> "已开始：" + t.name + "（" + t.threads + " 线程）" },
                        onFailure = { e -> "没开始：" + (e.message ?: "原因不明") }
                    )
                    if (r.isSuccess) { url = ""; name = "" }
                }, enabled = url.isNotBlank()) { Text("开始下载") }
                OutlinedButton(onClick = { DownloadStore.clearFinished() }) { Text("清空已完成") }
            }
            note?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))
            GdSection("任务管理")
            val totalBytes = DownloadStore.tasks.sumOf { if (it.total > 0) it.total else 0L }
            val doneBytes = DownloadStore.tasks.sumOf { it.done }
            val speed = DownloadStore.tasks.filter { it.status == DownloadStore.Status.RUNNING }.sumOf { it.speed }
            val running = DownloadStore.tasks.count { it.status == DownloadStore.Status.RUNNING }
            Text(
                "总进度 " + (if (totalBytes > 0) (doneBytes * 100 / totalBytes).toString() + "%" else "—") +
                    "　速度 " + sizeText(speed) + "/s　剩余 " + running + " 个",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))

            if (DownloadStore.tasks.isEmpty()) {
                Text(
                    "还没有任务。填一个地址点「开始下载」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            DownloadStore.tasks.forEach { t ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t.name, style = MaterialTheme.typography.bodyMedium)
                            Text(statusText(t.status), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (t.total > 0) t.done.toFloat() / t.total else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            (if (t.total > 0) t.percent.toString() + "%" else sizeText(t.done)) +
                                " · " + sizeText(t.done) + (if (t.total > 0) " / " + sizeText(t.total) else "") +
                                " · " + sizeText(t.speed) + "/s · " + t.threads + " 线程" +
                                (if (t.error.isNotBlank()) " · " + t.error else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.status == DownloadStore.Status.RUNNING) {
                                TextButton(onClick = { DownloadStore.cancel(t.id) }) { Text("取消") }
                            }
                            if (t.status == DownloadStore.Status.DONE) {
                                TextButton(onClick = { openFile(ctx, t.target) }) { Text("打开") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun statusText(s: DownloadStore.Status): String = when (s) {
    DownloadStore.Status.RUNNING -> "下载中"
    DownloadStore.Status.DONE -> "已完成"
    DownloadStore.Status.FAILED -> "失败"
    DownloadStore.Status.CANCELLED -> "已取消"
}

private fun sizeText(n: Long): String {
    if (n <= 0) return "0 B"
    val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
    var v = n.toDouble()
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return if (i == 0) "${n} B" else String.format(Locale.ROOT, "%.2f %s", v, units[i])
}

private fun openFile(ctx: android.content.Context, path: String) {
    val f = File(path)
    if (!f.exists()) return
    val ext = f.extension.lowercase(Locale.ROOT)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(intent, "用其他应用打开")) }
}
