package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.db.ScheduleEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.Notifications
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.export.ExportWriter
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.CalendarText
import com.haut.assistant.net.api.TimetableApi
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.timetable.EventLayer
import com.haut.assistant.ui.timetable.ScheduleEditDialog
import com.haut.assistant.ui.timetable.ScheduleLayer
import com.haut.assistant.ui.timetable.WeekGrid
import com.haut.assistant.ui.timetable.WeekLayout
import com.haut.assistant.ui.timetable.todayColumnForWeek
import com.haut.assistant.widget.TimetableWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 课表页（一级 Tab）。
 *
 * ## 数据的真相在本地
 * 屏幕上显示的课**全部来自 Room**（`observeCourses` 的 Flow），刷新只是把教务的课
 * 覆盖进 Room（[com.haut.assistant.data.repo.TimetableRepo.replaceRemote]）。
 * 所以断网、没登录、没有 Cookie 时这一页照样显示上次拉到的课表 —— 「有旧数据就先给旧的」
 * 是可接受的吗？**不是**：网页版会话过期时用户看到的也是旧课表，这不是 bug；
 * 但刷新失败必须**明说失败原因**（见下面的提示条），不许把失败说成「已是最新」。
 *
 * ## 手动加的课不会被覆盖
 * `replaceRemote` 只清 `isLocal = false` 的那部分（见它的 KDoc），用户自己加的课、
 * 改过的提醒、手选的颜色都会留下来。
 */
