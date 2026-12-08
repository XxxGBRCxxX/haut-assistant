package com.haut.assistant.ui.xxt

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.haut.assistant.xxt.ScanLogic
import com.haut.assistant.xxt.ScreenScanService

/**
 * 「读屏幕上的二维码」的授权引导页（2026-11-11）。
 *
 * ## 为什么需要一个页面而不是直接起服务
 * `MediaProjection` 的授权**只能从一个 Activity 发起**（`createScreenCaptureIntent()` 必须在
 * 前台 Activity 里 `startActivityForResult`）。所以流程是：
 * ```
 * 本页（检查悬浮窗权限） → 系统投屏授权弹窗 → ScreenScanService 起来开始读
 * ```
 *
 * ## 三件必须让用户知道的事
 * 1. **投屏授权每次都要重给**（Android 14 起系统不让长期持有）；
 * 2. **悬浮窗权限**要单独开（没有它也能扫，只是看不到那个小窗、只能靠通知）；
 * 3. 读到的内容**只留在本机**（写进偏好，签到页回来就能用）。
 */
class QrScreenScanActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    GuideScreen(
                        onGrantOverlay = { askOverlay() },
                        onStart = { askProjection() },
                        onClose = { finish() }
                    )
                }
            }
        }
    }

    /** 悬浮窗权限（可选，但强烈建议）。 */
    private fun askOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + packageName)
                    )
                )
            }
        }
    }

    /** 投屏授权 → 拿到结果就起服务。 */
    private fun askProjection() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return
        runCatching {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION)
        }
    }

    @Deprecated("Activity 级 onActivityResult 在这里最省事：只有一个返回点")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PROJECTION) return
        if (resultCode == RESULT_OK && data != null) {
            ScreenScanService.start(this, resultCode, data)
            finish()
        }
    }

    companion object {
        private const val REQ_PROJECTION = 8101
    }

    @Composable
    private fun GuideScreen(
        onGrantOverlay: () -> Unit,
        onStart: () -> Unit,
        onClose: () -> Unit
    ) {
        val ctx = LocalContext.current
        var overlayOk by remember {
            mutableStateOf(
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("读屏幕上的二维码", style = MaterialTheme.typography.headlineSmall)
            Text(
                "老师把签到码放在投屏上时，不用拍照：让这个读码窗在屏幕上跑着，" +
                    "它自己从画面里把二维码解出来，解到就停。",
                style = MaterialTheme.typography.bodyMedium
            )

            Card {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("① 悬浮窗权限（建议开）", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (overlayOk) "已允许。扫的时候屏幕上方会挂一个小窗告诉你进度。"
                        else ScanLogic.overlayDeniedText() + " 没有它也能扫，只是看不到那个小窗。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!overlayOk) {
                        OutlinedButton(onClick = onGrantOverlay) { Text("去开悬浮窗权限") }
                    }
                }
            }

            Card {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("② 屏幕读取授权", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "点下面那颗按钮，系统会问一次「是否允许捕获屏幕」。这是抓屏读码的唯一合法路径，" +
                            "而且系统每次都要重问一次 —— 这是 Android 的规矩。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "读到的东西只留在本机：扫到之后回到签到页，二维码内容已经填好了。",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Text("开始读屏幕（要授权）")
            }
            OutlinedButton(
                onClick = { ScreenScanService.stop(ctx); onClose() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("停止并关闭") }
            Text(
                "小提示：这条码跟活动绑定，活动结束就作废；扫到就回签到页点「签到」最稳。",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
