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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.timetable.FreeRoom
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.flow.map

/**
 * **自习找空教室**（2026-11-30）。
 *
 * 数据来自**本机课表反推**（教务没有空教室查询接口），所以页面顶部那句口径
 * [FreeRoom.SCOPE_WHY] 必须显示 —— 不能让人以为「列表空了就是全校都空」。
 */
@Composable
fun FreeRoomScreen(vm: RootViewModel) {
    val accountId = vm.ui.accountId
    val flow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by flow.collectAsState(initial = null)
    val all = courses ?: emptyList()

    // 默认：今天、当前这一周的节次从 1 开始（学生最常问的就是「现在哪有空教室」）
    val today = remember {
        com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance())
    }
    var day by remember { mutableStateOf(if (today in 1..7) today else 1) }
    var startText by remember { mutableStateOf("1") }
    var endText by remember { mutableStateOf("2") }
    val week = vm.ui.week

    val start = startText.trim().toIntOrNull() ?: 0
    val end = endText.trim().toIntOrNull() ?: 0
    val list = remember(all, day, start, end, week) {
        if (start < 1 || end < start) emptyList()
        else FreeRoom.statusAt(all, day, start, end, week)
    }

    GdBackPage(nav = vm.nav, title = "自习找空教室") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(FreeRoom.SCOPE_WHY, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(10.dp))
            GdSection("星期")
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (d in 1..7) {
                    FilterChip(
                        selected = day == d,
                        onClick = { day = d },
                        label = { Text(Weekday.of(d)?.label ?: ("第" + d + "天")) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            GdSection("节次（现在是第 " + (if (week > 0) week.toString() else "?") + " 周）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { startText = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("从第几节") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = endText,
                    onValueChange = { endText = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("到第几节") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        if (start < 1 || end < start) "节次填得不对（结束不能小于开始）"
                        else FreeRoom.summary(list),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(6.dp))
                    val free = list.filter { it.free }
                    if (free.isNotEmpty()) {
                        Text("空着：" + free.joinToString("、") { it.room },
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                    }
                    for (st in list.filter { !it.free }) {
                        Text("· " + FreeRoom.lineOf(st), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (courses == null) {
                Spacer(Modifier.height(8.dp))
                Text("正在读本机课表…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "教室里没写名字的课不会进这一页（教务没给教室，猜一个只会把人指错地方）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
