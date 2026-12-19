package com.haut.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.haut.assistant.exam.ExamCalendar
import com.haut.assistant.exam.ExamReminder
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * 考证日历：内置参考节点 + 自定义日期 + 本机提醒。
 *
 * 所有内置日期都来自往年规律（参考时间），界面必须明确标注，不伪装成官方通知；
 * 报名/准考证/考试/成绩节点都可单独开启提醒。
 */
@Composable
fun ExamCalendarScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val today = remember { LocalDate.now() }
    var events by remember { mutableStateOf<List<ExamCalendar.Event>>(emptyList()) }
    var enabled by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filter by remember { mutableStateOf<ExamCalendar.Cat?>(null) }
    var showPast by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }

    fun reload() {
        events = ExamReminder.allEvents(ctx)
        enabled = ExamReminder.enabledIds(ctx)
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { reload() }

    GdBackPage(
        nav = vm.nav,
        title = "考证日历",
        actions = { TextButton(onClick = { showAdd = true }) { Text("添加日期") } }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                GdInfoCard {
                    Text("考证日历与报名提醒", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "普通话、计算机等级、教师资格、考研、会计、省级以上学科竞赛的报名/准考证/考试/成绩节点，" +
                            "已按往年规律列出参考时间（全部标注“参考”）；驾照和各校测试站时间不统一，请用“添加日期”记自己的日程。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "开启提醒后，会在该日期前 7 天和当天 9:00 各提醒一次（需允许应用发送通知）。" +
                            "所有事件以官方通知为准，参考日期只用于提前准备。",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filter == null,
                        onClick = { filter = null },
                        label = { Text("全部") }
                    )
                    ExamCalendar.Cat.entries.forEach { c ->
                        FilterChip(
                            selected = filter == c,
                            onClick = { filter = c },
                            label = { Text(c.label) }
                        )
                    }
                }
            }
            item {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = showPast, onCheckedChange = { showPast = it })
                    Text("显示已经过去的事件", style = MaterialTheme.typography.bodySmall)
                }
            }
            val pool = events.filter { e ->
                (filter == null || e.cat == filter) && (showPast || !e.date.isBefore(today))
            }.sortedBy { it.date }
            if (pool.isEmpty()) {
                item {
                    GdInfoCard {
                        Text("暂时没有符合条件的日程", style = MaterialTheme.typography.titleMedium)
                        Text("可以换一个分类，或勾选“显示已经过去的事件”。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(pool, key = { it.id }) { e ->
                val past = e.date.isBefore(today)
                val on = e.id in enabled
                GdInfoCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                e.cat.label + " · " + e.stage.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(e.title, style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(
                            checked = on && !past,
                            onCheckedChange = { checked ->
                                if (!past) {
                                    ExamReminder.setEnabled(ctx, e.id, checked)
                                    reload()
                                }
                            },
                            enabled = !past
                        )
                    }
                    val wd = e.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
                    val days = ExamCalendar.daysBetween(today, e.date)
                    val dateLine = "${e.date.year}年${e.date.monthValue}月${e.date.dayOfMonth}日（$wd） · " + when {
                        days == 0L -> "就是今天"
                        days > 0 -> "还有 ${days} 天"
                        else -> "已过去 ${-days} 天"
                    }
                    Text(dateLine, style = MaterialTheme.typography.bodyMedium)
                    if (e.estimated) {
                        Text("参考时间（非官方精确日期，以官方通知为准）", style = MaterialTheme.typography.bodySmall)
                    } else if (e.custom) {
                        Text("我添加的日期（仅保存在本机）", style = MaterialTheme.typography.bodySmall)
                    }
                    if (past) Text("已过期，不再提醒", style = MaterialTheme.typography.bodySmall)
                    if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (e.url.isNotBlank()) {
                            TextButton(onClick = { uri.openUri(e.url) }) { Text("打开官方入口") }
                        }
                        if (e.custom) {
                            TextButton(onClick = {
                                ExamReminder.removeCustom(ctx, e.id)
                                reload()
                            }) { Text("删除") }
                        }
                    }
                }
            }
            if (filter != null) {
                item {
                    Text(
                        filter?.note.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 24.dp)
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddExamDialog(
            initialCat = filter ?: ExamCalendar.Cat.DRIVING,
            onDismiss = { showAdd = false },
            onSave = { title, date, cat ->
                ExamReminder.addCustom(ctx, title, date, cat)
                showAdd = false
                reload()
            }
        )
    }
}

@Composable
private fun AddExamDialog(
    initialCat: ExamCalendar.Cat,
    onDismiss: () -> Unit,
    onSave: (String, String, ExamCalendar.Cat) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf(initialCat) }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加我的日期") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("事项，如 科目一考试") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("日期 YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExamCalendar.Cat.entries.forEach { c ->
                        FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c.label) })
                    }
                }
                if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                val bad = ExamCalendar.parseDate(date) == null
                when {
                    title.trim().isEmpty() -> err = "请写一个事项名称"
                    bad -> err = "日期格式应为 YYYY-MM-DD，例如 2027-03-14"
                    else -> onSave(title, date, cat)
                }
            }) { Text("保存并返回列表") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
