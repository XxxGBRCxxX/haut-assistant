package com.haut.assistant.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import com.haut.assistant.ui.common.GdSection
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.reminder.ClassReminder
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdLoading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 课前提醒。
 *
 * ## 这一页管什么、不管什么
 * 管：**每门课独立开关**，以及这一门课提前多少分钟提醒（需求文档第 2 节末）。
 * 不管：什么时候真的弹通知 —— 那是 [com.haut.assistant.reminder.ClassReminder]
 * 按这里的设置去系统闹钟上排班的事。所以这一页**只改数据库里的两个字段**
 * （`Course.remindEnabled` / `Course.remindMinutes`），改完由排班器重新读一遍
 * 课表再排。
 *
 * ## 为什么要把「课的时刻」也算出来给用户看
 * 教务只给节次编号（第 3-4 节），不给钟点。用户在这一页要判断「提前 15 分钟是几点」，
 * 就得知道这节课按当前时间规则是 10:10 开始。所以每一行都实时算一遍起止时刻，
 * 用的是**和课表格、和小组件完全相同的** [TimeEngine] 与同一条全局规则 ——
 * 三处算出来必须一模一样，不然用户会以为是三个 bug。
 *
 * ## 提醒提前量的边界
 * 1..120 分钟。上限 120 是因为再长就跨过了整个半天（上午 8:30 的课提前 3 小时提醒
 * 会把用户从被窝里叫起来），下限 1 是因为提前 0 分钟等于上课铃，没有意义。
 */
@Composable
fun RemindersScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val accountId = vm.ui.accountId
    val scope = rememberCoroutineScope()

    val flow = remember(accountId) { vm.repo.timetable.observeCourses(accountId) }
    val coursesOrNull by flow.collectAsState(initial = null)

    // 排班结果还没连上时，把「改了两个字段」的落点说清楚，别让用户以为已经排上了。
    // 必须 remember：直接在组合函数里 `mutableStateOf(...)` 每次重组都会新建一个状态，
    // 写进去的红字活不过一次重组（lint 的 UnrememberedMutableState 说的就是这件事）。
    var message by remember { mutableStateOf("") }

    GdBackPage(vm.nav, title = "课前提醒", actions = {}) { inner ->
        val courses = coursesOrNull
        if (courses == null) {
            GdLoading("正在读本机课表")
            return@GdBackPage
        }
        if (courses.isEmpty()) {
            GdEmpty(
                title = "本机还没有课程",
                hint = "先去课表页从教务拉一次课表，或者在课表页手动添加一门课。",
                action = {
                    TextButton(onClick = { vm.nav.switchTab(Route.Timetable) }) {
                        Text("去课表页")
                    }
                }
            )
            return@GdBackPage
        }

        val rule = vm.ui.timeRule
        val week = vm.ui.week
        val slots = remember(courses, rule, week) { reminderSlots(courses, week, rule) }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inner),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "sec-perm") {
                GdSection("通知权限", divider = false)
            }
            item(key = "notice") {
                NotificationNotice(ctx)
            }
            item(key = "sec-rule") {
                GdSection("课前多久提醒")
            }
            item(key = "rule") {
                RuleNotice(
                    rule = rule,
                    onOpenRule = { vm.nav.push(Route.TimeRulePage) }
                )
            }
            item(key = "howto") {
                Text(
                    text = "这条规则对所有打开的课生效。改完立刻写进本机，不用点保存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item(key = "sec-courses") {
                GdSection("每门课")
            }
            item(key = "courses-hint") {
                Text(
                    text = if (courses.isEmpty()) "本机还没有课表，先去「课表」页导入或添加课程。"
                    else "打开开关的课，会在课前按上面的分钟数收到一条通知；关掉的课不会响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (message.isNotBlank()) {
                item(key = "message") {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            items(items = courses, key = { it.id }) { course ->
                ReminderRow(
                    course = course,
                    slots = slots,
                    onToggle = { enabled, minutes ->
                        message = ""
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                vm.repo.timetable.setRemind(course.id, enabled, minutes)
                            }
                            if (!ok) {
                                // 写库失败必须说失败：静默失败会让用户以为提醒开了
                                message = "「${course.name}」的提醒设置没保存上，请再试一次。"
                            } else {
                                // 改了库不等于闹钟排上了：排班器要重新读一遍课表去动系统闹钟。
                                // 这一步失败**不能**把开关说成没生效（库里确实写进去了），
                                // 但也不能默不作声 —— 用户会一直等一条不会来的通知。
                                val report = withContext(Dispatchers.IO) {
                                    runCatching { ClassReminder.syncNow(ctx, accountId) }.getOrNull()
                                }
                                if (report == null) {
                                    message = "「${course.name}」的设置存好了，但闹钟没排上（排班时出错了）。" +
                                        "先退出这一页再进来会重排一次；一直不行就是这台手机不让本应用设闹钟。"
                                } else if (report.troubles.isNotEmpty()) {
                                    message = "「${course.name}」的设置存好了，但有几条没能排上：" +
                                        report.troubles.first()
                                } else if (!report.exactAlarms) {
                                    message = "「${course.name}」的设置存好了。这台手机没给精确闹钟权限，" +
                                        "提醒可能会晚几分钟。"
                                }
                            }
                        }
                    }
                )
            }
            item(key = "footer") {
                Text(
                    text = "本机修改的提醒设置只存在这台手机上，不会提交给教务系统。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

/** 系统通知权限 / 渠道的实话实说块。没权限时给一条能直接去改的路。 */
@Composable
private fun NotificationNotice(ctx: Context) {
    val enabled = remember(ctx) { notificationsEnabled(ctx) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = if (enabled) "系统通知是开着的" else "系统通知被关掉了，提醒发不出来",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.error
                }
            )
            Text(
                text = if (enabled) {
                    "本机的开关只决定「哪几节课要提醒」；最终能不能弹出来由系统通知权限决定。"
                } else {
                    "这里就算把开关全打开，系统也不会把通知显示出来。" +
                        "点下面的按钮去系统的通知设置里打开。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            if (!enabled) {
                TextButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(notificationSettingsIntent(ctx))
                        }
                    }
                ) {
                    Text("去系统设置里打开通知")
                }
            }
        }
    }
}

