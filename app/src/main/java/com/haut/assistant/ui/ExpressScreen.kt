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
 * 快递查询（免 key 单号查询 + 官方手机号入口）与取件 / 出库码。
 *
 * 查询结果同时写入本地历史和消息中心；轨迹签名变了才发系统通知。
 * 取件 / 出库码只存在本机，点卡片一键打开全屏大字，方便驿站或柜机扫描。
 *
 * 界面口径（Alpha 9.78.28）：统一用 GdLook / GdInfoCard，查询、短信扫描、
 * 取件码与最近查过四块各自成卡；不启用任何「猜单号」的假接口。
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
    var showPicked by remember { mutableStateOf(false) }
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

    // 进入页面且已有短信权限时自动扫一次；没授权不主动弹窗，用户点扫描再申请
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) scanSms()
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

                ExpressOfficialLoginCard()

                if (problem.isNotBlank()) {
                    ExpressProblemCard(
                        problem = problem,
                        phoneHint = phoneHint,
                        busy = busy,
                        onRetry = { run(input) },
                        onOfficial = {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ExpressGateway.PHONE_OFFICIAL)))
                            }
                        }
                    )
                }

                shipment?.let { s -> ExpressResult(s) }

                GdSection("取件 / 出库码", divider = shipment == null && problem.isBlank())
                ExpressPickupHeader(
                    count = pickups.size,
                    expanded = showAddPickup,
                    onToggle = {
                        showAddPickup = !showAddPickup
                        pickupProblem = ""
                    }
                )
                if (showAddPickup) {
                    ExpressPickupForm(
                        provider = pickupProvider,
                        onProvider = { pickupProvider = it.take(PickupCore.PLACE_MAX) },
                        code = pickupCode,
                        onCode = { pickupCode = it.take(PickupCore.CODE_MAX) },
                        place = pickupPlace,
                        onPlace = { pickupPlace = it.take(PickupCore.PLACE_MAX) },
                        note = pickupNote,
                        onNote = { pickupNote = it.take(80) },
                        problem = pickupProblem,
                        onCancel = { showAddPickup = false },
                        onSave = { savePickup() }
                    )
                }
                if (pickups.isEmpty()) {
                    ExpressEmptyPickup(showAddPickup)
                } else {
                    val waiting = pickups.count { !it.picked }
                    val pickedCount = pickups.size - waiting
                    Text(
                        if (waiting == 0) "都取走了，共 $pickedCount 件" else "待取 $waiting 件 · 已取 $pickedCount 件 · 按驿站合并展示",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PickupCore.stations(pickups).forEach { st ->
                        val visible = if (showPicked) st.items else st.items.filter { !it.picked }
                        if (visible.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    st.provider,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (st.waiting > 0) "${st.waiting} 件待取" else "已取完",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (st.waiting > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (st.location.isNotBlank()) {
                                Text(
                                    st.location,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            visible.forEach { p ->
                                PickupCard(
                                    p = p,
                                    onOpen = { bigPickup = p },
                                    onPick = { pickups = PickupStore.markPicked(ctx, p.id) },
                                    onDelete = { pickups = PickupStore.remove(ctx, p.id) }
                                )
                            }
                        }
                    }
                    if (pickedCount > 0) {
                        TextButton(onClick = { showPicked = !showPicked }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showPicked) "收起已取走的 $pickedCount 件" else "查看已取走的 $pickedCount 件")
                        }
                    }
                }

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
    bigPickup?.let { p ->
        val current = pickups.firstOrNull { it.id == p.id } ?: p
        PickupBigDialog(
            p = current,
            onDismiss = { bigPickup = null },
            onCopied = { msg -> smsMsg = msg },
            onPicked = {
                pickups = PickupStore.markPicked(ctx, p.id)
                bigPickup = null
            }
        )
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
                    "单号免 key 直查；11 位手机号跳官方页验证。",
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
            label = { Text("快递单号 / 手机号") },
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
private fun ExpressProblemCard(
    problem: String,
    phoneHint: Boolean,
    busy: Boolean,
    onRetry: () -> Unit,
    onOfficial: () -> Unit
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
                if (phoneHint) {
                    Button(
                        onClick = onOfficial,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) { Text("打开官方查件") }
                }
            }
        }
    }
}

