package com.haut.assistant.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AiText

/**
 * **对话里的附件卡片**（2026-12-03）。
 *
 * 用户要求两件事：
 * 1. 图片附件要**自动出预览**（挂在发出去的那条消息旁边，历史里也还在）；
 * 2. 文件卡片由 AI 决定（`card.show` 工具），不再靠正文里出现路径就猜。
 *
 * 这里只负责"把一串路径画成卡片"，谁给的不重要：
 * - 本机图片副本（`filesDir/ai_img/...`）→ 缩略图；
 * - `content://` → 直接解码；
 * - 其它文件 → 扩展名角标 + 名字 + 大小。
 *
 * 点图片打开大图（由调用方给 [onOpenImage]）；点普通文件交给系统的文件预览页。
 */
@Composable
fun ChatFiles(
    files: List<String>,
    onOpenImage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (files.isEmpty()) return
    val ctx = LocalContext.current
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (f in files.take(6)) {
            val img = AiText.looksLikeImageName(f)
            val thumb = if (img) remember(f) { smallBitmap(ctx, f, 320) } else null
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.width(132.dp).clickable {
                    if (img) onOpenImage(f)
                    else {
                        val p = Files.resolve(ctx, f)
                        if (java.io.File(p).isFile) AppNav.requestPreview(p)
                    }
                }
            ) {
                Column {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb,
                            contentDescription = f.substringAfterLast('/'),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(92.dp)
                                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        )
                    } else {
                        // 非图片（或解不出来）：给一个文件角标，而不是一块空白
                        Box(
                            Modifier.fillMaxWidth().height(56.dp)
                                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                f.substringAfterLast('.', "文件").uppercase().take(4),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Text(
                            f.substringAfterLast('/'),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            sizeText(f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (files.size > 6) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    "+" + (files.size - 6),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 只给本机文件/uri 解一张小图（带 inSampleSize，别把 4K 原图整个读进内存）。 */
private fun smallBitmap(
    ctx: android.content.Context,
    path: String,
    maxPx: Int
): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (path.startsWith("content://")) {
        ctx.contentResolver.openInputStream(Uri.parse(path))?.use { BitmapFactory.decodeStream(it, null, opts) }
    } else {
        BitmapFactory.decodeFile(path, opts)
    }
    var sample = 1
    while (opts.outWidth / sample > maxPx || opts.outHeight / sample > maxPx) sample *= 2
    val real = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = if (path.startsWith("content://")) {
        ctx.contentResolver.openInputStream(Uri.parse(path))?.use { BitmapFactory.decodeStream(it, null, real) }
    } else {
        BitmapFactory.decodeFile(path, real)
    }
    bmp?.asImageBitmap()
}.getOrNull()

/** `12.3 KB` / `1.2 MB`；读不到就空串（不编数字）。 */
private fun sizeText(path: String): String {
    if (path.startsWith("content://")) return ""
    val len = runCatching { java.io.File(path).length() }.getOrDefault(0L)
    if (len <= 0L) return ""
    return if (len < 1024) len.toString() + " B"
    else if (len < 1024 * 1024) (len / 1024).toString() + " KB"
    else String.format(java.util.Locale.ROOT, "%.1f MB", len / 1048576.0)
}
