package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.OpenRoute
import com.haut.assistant.express.Carrier
import com.haut.assistant.express.ExpressClient
import com.haut.assistant.express.ExpressPlatform
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.express.ExpressNotice
import com.haut.assistant.express.ExpressResult
import com.haut.assistant.express.ExpressStore
import com.haut.assistant.express.Stage
import com.haut.assistant.express.Track
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog

/**
 * 快递查询（2026-12-08，用户要求「快递五平台合一」）。
 *
 * ## 交互就三步
 *
 * 粘单号 → 认公司（认得出来就自动选，认不出来给候选让用户点）→ 查。结果只显示
 * 「现在到哪一步 + 轨迹倒序」，不画地图、不猜时效。
 *
 * ## 为什么「平台设置」在页内而不是设置页
 *
 * 这五家都是要自己申请 key 的，填 key 是**用这一页的前置动作**；挪去设置页会让
 * 「第一次用的人看到查询按钮却查不出东西」。设置弹窗里每家的字段与申请入口都在，
 * 缺哪个字段当场标出来（[ExpressStore.missing]）。
 */
@Composable
fun ExpressScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var number by remember { mutableStateOf(ExpressStore.lastNumber(ctx)) }
    var picked by remember { mutableStateOf<Carrier?>(null) }
    val candidates = remember(number) { Carrier.detect(number) }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ExpressResult?>(null) }
    var failure by remember { mutableStateOf("") }
    var triedLine by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val ready = remember(showSettings) { ExpressStore.ready(ctx) }

    fun run() {
        val no = Carrier.clean(number)
        if (no.length < 8) {
            failure = "单号太短，先检查一下"
            return
        }
        val carrier = picked ?: candidates.firstOrNull() ?: Carrier.SF
        loading = true
        failure = ""
        result = null
        scope.launch {
            val out = ExpressClient.query(ctx, no, carrier)
            loading = false
            result = out.result
            failure = if (out.ok) "" else out.failureLine
            triedLine = if (out.tried.size > 1) "试过：${out.tried.joinToString(" → ")}" else ""
            if (out.ok) {
                ExpressStore.setLastNumber(ctx, no)
                // 快递动了就记一条消息（2026-12-08）：只记「派送中 / 已签收 / 有问题」，
                // 且同一档不重复记 —— 判据在 ExpressNotice。
                val r = out.result
                if (r != null) {
                    val last = ExpressStore.lastStage(ctx, no)
                    if (ExpressNotice.shouldNotify(last, r.stage)) {
                        MessageStore.post(
                            ctx, MessageFeed.Kind.EXPRESS,
                            ExpressNotice.title(r), ExpressNotice.body(r),
                            target = OpenRoute.EXPRESS
                        )
                    }
                    ExpressStore.setLastStage(ctx, no, r.stage)
                }
            }
        }
    }

    GdPage(title = "快递查询", onBack = { vm.nav.back() }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            OutlinedTextField(
                value = number,
                onValueChange = { number = it; picked = null },
                label = { Text("运单号") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                trailingIcon = {
                    if (number.isNotEmpty()) {
                        IconButton(onClick = { number = ""; picked = null; result = null; failure = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "清空")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))
            if (number.isNotBlank()) {
                if (candidates.isEmpty()) {
                    Text(
                        "认不出是哪家快递，下面手动选一个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "像是：${candidates.joinToString(" / ") { it.label }}（点一下改）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (candidates.ifEmpty { listOf(Carrier.SF, Carrier.ZTO, Carrier.YTO, Carrier.YUNDA, Carrier.STO) })
                        .take(5)
                        .forEach { c ->
                            FilterChip(
                                selected = (picked ?: candidates.firstOrNull()) == c,
                                onClick = { picked = c },
                                label = { Text(c.label) }
                            )
                        }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { run() }, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (loading) "查询中…" else "查询")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("平台设置（${ready.size}/5）")
                }
            }

            if (failure.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("没查到", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        if (triedLine.isNotBlank()) {
                            Text(triedLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            result?.let { r ->
                Spacer(Modifier.height(14.dp))
                ResultCard(r)
            }

            if (result == null && failure.isBlank() && !loading) {
                Spacer(Modifier.height(24.dp))
                EmptyHint(ready.isEmpty())
            }
        }
    }

    if (showSettings) {
        PlatformSettingsDialog(onClose = { showSettings = false })
    }
}

@Composable
private fun EmptyHint(noneReady: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Email, contentDescription = null,
            modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (noneReady) "还没配好任何一家平台，点上面「平台设置」填 key" else "粘一个运单号就能查",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ResultCard(r: ExpressResult) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StageDot(r.stage)
                Spacer(Modifier.width(8.dp))
                Text(r.stage.label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                Text(
                    r.carrier.label + " · " + r.number,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (r.tracks.isEmpty()) {
                Text(
                    "还没有轨迹：多半是还没揽收。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 10.dp)
                )
            } else {
                Spacer(Modifier.height(10.dp))
                r.tracks.forEachIndexed { i, t ->
                    TrackRow(t, first = i == 0)
                }
            }
            Text(
                "数据来自${r.platform}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
}

@Composable
private fun StageDot(stage: Stage) {
    val color = when (stage) {
        Stage.DELIVERED -> MaterialTheme.colorScheme.primary
        Stage.PROBLEM -> MaterialTheme.colorScheme.error
        Stage.DELIVERING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }
    Box(Modifier.size(10.dp).background(color, CircleShape))
}

@Composable
private fun TrackRow(t: Track, first: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(14.dp)) {
            Box(
                Modifier
                    .padding(top = 5.dp)
                    .size(if (first) 8.dp else 6.dp)
                    .background(
                        if (first) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape
                    )
            )
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                t.text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal
            )
            if (t.time.isNotBlank()) {
                Text(
                    t.time, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 五家的 key 填写。
 *
 * 每家的字段名直接取 [ExpressPlatform.needs]（`key/customer`、`ebusinessId/apiKey`…），
 * 所以这里没有第二份字段表；申请入口也一起摆出来 —— 用户不知道去哪拿 key 是最大的门槛。
 */
@Composable
private fun PlatformSettingsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var platform by remember { mutableStateOf(ExpressStore.lastPlatform(ctx) ?: ExpressPlatform.KD100) }
    var values by remember(platform) { mutableStateOf(ExpressStore.config(ctx, platform)) }
    var host by remember(platform) {
        mutableStateOf(ExpressStore.config(ctx, ExpressPlatform.ALIYUN)["host"].orEmpty())
    }
    var saved by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("快递平台设置") },
        text = {
            LazyColumn(Modifier.height(420.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExpressPlatform.order.forEach { p ->
                            AssistChip(
                                onClick = { platform = p },
                                label = { Text(p.label) },
                                leadingIcon = if (ExpressStore.missing(ctx, p).isEmpty()) {
                                    { Text("✓") }
                                } else null
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "在 ${platform.portal} 申请，把下面几项填进来。只填一家就能用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                }
                items(platform.needs) { field ->
                    OutlinedTextField(
                        value = values[field].orEmpty(),
                        onValueChange = { values = values + (field to it) },
                        label = { Text(fieldLabel(field)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
                if (platform == ExpressPlatform.ALIYUN) {
                    item {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("服务商网关（默认 ${com.haut.assistant.express.ExpressProtocol.ALIYUN_HOST}）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
                }
                item {
                    val miss = platform.needs.filter { values[it].isNullOrBlank() }
                    Text(
                        if (miss.isEmpty()) "这一家填齐了" else "还差：${miss.joinToString("、") { fieldLabel(it) }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (miss.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    if (saved) {
                        Text("已保存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ExpressStore.save(ctx, platform, values)
                if (platform == ExpressPlatform.ALIYUN) {
                    ExpressStore.save(ctx, ExpressPlatform.ALIYUN, mapOf("host" to host))
                }
                saved = true
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关掉") } }
    )
}

private fun fieldLabel(field: String): String = when (field) {
    "key" -> "授权 Key"
    "customer" -> "Customer（客户编号）"
    "ebusinessId" -> "EBusinessID"
    "apiKey" -> "ApiKey"
    "partnerId" -> "合作伙伴 ID（partnerID）"
    "checkword" -> "校验码（checkword）"
    "appCode" -> "APPCODE"
    "appKey" -> "AppKey"
    else -> field
}
