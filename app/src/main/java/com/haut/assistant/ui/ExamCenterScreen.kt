package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdSection
import java.time.LocalDate

/** 考试中心：只读本机学号缓存；无考试时明确说明要去哪一页拉取。 */
@Composable
fun ExamCenterScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var refresh by remember { mutableStateOf(0) }
    var manualTitle by remember { mutableStateOf("") }
    var manualDate by remember { mutableStateOf("") }
    var manualRoom by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var added by remember { mutableStateOf<List<ExamCountdown.Exam>>(emptyList()) }
    val rows = remember(refresh) { Prefs.examTexts(ctx, vm.ui.accountId).lines().filter { it.isNotBlank() } }
    val cached = rows.map { ExamCountdown.parseItem(ExamPlan.Item(it, it), today) }
    val all = (cached + added).distinctBy { it.key }
    val upcoming = ExamCountdown.upcoming(all, today)
    val outdated = all.size - upcoming.size

    GdBackPage(nav = vm.nav, title = "考试中心") { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            val next = upcoming.firstOrNull()
            if (next != null) {
                val left = ExamCountdown.daysLeft(next, today) ?: 0
                Text(if (left == 0) "今天考试" else "下一场 · $left 天后", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(next.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 4.dp))
                Text(ExamCountdown.lineOf(next, today), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("近期没有考试", style = MaterialTheme.typography.headlineSmall)
                Text("考试来自教务缓存；本机没有或已过期时，请先在教务 → 考试查询里拉取一次。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { refresh += 1 }, modifier = Modifier.fillMaxWidth()) { Text("重新读取本机考试") }

            Spacer(Modifier.height(18.dp))
            GdSection("考前提醒")
            Text("已缓存 ${all.size} 场，其中未过期 ${upcoming.size} 场" + if (outdated > 0) "，已过期 $outdated 场" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("提醒在考试前一天和当天各发一次；开关在「设置 → 消息通知 → 考试提醒」。没有日期的不猜、不提醒。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

            Spacer(Modifier.height(18.dp))
            GdSection("全部考试")
            if (all.isEmpty()) {
                GdEmpty("这里还没有考试", "在教务系统拉取考试安排后，会按本机这份缓存显示；本页不会向学校发请求。")
            } else {
                all.sortedBy { it.date ?: LocalDate.MAX }.forEach { e ->
                    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                val left = ExamCountdown.daysLeft(e, today)
                                Text(if (left == null) "日期未给" else if (left < 0) "已结束" else if (left == 0) "今天" else "$left 天", style = MaterialTheme.typography.labelLarge, color = if (left != null && left <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(ExamCountdown.lineOf(e, today), style = MaterialTheme.typography.bodySmall)
                            if (e.room.isNotBlank()) Text("考场：${e.room}", style = MaterialTheme.typography.bodySmall)
                            Text("原始记录：${e.raw}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            GdSection("手动记一场")
            Text("仅保存在本机，不写回教务；适合提醒补考、竞赛或其他非教务考试。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(manualTitle, { manualTitle = it.take(40) }, label = { Text("考试名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(manualDate, { manualDate = it.take(30) }, label = { Text("日期与时间，如 2026-12-20 09:00-11:00") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            OutlinedTextField(manualRoom, { manualRoom = it.take(30) }, label = { Text("考场（可不填）") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Button(onClick = {
                val name = manualTitle.trim()
                val date = ExamCountdown.parseDate(manualDate, today)
                if (name.isEmpty()) { note = "先填考试名称"; return@Button }
                if (date == null) { note = "日期认不出，请写 2026-12-20 或 12月20日"; return@Button }
                val raw = name + " · " + manualDate.trim() + (if (manualRoom.isBlank()) "" else " · " + manualRoom.trim())
                added = added + ExamCountdown.parseItem(ExamPlan.Item("manual:" + System.currentTimeMillis(), raw), today)
                manualTitle = ""; manualDate = ""; manualRoom = ""; note = "已加入本机考试清单"
            }, modifier = Modifier.padding(top = 8.dp)) { Text("加入本机") }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
        }
    }
}