@Composable
fun TimetableScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    var starredIds by remember(accountId) { mutableStateOf(Prefs.starredCourseIds(ctx, accountId)) }
    val semester = vm.ui.semester
    val week = vm.ui.week
    val rule = vm.ui.timeRule

    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var termMenuOpen by remember { mutableStateOf(false) }
    var conflicts by remember { mutableStateOf<List<TimeEngine.Conflict>>(emptyList()) }
    var showConflicts by remember { mutableStateOf(false) }
    var weekHelpOpen by remember { mutableStateOf(false) }
    // 「显示课间」开关：初值取用户上次的选法（Prefs 里默认是开）。改动即写进偏好，
    // 下一次进这一页、以及别的会读这个偏好的地方（桌面小组件导出图）看到的都是同一份选择。
    var showBreaks by remember { mutableStateOf(Prefs.showBreaks(ctx)) }
    // 「显示校历事件」开关（第 13 项）：默认开（Prefs 里就是 true）。关掉时这一页
    // **一个像素都不画** —— 不是画成灰的、也不是留着位置：整天事件与时段事件两条路都拿到空表，
    // 课表与开关打开时逐字逐像素一样。改动即写进偏好。
    var showEvents by remember { mutableStateOf(Prefs.showCalendarEvents(ctx)) }
    // 用户日程（与课程、校历事件分开存），默认只显示当前账号的。
    var schedules by remember { mutableStateOf<List<ScheduleEntity>>(emptyList()) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var scheduleAddOpen by remember { mutableStateOf(false) }
    var scheduleEdit by remember { mutableStateOf<ScheduleEntity?>(null) }

    // 校历事件（考试周、运动会…）：**只读本机缓存**，这一页绝不去教务拉 ——
    // 拉校历是「校历」那一页的事（那边有刷新按钮，也会在失败时说清失败原因）。
    // 这里读它只是为了让网格上对应那几天能标出事件名。
    var events by remember(accountId) { mutableStateOf<List<CalendarText.Event>>(emptyList()) }
    // 点开的那一天（1..7）；0 = 没点开
    var eventDay by remember { mutableStateOf(0) }

    // 只按账号重读，**不挂周次**：校历事件是整个学期的，切一周重读一次本机缓存
    // 既多一次 IO，又会让 events 换一个列表实例（内容一模一样），角标与七天表头跟着白算一遍。
    // 真正随周次变的只是「这一周是哪几天」，那一步在下面 eventsByDay 里按 weekMonday 算。
    LaunchedEffect(accountId) {
        events = withContext(Dispatchers.IO) {
            runCatching { vm.repo.calendar.events(accountId) }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(accountId) {
        vm.repo.timetable.observeSchedules(accountId).collect { schedules = it }
    }

    // 这一周到底是哪几天：优先用户手填的「本学期第一周的周一」，没填就用学期起始日
    // （与桌面小组件 resolveWeek 同一套口径）。两个都没有时是空串 ⇒ 一个字都不标。
    //
    // **没定过时不要求用户先去「校历」页点一下**：教务把学期起止写在首页那两段区域
    // HTML 里（`CalendarText.termRange`），这里让 ViewModel 拉一次、换算成「第一周的周一」
    // 落盘（见 [RootViewModel.ensureFirstMonday]）。值一落盘，上面那两个 remember 与
    // 下面那个跳周的 LaunchedEffect 就跟着重算 —— 一进课表就落在本周。
    // 拿不到（没登录 / 网络不通 / 教务没写学期范围）就保持空串，此时**不猜**：
    // 界面照旧弹「怎么定位到本周」那段说明，让用户自己看一眼再手翻。
    var firstMondayStored by remember(accountId) { mutableStateOf(Prefs.firstMonday(ctx)) }
    LaunchedEffect(accountId) {
        if (firstMondayStored.isBlank()) {
            val got = withContext(Dispatchers.IO) { vm.ensureFirstMonday() }
            if (got.isNotBlank()) firstMondayStored = got
        }
    }
    val firstMonday = firstMondayStored.ifBlank { semester.startDate }
    val weekMonday = remember(week, firstMonday) {
        CalendarScreenText.mondayOfWeek(week, firstMonday)
    }
    // 表头那行小字：这一周七天的日期（`11/4`）。算不出来就是空表，表头只画星期。
    val dayDates = remember(weekMonday) {
        (0..6).map { off ->
            val full = CalendarScreenText.addDays(weekMonday, off)
            if (full.length >= 10) {
                full.substring(5, 7).trimStart('0') + "/" + full.substring(8, 10).trimStart('0')
            } else ""
        }
    }
    // 校历事件摊成两种东西（判据全在 EventLayer 里，见它的 KDoc）：
    //   · 整天事件 -> 列头上那一行小字（「考试周、运动会等 5 项」）；
    //   · 精确到某天某时间段的事件 -> 像课程一样画进格子里。
    // 关掉开关时两个都是空表：这一层**一个像素都不画**（不画灰的、也不留位置），
    // 表头连那 16dp 都不会加高。weekMonday 是空串（这一周对应哪几天还不知道）时
    // EventLayer 自己会回空表 —— 它认不出日期就不猜，这里不必再判一次、也不该自己猜。
    val eventMarks: Map<Int, EventLayer.DayMark> = remember(events, weekMonday, showEvents) {
        if (showEvents) EventLayer.marks(events, weekMonday) else emptyMap()
    }
    val eventBlocks: List<EventLayer.Block> = remember(events, weekMonday, showEvents, rule) {
        if (showEvents) EventLayer.timedBlocks(events, weekMonday, rule) else emptyList()
    }
    val scheduleBlocks: List<EventLayer.Block> = remember(schedules, week, rule) {
        ScheduleLayer.blocks(schedules, week, rule)
    }

    /**
     * 跳到「今天在的那一周」。
     *
     * 算不出来时（没设第一周周一、学期还没开学、或者早过了 [WeekParser.MAX_WEEKS] 周）
     * **不猜**：把「怎么定位到本周」那段说明摊开，让用户自己看一眼再手翻。
     * 这里不能回退成「第 1 周」——那会把用户丢到学期开头，还让他以为今天是第一周。
     */
    /**
     * 换周次：ViewModel 与偏好一起改。
     *
     * 顶部那两颗箭头、菜单里的「看全部周次」、以及「本周」都走这一个出口 ——
     * 三处各写一遍迟早会漏掉一句 `Prefs.setCurrentWeek`，而课前提醒读的正是那个偏好。
     */
    fun goWeek(w: Int) {
        vm.setWeek(w)
        Prefs.setCurrentWeek(ctx, w)
    }

    fun jumpToThisWeek() {
        val w = TimeEngine.weekOf(firstMonday, TimeEngine.today())
        if (w <= 0) {
            weekHelpOpen = true
            return
        }
        // 用户明确点了「本周」，这一周就是他要看的：记进偏好（与翻周次的箭头一致）。
        goWeek(w)
    }

    // 进课表就落在今天在的那一周：不用先手翻十几次。
    // 只在**真算得出**周次、而且跟现在显示的不是同一周时才动；算不出来就保持原样。
    // 这里**故意不写回偏好**：自动定位是「这一页打开时怎么看」，不是用户的选择，
    // 写回去会覆盖他上次存的周次，而课前的提醒（ClassReminder）也会读那个偏好
    // （它算第一周用的是另一套优先级），两边容易被这个自动写入搞成差一周。
    LaunchedEffect(firstMonday) {
        val w = TimeEngine.weekOf(firstMonday, TimeEngine.today())
        if (w > 0 && w != week) vm.setWeek(w)
    }

    // 首帧空态（2026-12-10，9.46 交接文档记的那条）：
    // Room 的 Flow 在查询回来之前一帧数据都没有，`collectAsState(initial = emptyList())`
    // 于是先把「还没有拉过课表 / 0 门课」画出来，冷启动时会假空 2~4 秒。
    // 这里自己收：**null = 还没读到**，空表 = 真的一门课都没有 —— 两件事不许混。
    var allOrNull by remember(accountId) { mutableStateOf<List<Course>?>(null) }
    LaunchedEffect(accountId) {
        vm.repo.timetable.observeCourses(accountId).collect { allOrNull = it }
    }
    // 光有 null 哨兵不够：账号还没读出来时 accountId 是 0，查询账号 0 的课**本来就返回空表**，
    // 那一帧会被当成「真没有课」（横屏旋转后复现过）。所以要同时要求 accountId > 0。
    val loaded = allOrNull != null && accountId > 0L
    val all = allOrNull ?: emptyList()
    val courses = remember(all, semester.key) {
        all.filter { it.semester.key == semester.key }
    }

    val cells = remember(courses, week, rule) { WeekLayout.cells(courses, week, rule) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // 今天那一列只在**正看着本周**时才标（判据在 todayColumnForWeek）：
    // 翻到第 20 周还把星期三写成「今三」，等于指着别的日期说那就是今天。
    val nowWeek = remember(firstMonday) { TimeEngine.weekOf(firstMonday, TimeEngine.today()) }
    val today = remember(nowWeek, week) { todayColumnForWeek(nowWeek, week) }

    // 冲突是拿「本地这门课的周次」算出来的，跟课表格用的是同一份数据；
    // 放在 IO 上算，因为它是逐个分段解析周次字符串，课多的时候不是零开销。
    LaunchedEffect(courses, week) {
        conflicts = withContext(Dispatchers.IO) {
            runCatching {
                vm.repo.timetable.findConflicts(ctx, accountId, week.takeIf { it > 0 })
            }.getOrDefault(emptyList())
        }
    }

    fun pull() {
        if (busy) return
        val session = vm.sessions.current()
        if (session == null) {
            notice = "还没有登录，先把账号登录上再拉课表。本机现有的课表不受影响。"
            return
        }
        busy = true
        notice = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { TimetableApi(session).fetch(semester) }
                    .getOrElse { NetResult.Failed("拉取课表时出了意外：" + it.message, it) }
            }
            // 用 valueOrNull 读数据而不是 `is NetResult.Ok -> r.data`：
            // `is` 检查不细化泛型实参，`r.data` 会退化成 Any（详见 NetBodies.kt 的注释）。
            val data: List<Course>? = result.valueOrNull()
            if (data != null) {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { vm.repo.timetable.replaceRemote(accountId, data, semester) }
                        .getOrElse { null }
                }
                notice = when {
                    saved == null -> "课表拉回来了 ${data.size} 门，但存进本机失败了，请再试一次。"
                    data.isEmpty() -> "教务这门学期一节没排课（不是拉取失败）。"
                    else -> "已更新：教务给了 ${data.size} 门课。本机自己加的课没有被覆盖。"
                }
                vm.markLoggedIn()
                // 「最近一次同步」记的是**真的从教务拿到课表、并且成功存进了本机**的时刻：
                // 存本机失败（saved == null）时不算同步过 —— 否则个人主页上那句「最近一次同步」
                // 就是假话。没登录（上面直接 return）与拉取失败（走下面的 else）两条路都到不了这里。
                if (saved != null) vm.touchSync()
                // 存进去的是本版解析器的结果，把版本号一起写上：以后再改解析口径时，
                // 靠它判断本机这份课表要不要重拉（见 Prefs.WEEK_PARSER_VERSION）。
                if (saved != null) Prefs.setWeekParserVersion(ctx, Prefs.WEEK_PARSER_VERSION)
                // 课表变过之后把系统闹钟重排一遍：本机这门课的提醒设置没变，
                // 但它挂在哪一天/哪一节可能变了，不重排就会在旧时刻响。
                withContext(Dispatchers.IO) {
                    runCatching { com.haut.assistant.reminder.ClassReminder.syncNow(ctx, accountId) }
                }
                // 桌面小组件显示的也是这份课表，一并让它重算。
                TimetableWidget.refreshQuietly(ctx)
            } else {
                // 失败路径必须说失败，而且要说清是哪一种（对面拒绝 vs 网络不通）。
                if (result is NetResult.NeedLogin) vm.onNeedLogin(result.hint)
                notice = "刷新没成功：" + result.message("未知原因") + "　上面显示的仍是本机存着的课表。"
            }
            busy = false
        }
    }

    // 2026-10-22：周次解析器换了一版，旧版存进 Room 的周次是错的 —— 周二晚那门大学英语（一）
    // 的 zcd 是「9周,12周,15-17周(单)」，旧实现存成了「15,17」，第 9 周与第 12 周整段丢失，
    // 用户报的就是「第九周晚上应该有课，软件里没有」。
    // Room 里没有原始 zcd 可供就地重算，只能重新从教务拉一次覆盖。
    // 这里做一次性自动重拉：本机版本号还没追平就先试一次，拉成功会写版本号
    // （见上面 pull 里的 setWeekParserVersion），之后不再自动拉。
    // 拉失败不写版本号 ⇒ 下次进这一页会再试一次，直到追平为止。
    var weekFixTried by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId, courses.size) {
        if (weekFixTried) return@LaunchedEffect
        if (courses.isEmpty()) return@LaunchedEffect
        if (Prefs.weekParserVersion(ctx) >= Prefs.WEEK_PARSER_VERSION) return@LaunchedEffect
        weekFixTried = true
        pull()
    }

    /**
     * 导出课表 PDF。需求文档第 4.4 条要的是**两份**：
     *   · 当前周：白纸黑字的一张表，抬头写着学期与第几周（[allWeeks] = false）；
     *   · 全部课表：一学期所有分段叠在一起，**每一行带周次**，一眼能看出哪门课上哪几周
     *     （[allWeeks] = true）。
     *
     * 课表现在看的就是「全部」的时候，「当前周」那份无从谈起（[week] <= 0 表示不按周过滤），
     * 这时按「全部课表」导并在提示里说明 —— 比导出一份和按下按钮时不符的东西强。
     */
    fun exportPdf(allWeeks: Boolean) {
        if (courses.isEmpty()) {
            notice = "本机这个学期还没有课，没有可导出的课表。"
            return
        }
        val all = allWeeks || week <= 0
        val who = vm.ui.accountName.ifBlank { vm.ui.studentNo }
        val title = if (all) "全部课表" else "第 " + week + " 周课表"
        notice = if (all) "正在导出全部课表 PDF…" else "正在导出本周课表 PDF…"
        scope.launch {
            val doc = com.haut.assistant.export.DocBuild.timetable(
                courses = courses,
                rule = rule,
                // week <= 0 = 不按周过滤，一学期所有分段都在里面
                week = if (all) 0 else week,
                accountLabel = who,
                semesterLabel = semester.label.trim(),
                // 全部课表那份必须带周次列，本周那份不带（理由见 DocBuild.timetable 的 KDoc）
                withWeeks = all
            )
            val outcome = withContext(Dispatchers.IO) { ExportWriter.writeDoc(ctx, doc, title) }
            when (outcome) {
                is ExportWriter.Outcome.Ok -> {
                    val f = outcome.file
                    val extra = if (outcome.note.isBlank()) "" else outcome.note
                    var note = "已经导出${outcome.what}（${f.name}，${ExportWriter.sizeText(f.length())}）。$extra"
                    if (all && !allWeeks) {
                        note += " 课表现在看的是「全部」周，所以这份是全部课表。"
                    }
                    val mime = if (outcome.what == "PDF") ExportWriter.MIME_PDF else ExportWriter.MIME_PNG
                    val intent = ExportWriter.shareIntent(ctx, f, mime)
                    val opened = intent != null && runCatching { ctx.startActivity(intent) }.isSuccess
                    note += if (opened) {
                        "分享面板里可以存到「文件」或直接发给别人。"
                    } else {
                        " 但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                    }
                    notice = note
                }
                is ExportWriter.Outcome.Fail -> notice = "导出课表 PDF 失败：" + outcome.message
            }
        }
    }

    /**
     * **导出课表 JSON**（2026-11-30）。
     *
     * 写进系统「下载」目录（走 LogExport，Android 10+ 不需要任何权限），
     * 名字带学期与时间，换手机时不容易拿混。
     */
    fun exportJson() {
        if (courses.isEmpty()) {
            notice = "本机这个学期还没有课，没有可导出的课表。"
            return
        }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
            .format(java.util.Date())
        val text = com.haut.assistant.timetable.TimetableJson.encode(
            courses = courses,
            semester = semester,
            exportedAt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                .format(java.util.Date())
        )
        val name = "课表-" + semester.label.trim().ifBlank { "本学期" } + "-" + stamp + ".json"
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                com.haut.assistant.ui.common.LogExport.writeText(ctx, name, text)
            }
            notice = if (path == null)
                "写不进下载目录（可能是存储空间不足）。"
            else
                "已导出 " + courses.size + " 门课到 " + path + "（在系统「下载」里，可以再导回来）"
        }
    }

    // **导入课表 JSON**（2026-11-30）：读完按「名字 + 老师 + 分段」去重，
    // 已经在的不重复加；导入的一律标成本地课，从教务重拉课表时不会被删。
    val jsonPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri: android.net.Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (text == null) {
                notice = "这个文件读不出来（可能没给读权限）。"
                return@launch
            }
            val parsed = withContext(Dispatchers.IO) {
                com.haut.assistant.timetable.TimetableJson.decode(String(text, Charsets.UTF_8))
            }
            if (parsed.courses.isEmpty()) {
                notice = parsed.note
                return@launch
            }
            val accountIdNow = accountId
            val fresh = com.haut.assistant.timetable.TimetableJson.freshOnly(courses, parsed.courses)
            if (fresh.isEmpty()) {
                notice = "这份文件里的 " + parsed.courses.size + " 门课都已经在课表里了，没有新增。"
                return@launch
            }
            val done = withContext(Dispatchers.IO) {
                var ok = 0
                for (c in fresh) {
                    val r = runCatching { vm.repo.timetable.upsert(c, accountIdNow) }
                    if (r.isSuccess) ok++
                }
                ok
            }
            notice = "已导入 " + done + " 门课（跳过 " + (parsed.courses.size - done) +
                " 门重复或写不进去的）。" + parsed.note
        }
    }

    /**
     * 导出 .ics（2026-11-30）。
     *
     * 学期起始日期不知道时**不导**：没有起始日期就算不出「第 N 周是几月几号」，
     * 硬导只会把课写到错的日期上。
     */
    fun exportIcs() {
        if (courses.isEmpty()) {
            notice = "本机这个学期还没有课，没有可导出的课表。"
            return
        }
        val start = semester.startDate.trim()
        val startDate = runCatching { java.time.LocalDate.parse(start) }.getOrNull()
        if (startDate == null) {
            notice = "还不知道这一学期哪天开学（课表页设一下学期起始），算不出第几周是哪天，先不导。"
            return
        }
        val weeks = 20
        val events = com.haut.assistant.timetable.IcsExport.events(
            courses = courses, rule = rule, semesterStart = startDate, weeks = (1..weeks).toList()
        )
        if (events.isEmpty()) {
            notice = "按现在的课表与周次一条事件都排不出来，先看看课表的周次对不对。"
            return
        }
        val text = com.haut.assistant.timetable.IcsExport.build(events)
        val name = "课表-" + semester.label.trim().ifBlank { "本学期" } + ".ics"
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                com.haut.assistant.ui.common.LogExport.writeText(ctx, name, text)
            }
            notice = if (path == null) "写不进下载目录（可能空间不足）。"
            else com.haut.assistant.timetable.IcsExport.summary(events.size, courses.size, weeks) +
                "，已写到 " + path + "：在文件管理器里点它就能导入日历。"
        }
    }

    fun exportImage() {
        if (courses.isEmpty()) {
            notice = "本机这个学期还没有课，没有可导出的课表。"
            return
        }
        val who = vm.ui.accountName.ifBlank { vm.ui.studentNo }
        val subtitle = listOf(who, semester.label.trim(), WeekLayout.weekLabel(week))
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("　")
        notice = "正在导出课表图片…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                ExportWriter.writeTimetableImage(
                    ctx = ctx,
                    courses = courses,
                    rule = rule,
                    week = week,
                    title = "课表",
                    subtitle = subtitle,
                    footer = com.haut.assistant.export.DocBuild.timetableFooter(who),
                    // 导出的是一周课表：只在「看的是本周」时标出今天
                    todayDay = if (week <= 0) today else 0
                )
            }
            when (outcome) {
                is ExportWriter.Outcome.Ok -> {
                    val f = outcome.file
                    var note = "已经导出课表图片（${ExportWriter.sizeText(f.length())}）：${f.name}。"
                    val intent = ExportWriter.shareIntent(ctx, f, ExportWriter.MIME_PNG)
                    val opened = intent != null && runCatching { ctx.startActivity(intent) }.isSuccess
                    note += if (opened) {
                        "分享面板里可以存到「文件」或发给别人。"
                    } else {
                        "但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                    }
                    notice = note
                }
                is ExportWriter.Outcome.Fail -> notice = "导出课表图片失败：" + outcome.message
            }
        }
    }

    GdPage(
        // 顶栏**不写页名**：底部那颗 tab 已经写着「课表」，同一屏里再写一遍是重复信息，
        // 还白占窄屏上一整行的宽度。这一页的顶栏只干两件事：刷新、更多。
        title = "",
        // 一级 Tab 页不画返回箭头（这一页是导航的根，没有「上一页」可回）。
        onBack = null,
        // 顶栏压到 36dp（2026-12-03 用户截图：原来那块蓝从状态栏压到周次条，太高）。
        // 只留「刷新 / 更多」两颗图标，周次条紧贴上来。
        compactBar = true,
        compactBarHeight = 36.dp,
        actions = {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = { pull() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新课表")
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // 这一份菜单里**不许出现顶部那一栏已经有了的功能**（第 3 项）：
                    //   · 「手动加一门课」删掉了 —— 右下角那颗 ＋ 就是它。同一屏两处入口，
                    //     用户还得先想一下「这两颗是不是做同一件事」；
                    //   · 刷新在顶栏那颗 ⟳ 上（这里没有，也不再放一颗重复的）；
                    //   · 「全部周次」从顶部那一栏**搬到这里**：它是偶尔换一次的看表方式，
                    //     而顶部那一栏要留给每次都用得到的周次箭头与「本周」——
                    //     窄屏上六件东西并排一定会把最右边那颗挤出屏幕。
                    DropdownMenuItem(
                        text = { Text("看全部周次（不按周过滤）") },
                        onClick = { menuOpen = false; goWeek(0) }
                    )
                    // 两个显示开关放在菜单里，理由同上：它们只影响下面这张表怎么画，
                    // 两颗 Switch 并排要占掉 140dp 左右，塞进顶部那一栏就是「有控件被裁掉」。
                    // Switch 的 onCheckedChange 传 null：整行才是点击目标，
                    // 免得用户点在一行里但没点到开关上时什么都不发生。
                    DropdownMenuItem(
                        text = { Text("显示课间行") },
                        onClick = {
                            menuOpen = false
                            showBreaks = !showBreaks
                            Prefs.setShowBreaks(ctx, showBreaks)
                        },
                        trailingIcon = { GdSwitch(checked = showBreaks, onCheckedChange = null) }
                    )
                    DropdownMenuItem(
                        text = { Text("显示校历事件") },
                        onClick = {
                            menuOpen = false
                            showEvents = !showEvents
                            Prefs.setShowCalendarEvents(ctx, showEvents)
                        },
                        trailingIcon = { GdSwitch(checked = showEvents, onCheckedChange = null) }
                    )
                    // 下面这些是**这一页自己的事**（看表方式、单位说明、导出），所以留着。
                    // 「课前提醒」「抢课任务」「抢课设置」原来也在这一份菜单里，现在删了（第 3/15 项）：
                    // 它们是**别处的页**，在「更多」那一栏里各有一个入口（一个功能只留一个入口），
                    // 这里再放一份只会让人以为点进去看的是课表相关的东西。
                    DropdownMenuItem(
                        // 上课倒计时（2026-11-08）：通知栏常驻一条「还有 N 分钟上课」
                        text = {
                            Text(
                                if (Prefs.classCountdownOn(ctx)) "关闭上课倒计时（通知栏那条）"
                                else "开启上课倒计时（通知栏常驻）"
                            )
                        },
                        onClick = {
                            menuOpen = false
                            val on = Prefs.classCountdownOn(ctx)
                            Prefs.setClassCountdownOn(ctx, !on)
                            if (!on) {
                                Notifications.ensureChannels(ctx)
                                com.haut.assistant.notify.ClassCountdownService.start(ctx)
                            } else {
                                com.haut.assistant.notify.ClassCountdownService.stop(ctx)
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("上课时间规则") },
                        onClick = { menuOpen = false; vm.nav.push(Route.TimeRulePage) }
                    )
                    DropdownMenuItem(
                        text = { Text("怎么定位到本周") },
                        onClick = { menuOpen = false; weekHelpOpen = true }
                    )
                    DropdownMenuItem(
                        text = { Text("导出课表图片") },
                        onClick = { menuOpen = false; exportImage() }
                    )
                    DropdownMenuItem(
                        text = { Text("导出本周课表 PDF") },
                        onClick = { menuOpen = false; exportPdf(allWeeks = false) }
                    )
                    DropdownMenuItem(
                        text = { Text("导出全部课表 PDF（带周次）") },
                        onClick = { menuOpen = false; exportPdf(allWeeks = true) }
                    )
                    // **课表 JSON 导入导出**（2026-11-30 用户要求）：
                    // 换手机、发给同学、留一份能再导回来的备份 —— PDF 与图片都做不到这件事。
                    DropdownMenuItem(
                        text = { Text("导出课表 JSON（可再导入）") },
                        onClick = { menuOpen = false; exportJson() }
                    )
                    // **导出到系统日历**（2026-11-30）：导一次，整学期的课就在手机日历里，
                    // 锁屏能提醒、能跨设备同步 —— 这是本应用自己做不到的事。
                    DropdownMenuItem(
                        text = { Text("导出到系统日历（.ics）") },
                        onClick = { menuOpen = false; exportIcs() }
                    )
                    DropdownMenuItem(
                        text = { Text("课表二维码（同学扫一下）") },
                        onClick = { menuOpen = false; vm.nav.push(Route.QrShare) }
                    )
                    DropdownMenuItem(
                        text = { Text("从 JSON 导入课表") },
                        onClick = { menuOpen = false; jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    )
                }
            }
        },
        floatingActionButton = {
            // 底色必须显式给**不透明**的 primary：
            // Material3 的 FAB 默认用 primaryContainer，而主题里那个是带 alpha 的（深色 0.26 / 浅色 0.14），
            // 结果按钮半透明、底下的课表格子直接透上来（2026-11-08 用户报的问题）。
            Box {
                FloatingActionButton(
                    onClick = { addMenuOpen = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "添加日程或课程")
                }
                DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("添加日程") },
                        onClick = {
                            addMenuOpen = false
                            scheduleEdit = null
                            scheduleAddOpen = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("添加课程") },
                        onClick = {
                            addMenuOpen = false
                            vm.nav.push(Route.CourseEdit(0L))
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                // 流玻璃风格：用主题色的低透明渐变铺底，文字与课块仍落在清晰的不透明层上。
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.02f),
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.07f)
                        )
                    )
                )
        ) {
            WeekToolbar(
                semester = semester,
                week = week,
                expanded = termMenuOpen,
                onExpandChange = { termMenuOpen = it },
                onSemester = { s ->
                    vm.setSemester(s)
                    Prefs.saveSemester(ctx, accountId, s)
                    Prefs.setCurSemester(ctx, s)
                    termMenuOpen = false
                },
                onWeek = { w -> goWeek(w) },
                onThisWeek = { jumpToThisWeek() }
            )

            notice?.let { text ->
                NoticeStrip(text = text, onDismiss = { notice = null })
            }

            if (conflicts.isNotEmpty()) {
                ConflictStrip(
                    conflicts = conflicts,
                    onExplain = { showConflicts = true }
                )
            }

            // 一门课都没有的时候**照样画这张表**（第 1 项：没课的时候依旧显示时间）。
            // 从前这一支整块换成居中的空状态（GdEmpty 是 fillMaxSize 的），于是左侧那条
            // 节次时间轴一个像素都没有 —— 而用户打开课表最想知道的往往就是
            // 「现在第几节、几点上课、几点下课」，哪怕这一周（或者这个学期）一节没排。
            // 现在只把提示缩成上面一小块，剩下的高度全给课表：课程格子是空的，时间轴照常。
            if (loaded && courses.isEmpty()) {
                NoCourseHint(
                    title = if (vm.ui.loggedIn) "这门学期还没有课" else "还没有拉过课表",
                    hint = "点下面的按钮，从教务把课表拉下来；也可以用手动加课自己排。" +
                        "本机存的课都在「" + semester.label + "」这一学期里找。" +
                        "下面这张表里没有课格子，但左边每一节的起止时刻照常显示。",
                    onPull = { pull() },
                    compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 520
                )
            }
            // 纵向滚动交给 WeekGrid 自己（它同时管着「打开就定位到今天」与课间行的排布）。
            // 这一层只负责给它高度 —— 它拿 `weight(1f)`，所以上面那块提示不会把它挤没。
            WeekGrid(
                dayDates = dayDates,
                cells = cells,
                rule = rule,
                week = week,
                todayColumn = today,
                dark = dark,
                eventMarks = eventMarks,
                onDayEventClick = { d -> eventDay = d },
                starredIds = starredIds,
                onStarToggle = { c ->
                    if (c.id > 0L) {
                        val on = c.id !in starredIds
                        Prefs.setCourseStarred(ctx, accountId, c.id, on)
                        starredIds = if (on) starredIds + c.id else starredIds - c.id
                    }
                },
                eventBlocks = eventBlocks,
                scheduleBlocks = scheduleBlocks,
                onScheduleClick = { b ->
                    val hit = schedules.firstOrNull { it.id == b.id }
                    if (hit != null) scheduleEdit = hit
                },
                showBreaks = showBreaks,
                onCellClick = { cell -> vm.nav.push(Route.CourseDetail(cell.course.id)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
            // 这里原来还有一行「颜色跟课名绑定…」的颜色说明（LegendRow）。
            // 删掉的理由：配色规则是「同一门课永远同一个颜色」，用户看两张表就能看出来，
            // 而课表一屏本来就要塞下八节，这一行白占 24dp；配色本身的判据在 CourseColors
            // 里单测钉着，不靠界面上这句话解释。
            CourseCountLine(courses = courses, cells = cells.size, week = week, loaded = loaded)
        }
    }

    if (showConflicts) {
        AlertDialog(
            onDismissRequest = { showConflicts = false },
            title = { Text("时间冲突（${conflicts.size} 处）") },
            text = { Text(conflictText(conflicts)) },
            confirmButton = { TextButton(onClick = { showConflicts = false }) { Text("知道了") } }
        )
    }


    if (scheduleAddOpen || scheduleEdit != null) {
        val editing = scheduleEdit
        ScheduleEditDialog(
            initial = editing,
            dayHint = today.takeIf { it in 1..7 } ?: 1,
            periodHint = 1,
            onDismiss = { scheduleAddOpen = false; scheduleEdit = null },
            onSave = { entity ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { vm.repo.timetable.saveSchedule(accountId, entity) }
                    }
                    scheduleAddOpen = false
                    scheduleEdit = null
                }
            },
            onDelete = editing?.let { e ->
                {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { vm.repo.timetable.deleteSchedule(accountId, e.id) }
                        }
                        scheduleEdit = null
                    }
                }
            }
        )
    }

    // 点表头上的校历角标：把这天的事件原样列出来（说法与校历页同一套，见 dayDetailLines）
    if (eventDay > 0) {
        val dayName = Weekday.of(eventDay)?.label ?: ("第 " + eventDay + " 天")
        val date = CalendarScreenText.addDays(weekMonday, eventDay - 1)
        AlertDialog(
            onDismissRequest = { eventDay = 0 },
            title = {
                Text(
                    if (date.isBlank()) dayName
                    else dayName + " · " + date
                )
            },
            text = {
                Column {
                    if (weekMonday.isBlank()) {
                        // 这一周到底是哪几天都不知道，就**不要**猜一个日期再往上套事件
                        Text(
                            "这一周对应哪几天还不知道：先把「本学期第一周的周一」设上" +
                                "（课表页右上角的菜单里有），或者在学期里填上开学日期。"
                        )
                    } else {
                        for (line in CalendarScreenText.dayDetailLines(events, date)) {
                            Text(line)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "校历来自教务系统，只缓存在这台手机上；要在校历页点刷新才会更新。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { eventDay = 0 }) { Text("知道了") } }
        )
    }

    if (weekHelpOpen) {
        AlertDialog(
            onDismissRequest = { weekHelpOpen = false },
            title = { Text("怎么定位到本周") },
            text = {
                Text(
                    "手工翻周次：用左边那两颗箭头。\n\n" +
                        "自动算：设好「本学期第一周的周一」之后，打开课表就会自动落在" +
                        "今天在的那一周，点「本周」也能随时跳回来。" +
                        "现在这一项" +
                        (if (Prefs.firstMonday(ctx).isBlank()) "还没设" else "已经设过") +
                        "。\n\n" +
                        "注意：教务给的第几周，跟今天是第几周，是两套说法。" +
                        "如果教务把开学日排得比日历晚（常见的调休、军训补课），" +
                        "自动算出来的周次会跟教务差一周，这时候以教务为准、手动翻。"
                )
            },
            confirmButton = { TextButton(onClick = { weekHelpOpen = false }) { Text("知道了") } }
        )
    }
}

/**
 * 这一学期一门课都没有（或者还没拉过课表）时的提示。
 *
 * ## 为什么不用 `GdEmpty`
 * `ui/common/GdUi.kt` 里那个空状态的内层是 `Box(Modifier.fillMaxSize())`。
 * 放进 `Column` 里它会把剩下的高度**全部吃掉**，下面那张课表（`weight(1f)`）就被挤成 0 高 ——
 * 结果还是「没课就什么都不画」，正是这一批要修的毛病（第 1 项）。
 * 所以这里自己写一块**只占它自己那么高**的提示：课怎么拉下来的话一句不少，
 * 剩下的地方留给空课表与左侧那条节次时间轴。
 *
 * 文案与从前那块空状态逐字一致（只有「点右上角的刷新按钮」改成「点下面的按钮」，
 * 因为刷新那颗 ⟳ 现在在顶栏、而按钮就在眼前）。
 */
@Composable
private fun NoCourseHint(title: String, hint: String, onPull: () -> Unit, compact: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        // 横屏只有四百多 dp 高：这几行说明会把下面的课表挤到只剩一行（横屏实测）。
        // 紧凑模式只留标题与按钮，说明本来就写在「怎么拉课表」那一页里。
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onPull) { Text("从教务拉课表") }
    }
}

/**
 * 顶部那一栏：学年学期 + 周次箭头 + 「本周」。
 *
 * ## 一屏之内放得下（第 3 项）
 * 这一栏**不再横向滚动**：上一版挂着 `horizontalScroll`，看上去没问题，实际上
 * 「本周」那颗在 1080px 的屏上正好被裁掉一半 —— 用户看得见、点不全，是最难受的一种坏了。
 * 现在的账（393dp 宽的手机）：学期按钮 ≤ 104dp、两颗箭头各 40dp、「本周」约 58dp，
 * 加上间距与内边距一共约 274dp，中间那格「第 12 周」占满剩下的宽度（窄到 360dp 的屏还有 86dp）。
 * 周次文字用 `weight(1f)` 吃剩余宽度并居中：它长了先自己变省略号，**不会去挤别的控件**。
 * 学期那颗写的也是短名（[Semester.chipLabel]，如 `26-27 第一学期`）：全称 15 个字在这 104dp 里
 * 会被截成「2026-2027 学年 第…」，看着像坏了一半；全称在下拉菜单里一点就能看见。
 *
 * ## 谁在这一栏、谁在右上角的菜单里
 * 这一栏只留**每次看课表都要用**的东西：换成哪一学期、翻到第几周、跳回本周。
 * 「全部周次」是偶尔换一次的看表方式，与刷新、显示开关一起放在右上角的菜单里；
 * 刷新在标题栏那颗 ⟳ 上，这里**不再重复放一颗**。
 * 「课间」「校历事件」两个显示开关也在菜单里 —— 两颗 Switch 并排要 140dp 左右，
 * 塞进这一栏就会把别的控件挤出屏幕（这一批要修的正是这种毛病）。
 *
 * 菜单里凡是这一栏已经有了的功能，一律删掉（见 TimetableScreen 里那段注释）。
 */
@Composable
private fun WeekToolbar(
    semester: Semester,
    week: Int,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    onSemester: (Semester) -> Unit,
    onWeek: (Int) -> Unit,
    onThisWeek: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box {
            TextButton(
                onClick = { onExpandChange(true) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(
                    text = semester.chipLabel,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    // 学年学期可以很长（「2025-2026 学年 第一学期」），给它封顶：
                    // 窄屏上它每多占 1dp，周次那格就少 1dp。全称在下面这个下拉里写全。
                    modifier = Modifier.widthIn(max = 104.dp)
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { onExpandChange(false) }) {
                for (year in Semester.recentYears()) {
                    for (term in Semester.TERMS) {
                        DropdownMenuItem(
                            text = {
                                Text(Semester.yearLabel(year) + " " + term.second)
                            },
                            onClick = { onSemester(Semester(year, term.first, semester.startDate)) }
                        )
                    }
                }
            }
        }
        // 两颗箭头固定 40dp（Material 的默认 48dp 太占地方）：一栏里最要紧的「翻周」要有，
        // 但一屏七列都挤出来了，这一条也得跟着省。触控区仍然够手指点。
        IconButton(
            onClick = { onWeek(if (week <= 0) 1 else (week - 1).coerceAtLeast(1)) },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "上一周")
        }
        Text(
            text = if (week <= 0) "全部周次" else "第 $week 周",
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        IconButton(
            onClick = { onWeek((if (week <= 0) 0 else week) + 1) },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "下一周")
        }
        // 「本周」= 跳到今天在的那一周（原来这颗按钮只弹一段说明，不跳周，名不副实）。
        // 算不出周次时它才把那段说明摊开（见 TimetableScreen 的 jumpToThisWeek）。
        TextButton(
            onClick = onThisWeek,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("本周", fontSize = 12.sp, maxLines = 1, softWrap = false)
        }
    }
}

/** 一条可关掉的提示。刷新成没成功、为什么没成功都写在这里。 */
@Composable
private fun NoticeStrip(text: String, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        TextButton(onClick = onDismiss) { Text("知道了", fontSize = 12.sp) }
    }
}

