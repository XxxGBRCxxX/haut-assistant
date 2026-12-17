package com.haut.assistant.ui.timetable

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.db.ScheduleEntity

private val DAY_NAMES = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 添加或编辑用户日程。日程不是课程：只存在本机，重复到指定周次，不参与教务刷新。
 */
@Composable
fun ScheduleEditDialog(
    initial: ScheduleEntity?,
    dayHint: Int,
    periodHint: Int,
    onDismiss: () -> Unit,
    onSave: (ScheduleEntity) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var day by remember(initial?.id) {
        mutableStateOf((initial?.day ?: dayHint).coerceIn(1, 7))
    }
    var start by remember(initial?.id) {
        mutableStateOf((initial?.startPeriod ?: periodHint).coerceIn(1, WeekLayout.MAX_PERIOD))
    }
    var end by remember(initial?.id) {
        mutableStateOf(
            (initial?.endPeriod ?: periodHint).coerceIn(
                (initial?.startPeriod ?: periodHint).coerceAtLeast(1),
                WeekLayout.MAX_PERIOD
            )
        )
    }
    var weeks by remember(initial?.id) { mutableStateOf(initial?.weeks ?: ScheduleLayer.DEFAULT_WEEKS) }
    var place by remember(initial?.id) { mutableStateOf(initial?.place.orEmpty()) }
    var note by remember(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var error by remember(initial?.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加日程" else "编辑日程") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "日程只保存在本机，可与课程同时显示。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = "" },
                    label = { Text("日程名称") },
                    placeholder = { Text("例如：小组讨论、值班、运动") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("星期", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (d in 1..7) {
                        FilterChip(
                            selected = day == d,
                            onClick = { day = d },
                            label = { Text("周" + DAY_NAMES[d - 1]) }
                        )
                    }
                }
                Text("节次", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeriodPicker("开始", start) { p ->
                        start = p
                        if (end < p) end = p
                    }
                    PeriodPicker("结束", end) { p ->
                        end = p
                        if (p < start) start = p
                    }
                }
                OutlinedTextField(
                    value = weeks,
                    onValueChange = { weeks = it; error = "" },
                    label = { Text("上课周次") },
                    placeholder = { Text("1-16、1-8,10-16、1-16周(单)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = place,
                    onValueChange = { place = it },
                    label = { Text("地点（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error.isNotEmpty()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (initial != null && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除这个日程", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clean = title.trim()
                val wk = weeks.trim()
                error = when {
                    clean.isEmpty() -> "先写日程名称"
                    !WeekParser.parse(wk).ok -> "周次写法认不出来，例如 1-16 或 1-8,10-16"
                    else -> ""
                }
                if (error.isEmpty()) {
                    onSave(
                        ScheduleEntity(
                            id = initial?.id ?: 0L,
                            title = clean,
                            day = day,
                            startPeriod = start,
                            endPeriod = end,
                            weeks = wk,
                            place = place.trim(),
                            note = note.trim()
                        )
                    )
                }
            }) {
                Text("保存", fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun PeriodPicker(label: String, value: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text("$label 第 $value 节")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (p in 1..WeekLayout.MAX_PERIOD) {
                DropdownMenuItem(
                    text = { Text("第 $p 节") },
                    onClick = { open = false; onPick(p) }
                )
            }
        }
    }
}
