package com.haut.assistant.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.express.ExpressCore
import com.haut.assistant.express.ExpressGateway
import com.haut.assistant.express.ExpressHistory
import com.haut.assistant.express.ExpressShipment
import com.haut.assistant.express.ExpressProtocol
import com.haut.assistant.express.ExpressStore
import com.haut.assistant.express.PickupCode
import com.haut.assistant.express.PickupCore
import com.haut.assistant.express.PickupStore
import com.haut.assistant.express.SmsScanner
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.PageScrollHost
import com.haut.assistant.ui.theme.GdLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 快递查询（单号查询 + 短信扫描 + 快递100 Key 设置）与查过的历史。
 *
 * 查询结果同时写入本地历史和消息中心；轨迹签名变了才发系统通知。
 * 取件码已从本页移除，菜鸟身份码仍由独立页面负责；不启用任何猜单号的假接口。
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
    var history by remember { mutableStateOf(ExpressStore.load(ctx)) }
    var smsMsg by remember { mutableStateOf("") }
    var smsHits by remember { mutableStateOf<List<SmsScanner.Hit>>(emptyList()) }
    var scanningSms by remember { mutableStateOf(false) }
    var keyCustomer by remember { mutableStateOf(Prefs.express100Customer(ctx)) }
    var keyValue by remember { mutableStateOf(Prefs.express100Key(ctx)) }
    var keyEdit by remember { mutableStateOf(false) }
    var keyMsg by remember { mutableStateOf("") }

    fun scanSms() {
        if (scanningSms) return
        scanningSms = true
        smsMsg = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { SmsScanner.scan(ctx, mode = SmsScanner.Mode.EXPRESS) }
            history = ExpressStore.load(ctx)
            smsHits = r.hits
            smsMsg = if (r.error.isNotBlank()) r.error
            else "扫了 ${r.scanned} 条短信，识别到 ${r.matched} 条快递 / 取件码信息。"
            scanningSms = false
        }
    }

    val smsAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) scanSms() else smsMsg = "没给读取短信权限，无法扫描已有短信；新短信仍会在收到时自动识别。"
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) scanSms()
    }

    fun run(raw: String) {
        if (busy) return
        val q = raw.trim()
        if (q.isEmpty()) {
            problem = "先填快递单号"
            return
        }
        busy = true
        shipment = null
        problem = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { ExpressGateway.lookup(ctx, q, company) }
            when (r) {
                is NetResult.Ok -> shipment = r.data
                else -> problem = r.message("这次没查到")
            }
            history = ExpressStore.load(ctx)
            busy = false
        }
    }

    GdBackPage(vm.nav, "快递查询") { padding: PaddingValues ->
        PageScrollHost("快递查询") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExpressQueryCard(
                    input = input,
                    onInput = { input = it.take(40) },
                    company = company,
                    onCompany = { company = it },
                    busy = busy,
                    onRun = { run(input) }
                )

                Express100KeyCard(
                    customer = keyCustomer,
                    key = keyValue,
                    editing = keyEdit,
                    message = keyMsg,
                    onCustomer = { keyCustomer = it.take(64) },
                    onKey = { keyValue = it.take(128) },
                    onToggle = { keyEdit = !keyEdit; keyMsg = "" },
                    onApply = { runCatching { OfficialWebActivity.open(ctx, "快递100 开放平台", ExpressProtocol.REGISTER_URL) } },
                    onSave = {
                        if (keyCustomer.isBlank() || keyValue.isBlank()) {
                            keyMsg = "customer（授权码）和 key 都要填写"
                        } else {
                            Prefs.setExpress100Key(ctx, keyCustomer, keyValue)
                            keyMsg = "已保存，将使用快递100 签名查询"
                            keyEdit = false
                        }
                    },
                    onClear = {
                        Prefs.clearExpress100Key(ctx)
                        keyCustomer = ""
                        keyValue = ""
                        keyMsg = "已清除，将使用免 key 公开查询"
                    }
                )

                if (problem.isNotBlank()) {
                    ExpressProblemCard(
                        problem = problem,
                        busy = busy,
                        onRetry = { run(input) }
                    )
                }

                shipment?.let { s -> ExpressResult(s) }

                SmsScanCard(
                    scanning = scanningSms,
                    message = smsMsg,
                    onScan = {
                        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
                            PackageManager.PERMISSION_GRANTED
                        if (ok) scanSms() else smsAsk.launch(
                            arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
                        )
                    }
                )

                if (smsHits.isNotEmpty()) {
                    GdSection("识别到的短信（${smsHits.size} 条）")
                    smsHits.forEach { hit -> ExpressSmsHitCard(hit) }
                }

                if (history.isNotEmpty()) {
                    GdSection("最近查过")
                    history.forEach { h ->
                        HistoryRow(
                            h = h,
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
}

@Composable
private fun ExpressIconTile(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.12f),
        modifier = Modifier.size(42.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun ExpressQueryCard(
    input: String,
    onInput: (String) -> Unit,
    company: String,
    onCompany: (String) -> Unit,
    busy: Boolean,
    onRun: () -> Unit
) {
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.LocalShipping)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("查快递", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "填了 Key 走签名查询；手机号请用下方短信扫描。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(GdLook.RadiusSmall),
            label = { Text("快递单号") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (input.isNotEmpty() && !busy) {
                    TextButton(onClick = { onInput("") }) { Text("清空") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!busy) onRun() })
        )
        Spacer(Modifier.height(10.dp))
        Text("快递公司", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ExpressCompanyChip("自动识别", company == "auto") { onCompany("auto") }
            ExpressCore.COMPANIES.take(8).forEach { c ->
                ExpressCompanyChip(c.name, company == c.code) { onCompany(c.code) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRun,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(GdLook.RadiusSection)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("正在查…")
            } else {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("查询轨迹")
            }
        }
    }
}

@Composable
private fun ExpressCompanyChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) }
    )
}

