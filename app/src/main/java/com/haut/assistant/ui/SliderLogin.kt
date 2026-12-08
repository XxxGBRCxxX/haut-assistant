package com.haut.assistant.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 滑块验证码（闪动登录那一步）。
 *
 * ## 为什么要用户自己拖
 * 识别缺口位置要做归一化互相关（NCC）匹配。那套算法网页版里有完整的，
 * 但搬进手机端有两个代价：多一份图像算法要维护；而且**没有真账号就验证不了它算得准不准**。
 * 这一步本来就是人一眼能看出来的事 —— 让用户自己拖，省掉那套算法，
 * 也保证「拖到哪儿就是哪儿」，不会出现算法算偏了、用户以为是网络问题的情形。
 *
 * ## 坐标怎么换算
 * 界面上显示的是**缩放后**的图，服务器要的是**原图像素**上的 x。
 * 所以确认时按 `rawX = 拖动像素 ÷ 缩放比` 换算，见 [onSolved] 那一段。
 *
 * @param bgBase64 背景图（服务器给的 base64，可能带 data: 前缀）
 * @param pieceBase64 拼图块
 * @param pieceWidth 拼图块宽度（服务器给的，通常 58）
 * @param onCancel 取消
 * @param onSolved 确认时回调，参数是**原图像素**上的 x
 */
@Composable
fun SliderLogin(
    bgBase64: String,
    pieceBase64: String,
    pieceWidth: Int,
    onCancel: () -> Unit,
    onSolved: (rawX: Double) -> Unit
) {
    val bg: Bitmap? = remember(bgBase64) { decode(bgBase64) }
    val piece: Bitmap? = remember(pieceBase64) { decode(pieceBase64) }

    if (bg == null || piece == null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("验证码图解码失败（服务器可能换了图片格式）", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onCancel) { Text("关掉") }
            }
        }
        return
    }

    var boxWidth by remember { mutableStateOf(0) }
    var ratio by remember { mutableStateOf(0.0f) }
    val bgW = bg.width.toFloat()
    val bgH = bg.height.toFloat()

    Column(Modifier.fillMaxWidth()) {
        Text("拖动下面那条滑杆，把拼图块对到缺口上", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { boxWidth = it.width }
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Image(
                bitmap = bg.asImageBitmap(),
                contentDescription = "验证码背景",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth()
            )
            if (boxWidth > 0) {
                val shownW = boxWidth.toFloat()
                val scale = if (bgW > 0) shownW / bgW else 1f
                val pieceShownW = pieceWidth * scale
                val maxOffset = (shownW - pieceShownW).coerceAtLeast(0f)
                val x = (ratio * maxOffset).roundToInt()
                Image(
                    bitmap = piece.asImageBitmap(),
                    contentDescription = "拼图块",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .offset { IntOffset(x, 0) }
                        .width((pieceShownW.roundToInt()).coerceAtLeast(8).dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Slider(value = ratio, onValueChange = { ratio = it }, valueRange = 0f..1f)

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("取消") }
            Button(onClick = {
                if (boxWidth <= 0 || bgW <= 0) return@Button
                val shownW = boxWidth.toFloat()
                val scale = shownW / bgW
                val pieceShownW = pieceWidth * scale
                // 滑杆对的是「拼图块左边缘」；换算回原图像素
                val raw = ratio * (shownW - pieceShownW) / scale
                onSolved(raw.toDouble())
            }) { Text("确认") }
        }

        Text(
            text = "原图 " + bgW.roundToInt() + "×" + bgH.roundToInt() +
                "，确认时按缩放比换算成原图像素交给服务器。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** base64（可带 data: 前缀）→ Bitmap。解不出回 null，由调用方如实说。 */
private fun decode(b64: String): Bitmap? {
    val pure = if (b64.startsWith("data:")) b64.substringAfter(',') else b64
    return runCatching {
        val bytes = Base64.decode(pure, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}
