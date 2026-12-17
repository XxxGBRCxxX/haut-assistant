package com.haut.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.express.PickupStore
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.planner.DdlStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 本机数据趋势：消息 / 取件 / 已取，时间范围 1、3、7、30 天。所有数字只从本机存储计算。 */
@Composable
fun TrendSection(accountId: Long) {
    val ctx = LocalContext.current
    // 读取版本状态，消息变化后能重算；取件没有版本流，重新进入本页时读取最新值。
    val msgVersion = MessageStore.versionState.value
    val messages = remember(msgVersion) { MessageStore.list(ctx) }
    val pickups = remember { PickupStore.load(ctx) }
    val ddl = remember { DdlStore.list(ctx) }
    val examCount = remember(accountId) { Prefs.examTexts(ctx, accountId).lines().count { it.isNotBlank() } }

    var days by remember { mutableIntStateOf(7) }
    var metric by remember { mutableStateOf("消息") }
    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }
    val dates = remember(days, today) { (days - 1 downTo 0).map { today.minusDays(it.toLong()) } }
    val counts = remember(days, metric, messages, pickups, today) {
        val byDay = HashMap<LocalDate, Int>()
        when (metric) {
            "取件" -> pickups.forEach { p ->
                if (p.at > 0) byDay[Instant.ofEpochMilli(p.at).atZone(zone).toLocalDate()] =
                    (byDay[Instant.ofEpochMilli(p.at).atZone(zone).toLocalDate()] ?: 0) + 1
            }
            "已取" -> pickups.forEach { p ->
                if (p.pickedAt > 0) byDay[Instant.ofEpochMilli(p.pickedAt).atZone(zone).toLocalDate()] =
                    (byDay[Instant.ofEpochMilli(p.pickedAt).atZone(zone).toLocalDate()] ?: 0) + 1
            }
            else -> messages.forEach { m ->
                val d = Instant.ofEpochMilli(m.at).atZone(zone).toLocalDate()
                byDay[d] = (byDay[d] ?: 0) + 1
            }
        }
        dates.map { byDay[it] ?: 0 }
    }
    val total = counts.sum()
    val todayCount = counts.lastOrNull() ?: 0
    val pendingPickup = pickups.count { !it.picked }
    val pendingDdl = ddl.count { !it.done }
    val barColor = MaterialTheme.colorScheme.primary

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("数据中心", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat("消息", messages.size.toString(), Modifier.weight(1f))
                MiniStat("待取件", pendingPickup.toString(), Modifier.weight(1f))
                MiniStat("待办 DDL", pendingDdl.toString(), Modifier.weight(1f))
                MiniStat("考试缓存", examCount.toString(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("消息", "取件", "已取").forEach { name ->
                    if (metric == name) Button(onClick = { metric = name }) { Text(name) }
                    else OutlinedButton(onClick = { metric = name }) { Text(name) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "今日", 3 to "3 天", 7 to "7 天", 30 to "30 天").forEach { pair ->
                    if (days == pair.first) Button(onClick = { days = pair.first }) { Text(pair.second) }
                    else OutlinedButton(onClick = { days = pair.first }) { Text(pair.second) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("$metric · 近 $days 天共 $total 条，今日 $todayCount 条", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val max = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val bw = ((size.width - gap * (counts.size - 1).coerceAtLeast(0)) / counts.size.coerceAtLeast(1))
                    .coerceAtLeast(2.dp.toPx())
                counts.forEachIndexed { i, value ->
                    val h = if (value == 0) 2.dp.toPx() else (size.height * value / max).coerceAtLeast(4.dp.toPx())
                    val color: Color = if (value == 0) Color.Gray.copy(alpha = 0.35f) else barColor
                    drawRoundRect(color, Offset(i * (bw + gap), size.height - h), Size(bw, h), CornerRadius(4f, 4f))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dates.firstOrNull()?.toString()?.take(5) ?: "", style = MaterialTheme.typography.labelSmall)
                Text(dates.lastOrNull()?.toString()?.take(5) ?: "", style = MaterialTheme.typography.labelSmall)
            }
            Text("统计范围仅限本机已保存的数据，未联网补算。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}
