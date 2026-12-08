package com.haut.assistant.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.export.ExportWriter
import com.haut.assistant.files.ArchiveTool
import com.haut.assistant.files.DocxText
import com.haut.assistant.files.FileSink
import com.haut.assistant.files.TextPdf
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **文件小工具**（2026-11-30 用户要求：压缩解压、Word→PDF、一键分享/保存）。
 *
 * ## 三件能做的
 * 1. **压缩**：选几个文件 → 打成一个 zip → 存到「下载」+ 可分享；
 * 2. **解压**：选一个 zip → 解到「下载/包名/」→ 报告解出几个、跳过几个；
 * 3. **Word → PDF**：选一个 .docx → 抽文字 → 生成 A4 文本 PDF → 存 + 可分享。
 *
 * ## 一件说清不做的
 * **PDF → Word**：PDF 里没有段落结构，要还原得引几 MB 解析库，结果通常是一堆断行。
 * 界面上直说，并建议用电脑上的 Word / WPS。
 *
 * ## 安全
 * 解压走 [ArchiveTool.unzip]：条目名里的 `../` 会被剥掉（zip slip），总量超过 200 MB 停下。
 */
@Composable
fun FileToolsScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var lastFile by remember { mutableStateOf<java.io.File?>(null) }
    var lastMime by remember { mutableStateOf("application/octet-stream") }

    fun readBytes(uri: Uri): ByteArray? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }.getOrNull()

    fun nameOf(uri: Uri, fallback: String): String {
        val n = runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i) else null
            }
        }.getOrNull()
        return n?.takeIf { it.isNotBlank() } ?: fallback
    }

    /** 压缩：可选多个文件。 */
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        busy = true
        note = "正在压缩 " + uris.size + " 个文件…"
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                val files = ArrayList<Pair<String, ByteArray>>()
                for ((i, u) in uris.withIndex()) {
                    val b = readBytes(u) ?: continue
                    files.add(nameOf(u, "file" + (i + 1)) to b)
                }
                if (files.isEmpty()) null else {
                    val zip = ArchiveTool.zip(files)
                    val name = "压缩包-" + System.currentTimeMillis() / 1000 + ".zip"
                    Triple(zip, name, files.size)
                }
            }
            if (out == null) {
                note = "这些文件都读不出来（可能没给读权限）"
            } else {
                val (bytes, name, count) = out
                val path = withContext(Dispatchers.IO) { FileSink.writeBytes(ctx, name, "application/zip", bytes) }
                lastFile = withContext(Dispatchers.IO) { FileSink.toCache(ctx, name, bytes) }
                lastMime = "application/zip"
                note = if (path == null) "写不进下载目录" else
                    "已把 " + count + " 个文件压成 " + ArchiveTool.sizeText(bytes.size.toLong()) +
                        " 的 zip，存到 " + path
            }
            busy = false
        }
    }

    /** 解压：选一个 zip。 */
    val unzipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        note = "正在解压…"
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readBytes(uri) }
            if (bytes == null) {
                note = "这个文件读不出来"
                busy = false
                return@launch
            }
            val r = withContext(Dispatchers.IO) { ArchiveTool.unzip(bytes) }
            if (!r.ok) {
                note = r.why
                busy = false
                return@launch
            }
            val folderName = nameOf(uri, "解压结果.zip").substringBeforeLast('.').ifBlank { "解压结果" }
            val wrote = withContext(Dispatchers.IO) { FileSink.writeTree(ctx, folderName, r.entries) }
            note = "解出 " + r.entries.count { !it.isDirectory } + " 个文件（写入 " + wrote + " 个）到「下载/" +
                folderName + "/」" + if (r.skipped > 0) "，跳过 " + r.skipped + " 个不安全或空的条目" else ""
            busy = false
        }
    }

    /** Word → PDF。 */
    val docxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        note = "正在读 Word 并生成 PDF…"
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readBytes(uri) }
            if (bytes == null) {
                note = "这个文件读不出来"
                busy = false
                return@launch
            }
            val doc = withContext(Dispatchers.IO) { DocxText.read(bytes) }
            if (!doc.ok) {
                note = doc.why
                busy = false
                return@launch
            }
            val pdf = withContext(Dispatchers.IO) { TextPdf.build(doc.title, doc.paragraphs) }
            val name = nameOf(uri, "文档.docx").substringBeforeLast('.') + ".pdf"
            val path = withContext(Dispatchers.IO) { FileSink.writeBytes(ctx, name, "application/pdf", pdf) }
            lastFile = withContext(Dispatchers.IO) { FileSink.toCache(ctx, name, pdf) }
            lastMime = "application/pdf"
            note = "已生成 " + doc.paragraphs.size + " 段文字的 PDF（" +
                ArchiveTool.sizeText(pdf.size.toLong()) + "），存到 " + (path ?: "（写不进下载目录）")
            busy = false
        }
    }

    GdBackPage(nav = vm.nav, title = "文件小工具") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))

            GdSection("压缩")
            OutlinedButton(
                onClick = { zipPicker.launch(arrayOf("*/*")) },
                enabled = !busy
            ) { Text("选几个文件压成一个 zip") }

            Spacer(Modifier.height(10.dp))
            GdSection("解压")
            OutlinedButton(
                onClick = { unzipPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                enabled = !busy
            ) { Text("选一个 zip 解压到下载目录") }

            Spacer(Modifier.height(10.dp))
            GdSection("Word → PDF")
            OutlinedButton(
                onClick = { docxPicker.launch(arrayOf(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/octet-stream", "*/*"
                )) },
                enabled = !busy
            ) { Text("选一个 .docx 生成 PDF") }
            Spacer(Modifier.height(6.dp))
            Text(DocxText.LIMIT_NOTE, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (note.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(note, style = MaterialTheme.typography.bodyMedium)
            }

            val f = lastFile
            if (f != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        val i = ExportWriter.shareIntent(ctx, f, lastMime)
                        if (i == null) note = "分享不出去（文件不在可分享目录里）"
                        else runCatching { ctx.startActivity(i) }
                            .onFailure { note = "没能叫起分享面板" }
                    }) { Text("分享这个文件") }
                }
                Spacer(Modifier.height(4.dp))
                Text(f.name, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "压缩/解压只处理 zip；解压时条目名里的「../」会被剥掉（防写到应用自己的数据目录里），" +
                    "解压后总量超过 200 MB 会停下并说明。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
