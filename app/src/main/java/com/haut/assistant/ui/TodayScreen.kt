package com.haut.assistant.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import com.haut.assistant.ui.timetable.CourseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** 今天的一门课：时间槽 + 原始课程信息（星标、颜色、教室）。 */
private data class TodayCourse(
    val id: Long,
    val slot: TimeEngine.Slot,
    val room: String,
    val colorOverride: Int,
    val starred: Boolean
)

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

    var dayCourses by remember { mutableStateOf<List<TodayCourse>?>(null) }
    var courseNote by remember { mutableStateOf("") }
    var ddls by remember { mutableStateOf<List<Deadlines.Item>>(emptyList()) }
    var msgs by remember { mutableStateOf<List<MessageFeed.Item>>(emptyList()) }

    LaunchedEffect(vm.ui.accountId) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                ddls = DdlStore.list(ctx)
                msgs = MessageStore.list(ctx).take(5)
                val accountId = vm.ui.accountId
                if (accountId <= 0L) {
                    courseNote = "还没有登录教务账号，暂时看不了今日课表。"
                    emptyList<TodayCourse>()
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
                                // key 带课程 id，星标切换时还能知道点的是哪一门。
                                times.add(TimeEngine.CourseTime(c.id.toString() + "#" + c.name + "@" + s.slotKey + "|" + s.room, c.name, s.startPeriod, s.endPeriod, c.override))
                            }
                        }
                    }
                    val starred = Prefs.starredCourseIds(ctx, accountId)
                    val byId = courses.associateBy { it.id }
                    TimeEngine.buildDay(times, Prefs.loadTimeRule(ctx)).map { slot ->
                        val id = slot.key.substringBefore('#').toLongOrNull() ?: 0L
                        val course = byId[id]
                        TodayCourse(
                            id = id,
                            slot = slot,
                            room = slot.key.substringAfterLast('|').trim(),
                            colorOverride = course?.colorOverride ?: 0,
                            starred = id in starred
                        )
                    }
                }
            }
        }
        dayCourses = loaded.getOrNull()
        if (dayCourses == null) courseNote = "今日课表读取失败：" + (loaded.exceptionOrNull()?.message ?: "未知原因")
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
            val today = dayCourses.orEmpty()
            val next = today.firstOrNull { (TimeEngine.toMinutes(it.slot.end) ?: 0) > nowMinutes }
            if (next != null) {
                Text(next.slot.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${next.slot.start}-${next.slot.end} · 第 ${next.slot.startPeriod}-${next.slot.endPeriod} 节", style = MaterialTheme.typography.bodyMedium)
                if (nowMinutes >= (TimeEngine.toMinutes(next.slot.start) ?: 0)) Text("这节课正在进行", color = MaterialTheme.colorScheme.primary)
                else {
                    val left = (TimeEngine.toMinutes(next.slot.start) ?: 0) - nowMinutes
                    Text("还有 $left 分钟", color = MaterialTheme.colorScheme.primary)
                }
            } else if (today.isNotEmpty()) {
                Text("今天的课已经上完或已到最后一节之后。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(courseNote.ifBlank { if (dayCourses == null) "正在读取今日课表…" else "今天没有课。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (today.size > 1 && next != null) {
                val later = today.filter { it.slot.key != next.slot.key && (TimeEngine.toMinutes(it.slot.end) ?: 0) > nowMinutes }
                if (later.isNotEmpty()) Spacer(Modifier.height(6.dp))
                later.take(3).forEach {
                    Text("之后：${it.slot.start}-${it.slot.end} ${it.slot.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(18.dp))
            GdSection("今日与临期 DDL")
            val todayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val near = ddls.filter { !it.done && (it.dueAt == null || it.dueAt < todayEnd + 3L * 24 * 3600 * 1000) }.take(6)
            if (near.isEmpty()) {
                Text(if (ddls.isEmpty()) "还没有截止事项。" else "没有今天或三天内到期的 DDL。", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Spacer(Modifier.height(12.dp))
            GdSection("今日课程")
            if (!dayCourses.isNullOrEmpty()) {
                val items = dayCourses.orEmpty()
                items.forEach { item ->
                    val conflicts = items.filter {
                        it.slot.key != item.slot.key &&
                            it.slot.startPeriod <= item.slot.endPeriod &&
                            item.slot.startPeriod <= it.slot.endPeriod
                    }
                    TodayCourseCard(
                        item = item,
                        conflicts = conflicts,
                        onToggleStar = {
                            val on = !item.starred
                            Prefs.setCourseStarred(ctx, vm.ui.accountId, item.id, on)
                            dayCourses = items.map { if (it.slot.key == item.slot.key) it.copy(starred = on) else it }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            } else {
                Text(courseNote.ifBlank { if (dayCourses == null) "正在读取今日课表…" else "今天没有课。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun TodayCourseCard(
    item: TodayCourse,
    conflicts: List<TodayCourse>,
    onToggleStar: () -> Unit
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.35f
    val ownColor = CourseColors.base(item.slot.name, item.colorOverride, dark)
    // 冲突卡片左缘用两门课的颜色各占一半，同一时间重叠一眼能看出来。
    val bars: List<Color> = if (conflicts.isNotEmpty()) {
        listOf(ownColor, CourseColors.base(conflicts.first().slot.name, conflicts.first().colorOverride, dark))
    } else listOf(ownColor)
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(14.dp))
                .drawBehind {
                    val barWidth = 5.dp.toPx()
                    val each = size.height / bars.size
                    bars.forEachIndexed { index, color ->
                        drawRect(color, topLeft = Offset(0f, each * index), size = Size(barWidth, each))
                    }
                }
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(item.slot.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                val room = if (item.room.isNotBlank()) " · " + item.room else ""
                Text(
                    "${item.slot.start}-${item.slot.end} · 第 ${item.slot.startPeriod}-${item.slot.endPeriod} 节$room",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (conflicts.isNotEmpty()) {
                    Text(
                        "与「${conflicts.joinToString("、") { it.slot.name }}」时间冲突",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            IconButton(onClick = onToggleStar, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = if (item.starred) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (item.starred) "取消星标" else "星标这门课",
                    tint = if (item.starred) Color(0xFFF6C343) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
