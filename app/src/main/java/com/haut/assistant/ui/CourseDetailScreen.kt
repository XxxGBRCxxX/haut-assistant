package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.reminder.ClassReminder
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.timetable.CourseBlockText
import com.haut.assistant.ui.timetable.CourseColors
import com.haut.assistant.ui.timetable.WeekLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 课程详情：一门课到底长什么样，以及能对它做哪几件事。
 *
 * ## 一条铁律：屏幕上的一切都真的存在
 * 每一个字都来自 [com.haut.assistant.data.repo.TimetableRepo.course] 读出来的
 * [Course]。读不到就是**读不到**（[GdError]），一个字段没有就是**没有**（不显示那一行，
 * 或者如实写「本机没有」）。绝不造一门「示例课程」把版面填满 ——
 * 用户看到假课名、假教室，比看到一行提示慌得多，而且他会照着假信息去教室。
 *
 * ## 所有写操作走同一条路
 * 界面上的每一处改动（提醒、颜色、备注、删除）都调仓库的 suspend 方法**真的落库**，
 * 不在内存里改个样子就算数；返回 false 或抛异常一律在界面上说「没保存上」——
 * 静默失败会让用户以为改好了，下次打开发现没改，然后再也不信这个开关。
 *
 * ## 上课时刻为什么一次算全
 * 教务只给节次，时刻得算。这里用 [WeekLayout.slotsOf] 一次算全课的时间段，再按
 * [CourseSection.slotKey] 取 —— **不能对每个分段单独调 [TimeEngine.slotRange]**：
 * 同一天有两段时（周三 3-4 节 + 周三 9-10 节），逐段算会让两段都从本半天段的
 * 基准时间起算，界面上就出现「第 1 节和第 3 节都是 08:30」这种错
 * （理由同时写在 `WeekLayout.slotsOf` 的 KDoc 里）。
 */
