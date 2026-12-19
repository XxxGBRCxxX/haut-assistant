package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageRules
import com.haut.assistant.notify.MessageStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 消息中心（2026-12-08 用户要求）。
 *
 * 一处收所有「软件自己产生」的消息：校园跑跑完、下载完成/失败、电费不足、
 * 胖乖设备空出来、学习通作业与考试提醒。
 *
 * 交互三条（照着用户习惯来）：
 * - **点一行** = 标已读；有去处（`target`）就直接带过去，没有就展开全文；
 * - **筛选条**给类型与未读数，别让人在 120 条里翻；
 * - **删**只删这一条，不顺手清空整页。
 */
@Composable
fun MessageCenterPane(
    ctx: android.content.Context,
    onClose: () -> Unit,
    onOpenTarget: (String) -> Unit
) {
    // 记住版本号：MessageStore 里新来一条就会 +1，这里据此重读
    val ver by MessageStore.versionState
    var filter by remember { mutableStateOf<MessageFeed.Kind?>(null) }
    var q by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var rulesOpen by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Long?>(null) }
    val all = remember(ver) { MessageStore.list(ctx) }
    val rows = remember(all, filter, q, newestFirst) { MessageFeed.search(all, filter, q, newestFirst) }
    val unreadAll = remember(all) { MessageFeed.unread(all) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        androidx.compose.material.icons.Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = Color.Transparent
                    )
                }
                Text(
                    "消息中心",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (unreadAll > 0) {
                    TextButton(onClick = { MessageStore.markAllRead(ctx) }) { Text("全部已读") }
                }
                TextButton(onClick = {
                    MessageStore.clear(ctx)
                    open = null
                }) { Text("清空") }
                TextButton(onClick = { rulesOpen = true }) { Text("规则") }
                TextButton(onClick = onClose) { Text("关闭") }
            }

            // 搜索 + 时间排序
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = q,
                    onValueChange = { q = it.take(40) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("搜标题、正文或类型") },
                    textStyle = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = { newestFirst = !newestFirst }) {
                    Text(if (newestFirst) "最新在前" else "最早在前")
                }
            }
            Text(
                "共 ${all.size} 条 · 命中 ${rows.size} 条 · 未读 ${unreadAll}",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 筛选
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = filter == null,
                    onClick = { filter = null },
                    label = { Text("全部" + if (unreadAll > 0) " $unreadAll" else "") }
                )
                MessageFeed.Kind.entries.forEach { k ->
                    val n = MessageFeed.unreadOf(all, k)
                    FilterChip(
                        selected = filter == k,
                        onClick = { filter = if (filter == k) null else k },
                        label = { Text(k.label + if (n > 0) " $n" else "") },
                        colors = FilterChipDefaults.filterChipColors()
                    )
                }
            }
            HorizontalDivider()

            if (rows.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        MessageFeed.emptyText(filter),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows, key = { _, it -> it.id }) { index, m ->
                        val prevDay = rows.getOrNull(index - 1)?.let { MessageFeed.dayKey(it.at) }
                        val day = MessageFeed.dayKey(m.at)
                        if (index == 0 || prevDay != day) {
                            Text(
                                day,
                                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        val expanded = open == m.id
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    if (!m.read) MessageStore.markRead(ctx, m.id)
                                    if (m.target.isNotBlank()) {
                                        onOpenTarget(m.target)
                                    } else {
                                        open = if (expanded) null else m.id
                                    }
                                }
                                .background(
                                    if (m.read) Color.Transparent
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                                )
                                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // 未读小圆点
                            Box(
                                Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape)
                                    .background(
                                        if (m.read) Color.Transparent
                                        else MaterialTheme.colorScheme.primary
                                    )
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        m.kind.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        timeText(m.at),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    m.headline,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (m.read) FontWeight.Normal else FontWeight.SemiBold,
                                    maxLines = if (expanded) 6 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (m.body.isNotBlank() && (expanded || m.body.length <= 40)) {
                                    Text(
                                        m.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (expanded) 20 else 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (m.target.isNotBlank()) {
                                    Text(
                                        "点一下去「" + m.target + "」",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(onClick = { MessageStore.remove(ctx, m.id) }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "删掉这条消息",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }
        if (rulesOpen) {
            val base = remember { MessageStore.rules(ctx) }
            var quiet by remember { mutableStateOf(base.quietEnabled) }
            var start by remember { mutableStateOf(base.quietStart) }
            var end by remember { mutableStateOf(base.quietEnd) }
            var words by remember { mutableStateOf(base.extraWords.joinToString("、")) }
            var muteLow by remember { mutableStateOf(base.muteLow) }
            AlertDialog(
                onDismissRequest = { rulesOpen = false },
                title = { Text("消息规则") },
                text = {
                    Column {
                        Text("高优先级（取件码/出库码、外卖即将送达、电费欠费）即使在免打扰时段也会提醒；其他消息只写入收件箱，不弹系统通知。")
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("开启免打扰", modifier = Modifier.weight(1f))
                            Switch(checked = quiet, onCheckedChange = { quiet = it })
                        }
                        Text("当前时段：${MessageRules.clock(start)} - ${MessageRules.clock(end)}")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { start = 22 * 60; end = 7 * 60 }) { Text("22-07") }
                            TextButton(onClick = { start = 23 * 60; end = 7 * 60 }) { Text("23-07") }
                            TextButton(onClick = { start = 0; end = 6 * 60 }) { Text("00-06") }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = words,
                            onValueChange = { words = it.take(160) },
                            label = { Text("额外高优先级关键词") },
                            placeholder = { Text("例如：图书馆、停电，用顿号隔开") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("低优先级只进收件箱", modifier = Modifier.weight(1f))
                            Switch(checked = muteLow, onCheckedChange = { muteLow = it })
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        MessageStore.setRules(ctx, MessageRules.Config(quiet, start, end, MessageRules.splitWords(words), muteLow))
                        rulesOpen = false
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = { rulesOpen = false }) { Text("取消") } }
            )
        }
    }
}

/** 时间：今天只写 `HH:mm`，昨天写「昨天」，更早写 `M月d日`。 */
internal fun timeText(at: Long, now: Long = System.currentTimeMillis()): String {
    val d = Date(at)
    val fmtDay = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
    val today = fmtDay.format(Date(now))
    val that = fmtDay.format(d)
    return when (that) {
        today -> SimpleDateFormat("HH:mm", Locale.ROOT).format(d)
        else -> {
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            if (fmtDay.format(cal.time) == that) "昨天 " + SimpleDateFormat("HH:mm", Locale.ROOT).format(d)
            else SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(d)
        }
    }
}


