package com.haut.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.haut.assistant.express.SmsScanner
import com.haut.assistant.express.TakeoutOrder
import com.haut.assistant.express.TakeoutStore
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.theme.GdLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 外卖跟进：把本机短信里的美团 / 饿了么 / 京东外卖配送状态整理成跟进面板。
 *
 * 平台没有面向第三方的「只凭手机号查消费者订单」接口，所以这里坚持只读本机短信：
 * 不登录外卖账号、不伪造骑手定位、也不编造协议结果。
 * 2026-12-17 用 GdLook 设计系统重绘：顶部概览、状态筛选、分组卡片、可展开短信原文。
 */
@Composable
fun TakeoutScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var orders by remember { mutableStateOf(TakeoutStore.load(ctx)) }
    var msg by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var pendingDelete by remember { mutableStateOf<TakeoutOrder?>(null) }

    fun scanNow() {
        if (scanning) return
        scanning = true
        msg = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { SmsScanner.scan(ctx, mode = SmsScanner.Mode.TAKEOUT) }
            orders = TakeoutStore.load(ctx)
            msg = if (r.error.isNotBlank()) r.error
            else "扫了 ${r.scanned} 条短信，识别到 ${r.matched} 条外卖配送信息。"
            scanning = false
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) scanNow() else msg = "没给读取短信权限，暂时读不到已有短信；新短信仍会在收到时自动识别。"
    }

    fun requestScan() {
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        if (ok) scanNow() else ask.launch(
            arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        )
    }

    // 进入页面且有权限时自动扫描一次本机短信
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) scanNow()
    }

    val activeAll = orders.filter { !isTakeoutDone(it) }
    val filters = buildList {
        add("全部")
        add("进行中")
        add("已送达")
        listOf("美团外卖", "饿了么", "京东外卖").forEach { p ->
            if (orders.any { it.platform == p }) add(p)
        }
    }
    val current = if (filter in filters) filter else "全部"

    GdPage(
        title = "外卖跟进",
        onBack = { vm.nav.back() },
        compactBar = true
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))

            TakeoutHero(
                total = orders.size,
                active = activeAll.size,
                done = orders.count { isTakeoutDone(it) },
                scanning = scanning,
                onScan = { requestScan() },
                onRefresh = {
                    orders = TakeoutStore.load(ctx)
                    msg = "已刷新本机记录。"
                }
            )

            if (msg.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(GdLook.RadiusSection),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Message,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (orders.isEmpty()) {
                GdSection("配送记录", divider = false)
                TakeoutEmpty(onScan = { requestScan() })
                Spacer(Modifier.height(18.dp))
                return@Column
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { label ->
                    FilterChip(
                        selected = current == label,
                        onClick = { filter = label },
                        label = { Text(label) }
                    )
                }
            }

            val shown = orders.filter { o ->
                when (current) {
                    "全部" -> true
                    "进行中" -> !isTakeoutDone(o)
                    "已送达" -> isTakeoutDone(o)
                    else -> o.platform == current
                }
            }
            val active = shown.filter { !isTakeoutDone(it) }
            val done = shown.filter { isTakeoutDone(it) }

            if (shown.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                TakeoutNoMatch(current)
            }
            if (active.isNotEmpty()) {
                GdSection("进行中 · ${active.size}")
                active.forEach { o ->
                    TakeoutCard(
                        o,
                        onOpen = { openRider(ctx, o.rider) },
                        onDelete = { pendingDelete = o }
                    )
                }
            }
            if (done.isNotEmpty()) {
                GdSection("已送达 · ${done.size}")
                done.forEach { o ->
                    TakeoutCard(
                        o,
                        onOpen = { openRider(ctx, o.rider) },
                        onDelete = { pendingDelete = o }
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条记录？") },
            text = { Text("只删除本机这条外卖跟进，不影响平台订单与短信原文。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        orders = TakeoutStore.remove(ctx, target.id)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun TakeoutHero(
    total: Int,
    active: Int,
    done: Int,
    scanning: Boolean,
    onScan: () -> Unit,
    onRefresh: () -> Unit
) {
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Fastfood,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "配送短信",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "只读本机短信，不登录平台账号，不展示编造的骑手位置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TakeoutStat("全部", total, Icons.AutoMirrored.Filled.Message, Modifier.weight(1f))
            Box(
                Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            TakeoutStat("进行中", active, Icons.Filled.DeliveryDining, Modifier.weight(1f))
            Box(
                Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            TakeoutStat("已送达", done, Icons.Filled.Place, Modifier.weight(1f))
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onScan,
                enabled = !scanning,
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                if (scanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (scanning) "正在扫描…" else "扫描短信")
            }
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !scanning,
                modifier = Modifier.height(48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                if (!scanning) {
                    Spacer(Modifier.width(6.dp))
                    Text("刷新")
                }
            }
        }
    }
}

@Composable
private fun TakeoutStat(label: String, value: Int, icon: ImageVector, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TakeoutEmpty(onScan: () -> Unit) {
    GdInfoCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.DeliveryDining,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("还没有外卖记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "收到美团、饿了么、京东外卖的配送短信后会自动出现在这里；也可以扫描以前的通知。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onScan) { Text("扫描本机短信") }
        }
    }
}

@Composable
private fun TakeoutNoMatch(filter: String) {
    Surface(
        shape = RoundedCornerShape(GdLook.RadiusCard),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Text(
            "「$filter」下没有记录，换个筛选看看。",
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TakeoutCard(o: TakeoutOrder, onOpen: () -> Unit, onDelete: () -> Unit) {
    var expanded by rememberSaveable(o.id) { mutableStateOf(false) }
    GdInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlatformBadge(o.platform)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "配送平台",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    o.platform,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TakeoutStatus(o)
        }

        if (o.place.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            TakeoutDetail(Icons.Filled.Place, "送到", o.place)
        }
        if (o.rider.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            TakeoutDetail(
                if (isPhoneLike(o.rider)) Icons.Filled.Phone else Icons.AutoMirrored.Filled.OpenInNew,
                if (isPhoneLike(o.rider)) "骑手电话" else "骑手入口",
                o.rider
            )
        }

        if (o.body.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                o.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 8 else 2,
                overflow = TextOverflow.Ellipsis
            )
            if (o.body.length > 56 || o.body.contains('\n')) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                ) {
                    Text(if (expanded) "收起短信" else "展开完整短信")
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.AccessTime,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(4.dp))
            Text(
                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(o.at)) + " 收到",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (o.rider.isNotBlank()) {
                TextButton(
                    onClick = onOpen,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(if (isPhoneLike(o.rider)) "拨打骑手" else "打开链接")
                }
            }
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(3.dp))
                Text("删除")
            }
        }
    }
}

