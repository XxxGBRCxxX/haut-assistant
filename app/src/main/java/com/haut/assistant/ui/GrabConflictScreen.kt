package com.haut.assistant.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.grab.ConflictPreview
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.flow.map

/**
 * **选课冲突预演**（2026-11-30 用户要求）。
 *
 * 选课那几天，先在这一页把「想选的那一节」填进去，看会不会和已选课撞 ——
 * 撞的话把**撞哪门、第几节、哪些周**逐条列出来，尤其是「只有部分周撞」那种，
 * 教务的提示常常一句话带过，容易看漏。
 *
 * 只读本机课表，不联网、不改任何东西。
 */
@Composable
fun GrabConflictScreen(vm: RootViewModel) {
    val accountId = vm.ui.accountId
    val flow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by flow.collectAsState(initial = null)

    var day by remember { mutableStateOf(1) }
    var startText by remember { mutableStateOf("1") }
    var endText by remember { mutableStateOf("2") }
    var weeks by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    val all = courses ?: emptyList()
    val start = startText.trim().toIntOrNull() ?: 0
    val end = endText.trim().toIntOrNull() ?: 0
    val hits = remember(all, day, start, end, weeks) {
        if (start < 1 || end < start) emptyList()
        else ConflictPreview.check(all, day, start, end, weeks)
    }

    GdBackPage(nav = vm.nav, title = "选课冲突预演") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "填上你想选的那一节（星期 + 节次 + 周次），下面立刻列出会撞上的课。" +
                    "空周次按「每周」算，与课表网格同一口径。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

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
            GdSection("节次")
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

            Spacer(Modifier.height(8.dp))
            GdSection("周次（可空）")
            OutlinedTextField(
                value = weeks,
                onValueChange = { weeks = it.take(40) },
                label = { Text("如 1-8,10-16；留空 = 每周") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (hits.isEmpty()) MaterialTheme.colorScheme.surfaceVariant
                    else MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        if (start < 1 || end < start) "节次填得不对（结束不能小于开始）"
                        else ConflictPreview.summary(hits, weeks),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (hits.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        for (h in hits) {
                            Text(
                                "· " + ConflictPreview.lineOf(h),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            if (note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(note, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    // 「换一组就重算」已经自动了（状态一变 remember 就重算），
                    // 这颗按钮只负责把当前结论写成人话，方便复制给别人。
                    note = if (hits.isEmpty()) "这一节是空的，可以放心选。"
                    else "复制给同学：" + ConflictPreview.summary(hits, weeks)
                }) { Text("把结论写出来") }
            }
            if (courses == null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "正在读本机课表…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (all.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "本机这个学期还没有课表，先去课表页拉一次，预演才有东西可比。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