@Composable
private fun Express100KeyCard(
    customer: String,
    key: String,
    editing: Boolean,
    message: String,
    onCustomer: (String) -> Unit,
    onKey: (String) -> Unit,
    onToggle: () -> Unit,
    onApply: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit
) {
    GdInfoCard {
        Text("快递100 Key（可选）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (customer.isNotBlank() && key.isNotBlank()) "已保存授权信息，查询会走官方签名接口。"
            else "官方实时查询需要 customer（授权码）和 key（密钥）；不填时使用免 key 公开查询。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onApply) { Text("去申请 Key") }
            FilledTonalButton(onClick = onToggle) { Text(if (editing) "收起" else "填入 Key") }
        }
        if (editing) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = customer,
                onValueChange = onCustomer,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("customer（授权码）") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = key,
                onValueChange = onKey,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("key（密钥）") }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSave, enabled = customer.isNotBlank() && key.isNotBlank()) { Text("保存并启用") }
                TextButton(onClick = onClear, enabled = customer.isNotBlank() || key.isNotBlank()) { Text("清除") }
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ExpressProblemCard(
    problem: String,
    busy: Boolean,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(GdLook.RadiusCard),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(top = 1.dp).size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "没查到",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        problem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRetry, enabled = !busy) { Text("再试一次") }
            }
        }
    }
}

@Composable
private fun ExpressSmsHitCard(hit: SmsScanner.Hit) {
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (hit.kind.label == "取件码") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (hit.kind.label == "取件码") Icons.Filled.Inventory2 else Icons.Filled.LocalShipping,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (hit.kind.label == "取件码") MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(hit.kind.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    hit.title.removePrefix(hit.kind.label + " · "),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (hit.detail.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(hit.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (hit.body.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                hit.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SmsScanCard(scanning: Boolean, message: String, onScan: () -> Unit) {
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.Sms, MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("从短信识别", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "取件码、出库码、快递单号与外卖状态只在本机读取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onScan,
            enabled = !scanning,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GdLook.RadiusSection)
        ) {
            if (scanning) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在扫描…")
            } else {
                Icon(Icons.Filled.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("扫描短信")
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ExpressResult(s: ExpressShipment) {
    GdSection("查询结果")
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.LocalShipping)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.comName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    s.number,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    s.stateText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        s.latest?.let {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Text(
                "最新进展",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(it.detail, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (it.time.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    it.time,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (s.traces.isNotEmpty()) {
        GdSection("全部轨迹")
        GdInfoCard {
            s.traces.forEachIndexed { i, t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier.padding(top = 6.dp).size(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (i == 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(8.dp)
                        ) {}
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            t.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (i == 0) FontWeight.Medium else FontWeight.Normal
                        )
                        if (t.time.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                t.time,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (i < s.traces.size - 1) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(h: ExpressHistory, onOpen: () -> Unit, onDelete: () -> Unit) {
    GdInfoCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.History, MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${h.comName} ${h.number}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${h.state} · ${timeText(h.at)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDelete) { Text("删除") }
        }
    }
}

private fun timeText(at: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at))