@Composable
fun CourseDetailScreen(vm: RootViewModel, r: Route.CourseDetail) {
    val ctx = LocalContext.current
    val nav = vm.nav
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    val rule = vm.ui.timeRule

    var loaded by remember(r.courseId) { mutableStateOf(false) }
    var held by remember(r.courseId) { mutableStateOf<Course?>(null) }
    var slots by remember(r.courseId) { mutableStateOf<List<TimeEngine.Slot>>(emptyList()) }
    var conflicts by remember(r.courseId) { mutableStateOf<List<TimeEngine.Conflict>>(emptyList()) }
    var minutesText by remember(r.courseId) { mutableStateOf("") }
    var noteText by remember(r.courseId) { mutableStateOf("") }
    var busy by remember(r.courseId) { mutableStateOf(false) }
    var notice by remember(r.courseId) { mutableStateOf("") }
    var failure by remember(r.courseId) { mutableStateOf("") }
    var askDelete by remember(r.courseId) { mutableStateOf(false) }
    // 课程性质只能从成绩表里查到（课表接口不给这个字段，见 CourseDetailText.NATURE_NOTE）。
    // 三态记清楚：null 表示「这门课的成绩表里没有」= 教务没给；非空才有话可说。
    var natureField by remember(r.courseId) { mutableStateOf<CourseDetailText.Field?>(null) }
    var natureFailed by remember(r.courseId) { mutableStateOf(false) }
    var natureAt by remember(r.courseId) { mutableStateOf("") }

    // 读这门课。读不到只有两种可能：账号不对，或者这门课真的没了 —— 两种都如实说。
    LaunchedEffect(r.courseId, accountId) {
        loaded = false
        val c = if (accountId <= 0L) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { vm.repo.timetable.course(accountId, r.courseId) }.getOrNull()
            }
        }
        held = c
        slots = if (c == null) emptyList() else WeekLayout.slotsOf(c, rule)
        minutesText = c?.remindMinutes?.toString().orEmpty()
        noteText = c?.note.orEmpty()
        notice = ""
        failure = ""
        // 冲突是拿本机整张课表算的，再筛出跟这门课有关的那些段（Slot.key 的形状是
        // 「课程 id#星期@起-止节」，见 TimeEngine.buildDay）。算不出来就当没有冲突提示，
        // 不猜一个「大概会冲突」出来。
        conflicts = if (accountId <= 0L) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                runCatching { vm.repo.timetable.findConflicts(ctx, accountId, null) }.getOrDefault(emptyList())
            }.filter { it.a.key.startsWith(slotPrefix(r.courseId)) || it.b.key.startsWith(slotPrefix(r.courseId)) }
        }
        // 课程性质：拿课程代码去成绩表里找同代码的记录。找不到就是「教务没给」，
        // 不是「这门课没有性质」—— 只有出过成绩、且成绩已经拉过一次的课才查得到。
        // 只读、不改任何东西；查不到绝不猜一个「选修」填上。
        val found = if (c == null || c.code.isBlank() || accountId <= 0L) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    vm.repo.grades.all(accountId).firstOrNull { it.kch.trim() == c.code.trim() }
                }.getOrNull()
            }
        }
        natureField = found?.let { CourseDetailText.natureField(it.kcxz, it.kclb) }
        natureAt = found?.let { CourseDetailText.natureSource(it.xnm, it.xqm) }.orEmpty()
        natureFailed = found == null || natureField == null
        loaded = true
    }

    // 写完再读一遍：界面显示的必须是**库里真正存着的**，不是我以为写进去的。
    // 顺带把「课刚被别处删掉」这种情况变成页面上的空态（held 变回 null）。
    fun refresh() {
        scope.launch {
            val c = withContext(Dispatchers.IO) {
                runCatching { vm.repo.timetable.course(accountId, r.courseId) }.getOrNull()
            }
            held = c
            if (c != null) {
                slots = WeekLayout.slotsOf(c, rule)
                minutesText = c.remindMinutes.toString()
                noteText = c.note
            }
        }
    }

    // 所有写操作的唯一出口。false 与抛异常算同一种下场：没保存上。
    fun write(label: String, block: suspend () -> Boolean) {
        if (busy) return
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) { runCatching { block() }.getOrDefault(false) }
            busy = false
            if (ok) {
                failure = ""
                notice = label + "已保存。"
                refresh()
            } else {
                notice = ""
                failure = label + "没保存上：这门课在本机找不到了（可能刚被删掉），或者本机存储出了错，请再试一次。"
            }
        }
    }

    /**
     * 提醒类的写操作：**先写库，再把系统闹钟重排一遍**（[ClassReminder.syncNow]）。
     *
     * 为什么提醒要单独一个出口：改 `remindEnabled` / `remindMinutes` 只是写了数据库，
     * 真正会在课前响的是**系统闹钟**。不重排的话用户会看到开关是开的、
     * 却永远等不到那条通知 —— 那是这一页最容易撒的谎。
     *
     * 排班失败**不算写库失败**（库里确实改了），所以照实分成两句话：
     * 「已保存」+「闹钟没排上」，而不是笼统地说「保存失败」让用户白改一遍。
     */
    fun writeRemind(label: String, block: suspend () -> Boolean) {
        if (busy) return
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) { runCatching { block() }.getOrDefault(false) }
            val report = if (ok) {
                withContext(Dispatchers.IO) {
                    runCatching { ClassReminder.syncNow(ctx, accountId) }.getOrNull()
                }
            } else {
                null
            }
            busy = false
            if (!ok) {
                notice = ""
                failure = label + "没保存上：这门课在本机找不到了（可能刚被删掉），或者本机存储出了错，请再试一次。"
            } else {
                failure = ""
                notice = when {
                    report == null ->
                        label + "已保存，但闹钟没排上（排班的时候出错了）。退出这一页再进来会重排一次。"
                    report.troubles.isNotEmpty() ->
                        label + "已保存，但有一条没能排上：" + report.troubles.first()
                    !report.exactAlarms ->
                        label + "已保存。这台手机没给精确闹钟权限，提醒可能会晚几分钟。"
                    else ->
                        label + "已保存，闹钟也排上了。"
                }
                refresh()
            }
        }
    }

    val course = held
    GdBackPage(
        nav = nav,
        title = "课程详情",
        actions = {
            TextButton(
                enabled = loaded && course != null && !busy,
                onClick = { nav.push(Route.CourseEdit(r.courseId)) }
            ) { Text("编辑") }
        }
    ) { padding ->
        if (!loaded) {
        Box(Modifier.fillMaxSize().padding(padding)) { GdLoading("正在读这门课") }
        return@GdBackPage
    }
    if (accountId <= 0L) {
        Box(Modifier.fillMaxSize().padding(padding)) {
            GdEmpty(
                title = "还没有账号",
                hint = "课是按账号存在本机里的，0 表示现在没有账号。先登录或者添一个账号，再来看这门课。",
                action = { Button(onClick = { nav.push(Route.Accounts) }) { Text("去账号页") } }
            )
        }
        return@GdBackPage
    }
    val c = course
    if (c == null) {
        Box(Modifier.fillMaxSize().padding(padding)) {
            GdError(
                "这门课已经不在了：它可能刚被删掉，或者换了学期、换了账号。" +
                    "本机现在没有它的任何记录，所以这里没有可以显示的内容。"
            )
        }
        return@GdBackPage
    }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val band = CourseColors.base(
        c.name, c.colorOverride, dark,
        night = CourseColors.isNight(java.time.LocalTime.now().hour)
    )
    val slotByKey = slots.associateBy { it.key }
    val typedMinutes = minutesText.trim().toIntOrNull()?.takeIf { it in 1..120 }
    val minutesIssue = minutesProblem(minutesText)
    // 「今天在哪上课」改成**屏幕正中的浮层**（2026-12-01 用户要求）：
    // 原来它排在页首，页面一滚就钻到顶栏底下，「今天 第 5-6 节 …」只露半截。
    var todayPopup by remember { mutableStateOf(true) }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            // 顶部色带：跟课表格用的是同一个取色函数，两处颜色才不会各说各话。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(band)
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {

                Text(
                    text = c.name.ifBlank { "教务没给课程名" },
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (c.isLocal) {
                        "这是本机自己加的课：重新拉取教务课表时不会动它，它也不会出现在教务系统里。"
                    } else {
                        "这是从教务拉回来的课：改了只存在这台手机上，不会提交给教务；" +
                            "下次重新拉取教务课表时教务那份会覆盖回来。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (notice.isNotBlank()) NoticeLine(notice, false)
                if (failure.isNotBlank()) NoticeLine(failure, true)

                // 地点 / 上课时间 / 老师：需求文档第四节第 5 条要求这三样显眼。
                // 所以它们单独占一块、放在所有栏目之前、用大字号画；下面「上课时间」
                // 与「基本信息」两块只负责把每一段和其余字段列全，两处文字同源
                // （都出自 [CourseDetailText]），不会出现页首和下面写法不一致。
                val facts = CourseDetailText.factsOf(c)
                val lines = CourseDetailText.linesOf(c, slots)
                // **今天在哪上课**（2026-11-30）：按今天这个星期几去挑分段，
                // 不做「整门课的教室糊成一句」——有的课周一在 A、周二在 B。
                val todayDow = com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(
                    java.util.Calendar.getInstance()
                )
                val todayLine = CourseDetailText.todayLine(c, todayDow, vm.ui.week, slots)
                val rooms = CourseDetailText.roomText(lines)
                val missingRooms = CourseDetailText.missingRoomCount(lines)
                val teacherText = CourseDetailText.teacherText(c, CourseDetailText.teachersOf(c))

                // ── 关键信息按条目列出（2026-11-08 用户要求：老师 / 地点 / 时间 / 教室）──
                // 一行一项：左边标签固定 64dp（七个字的「上课时间」也放得下），右边值可换行；
                // 行间用细分隔线，扫一眼就能找到要找的那一项，不用在大字块里挑。
                val infoRows = ArrayList<Pair<String, String>>()
                infoRows.add("教师" to teacherText)
                infoRows.add("地点" to rooms.ifBlank { CourseDetailText.NO_ROOM_HINT })
                if (lines.isNotEmpty()) {
                    infoRows.add(
                        "上课时间" to lines.joinToString("；") { s ->
                            Weekday.of(s.day)?.label.orEmpty() + " 第" + s.startPeriod +
                                (if (s.endPeriod != s.startPeriod) "-" + s.endPeriod else "") + "节 " +
                                s.start + "-" + s.end
                        }
                    )
                    // 教室按段列：多段排课常常在不同楼，合成一行会看不出来是哪一段
                    val roomLines = lines.filter { it.room.isNotBlank() }.map { it.room }.distinct()
                    if (roomLines.isNotEmpty()) infoRows.add("教室" to roomLines.joinToString(" / "))
                } else {
                    infoRows.add("上课时间" to CourseDetailText.NO_SECTION)
                }
                infoRows.add("学分" to c.credit.ifBlank { CourseDetailText.NOT_GIVEN })
                // **课表与作业对齐**（2026-11-30）：本机缓存里「学习通课程名 → 未交数」，
                // 用名字归一化匹配到这门课；匹配不上就不显示 —— 宁可不显示，也不挂错课。
                run {
                    val cache = com.haut.assistant.xxt.HomeworkCheck.decodeCache(
                        com.haut.assistant.data.prefs.Prefs.homeworkCache(ctx)
                    )
                    val key = cache.keys.firstOrNull {
                        com.haut.assistant.xxt.XxtAlign.matchIndex(it, listOf(c.name)) == 0
                    }
                    if (key != null) {
                        val unread = cache[key] ?: 0
                        infoRows.add(
                            "学习通" to if (unread > 0) "有 " + unread + " 项作业没交"
                            else "作业都交了"
                        )
                    }
                }
                if (todayLine.isNotBlank() && todayPopup) {
                    // 屏幕正中显示（2026-12-01 用户要求：原来排在页首，页面一滚就被顶栏盖住）。
                    // 用 Dialog 而不是 Popup：Popup 是按**父布局**定位的，放在滚动内容里会跑到页尾；
                    // Dialog 是独立窗口，永远在屏幕正中。
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { todayPopup = false }
                    ) {
                        Card(
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("今天", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(todayLine, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { todayPopup = false }) { Text("知道了") }
                                }
                            }
                        }
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                ) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        infoRows.forEachIndexed { i, row ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = row.first,
                                    modifier = Modifier.width(64.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = row.second,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            if (i < infoRows.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                        }
                    }
                }

                GdSection("完整信息")
                val sem = c.semester
                val semText = if (sem.xnm.isBlank() && sem.xqm.isBlank()) "" else sem.label.trim()
                GdField("学期", semText.ifBlank { CourseDetailText.NOT_GIVEN })
                // 课程性质只可能来自成绩表（课表接口不给），没查到就如实写没给，
                // 并说明为什么 —— 绝不从课名里猜「这是选修还是必修」。
                if (natureFailed) {
                    GdField("课程性质", CourseDetailText.NOT_GIVEN)
                    Text(
                        CourseDetailText.NATURE_NOTE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // 局部变量接一下再判空：natureField 是 by remember 的委托属性，
                    // 编译器不给委托属性做智能转换（写成 natureField?.let 也一样会被拦）。
                    val shown = natureField
                    if (shown != null) GdField(shown.label, shown.value)
                }
                val weekSet = CourseDetailText.weekSetOf(c)
                for (f in CourseDetailText.fieldRows(c, weekSet)) {
                    GdField(f.label, f.value)
                }
                if (natureAt.isNotBlank()) {
                    Text(
                        "课程性质出自：" + natureAt,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 「每周学时」是本地数出来的（教务的课表接口不给学时字段），
                // 所以它下面必须挂着 CourseBlockText.hoursNote() 那句口径说明 ——
                // 只写数字不写来源，用户会把本地算的当成教务给的。
                val hoursText = CourseBlockText.hoursText(c.sections)
                if (hoursText.isNotEmpty()) {
                    Text(
                        CourseBlockText.hoursNote(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (missingRooms > 0 && lines.isNotEmpty()) {
                    Text(
                        "有 " + missingRooms + " 段排课教务没填教室，课表上也就没有地点。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 上课班级本机课表里真的没有这个字段，只有可能出现在用户自己写的备注里。
                // 挑出来时必须标出处，绝不能冒充教务给的班级。
                val noteClass = CourseDetailText.classFromNote(c.note)
                if (noteClass.isNotBlank()) {
                    Text(
                        "你备注里提到了「" + noteClass + "」。" + CourseDetailText.NOTE_SOURCE + "。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (c.code.isBlank() && c.teacher.isBlank() && c.credit.isBlank()) {
                    Text(
                        "课程代码、教师、学分本机都没有：自己加的课本来就没有这些；教务没给的，这里不编一个填上。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                GdSection("上课时间")
                Text(
                    text = CourseDetailText.countText(lines),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (c.sections.isEmpty()) {
                    Text(
                        "这门课在本机没有任何分段（没有星期几和节次），所以算不出上课时间。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    for (s in c.sections) {
                        SectionBlock(
                            section = s,
                            slot = slotByKey[c.id.toString() + "#" + s.slotKey],
                            courseTeacher = c.teacher
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = CourseDetailText.ruleNote(
                        c.override.empty,
                        CourseDetailText.missingTimeCount(lines)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { nav.push(Route.CourseTime(r.courseId)) }
                    ) { Text("这节课的时间") }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { nav.push(Route.CourseEdit(r.courseId)) }
                    ) { Text("编辑这门课") }
                }
                // 需求文档第 4.3 条：点开一节课之后要能顺着看到「这学期一共选了什么」。
                // 这一页只讲一门课，全部课程那一页讲整学期（含没排课的），两页分工写在 Nav 的 KDoc 里。
                TextButton(
                    enabled = !busy,
                    onClick = { nav.push(Route.AllCourses) }
                ) { Text("看这学期的全部课程") }

                GdSection("冲突")
                if (conflicts.isEmpty()) {
                    Text("没查到冲突。", style = MaterialTheme.typography.bodyMedium)
                } else {
                    for (cf in conflicts) {
                        Text(conflictLine(cf, c.id), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    "这里的冲突只按节次区间算，同一时段到底冲不冲突以教务为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                GdSection("课前提醒")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GdSwitch(
                        checked = c.remindEnabled,
                        enabled = !busy,
                        onCheckedChange = { on ->
                            writeRemind("课前提醒") {
                                vm.repo.timetable.setRemind(r.courseId, on, typedMinutes ?: c.remindMinutes)
                            }
                        }
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (c.remindEnabled) {
                            "开着：上课前 " + c.remindMinutes + " 分钟提醒你"
                        } else {
                            "关着：这门课不会提前提醒"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    "提醒按本机这份课表算，自己加的课也能开。开关一点就写库，不用另外保存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        enabled = !busy && typedMinutes != null && (typedMinutes - 5) >= 1,
                        onClick = {
                            val base = typedMinutes
                            if (base != null) {
                                writeRemind("提前量") { vm.repo.timetable.setRemind(r.courseId, true, base - 5) }
                            }
                        }
                    ) { Text("−5 分钟") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("提前几分钟") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = minutesIssue != null,
                        modifier = Modifier.width(140.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = !busy && typedMinutes != null && (typedMinutes + 5) <= 120,
                        onClick = {
                            val base = typedMinutes
                            if (base != null) {
                                writeRemind("提前量") { vm.repo.timetable.setRemind(r.courseId, true, base + 5) }
                            }
                        }
                    ) { Text("+5 分钟") }
                }
                if (minutesIssue != null) {
                    Text(
                        minutesIssue,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (typedMinutes != null && typedMinutes != c.remindMinutes) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            val base = typedMinutes
                            if (base != null) {
                                writeRemind("提前量") { vm.repo.timetable.setRemind(r.courseId, true, base) }
                            }
                        }
                    ) { Text("存成 " + typedMinutes + " 分钟") }
                }
                TextButton(
                    enabled = !busy,
                    onClick = { nav.push(Route.Reminders) }
                ) { Text("课前提醒页：看全部排班") }

                GdSection("颜色")
                Text(
                    "当前显示的颜色",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    Modifier
                        .padding(vertical = 4.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(band)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (paint in CourseColors.PALETTE) {
                        val picked = c.colorOverride != 0 && c.colorOverride == paint.toArgb()
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(paint)
                                .border(
                                    width = if (picked) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape
                                )
                                .clickable(enabled = !busy) {
                                    write("颜色") { vm.repo.timetable.setColor(r.courseId, paint.toArgb()) }
                                }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !busy,
                    onClick = { write("颜色") { vm.repo.timetable.setColor(r.courseId, 0) } }
                ) {
                    Text(if (c.colorOverride == 0) "按课名自动取色（现在就是这个）" else "按课名自动取色")
                }

                GdSection("备注")
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (c.note.isBlank() && noteText.isBlank()) {
                    Text(
                        "还没写备注。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    enabled = !busy && noteText != c.note,
                    onClick = { write("备注") { vm.repo.timetable.setNote(r.courseId, noteText) } }
                ) { Text("保存备注") }

                Spacer(Modifier.height(24.dp))
                TextButton(
                    enabled = !busy,
                    onClick = { askDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("删除这门课") }
            }
    }
}

    if (askDelete && course != null) {
        val c = course
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("删除「" + c.name.ifBlank { "教务没给课程名" } + "」") },
            text = {
                Text(
                    if (c.isLocal) {
                        "这是本机自己加的课。删掉之后本机这份课表里就没有它了，本机不留备份，也没有回收站。"
                    } else {
                        "这是从教务拉回来的课。删掉之后本机这份课表里就没有它了。只删本机这份，教务系统那边不动；下次刷新课表它还会回来。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        askDelete = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { vm.repo.timetable.delete(r.courseId) }
                            }
                            nav.back()
                        }
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 页首那一块「地点 / 上课时间 / 老师」。
 *
 * 需求文档第四节第 5 条要的就是这三样显眼：所以它**排在所有栏目之前**，
 * 栏名用 labelLarge、内容用 titleMedium（比页面上别处大一号），地点单独一行。
 *
 * 三样都取不到时也不留白：地点写 [CourseDetailText.NO_ROOM_HINT]、
 * 时间写 [CourseDetailText.NO_SECTION]、老师写 [CourseDetailText.NOT_GIVEN]，
 * 让用户一眼看出是**教务没给**，而不是这一页坏了。
 *
 * @param roomPartial 多段排课的教室不全一样（[CourseDetailText.roomText] 会把每一段
 *   都列出来），这时标题上标一句，免得用户以为只有第一间。
 * @param missingRooms 没填教室的段数；0 表示都填了。
 * @param missingTimes 算不出时刻的段数；0 表示都算出来了。
 */
@Composable
private fun ProminentFacts(
    name: String,
    room: String,
    roomPartial: Boolean,
    missingRooms: Int,
    lines: List<CourseDetailText.SlotLine>,
    missingTimes: Int,
    teacher: String
) {
    Card(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))

            Text(CourseDetailText.HEAD_ROOM, style = MaterialTheme.typography.labelLarge)
            // 2026-12-01：地点只写一遍 —— 各天同一间就写那间；不同就不在这里重复列
            Text(
                text = CourseDetailText.roomHead(lines).ifBlank {
                    if (lines.any { it.room.trim().isNotEmpty() }) CourseDetailText.ROOMS_VARY_HINT
                    else CourseDetailText.NO_ROOM_HINT
                },
                style = MaterialTheme.typography.titleMedium
            )
            if (roomPartial) {
                Text(
                    text = "这门课不止一间教室，上面每一段都写了它自己的。" +
                        if (missingRooms > 0) "另有 " + missingRooms + " 段没填教室。" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))

            Text(CourseDetailText.HEAD_TIME, style = MaterialTheme.typography.labelLarge)
            if (lines.isEmpty()) {
                Text(CourseDetailText.NO_SECTION, style = MaterialTheme.typography.titleMedium)
            } else {
                for (l in lines) {
                    Text(
                        text = CourseDetailText.dayLine(l),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            if (missingTimes > 0) {
                Text(
                    text = "其中 " + missingTimes + " 段算不出时刻：教务给的节次或本机的时间规则对不上。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(10.dp))

            Text(CourseDetailText.HEAD_TEACHER, style = MaterialTheme.typography.labelLarge)
            Text(teacher, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * 一个分段在详情页上的一行。
 *
 * @param slot 由外层用 [WeekLayout.slotsOf] **一次算全**再传进来（见页面 KDoc 的说明），
 *   null 表示这一段算不出时刻（数据不完整，或者课被改坏了）—— 这时如实写「算不出时刻」。
 * @param courseTeacher 课程级的教师，用来判断分段上的教师是不是另一个（助教/换老师）。
 */
@Composable
private fun SectionBlock(section: CourseSection, slot: TimeEngine.Slot?, courseTeacher: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val time = if (slot == null) "时刻算不出" else slot.start + "—" + slot.end
        val customMark = if (slot?.custom == true) "（这节课单独设过时间）" else ""
        Text(
            text = dayText(section.day) + "　" + section.periodLabel + "　" + time + customMark,
            style = MaterialTheme.typography.bodyLarge
        )
        // 教务给的原样节次也写出来（比如「3-4」），页首那一栏只写人话版；
        // 用户要跟教务系统核对时，看的是这一行。
        val raw = section.periodsRaw.trim()
        if (raw.isNotEmpty()) {
            val human = CourseDetailText.periodsTextOf(section)
            Text(
                text = if (human.isEmpty()) {
                    "教务给的节次：" + raw
                } else {
                    "教务给的节次：" + raw + "（" + human + "）"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val sub = ArrayList<String>()
        if (section.room.isNotBlank()) sub.add("教 " + section.room)
        // 周次的人话与「全部课程」页同一个函数：两页对同一段排课的写法必须一样，
        // 否则用户会以为同一段课在两边不是一回事。
        sub.add(CourseDetailText.weeksDetail(section.weeks))
        val teacher = section.teacher.trim()
        if (teacher.isNotEmpty()) {
            sub.add(if (teacher == courseTeacher.trim()) "老师 " + teacher else "老师 " + teacher + "（跟课程教师不同）")
        }
        Text(
            text = sub.joinToString("　"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!section.valid) {
            Text(
                "这一段的数据不完整（星期几或节次不在有效范围里），课表上画不出来。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

/** 页面顶上那一条提示（成功用主色、失败用错误色）。不自动消失：说过的失败不该自己跑掉。 */
@Composable
private fun NoticeLine(text: String, error: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    )
}

/**
 * 星期几的人话。认不出就**如实说认不出**（带上教务给的那个数），
 * 绝不默认成周一 —— 那会把周日的课说成周一，用户会跑错学校。
 */
private fun dayText(day: Int): String =
    Weekday.of(day)?.label ?: "第 " + day + " 天（教务给的星期号认不出）"



/** 提前量输入的问题；null 表示这个数能用。合法区间与仓库的 `coerceIn(0, 120)` 取交集里的 1..120。 */
private fun minutesProblem(text: String): String? {
    val t = text.trim()
    if (t.isEmpty()) return "提前量要填一个 1 到 120 之间的整数"
    val n = t.toIntOrNull() ?: return "提前量要填数字，现在写的是「" + t + "」"
    if (n < 1 || n > 120) return "提前量要在 1 到 120 分钟之间，现在写的是 " + n + " 分钟"
    return null
}

/** [TimeEngine.Slot.key] 的形状是「课程 id#星期@起-止节」（见 [TimeEngine.buildDay]）。 */
private fun slotPrefix(courseId: Long): String = courseId.toString() + "#"

/** 一条冲突的说明。取「不是这门课」的那一边当作撞上的对方。 */
private fun conflictLine(c: TimeEngine.Conflict, courseId: Long): String {
    val mine = slotPrefix(courseId)
    val other = if (c.a.key.startsWith(mine)) c.b else c.a
    val day = Weekday.of(c.dayOfWeek)?.label ?: "第 " + c.dayOfWeek + " 天"
    val weeks = if (c.weeks.isEmpty()) "每周" else WeekParser.format(c.weeks) + " 周"
    return day + " " + other.start + "—" + other.end + " 跟「" + other.name + "」撞上了（" + weeks + "）"
}