@Composable
private fun PlatformBadge(platform: String) {
    val cs = MaterialTheme.colorScheme
    val (container, content) = when {
        platform.contains("美团") -> cs.primaryContainer to cs.onPrimaryContainer
        platform.contains("饿了么") -> cs.secondaryContainer to cs.onSecondaryContainer
        platform.contains("京东") -> cs.tertiaryContainer to cs.onTertiaryContainer
        else -> cs.surfaceContainerHigh to cs.onSurfaceVariant
    }
    val icon = when {
        platform.contains("饿了么") -> Icons.Filled.Fastfood
        platform.contains("京东") -> Icons.Filled.ShoppingBag
        else -> Icons.Filled.DeliveryDining
    }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = content)
    }
}

@Composable
private fun TakeoutStatus(o: TakeoutOrder) {
    val cs = MaterialTheme.colorScheme
    val done = isTakeoutDone(o)
    val container = when {
        done -> cs.tertiaryContainer
        o.status.contains("分钟") -> cs.secondaryContainer
        else -> cs.primaryContainer
    }
    val content = when {
        done -> cs.onTertiaryContainer
        o.status.contains("分钟") -> cs.onSecondaryContainer
        else -> cs.onPrimaryContainer
    }
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = container,
        contentColor = content
    ) {
        Text(
            o.status.ifBlank { "配送中" },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
private fun TakeoutDetail(icon: ImageVector, label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun isTakeoutDone(o: TakeoutOrder): Boolean =
    o.status.contains("已送达") || o.body.contains("已送达") || o.body.contains("已完成")

private fun isPhoneLike(value: String): Boolean = value.trim().matches(Regex("1[3-9]\\d{9}"))

private fun openRider(ctx: Context, rider: String) {
    val raw = rider.trim()
    val uri = when {
        raw.startsWith("http://") || raw.startsWith("https://") -> Uri.parse(raw)
        raw.startsWith("mt.cn/") || raw.contains(".cn/") || raw.contains(".com/") -> Uri.parse("https://" + raw)
        raw.matches(Regex("1[3-9]\\d{9}")) -> Uri.parse("tel:" + raw)
        else -> null
    } ?: return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}
