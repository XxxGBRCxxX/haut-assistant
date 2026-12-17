package com.haut.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.planner.DdlStore
import com.haut.assistant.planner.Deadlines
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * 今天怎么过：把今日课表、临期 DDL 与消息中心收成一页。
 * 只显示已经拿到的真实数据；没登录、没数据时写清原因，不造示例事件。
 */
@Composable
fun TodayScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val zone = remember { ZoneId.systemDefault() }
    val date = remember(now) { Instant.ofEpochMilli(now).atZone(zone).toLocalDate() }
    val dayOfWeek = remember(date) { date.dayOfWeek.value }
    val nowMinutes = remember(now) { Instant.ofEpochMilli(now).atZone(zone).hour * 60 + Instant.ofEpochMilli(now).atZone(zone).minute }

    var slots by remember { mutableStateOf<List<TimeEngine.Slot>?>(null) }
    var courseNote by remember { mutableStateOf("") }
    var ddls by remember { mutableStateOf<List<Deadlines.Item>>(emptyList()) }
    var msgs by remember { mutableStateOf<List<MessageFeed.Item>>(emptyList()) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                ddls = DdlStore.list(ctx)
                msgs = MessageStore.list(ctx).take(5)
                val accountId = vm.ui.accountId
                if (accountId <= 0L) {
                    courseNote = "还没有登录教务账号，暂时看不了今日课表。"
                    emptyList<TimeEngine.Slot>()
                } else {
                    val courses: List<Course> = vm.repo.timetable.courses(accountId)
                    val firstMonday = Prefs.firstMonday(ctx)
                    val week = TimeEngine.weekOf(firstMonday, date)
                    if (courses.isEmpty()) courseNote = "本机课表还是空的，先到教务页拉取课表。"
                    else if (week <= 0) courseNote = "还没有设置开学第一周，课表现在按节次显示不了今天的课。"
                    val times = ArrayList<TimeEngine.CourseTime>()
                    for (c in courses) {
                        if (week > 0 && !c.occursInWeek(week)) continue
                        for (s in c.sections) {
                            if (s.day == dayOfWeek && s.valid) {
                                times.add(TimeEngine.CourseTime(c.name + "@" + s.slotKey + "|" + s.room, c.name, s.startPeriod, s.endPeriod, c.override))
                            }
                        }
                    }
                    TimeEngine.buildDay(times, Prefs.loadTimeRule(ctx))
                }
            }
        }
        slots = loaded.getOrNull()
        if (slots == null) courseNote = "今日课表读取失败：" + (loaded.exceptionOrNull()?.message ?: "未知原因")
    }

    GdBackPage(nav = vm.nav, title = "今天怎么过") { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(Deadlines.todayText(now), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val week = TimeEngine.weekOf(Prefs.firstMonday(ctx), date)
            if (week > 0) Text("第 $week 教学周", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))

            GdSection("下一件事")
            val today = slots.orEmpty()
            val next = today.firstOrNull { (TimeEngine.toMinutes(it.end) ?: 0) > nowMinutes }
            if (next != null) {
                Text(next.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${next.start}-${next.end} · 第 ${next.startPeriod}-${next.endPeriod} 节", style = MaterialTheme.typography.bodyMedium)
                if (nowMinutes >= (TimeEngine.toMinutes(next.start) ?: 0)) Text("这节课正在进行", color = MaterialTheme.colorScheme.primary)
                else {
                    val left = (TimeEngine.toMinutes(next.start) ?: 0) - nowMinutes
                    Text("还有 $left 分钟", color = MaterialTheme.colorScheme.primary)
                }
            } else if (today.isNotEmpty()) {
                Text("今天的课已经上完或已到最后一节之后。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(courseNote.ifBlank { if (slots == null) "正在读取今日课表…" else "今天没有课。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (today.size > 1 && next != null) {
                val later = today.filter { it.key != next.key && (TimeEngine.toMinutes(it.end) ?: 0) > nowMinutes }
                if (later.isNotEmpty()) Spacer(Modifier.height(6.dp))
                later.take(3).forEach {
                    Text("之后：${it.start}-${it.end} ${it.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(18.dp))
            GdSection("今日与临期 DDL")
            val todayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val near = ddls.filter { !it.done && (it.dueAt == null || it.dueAt < todayEnd + 3L * 24 * 3600 * 1000) }.take(6)
            if (near.isEmpty()) {
                Text(if (ddls.isEmpty()) "还没有 DDL，去 DDL 中心添加或同步学习平台。" else "没有今天或三天内到期的 DDL。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                near.forEach { d ->
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("· " + d.title, fontWeight = FontWeight.Medium)
                            Text(d.source + " · " + Deadlines.dueText(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            TextButton(onClick = { vm.nav.push(Route.DdlCenter) }) { Text("打开 DDL 中心") }

            Spacer(Modifier.height(12.dp))
            GdSection("今日课程")
            if (!slots.isNullOrEmpty()) {
                slots!!.forEach { s ->
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, fontWeight = FontWeight.Medium)
                            val room = s.key.substringAfterLast('@').substringAfterLast('|')
                            Text("${s.start}-${s.end} · 第 ${s.startPeriod}-${s.endPeriod} 节" + if (room.isNotBlank()) " · $room" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                Text(courseNote.ifBlank { if (slots == null) "正在读取今日课表…" else "今天没有课。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(18.dp))
            GdSection("消息中心")
            if (msgs.isEmpty()) Text("还没有消息。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else msgs.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text((if (m.read) "" else "未读 · ") + m.headline, fontWeight = FontWeight.Medium)
                        if (m.body.isNotBlank()) Text(m.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