@Composable
private fun ConflictStrip(conflicts: List<TimeEngine.Conflict>, onExplain: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "本机这几门课的时间有重叠（${conflicts.size} 处）",
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
        TextButton(onClick = onExplain) { Text("看详情", fontSize = 12.sp) }
    }
}

@Composable
private fun CourseCountLine(courses: List<Course>, cells: Int, week: Int, loaded: Boolean = true) {
    val localCount = courses.count { it.isLocal }
    Text(
        // 还没读到就别说「0 门课」：这是一句**会让人以为数据丢了**的话。
        text = if (!loaded) "正在读取本机课表…" else buildString {
            append("这一学期 ${courses.size} 门课，本页画了 $cells 个时段")
            if (localCount > 0) append("；其中 $localCount 门是自己加的")
            if (week > 0) append("；只显示第 $week 周有课的时段")
        },
        modifier = Modifier
            .fillMaxWidth()
            // 右侧留出右下角那颗 ＋ 的宽度（56dp + 边距），窄屏上这行字才不会压到它下面
            .padding(start = 12.dp, end = 76.dp, top = 6.dp, bottom = 6.dp),
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** 冲突详情文本。星期几认不出时**写数字**，不硬说成周一。 */
private fun conflictText(conflicts: List<TimeEngine.Conflict>): String {
    if (conflicts.isEmpty()) return "本机没发现重叠。"
    return conflicts.take(12).joinToString("\n\n") { c ->
        val day = Weekday.of(c.dayOfWeek)
        val dayText = day?.label ?: "第 ${c.dayOfWeek} 天"
        val weeks = c.weeks.sorted()
        val weekText = if (weeks.isEmpty()) "" else "（第 " + WeekParser.format(weeks) + " 周）"
        "$dayText$weekText\n" +
            "「${c.a.name}」第 ${c.a.startPeriod}-${c.a.endPeriod} 节 ${c.a.start}—${c.a.end}\n" +
            "「${c.b.name}」第 ${c.b.startPeriod}-${c.b.endPeriod} 节 ${c.b.start}—${c.b.end}"
    } + if (conflicts.size > 12) "\n\n（还有 ${conflicts.size - 12} 处没列出来）" else ""
}