@Composable
private fun ExpressPickupHeader(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (count > 0) "$count 个取件码" else "取件码收纳",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "只存本机，点卡片一键打开全屏大字。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = onToggle) {
            if (expanded) Text("收起") else {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加")
            }
        }
    }
}

@Composable
private fun ExpressPickupForm(
    provider: String,
    onProvider: (String) -> Unit,
    code: String,
    onCode: (String) -> Unit,
    place: String,
    onPlace: (String) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    problem: String,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    GdInfoCard {
        Text(
            "驿站 / 快递公司",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PickupCore.PROVIDERS.forEach { name ->
                ExpressCompanyChip(name, provider == name) { onProvider(name) }
            }
        }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = provider,
            onValueChange = onProvider,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(GdLook.RadiusSmall),
            label = { Text("也可以直接填，例如 5 号楼菜鸟驿站") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code,
            onValueChange = onCode,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(GdLook.RadiusSmall),
            label = { Text("取件码 / 出库码，例如 3-2-1004") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = place,
            onValueChange = onPlace,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(GdLook.RadiusSmall),
            label = { Text("位置（选填）") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = note,
            onValueChange = onNote,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(GdLook.RadiusSmall),
            label = { Text("备注（选填，例如 大件 / 生鲜）") }
        )
        if (problem.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                problem,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = onSave, modifier = Modifier.weight(1f)) { Text("保存") }
        }
    }
}

@Composable
private fun ExpressEmptyPickup(formOpen: Boolean) {
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.Inventory2, MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("还没有取件码", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (formOpen) "填好上面的驿站与取件码，保存后会出现在这里。"
                    else "点「添加」手动记一个，或扫描短信自动识别。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
private fun PickupCard(p: PickupCode, onOpen: () -> Unit, onPick: () -> Unit, onDelete: () -> Unit) {
    GdInfoCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressIconTile(Icons.Filled.QrCode2, if (p.picked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (p.picked) "已取走" else "待取",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (p.picked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
                Text(
                    timeText(p.at),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(GdLook.RadiusSection),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    "大图",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(GdLook.RadiusSection),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                p.code,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (p.picked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (p.note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                p.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!p.picked) {
                TextButton(onClick = onPick) { Text("已取走") }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) { Text("删除") }
        }
    }
}

@Composable
private fun PickupBigDialog(
    p: PickupCode,
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit,
    onPicked: () -> Unit
) {
    val ctx = LocalContext.current
    fun copy(text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("取件码", text))
        onCopied("已复制取件码")
    }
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
                    Surface(
                        shape = RoundedCornerShape(GdLook.RadiusSection),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            if (p.picked) p.provider + " · 已取走" else p.provider,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    // 长按可选中并复制取件码；点空白处仍可关闭大图
                    SelectionContainer {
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
                    }
                    Spacer(Modifier.height(20.dp))
                    if (p.location.isNotBlank()) {
                        Text(p.location, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (p.note.isNotBlank()) {
                        Text(
                            p.note,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { copy(p.code) },
                            shape = RoundedCornerShape(GdLook.RadiusSection)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("复制取件码")
                        }
                        if (!p.picked) {
                            Button(
                                onClick = onPicked,
                                shape = RoundedCornerShape(GdLook.RadiusSection)
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("已取走")
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "长按取件码可选中复制 · 点空白处关闭",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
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


/** 部分快递平台已收紧免登录查询：这里提供官方登录查件入口，登录与轨迹都由官方页面完成。 */
@Composable
private fun ExpressOfficialLoginCard() {
    val ctx = LocalContext.current
    val sites = listOf(
        "顺丰" to "https://www.sf-express.com/chn/sc/waybill/waybill-detail",
        "京东快递" to "https://www.jdl.com/",
        "菜鸟" to "https://www.cainiao.com/",
        "EMS" to "https://www.ems.com.cn/"
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("官方登录查件", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "要求登录的快递平台请在官方页面登录后查询；HAUT 不保存快递账号密码，也不代填验证码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((name, url) in sites) {
                    OutlinedButton(onClick = {
                        OfficialWebActivity.open(ctx, "$name · 官方登录查件", url)
                    }) { Text(name) }
                }
            }
        }
    }
}
