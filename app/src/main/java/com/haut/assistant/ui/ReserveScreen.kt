package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.haut.assistant.OpenRoute
import com.haut.assistant.reserve.VenuePlan
import com.haut.assistant.reserve.VenueStore
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection

/**
 * 场地预约（2026-12-08）。
 *
 * ## 说清楚这一页能做什么
 *
 * 只做「到点提醒 + 一键进预约页」。**不做自动提交**：提交要过学校预约页的滑块码，
 * 我们没有那份协议的实证，硬做出来只会静默失败（详见 `reserve/VenuePlan.kt` 头注）。
 * 所以页顶那句横幅必须照实写，卡片上也不许出现「已预约」。
 */
@Composable
fun ReserveScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var plans by remember { mutableStateOf(VenueStore.load(ctx)) }
    var editing by remember { mutableStateOf<VenuePlan.Plan?>(null) }
    var creating by remember { mutableStateOf(false) }

    fun persist(next: List<VenuePlan.Plan>) {
        plans = next
        VenueStore.save(ctx, next)
    }

    GdPage(title = "场地预约", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("到点提醒，再点一下进预约页", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "时间到了会响一次并留一条消息，点通知直接打开学校的体育场地预约页；" +
                            "名额与提交都在学校页面里完成。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!VenueStore.hasExactPermission(ctx)) {
                        Text(
                            "系统没给「精确闹钟」权限，提醒可能晚几分钟 —— 到点前先把应用切到前台更稳。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.openRoute(OpenRoute.SPORTS) }) {
                            Icon(Icons.Filled.OpenInNew, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("现在打开预约页")
                        }
                        OutlinedButton(onClick = {
                            creating = true
                        }) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加")
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            VenueGrabCard(ctx)
            Spacer(Modifier.height(10.dp))
            if (plans.isEmpty()) {
                Text(
                    "还没有计划。加一条「每周三 12:00 放号」这样的，到点就会提醒你。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
            val now = System.currentTimeMillis()
            plans.forEachIndexed { i, p ->
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.title.ifBlank { "未命名" }, style = MaterialTheme.typography.titleSmall)
                            Text(VenuePlan.summary(p), style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (p.enabled) "下一次：" + VenuePlan.countdown(VenuePlan.nextAt(p, now), now)
                                else "已关闭",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = p.enabled,
                            onCheckedChange = { on ->
                                persist(plans.toMutableList().also { it[i] = p.copy(enabled = on) })
                            }
                        )
                        IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Add, "编辑") }
                        IconButton(onClick = {
                            persist(plans.filterIndexed { j, _ -> j != i })
                        }) { Icon(Icons.Filled.DeleteOutline, "删除") }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    val seed = editing ?: if (creating) VenuePlan.Plan(id = VenuePlan.nextId(plans), title = "体育场地") else null
    if (seed != null) {
        PlanDialog(
            initial = seed,
            onDismiss = { editing = null; creating = false },
            onSave = { p ->
                val next = plans.toMutableList()
                val at = next.indexOfFirst { it.id == p.id }
                if (at >= 0) next[at] = p else next.add(p)
                persist(next)
                editing = null
                creating = false
            }
        )
    }
}

/**
 * 新建 / 编辑一条计划。
 *
 * 时分的输入用两个数字框而不是时间选择器：放号时刻常常是「整点或半点」，手输更快，
 * 也免得多点两下系统弹窗。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlanDialog(
    initial: VenuePlan.Plan,
    onDismiss: () -> Unit,
    onSave: (VenuePlan.Plan) -> Unit
) {
    var title by remember { mutableStateOf(initial.title) }
    var days by remember { mutableStateOf(initial.days) }
    var hour by remember { mutableStateOf(initial.hour.toString()) }
    var minute by remember { mutableStateOf(initial.minute.toString()) }
    var lead by remember { mutableStateOf(initial.leadSec) }
    var autoOpen by remember { mutableStateOf(initial.autoOpen) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.title.isBlank()) "添加计划" else "编辑计划") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("叫什么") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text("哪几天", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..7).forEach { d ->
                        FilterChip(
                            selected = d in days,
                            onClick = {
                                days = if (d in days) days - d else days + d
                            },
                            label = { Text("周" + VenuePlan.dayText(d)) }
                        )
                    }
                }
                Text(
                    if (days.isEmpty()) "不选就是每天" else VenuePlan.daysLabel(days),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hour, onValueChange = { hour = it.filter(Char::isDigit).take(2) },
                        label = { Text("时") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(90.dp)
                    )
                    Text(" : ", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = minute, onValueChange = { minute = it.filter(Char::isDigit).take(2) },
                        label = { Text("分") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(90.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("放号时刻", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(8.dp))
                Text("提前多久提醒", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VenuePlan.LEAD_CHOICES.forEach { s ->
                        FilterChip(
                            selected = lead == s,
                            onClick = { lead = s },
                            label = { Text(VenuePlan.leadText(s)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Switch(checked = autoOpen, onCheckedChange = { autoOpen = it })
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "应用开着时，到点直接把预约页推出来",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    VenuePlan.sane(
                        initial.copy(
                            title = title,
                            days = days,
                            hour = hour.toIntOrNull() ?: 0,
                            minute = minute.toIntOrNull() ?: 0,
                            leadSec = lead,
                            autoOpen = autoOpen
                        )
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
