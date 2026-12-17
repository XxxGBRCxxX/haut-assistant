package com.haut.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.haut.assistant.express.SmsScanner
import com.haut.assistant.express.TakeoutOrder
import com.haut.assistant.express.TakeoutStore
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 外卖跟进：把短信里识别出的美团 / 饿了么 / 京东外卖配送状态列出来。
 * 只做本机短信识别与展示，不登录外卖账号，也不编造骑手位置。
 */
@Composable
fun TakeoutScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var orders by remember { mutableStateOf(TakeoutStore.load(ctx)) }
    var msg by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }

    fun scanNow() {
        if (scanning) return
        scanning = true
        msg = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { SmsScanner.scan(ctx) }
            orders = TakeoutStore.load(ctx)
            msg = if (r.error.isNotBlank()) r.error
            else "扫了 ${r.scanned} 条短信，识别到 ${r.matched} 条取件码 / 快递 / 外卖信息。"
            scanning = false
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) scanNow() else msg = "没给读取短信权限，无法扫描已有短信；仍可等新短信自动识别。"
    }

    GdPage(title = "外卖跟进", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(Modifier.height(4.dp))
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("三大平台配送短信", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "识别美团外卖、饿了么、京东外卖的预计送达时间、送达地点与骑手联系方式。" +
                            "只读本机短信，不上传原文；平台页面里的实时地图不在这里展示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
                                PackageManager.PERMISSION_GRANTED
                            if (ok) scanNow() else ask.launch(
                                arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
                            )
                        }, enabled = !scanning) { Text(if (scanning) "正在扫描…" else "扫描短信") }
                        OutlinedButton(onClick = { orders = TakeoutStore.load(ctx) }, enabled = !scanning) { Text("刷新") }
                    }
                    if (msg.isNotBlank()) {
                        Text(msg, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (orders.isEmpty()) {
                Text(
                    "还没有外卖记录。收到配送短信后会自动出现在这里；也可以点「扫描短信」补上以前的通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                orders.forEach { o ->
                    TakeoutCard(o, onOpen = { openRider(ctx, o.rider) }, onDelete = {
                        orders = TakeoutStore.remove(ctx, o.id)
                    })
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun TakeoutCard(o: TakeoutOrder, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(o.platform, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Text(o.status, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (o.place.isNotBlank()) Text("送到：" + o.place, style = MaterialTheme.typography.bodyMedium)
            if (o.rider.isNotBlank()) Text("骑手：" + o.rider, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(o.at)) + " 收到",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (o.rider.isNotBlank()) TextButton(onClick = onOpen) { Text("联系骑手 / 打开链接") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

private fun openRider(ctx: android.content.Context, rider: String) {
    val raw = rider.trim()
    val uri = when {
        raw.startsWith("http://") || raw.startsWith("https://") -> Uri.parse(raw)
        raw.startsWith("mt.cn/") || raw.contains(".cn/") || raw.contains(".com/") -> Uri.parse("https://" + raw)
        raw.matches(Regex("1[3-9]\\d{9}")) -> Uri.parse("tel:" + raw)
        else -> null
    } ?: return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}
