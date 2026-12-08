package com.haut.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Camera
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.haut.assistant.ai.QrYuv
import com.haut.assistant.ui.common.GdPage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * **相机扫码**（2026-12-02，D16 的相机半边）。
 *
 * 用系统旧版 `Camera` API（不引 CameraX）：预览回调给 NV21，直接把亮度平面喂给 zxing，
 * 不解码成 Bitmap，省一次大拷贝。识别到一条就停回调，避免一直耗电。
 *
 * 权限：`CAMERA`（清单里已有）。拒绝时如实说「去设置里给相机权限」，不假装在扫。
 *
 * 限制（写在这里，免得下一批误以为它能扫所有码）：固定用后置摄像头、不带闪光灯、
 * 不做对焦框与手电筒；旋转靠 zxing 本身对二维码的旋转不敏感。
 */
@Composable
fun QrScanScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    var result by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("把二维码放进取景框里") }
    val busy = remember { AtomicBoolean(false) }
    val pool = remember { Executors.newSingleThreadExecutor() }
    var camera by remember { mutableStateOf<Camera?>(null) }
    // 「再扫一个」用它把预览回调装回去（2026-12-02）
    var resume by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { camera?.setPreviewCallback(null); camera?.stopPreview(); camera?.release() }
            camera = null
            pool.shutdownNow()
        }
    }

    GdPage(title = "扫一扫", onBack = { vm.nav.back() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (!granted) {
                Text(
                    "还没给相机权限。\n去 系统设置 → 应用 → HAUT → 权限 → 相机 打开，再回来。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
                OutlinedButton(
                    onClick = { ask.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) { Text("再申请一次") }
                return@GdPage
            }
            Text(status, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(12.dp))
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(420.dp),
                factory = { c ->
                    SurfaceView(c).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) {
                                val cam = runCatching { Camera.open() }.getOrNull()
                                if (cam == null) {
                                    status = "打不开相机（可能被别的应用占着）"
                                    return
                                }
                                camera = cam
                                runCatching {
                                    val p = cam.parameters
                                    val size = p.supportedPreviewSizes
                                        .minByOrNull { kotlin.math.abs(it.width - 1280) } ?: p.previewSize
                                    p.setPreviewSize(size.width, size.height)
                                    p.setPreviewFormat(android.graphics.ImageFormat.NV21)
                                    cam.parameters = p
                                }
                                runCatching {
                                    cam.setPreviewDisplay(h)
                                    cam.startPreview()
                                }.onFailure {
                                    status = "预览起不来：" + (it.message ?: it.javaClass.simpleName)
                                }
                                val decodeCb = Camera.PreviewCallback { data, _ ->
                                    if (result != null || !busy.compareAndSet(false, true)) return@PreviewCallback
                                    val p = cam.parameters.previewSize
                                    pool.execute {
                                        val hit = runCatching { QrYuv.decode(data, p.width, p.height) }.getOrNull()
                                        if (hit != null) {
                                            result = hit.text
                                            status = "识别到 " + hit.format
                                            runCatching { cam.setPreviewCallback(null) }
                                        }
                                        busy.set(false)
                                    }
                                }
                                resume = { cam.setPreviewCallback(decodeCb) }
                                cam.setPreviewCallback(decodeCb)
                            }

                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = Unit

                            override fun surfaceDestroyed(h: SurfaceHolder) {
                                runCatching { camera?.setPreviewCallback(null); camera?.stopPreview() }
                            }
                        })
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            val r = result
            if (r == null) {
                Text("没有识别到就再对准一点（或者换一张更清楚的码）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp))
            } else {
                Text(r, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(r)) }) { Text("复制内容") }
                    OutlinedButton(onClick = {
                        result = null
                        status = "把二维码放进取景框里"
                        runCatching { resume?.invoke() }
                    }) { Text("再扫一个") }
                }
            }
        }
    }
}
