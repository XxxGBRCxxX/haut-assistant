package com.haut.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.haut.assistant.express.CarrierScanner
import com.haut.assistant.express.CarrierSms
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 运营商短信扫描：只读本机收件箱里的移动 / 联通 / 电信 / 广电服务短信。 */
@Composable
fun CarrierSmsScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<CarrierSms>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(0) }

    fun scanNow() {
        if (scanning) return
        scanning = true
        message = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { CarrierScanner.scan(ctx) }
            scanned = r.scanned
            items = r.items
            message = if (r.error.isNotBlank()) r.error
            else "扫了 ${r.scanned} 条短信，识别到 ${r.matched} 条运营商短信" +
                if (r.matched > r.items.size) "（展示最近 ${r.items.size} 条）" else "。"
            scanning = false
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) scanNow() else message = "没给读取短信权限，无法扫描运营商短信。"
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) scanNow()
    }

    GdBackPage(vm.nav, "运营商短信") { padding: PaddingValues ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GdInfoCard {
                Text("只读本机短信", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "识别中国移动 / 联通 / 电信 / 广电的话费余额、流量、套餐与提醒短信；原文只在本机解析，不上传。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
                            PackageManager.PERMISSION_GRANTED
                        if (ok) scanNow() else ask.launch(
                            arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                        )
                    },
                    enabled = !scanning,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (scanning) "正在扫描…" else "扫描运营商短信") }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (scanned > 0 && message.isBlank() && items.isEmpty()) {
                    Text("没有识别到运营商服务短信。", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (items.isNotEmpty()) {
                GdSection("识别结果（${items.size} 条）")
                items.forEach { item ->
                    GdInfoCard {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (item.detail.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                item.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (item.body.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                item.body,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.timeText().isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(item.timeText(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}
