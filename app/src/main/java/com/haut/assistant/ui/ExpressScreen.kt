package com.haut.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.express.ExpressCore
import com.haut.assistant.express.ExpressGateway
import com.haut.assistant.express.ExpressHistory
import com.haut.assistant.express.ExpressShipment
import com.haut.assistant.express.ExpressStore
import com.haut.assistant.express.PickupCode
import com.haut.assistant.express.PickupCore
import com.haut.assistant.express.PickupStore
import com.haut.assistant.express.SmsScanner
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.PageScrollHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 快递查询（免 key 单号查询 + 官方手机号入口）与取件 / 出库码。
 *
 * 查询结果同时写入本地历史和消息中心；轨迹签名变了才发系统通知。
 * 取件 / 出库码只存在本机，可一键打开全屏大字，方便驿站或柜机扫描。
 */
@Composable
fun ExpressScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("auto") }
    var busy by remember { mutableStateOf(false) }
    var shipment by remember { mutableStateOf<ExpressShipment?>(null) }
    var problem by remember { mutableStateOf("") }
    var phoneHint by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(ExpressStore.load(ctx)) }
    var pickups by remember { mutableStateOf(PickupStore.load(ctx)) }
    var showAddPickup by remember { mutableStateOf(false) }
    var pickupProvider by remember { mutableStateOf("") }
    var pickupCode by remember { mutableStateOf("") }
    var pickupPlace by remember { mutableStateOf("") }
    var pickupNote by remember { mutableStateOf("") }
    var pickupProblem by remember { mutableStateOf("") }
    var bigPickup by remember { mutableStateOf<PickupCode?>(null) }
    var smsMsg by remember { mutableStateOf("") }
    var scanningSms by remember { mutableStateOf(false) }

    fun scanSms() {
        if (scanningSms) return
        scanningSms = true
        smsMsg = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { SmsScanner.scan(ctx) }
            pickups = PickupStore.load(ctx)
            history = ExpressStore.load(ctx)
            smsMsg = if (r.error.isNotBlank()) r.error
            else "扫了 ${r.scanned} 条短信，识别到 ${r.matched} 条取件码 / 快递 / 外卖信息。"
            scanningSms = false
        }
    }

    val smsAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) scanSms() else smsMsg = "没给读取短信权限，无法扫描已有短信；新短信仍会在收到时自动识别。"
    }

    fun run(raw: String) {
        if (busy) return
        val q = raw.trim()
        if (q.isEmpty()) {
            problem = "先填快递单号或手机号"
            phoneHint = false
            return
        }
        busy = true
        shipment = null
        problem = ""
        phoneHint = false
        scope.launch {
            val r = withContext(Dispatchers.IO) { ExpressGateway.lookup(ctx, q, company) }
            when (r) {
                is NetResult.Ok -> shipment = r.data
                else -> {
                    problem = r.message("这次没查到")
                    phoneHint = ExpressCore.isPhone(q)
                }
            }
            history = ExpressStore.load(ctx)
            busy = false
        }
    }

    fun savePickup() {
        val msg = PickupCore.problem(pickupProvider, pickupCode)
        if (msg.isNotBlank()) {
            pickupProblem = msg
            return
        }
        val now = System.currentTimeMillis()
        val item = PickupCore.create(
            pickupProvider, pickupCode, pickupPlace, pickupNote, now,
            PickupCore.nextId(pickups, now)
        )
        pickups = PickupStore.add(ctx, item)
        pickupCode = ""
        pickupPlace = ""
        pickupNote = ""
        pickupProblem = ""
        showAddPickup = false
    }

    GdBackPage(vm.nav, "快递查询") { padding: PaddingValues ->
        PageScrollHost("快递查询") {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("查快递", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "填单号免 key 直接查；填 11 位手机号会跳到官方页做短信验证。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it.take(40) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("快递单号 / 手机号") }
                        )
                        Text("快递公司", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = company == "auto",
                                onClick = { company = "auto" },
                                label = { Text("自动识别") }
                            )
                            ExpressCore.COMPANIES.take(8).forEach { c ->
                                FilterChip(
                                    selected = company == c.code,
                                    onClick = { company = c.code },
                                    label = { Text(c.name) }
                                )
                            }
                        }
                        Button(
                            onClick = { run(input) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (busy) "正在查…" else "查询轨迹")
                        }
                    }
                }

                if (problem.isNotBlank()) {
                    GdSection("没查到")
                    Text(problem, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { run(input) }, enabled = !busy) { Text("再试一次") }
                        if (phoneHint) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ExpressGateway.PHONE_OFFICIAL)))
                                }
                            }) { Text("打开官方查件") }
                        }
                    }
                }

                shipment?.let { s -> ExpressResult(s) }

                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("从短信识别", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "自动读取短信里的取件码、出库码、快递单号与外卖配送状态，只存本机。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = {
                            val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
                                PackageManager.PERMISSION_GRANTED
                            if (ok) scanSms() else smsAsk.launch(
                                arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
                            )
                        }, enabled = !scanningSms) { Text(if (scanningSms) "正在扫描…" else "扫描短信") }
                        if (smsMsg.isNotBlank()) {
                            Text(smsMsg, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "取件 / 出库码",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        showAddPickup = !showAddPickup
                        pickupProblem = ""
                    }) { Text(if (showAddPickup) "收起" else "添加") }
                }
                Text(
                    "各驿站、快递柜和快递公司的码都能记；只存本机，点卡片一键打开全屏大字。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showAddPickup) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("驿站 / 快递公司", style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PickupCore.PROVIDERS.forEach { name ->
                                    FilterChip(
                                        selected = pickupProvider == name,
                                        onClick = { pickupProvider = name },
                                        label = { Text(name) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = pickupProvider,
                                onValueChange = { pickupProvider = it.take(PickupCore.PLACE_MAX) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("也可以直接填，例如 5 号楼菜鸟驿站") }
                            )
                            OutlinedTextField(
                                value = pickupCode,
                                onValueChange = { pickupCode = it.take(PickupCore.CODE_MAX) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("取件码 / 出库码，例如 3-2-1004") }
                            )
                            OutlinedTextField(
                                value = pickupPlace,
                                onValueChange = { pickupPlace = it.take(PickupCore.PLACE_MAX) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("位置（选填）") }
                            )
                            OutlinedTextField(
                                value = pickupNote,
                                onValueChange = { pickupNote = it.take(80) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("备注（选填，例如 大件 / 生鲜）") }
                            )
                            if (pickupProblem.isNotBlank()) {
                                Text(pickupProblem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showAddPickup = false }, modifier = Modifier.weight(1f)) { Text("取消") }
                                Button(onClick = { savePickup() }, modifier = Modifier.weight(1f)) { Text("保存") }
                            }
                        }
                    }
                }
                if (pickups.isEmpty()) {
                    Text("还没有取件码。点上面的「添加」记一个，到驿站直接点开大字。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    pickups.forEach { p ->
                        PickupCard(
                            p = p,
                            onOpen = { bigPickup = p },
                            onDelete = { pickups = PickupStore.remove(ctx, p.id) }
                        )
                    }
                }

                if (history.isNotEmpty()) {
                    GdSection("最近查过")
                    history.forEach { h ->
                        HistoryRow(h,
                            onOpen = {
                                input = h.number
                                company = h.com
                                run(h.number)
                            },
                            onDelete = {
                                ExpressStore.remove(ctx, h.number)
                                history = ExpressStore.load(ctx)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    bigPickup?.let { p -> PickupBigDialog(p = p, onDismiss = { bigPickup = null }) }
}

@Composable
private fun PickupCard(p: PickupCode, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.provider, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onOpen) { Text("大图") }
            }
            Text(
                p.code,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            if (p.location.isNotBlank()) {
                Text(p.location, style = MaterialTheme.typography.bodyMedium)
            }
            if (p.note.isNotBlank()) {
                Text(p.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(timeText(p.at), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun PickupBigDialog(p: PickupCode, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().clickable(onClick = onDismiss),
            color = MaterialTheme.colorScheme.surface
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val oneLine = p.code.length <= 12
                val fitChars = if (oneLine) p.code.length.coerceAtLeast(1).toFloat() else 10f
                val fit = (maxWidth.value - 48f) / (fitChars * 0.64f)
                val size = fit.coerceIn(28f, 120f).sp
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                Text(p.provider, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(28.dp))
                Text(
                    p.code,
                    fontSize = size,
                    lineHeight = (size.value * 1.15f).sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = if (oneLine) 1 else 3
                )
                Spacer(Modifier.height(28.dp))
                if (p.location.isNotBlank()) {
                    Text(p.location, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                }
                if (p.note.isNotBlank()) {
                    Text(p.note, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(36.dp))
                Text("轻触任意位置关闭", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ExpressResult(s: ExpressShipment) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.comName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(s.stateText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Text(s.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            s.latest?.let {
                Spacer(Modifier.height(2.dp))
                Text("最新进展", style = MaterialTheme.typography.labelMedium)
                Text(it.detail, style = MaterialTheme.typography.bodyMedium)
                if (it.time.isNotBlank()) {
                    Text(it.time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    GdSection("全部轨迹")
    s.traces.forEachIndexed { i, t ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text("●", color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                style = MaterialTheme.typography.bodySmall)
            Column(Modifier.padding(start = 8.dp)) {
                Text(t.detail, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (i == 0) FontWeight.Medium else FontWeight.Normal)
                if (t.time.isNotBlank()) {
                    Text(t.time, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (i < s.traces.size - 1) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
}

@Composable
private fun HistoryRow(h: ExpressHistory, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("${h.comName} ${h.number}", style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${h.state} · ${timeText(h.at)}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onDelete) { Text("删除") }
    }
}

private fun timeText(at: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at))