/** 全局时间规则说明块：提醒时刻是从它算出来的，改规则会改提醒时刻。 */
@Composable
private fun RuleNotice(rule: TimeEngine.TimeRule, onOpenRule: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
            text = "提醒时刻按「上课时间」算",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = if (rule.sane) {
                "上午 ${rule.baseMorning} 起、下午 ${rule.baseAfternoon} 起、晚上 ${rule.baseEvening} 起，" +
                    "一节 ${rule.durationMinutes} 分钟。改了这套规则，所有提醒的时刻都会跟着变。"
            } else {
                "现在这套时间规则自己有问题（比如基准时间写错了），" +
                    "算出来的提醒时刻可能不对，请先去「上课时间」页修一下。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        TextButton(onClick = onOpenRule) {
            Text("去看上课时间")
        }
    }
}
}

/** 一门课一行：课名 + 每段的时间 + 开关 + 提前分钟数。 */
@Composable
private fun ReminderRow(
    course: Course,
    slots: Map<String, TimeEngine.Slot>,
    onToggle: (Boolean, Int) -> Unit
) {
    var minutes by remember(course.id, course.remindMinutes) {
        mutableStateOf(saneAhead(course.remindMinutes))
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.name.ifBlank { "教务没给课程名" },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    val where = course.teacher.ifBlank { "" }
                    if (where.isNotBlank()) {
                        Text(
                            text = where,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                GdSwitch(
                    checked = course.remindEnabled,
                    onCheckedChange = { on ->
                        onToggle(on, saneAhead(minutes))
                    }
                )
            }

            val sections = course.sections
            if (sections.isEmpty()) {
                Text(
                    text = "这门课没有上课时间，算不出提醒时刻。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp)
                )
            } else {
                for (s in sections) {
                    Text(
                        text = sectionLine(s, slots[slotKeyOf(course.id, s)]),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (course.remindEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "提前 $minutes 分钟",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = {
                            val next = saneAhead(minutes - STEP_MINUTES)
                            minutes = next
                            onToggle(true, next)
                        },
                        enabled = minutes > MIN_AHEAD_MINUTES
                    ) {
                        Text("−$STEP_MINUTES")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            val next = saneAhead(minutes + STEP_MINUTES)
                            minutes = next
                            onToggle(true, next)
                        },
                        enabled = minutes < MAX_AHEAD_MINUTES
                    ) {
                        Text("+$STEP_MINUTES")
                    }
                }
                if (minutes > 60) {
                    Text(
                        text = "提前 $minutes 分钟已经超过一个小时了，确认一下是不是真的要这么久。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 纯逻辑

/** 提前分钟数的下限。0 分钟等于上课铃，没有意义。 */
internal const val MIN_AHEAD_MINUTES = 1

/** 提前分钟数的上限。再长就跨过整个半天了。 */
internal const val MAX_AHEAD_MINUTES = 120

/** 加减按钮一次走多少分钟。 */
internal const val STEP_MINUTES = 5

/**
 * 把提前分钟数夹进合法区间。
 *
 * 认不出的值（小于下限、大于上限）**回 15** 而不是回下限：
 * 回下限会让「教务/老版本写坏了数据」的课变成「上课那一瞬间才提醒」，
 * 用户根本来不及反应；15 分钟是这套界面的默认值，也是能救回来的。
 */
internal fun saneAhead(minutes: Int): Int =
    if (minutes in MIN_AHEAD_MINUTES..MAX_AHEAD_MINUTES) minutes else 15

/** 某个分段的槽位 key。**必须与 [reminderSlots] 里往 `buildDay` 喂的 key 一致。** */
internal fun slotKeyOf(courseId: Long, section: CourseSection): String =
    "${courseId}#${section.day}#${section.startPeriod}-${section.endPeriod}"

/**
 * 算出这一周每个分段的真实起止时刻。
 *
 * 为什么要整天一起算：同一天多门课会互相顺延（`buildDay` 的规则是
 * 「上一门结束 + 课程之间休息，与该节次自然起点取更晚者」），
 * 单独算一门课会得到偏早的时刻，与课表格显示的对不上。
 */
internal fun reminderSlots(
    courses: List<Course>,
    week: Int,
    rule: TimeEngine.TimeRule
): Map<String, TimeEngine.Slot> {
    val out = HashMap<String, TimeEngine.Slot>()
    for (day in 1..7) {
        val onDay = ArrayList<TimeEngine.CourseTime>()
        for (course in courses) {
            for (s in course.sections) {
                if (s.day != day) continue
                if (week > 0 && !sectionOccursIn(s, week)) continue
                onDay.add(
                    TimeEngine.CourseTime(
                        key = slotKeyOf(course.id, s),
                        name = course.name,
                        startPeriod = s.startPeriod,
                        endPeriod = s.endPeriod,
                        override = course.override
                    )
                )
            }
        }
        if (onDay.isEmpty()) continue
        for (slot in TimeEngine.buildDay(onDay, rule)) {
            out[slot.key] = slot
        }
    }
    return out
}

/**
 * 这个分段在第 [week] 周上不上。
 *
 * 空串与解析不出的周次一律当作「每周都上」（与 [com.haut.assistant.ui.timetable.WeekLayout]
 * 的 `occursIn` 是同一条规矩）：把课**少显示**比多显示更糟 ——
 * 用户会以为教务没排课，去教务网站一看明明有，从此不信这个 App。
 */
internal fun sectionOccursIn(section: CourseSection, week: Int): Boolean {
    val weeks = WeekParser.weeks(section.weeks)
    return weeks.isEmpty() || week in weeks
}

/** 一行分段说明：「周一 第 3-4 节 10:10–11:45 · 教三楼 302 · 1-16 周」。 */
internal fun sectionLine(section: CourseSection, slot: TimeEngine.Slot?): String {
    val day = Weekday.of(section.day)?.label ?: "第 ${section.day} 天（星期号认不出）"
    val time = if (slot != null) "${slot.start}–${slot.end}" else "时刻算不出"
    val room = section.room.ifBlank { "教室教务没给" }
    val weeks = WeekParser.normalize(section.weeks).ifBlank { "每周都上" }
    return "$day 第 ${section.startPeriod}-${section.endPeriod} 节 $time · $room · $weeks"
}

/** 系统通知是不是开着。API 24 起 `NotificationManager` 有 `areNotificationsEnabled`。 */
internal fun notificationsEnabled(ctx: Context): Boolean {
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    return nm?.areNotificationsEnabled() ?: false
}

/**
 * 跳系统通知设置。
 *
 * API 26 起用带包名的 `ACTION_APP_NOTIFICATION_SETTINGS`，能直接落在本应用那一页；
 * 更老的系统（本工程最低 API 26，这里只是兜底）退回应用详情页。
 */
internal fun notificationSettingsIntent(ctx: Context): Intent {
    val pkg = ctx.packageName
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(android.net.Uri.fromParts("package", pkg, null))
    }
}
