package com.haut.assistant.ui

import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.FileOpsEx
import com.haut.assistant.ai.OfficeCore
import com.haut.assistant.ui.common.GdPage
import java.io.File

/**
 * **工作区内建预览**（2026-12-01 用户要求）。
 *
 * 支持四类（按扩展名判定，判据在 `FileOpsEx.previewOf`，纯逻辑已单测）：
 * - 图片：直接解码（超过 12 MB 不解，提示"太大"）
 * - 文本：读前 2 MB 显示
 * - PDF：`PdfRenderer` 渲染**第一页**（只说第一页，不装"整份可翻"）
 * - Office：`OfficeCore.readText` 取文字（本来就是纯文字）
 *
 * **不做的**：视频/音频播放（要走 MediaPlayer + 控制条，成本不成比例）、
 * 复杂 Office 排版还原（我们的 Office 能力本来就是纯文字）。
 */
@Composable
fun FilePreviewScreen(vm: RootViewModel, path: String) {
    val ctx = LocalContext.current
    val f = File(path)
    val kind = FileOpsEx.previewOf(f.extension)
    val limit = FileOpsEx.previewLimitBytes(kind)

    GdPage(title = f.name, onBack = { vm.nav.back() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (!f.isFile) {
                Text("文件不在了：" + path, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp))
                return@GdPage
            }
            Text(
                f.absolutePath + "　" + (f.length() / 1024) + " KB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            if (f.length() > limit) {
                Text(
                    "这个文件 " + (f.length() / 1048576) + " MB，超过预览上限 " + (limit / 1048576) + " MB。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
                return@GdPage
            }
            when (kind) {
                FileOpsEx.Preview.IMAGE -> {
                    val bmp = produceState<android.graphics.Bitmap?>(initialValue = null, path) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                        }
                    }.value
                    if (bmp == null) Text("这张图打不开（可能已损坏）", Modifier.padding(16.dp))
                    else Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = f.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(8.dp)
                    )
                }
                FileOpsEx.Preview.PDF -> {
                    val bmp = produceState<android.graphics.Bitmap?>(initialValue = null, path) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                    PdfRenderer(pfd).use { pdf ->
                                        if (pdf.pageCount <= 0) null else pdf.openPage(0).use { page ->
                                            val b = android.graphics.Bitmap.createBitmap(
                                                page.width, page.height, android.graphics.Bitmap.Config.ARGB_8888
                                            )
                                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                            b
                                        }
                                    }
                                }
                            }.getOrNull()
                        }
                    }.value
                    if (bmp == null) Text("PDF 渲染失败（可能加密或损坏）", Modifier.padding(16.dp))
                    else Column(Modifier.weight(1f)) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = f.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(8.dp)
                        )
                        Text("只渲染第一页（这一版不做翻页）", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp))
                    }
                }
                FileOpsEx.Preview.OFFICE -> {
                    val text = produceState(initialValue = "", path) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            OfficeCore.readText(f).take(20_000)
                        }
                    }.value
                    if (text.isBlank()) Text("没取出文字（空文件或不是真的 Office 文件）", Modifier.padding(16.dp))
                    else Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)
                    ) {
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        Text("（只显示文字；样式、图片、表格线都看不到）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FileOpsEx.Preview.TEXT -> {
                    val text = produceState(initialValue = "", path) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { f.readText() }.getOrDefault("").take(20_000)
                        }
                    }.value
                    Box(
                        Modifier.weight(1f).fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                            Text(
                                text.ifBlank { "（空文件）" },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                        }
                    }
                }
                else -> Text(
                    "这种文件不预览（" + f.extension + "）。视频/音频这一版不做内置播放。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}
