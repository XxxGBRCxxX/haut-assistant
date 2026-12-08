package com.haut.assistant.ui.xxt

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.haut.assistant.xxt.QrImage
import com.haut.assistant.xxt.ScanLogic
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 相机实时扫码（2026-11-11 用户要求「实时视频流解码，不用拍照」）。
 *
 * ## 怎么工作
 * ```
 * CameraX Preview（画面） + ImageAnalysis（每帧）
 *      ↓ 按 ScanLogic.FRAME_INTERVAL_MS 节流（一秒四次）
 *      ↓ zxing 解这一帧
 *   命中（ScanLogic.isSignQr）→ 立刻停 → setResult → finish
 * ```
 *
 * **「扫到了停止」是硬要求**：命中时 [ScanLogic.shouldStop] 一律 true，
 * 这里会先 `analysis.clearAnalyzer()` 再 `finish()` —— 而不是继续解。
 *
 * ## 为什么不用拍照
 * 拍照要「对准→按快门→识别」，中间多两步；实时解码是「举起手机就完事」。
 * 而且照片存到相册还得用户自己删。
 */
class QrScanActivity : ComponentActivity() {

    companion object {
        /** 回传的二维码原文。 */
        const val EXTRA_TEXT = "qr_text"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ScanScreen(
                    onHit = { text ->
                        setResult(RESULT_OK, android.content.Intent().putExtra(EXTRA_TEXT, text))
                        finish()
                    },
                    onCancel = {
                        setResult(RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    @Composable
    private fun ScanScreen(onHit: (String) -> Unit, onCancel: () -> Unit) {
        val ctx = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current

        var granted by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            )
        }
        // 提示文字：初始那句、扫到之后的、以及「解了很久还没出来」的
        var hint by remember { mutableStateOf("对准二维码，解到就自动停") }
        val startedAt = remember { System.currentTimeMillis() }
        val stopped = remember { AtomicBoolean(false) }

        val askPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            granted = ok
            if (!ok) hint = ScanLogic.cameraDeniedText()
        }

        // 一进来就要相机权限（没有它什么都干不了）
        LaunchedEffect(Unit) {
            if (!granted) askPerm.launch(Manifest.permission.CAMERA)
        }

        // 每 2 秒刷一次「还没解出来」的提示（不改画面，只改文案）
        LaunchedEffect(granted) {
            if (!granted) return@LaunchedEffect
            while (!stopped.get()) {
                kotlinx.coroutines.delay(2000)
                if (stopped.get()) break
                hint = ScanLogic.idleText(System.currentTimeMillis() - startedAt)
            }
        }

        Surface(color = Color.Black) {
            Box(Modifier.fillMaxSize()) {
                if (granted) {
                    CameraPreview(
                        lifecycleOwner = lifecycle,
                        onDecoded = { text ->
                            // 命中就停：这里是唯一出口
                            if (stopped.compareAndSet(false, true)) {
                                val sign = ScanLogic.parse(text)
                                if (sign != null) {
                                    hint = ScanLogic.hitText(sign)
                                    onHit(text)
                                } else {
                                    // 认出来不是签到码：放行继续扫
                                    stopped.set(false)
                                }
                            }
                        }
                    )
                } else {
                    Text(
                        ScanLogic.cameraDeniedText(),
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }

                // 取景框（只是视觉参考，不做裁剪 —— 整帧都解，容错更高）
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(260.dp)
                        .border(3.dp, Color(0xFF66BB6A), RoundedCornerShape(16.dp))
                )

                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color(0x99000000))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(hint, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onCancel) { Text("取消", color = Color(0xFF90CAF9)) }
                }
            }
        }
    }

    /**
     * CameraX 预览 + 逐帧分析。
     *
     * 分析用的是 `STRATEGY_KEEP_ONLY_LATEST`：来不及解的帧直接丢，
     * 不排队 —— 排队会让画面越扫越滞后。
     */
    @Composable
    private fun CameraPreview(
        lifecycleOwner: androidx.lifecycle.LifecycleOwner,
        onDecoded: (String) -> Unit
    ) {
        val ctx = LocalContext.current
        val executor = remember { Executors.newSingleThreadExecutor() }
        var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

        DisposableEffect(Unit) {
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({ provider = future.get() }, ContextCompat.getMainExecutor(ctx))
            onDispose {
                runCatching { future.get().unbindAll() }
                executor.shutdown()
            }
        }

        AndroidView(
            factory = { c ->
                PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            },
            update = { view ->
                val p = provider ?: return@AndroidView
                p.unbindAll()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(view.surfaceProvider)
                }

                var lastAt = 0L
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(executor) { proxy: ImageProxy ->
                    try {
                        val now = System.currentTimeMillis()
                        if (!ScanLogic.shouldDecode(now, lastAt)) return@setAnalyzer
                        lastAt = now

                        val text = ImageProxyQr.decode(proxy) ?: return@setAnalyzer
                        if (ScanLogic.isSignQr(text)) {
                            // 先停分析，再把结果抛回主线程 —— 顺序不能反，
                            // 否则下一帧可能又进来一次
                            analysis.clearAnalyzer()
                            view.post { onDecoded(text) }
                        }
                    } catch (t: Throwable) {
                        // 单帧解失败就当没解到，不打断预览
                    } finally {
                        proxy.close()
                    }
                }

                runCatching {
                    p.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                }
            }
        )
    }
}

/**
 * `ImageProxy` → zxing。
 *
 * 单独一层是因为这里要处理**三种图像格式**（YUV_420_888 最常见、JPEG、RGBA），
 * 而它们转位图的方式完全不同。转不出来就回 null（这一帧放过），不抛。
 */
internal object ImageProxyQr {

    /** 解这一帧；解不出回 null。 */
    fun decode(proxy: ImageProxy): String? = try {
        val bmp = when (proxy.format) {
            android.graphics.PixelFormat.RGBA_8888, android.graphics.PixelFormat.RGB_565 ->
                rgbaToBitmap(proxy)
            else -> yuvToBitmap(proxy)
        }
        if (bmp == null) null else QrImage.decode(bmp)
    } catch (t: Throwable) {
        null
    }

    /** YUV_420_888：用 Y 平面做亮度图就够 zxing 用了（它是灰度解码器）。 */
    private fun yuvToBitmap(proxy: ImageProxy): android.graphics.Bitmap? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buf = plane.buffer
        val w = proxy.width
        val h = proxy.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = IntArray(w * h)
        for (y in 0 until h) {
            var idx = y * rowStride
            for (x in 0 until w) {
                if (idx >= buf.limit()) break
                val v = buf.get(idx).toInt() and 0xFF
                out[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                idx += pixelStride.coerceAtLeast(1)
            }
        }
        return android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            .also { it.setPixels(out, 0, w, 0, 0, w, h) }
    }

    private fun rgbaToBitmap(proxy: ImageProxy): android.graphics.Bitmap? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val w = proxy.width
        val h = proxy.height
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        bmp.copyPixelsFromBuffer(plane.buffer)
        return bmp
    }
}
