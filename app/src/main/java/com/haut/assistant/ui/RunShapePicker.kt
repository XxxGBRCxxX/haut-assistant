package com.haut.assistant.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.run.RunPixelPath

/**
 * 自定义轨迹的三种输入：**手绘 / 文字 / 黑白图**。
 *
 * 三种都归一到同一份输出：`List<Pair<Float, Float>>`（归一化 0..1，左上为原点）。
 * 上层拿到点后调 [normalizedToLatLng] 映射到场地经纬度，再喂给
 * `RunTrack.buildShape(Shape.DRAW, …)` 即可。
 *
 * 为什么单独一个文件：不再往 1900 行的 `RunScreen.kt` 里塞控件（今天崩过四次）。
 * 这里的每个分支都是纯 UI + 纯函数，接进参数页只需要一行调用。
 *
 * @param onPoints 点列变化时回调（切模式、重画、清空都会触发）
 */
@Composable
fun RunShapePicker(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPoints: (List<Pair<Float, Float>>) -> Unit = {}
) {
    val ctx = LocalContext.current
    // 0 = 手绘, 1 = 文字, 2 = 黑白图
    var mode by remember { mutableStateOf(0) }
    var text by remember { mutableStateOf("") }
    var points by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var note by remember { mutableStateOf("") }

    fun emit(p: List<Pair<Float, Float>>) {
        points = p
        onPoints(p)
    }

    Column(modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("手绘", "文字", "黑白图").forEachIndexed { i, label ->
                if (i == mode) {
                    androidx.compose.material3.Button(
                        onClick = { mode = i },
                        enabled = enabled
                    ) { Text(label) }
                } else {
                    OutlinedButton(onClick = { mode = i }, enabled = enabled) { Text(label) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        // 模板库：点一下直接用现成图案（心形/五角星/笑脸/HAUT/日期…）
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            com.haut.assistant.run.RunPatterns.ALL.forEach { p ->
                OutlinedButton(
                    enabled = enabled,
                    onClick = {
                        val pts = p.build()
                        if (pts.isEmpty()) {
                            note = "这个模板没生成点，换一个"
                        } else {
                            note = "已用模板「" + p.name + "」：" + pts.size + " 个点"
                            emit(pts)
                        }
                    }
                ) { Text(p.name) }
            }
        }
        Spacer(Modifier.height(8.dp))

        when (mode) {
            // ── 手绘 ──
            0 -> RunDrawBoard(
                enabled = enabled,
                onPath = { p -> emit(p) }
            )

            // ── 文字 ──
            1 -> Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.take(6) },
                    label = { Text("要写的字（≤6 个，越多越糊）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = enabled && text.isNotBlank(),
                        onClick = {
                            val p = RunPixelPath.fromText(text)
                            if (p.isEmpty()) {
                                note = "这两个字没画出笔画，换一个试试"
                            } else {
                                note = "已生成 " + p.size + " 个点"
                                emit(p)
                            }
                        }
                    ) { Text("把文字变成轨迹") }
                    if (note.isNotBlank()) {
                        Text(
                            note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "文字会被画成黑字白底，再取笔画上的深色像素按行连成折线 —— " +
                        "轨迹就是那个字的形状，跑起来是一笔一笔来回描。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ── 黑白图 ──
            else -> Column {
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetContent()
                ) { uri: Uri? ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    // 大图先按 bounds 算 inSampleSize 再解：4000×3000 的相机照片原尺寸解出来是
                    // 48MB 位图，紧接着 RunPixelPath 还要一个同样大的 IntArray —— 直接 OOM。
                    // 轨迹只取形状，最长边 1600 足够（2026-10-27 审计 P0）。
                    val bmp = decodeSampled(ctx, uri, 1600)
                    if (bmp == null) {
                        note = "这张图打不开，换一张（PNG/JPG）"
                    } else {
                        val p = RunPixelPath.fromBitmap(bmp)
                        if (p.isEmpty()) {
                            note = "整张图都是白的（或太淡），换一张对比强的"
                        } else {
                            note = "已生成 " + p.size + " 个点（" + bmp.width + "×" + bmp.height + "）"
                            emit(p)
                        }
                    }
                }
                OutlinedButton(
                    enabled = enabled,
                    onClick = { picker.launch("image/*") }
                ) { Text("选一张黑白图") }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (note.isNotBlank()) note
                    else "深色像素会被当成要跑的地方：白底黑字、黑白剪影最合适；彩色图会先按灰度判。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (points.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "当前点列：" + points.size + " 个（归一化 0..1）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    enabled = enabled,
                    onClick = { note = ""; emit(emptyList()) }
                ) { Text("清空") }
            }
        }
    }
}

/**
 * 按最长边 [maxSide] 采样解码：先只读 bounds 拿尺寸，再算 `inSampleSize`（2 的幂）。
 *
 * 为什么要这么麻烦：`decodeStream` 一把梭会把 4000×3000 的照片解成 48MB 位图，
 * 后面 `RunPixelPath.fromBitmap` 还要再开一个 `IntArray(w*h)`（又是 48MB），
 * 选一张照片就崩。工程里 `ProfileDetailScreen` 早就是这么解的，这边当时漏了。
 *
 * 解不出来回 null，由调用方如实说「这张图打不开」。
 */
private fun decodeSampled(ctx: android.content.Context, uri: Uri, maxSide: Int): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, bounds)
        }
    }
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while (w / (sample * 2) >= maxSide || h / (sample * 2) >= maxSide) sample *= 2
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, opts)
        }
    }.getOrNull()
}
