package com.haut.assistant.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.TermTimeline
import androidx.compose.material3.LinearProgressIndicator
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.CalendarText
import com.haut.assistant.net.mapOk
import com.haut.assistant.net.netForm
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 这一页的标题。 */
private const val CALENDAR_TITLE = "校历"

/**
 * 校历藏在**首页区域五 / 区域六**返回的 HTML 片段里（不是单独一个页面）：
 * 先试区域五，它没回校历再试区域六。两个都拿不到就说没拉到。
 */
private val CALENDAR_PATHS = listOf(
    "/jwglxt/xtgl/index_cxAreaFive.html",
    "/jwglxt/xtgl/index_cxAreaSix.html"
)

/**
 * 这两个区域接口要的表单参数。别的教务接口都不带它，**不要**顺手抄到别处去。
 */
private val CALENDAR_FORM = mapOf("localeKey" to "zh_CN")

/**
 * 「校历」这一页，从上到下三块：
 * 1. **今天** —— 今天命中哪几件事（当前视角，一行一件）；
 * 2. **接下来 7 天** —— 这一周要准备什么（也是当前视角）；
 * 3. **全部事件（按月）** —— 这次拉到的每一件事都在这里，按**年月键**分块
 *    （`2025-09` 一块，不是只按月份数字 —— 校历跨年，只按月份数字会把今年 1 月
 *    与明年 1 月并成一块），块内按日期先后排，每条写清完整年月日、标题、起止与天数，
 *    教务给了地点 / 备注也一并写出来。跨月的事件后面补一句「并延续到 X 月」，
 *    同一天有好几条时补一句「同一天还有 N 条」。
 *
 * 三块之间**有意的重复**：上面两块只挑命中今天 / 本周的事件，第三块是全量索引。
 * 这一页在第三块前面显式写清了分工，免得用户以为是界面画重了。
 *
 * ## 数据从哪来
 * 教务首页的区域五（备选区域六）返回的 HTML 片段里那个隐藏字段 `rcStr`，
 * 解析全部交给 [CalendarText]（它自己有单测钉着），**这一页不写第二套解析**。
 * 本机把事件缓存在 Room（[com.haut.assistant.data.repo.CalendarRepo]）里 —— 这样课表页
 * 也能读同一份、在网格对应那几天上标出事件名来。老版本存在偏好里的那份会在第一次
 * 打开这一页时搬进 Room（见 [LegacyCalendarCache]），搬完就把偏好里的键删掉。
 *
 * ## 为什么先出缓存
 * 教务那台机器一次请求要好几秒，点进来先看一片空白很糟。缓存里就是上次拉到的同一份校历，
 * 先填上，新数据回来再顶掉。但**失败时必须说失败**：刷新失败而缓存还在时，
 * 页面上要写清「这次没拉到、下面是本机缓存」，而不是悄悄显示旧数据当新数据。
 *
 * ## 时间与「今天」
 * 这一页是全工程少数几个读时钟的地方：`LocalDate.now()` 给出「今天」、
 * `System.currentTimeMillis()` 给出「几分钟前」，两个都**只当作参数**传给
 * [CalendarScreenText] —— 所有判断都在纯逻辑层，单测才能喂固定日期。
 *
 * ## 没做到的
 *   · 这一页**没有导出**（导出要往 `DocBuild` 里加一种文档，那要改已有文件）。
 *   · 进页面时会话还没恢复出来（冷启动）时不会自己重试，要用户按一下刷新 ——
 *     与「我的信息」页同一套写法。
 *   · 「这个接口回的东西里有校历」只按隐藏框的 id 判（见 [CalendarScreenText.hasCalendar]），
 *     教务把那个 id 改名时会退化成「没拉到」，这条只在单测里钉过。
 *   · **学校自己写着的学期范围（`CalendarText.Term`）只在这次真拉到那一刻显示**：
 *     缓存里只存事件与拉取时刻（Room 那两张表的形状是既定的、`CalendarRepo` 的公开 API
 *     这一批不许动），所以重启应用后那一句会消失，要按一次刷新才回来。
 *     事件本身的归属由每条的日期决定，不受这一句影响。
 *   · 教务这一版的 `rcStr` 实测只有四段（id / 名称 / 开始 / 结束），**没有地点与备注**，
 *     所以事件行上不会有这两个字段 —— 哪天教务加上了（第 5、6 段），
 *     [CalendarText.parse] 会照收、这一页会照写，不用再改一遍。
 */
@Composable
fun CalendarScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId
    val ctx = LocalContext.current
    val session = vm.sessions.current()

    var events by remember { mutableStateOf<List<CalendarText.Event>>(emptyList()) }
    // 「这次到底拉没拉到」：缓存里有过一份也算拉到了（它就是上次拉到的）。
    var loaded by remember { mutableStateOf(false) }
    var cachedAt by remember { mutableStateOf(0L) }
    var cacheChecked by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // 失败后该给哪颗按钮（2026-12-14，9.78.20）
    var errorAction by remember { mutableStateOf(FailureAction.Action.RETRY) }
    /**
     * 教务这份校历自己写着的学期范围（「2025-2026学年第一学期(…至…)」）那句话说给用户听。
     * 空串＝这次没读到、或者本来就没设过第一周周一（不需要提示）。
     */
    var termNote by remember { mutableStateOf("") }
    // 刷新触发器：0 表示还没开始读缓存，每按一次刷新加一
    var fetchTick by remember { mutableStateOf(0) }

    // 「几分钟前」要能自己往上走，跨零点的「今天」也要跟着换
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    var todayIso by remember { mutableStateOf(LocalDate.now().toString()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTick = System.currentTimeMillis()
            todayIso = LocalDate.now().toString()
        }
    }

    // 换账号（同一个页面对象被复用）时先把上一个账号的校历清干净：
    // 留着上一个同学的事件比空着更糟。
    LaunchedEffect(accountId) {
        events = emptyList()
        loaded = false
        cachedAt = 0L
        cacheChecked = false
        loading = false
        error = ""
        termNote = ""
        fetchTick = 0
    }

    // 1) 本机缓存先上屏（Room；老版本存在偏好里的那份顺手搬进来）
    LaunchedEffect(accountId) {
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                val at = vm.repo.calendar.fetchedAt(accountId)
                if (at != null) {
                    CalendarCache(vm.repo.calendar.events(accountId), at)
                } else {
                    val legacy = LegacyCalendarCache.take(ctx, accountId)
                    if (legacy != null) {
                        // 先写进 Room、再删偏好：搬的半路上崩了也不丢，下次打开再搬一次
                        vm.repo.calendar.replace(accountId, legacy.events, legacy.at)
                        LegacyCalendarCache.clear(ctx, accountId)
                    }
                    legacy
                }
            }.getOrNull()
        }
        if (cached != null) {
            events = cached.events
            cachedAt = cached.at
            loaded = true
        }
        cacheChecked = true
        // 缓存读完再触发刷新：两个请求不要同时打出去
        fetchTick = 1
    }

    // 2) 再在 IO 上刷一次
    LaunchedEffect(accountId, fetchTick) {
        if (fetchTick < 1) return@LaunchedEffect
        if (session == null) {
            // 账号在、会话没开（冷启动还没恢复出来，或者 Cookie 已经被清了）
            error = "还没有登录教务系统，先登录再回来"
            errorAction = FailureAction.Action.LOGIN
            return@LaunchedEffect
        }
        loading = true
        error = ""
        errorAction = FailureAction.Action.RETRY
        // 必须切到 IO：底下是 OkHttp 的同步 execute()，而 LaunchedEffect 跑在主线程，
        // 直接调会抛 NetworkOnMainThreadException。
        //
        // 类型上有一处必须绕开的坑：`is NetResult.Ok` **不会**把泛型实参细化，
        // 所以直接读 `r.data` 拿到的静态类型是 `Any`。解法是先把类型钉成
        // `NetResult<String>`，再用工程现成的 mapOk 换成事件列表那一支
        // （见 net/NetMap.kt 的长注释，那里把两个坑都写清了）。
        val outcome: NetResult<List<CalendarText.Event>> = withContext(Dispatchers.IO) {
            val body: NetResult<String> = runCatching { fetchCalendarHtml(session) }
                .getOrElse { NetResult.Failed(ZfHttp.translate(it), it) }
            body.mapOk { html ->
                val parsed = CalendarText.parse(html)
                // 空列表也照样存：下次进来要能区分「上次真拉到了一条都没有」
                // 与「从来没拉过」（见 CalendarCache.load）
                // 拉到的就是完整的一份：整份替换进 Room。
                // 空列表也要写下去并且更新拉取时刻 —— 那次「拉过、只是没有事件」是真的
                vm.repo.calendar.replace(accountId, parsed, System.currentTimeMillis())
                // 顺手把教务自己写着的学期范围读出来，算成本学期第一周周一。
                // 敢写偏好，是因为这个值来自学校自己的页面（比让用户手算可靠），
                // 而且**只在算出来的周一与本机记着的不一样时才写**（一样就一个字都不动）。
                // 之所以不能只在「空着时写」：换学期以后旧值会一直留着，
                // 课表页的周次会从上学期的第 20 多周接着往上数（用户 m09842 第 2 项）。
                val term = CalendarText.termRange(html)
                val monday = term?.let { TimeEngine.mondayOf(it.start).ifBlank { it.start } } ?: ""
                val stored = Prefs.firstMonday(ctx)
                if (term != null) {
                    // 校历原文的起止日单独存：学期进度条必须按教务写的开学日起算，
                    // 不能被课表周次换算后的周一（或手填值）提前/推后。
                    val oldStart = Prefs.termStartOf(ctx, accountId)
                    val oldEnd = Prefs.termEndOf(ctx, accountId)
                    withContext(Dispatchers.IO) {
                        if (term.start.isNotBlank() && term.start != oldStart) {
                            Prefs.setTermStart(ctx, accountId, term.start)
                        }
                        if (term.end.isNotBlank() && term.end != oldEnd) {
                            Prefs.setTermEnd(ctx, accountId, term.end)
                        }
                    }
                }
                if (term != null && monday.isNotBlank() && monday != stored) {
                    // 存的是**学期第一天所在那一周的周一**（不是「学期第一天」本身）：
                    // 周次是按整周算的，教务写的开学日万一不是周一，直接拿它当「第一周周一」
                    // 会让整个学期的周次都偏一位。
                    withContext(Dispatchers.IO) { Prefs.setFirstMonday(ctx, monday) }
                    termNote = if (stored.isBlank()) {
                        "教务写着：" + term.label + "。已经把它当成本学期第一周周一（" +
                            monday + "），课表页的周次与格子里那排校历角标都按它算。"
                    } else {
                        "教务写着：" + term.label + "。学期换了：本机原来记的第一周周一是 " + stored +
                            "，现在按教务的改成 " + monday + "，课表页的周次跟着改。"
                    }
                } else if (term != null) {
                    termNote = "教务写着：" + term.label + "。"
                } else {
                    termNote = ""
                }
                NetResult.ok(parsed)
            }
        }
        val list = outcome.valueOrNull()
        if (list != null) {
            vm.markLoggedIn()
            events = list
            loaded = true
            cachedAt = System.currentTimeMillis()
        } else {
            // 失败路径必须说失败：四支都明写出来，宁多勿漏
            when (outcome) {
                // Ok 却取不出值，理论上到不了这一支，真到了也如实说认不出来
                is NetResult.Ok<*> -> {
                    error = "教务回的校历认不出来"
                    errorAction = FailureAction.Action.CHECK_SPEC
                }
                is NetResult.NeedLogin -> {
                    // 会话过期：把人引到登录页，但上面那份缓存留着，别清屏
                    vm.onNeedLogin(outcome.hint)
                    nav.push(Route.UnifiedLogin)
                    error = outcome.message("登录已过期，请重新登录")
                    errorAction = FailureAction.Action.LOGIN
                }
                is NetResult.Rejected -> {
                    error = outcome.message("拉校历失败")
                    errorAction = FailureAction.of(outcome)
                }
                is NetResult.Failed -> {
                    error = outcome.message("拉校历失败")
                    errorAction = FailureAction.of(outcome)
                }
            }
        }
        loading = false
    }

    val weekFrom = CalendarScreenText.addDays(todayIso, 1)
    val weekTo = CalendarScreenText.addDays(todayIso, CalendarScreenText.WEEK_DAYS)

    GdBackPage(
        nav = nav,
        title = CALENDAR_TITLE,
        actions = {
            if (loading) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { fetchTick++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新校历")
                }
            }
        }
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize().padding(inner)) {
            when {
                    loaded -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = CalendarScreenText.header(todayIso),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (cachedAt > 0L) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "本机缓存 · " + ProfileDetailText.freshnessText(cachedAt, nowTick),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (termNote.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = termNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val termStart = remember(accountId) { Prefs.termClockStartOf(ctx, accountId) }
                        val termEnd = remember(accountId) { Prefs.termEndOf(ctx, accountId) }
                        val progress = remember(termStart, termEnd) { TermTimeline.progress(termStart, termEnd, LocalDate.now()) }
                        if (progress != null) {
                            Spacer(Modifier.height(12.dp))
                            GdSection("学期时间轴")
                            GdInfoCard {
                                Text(progress.barText, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { progress.percent / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    termStart + " → " + termEnd + " · " + progress.line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (error.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "这次没拉到最新的校历：" + error + "。下面显示的是本机缓存。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        GdSection("今天")
                        for (line in CalendarScreenText.todayLines(events, todayIso, loaded = true)) {
                            GdInfoCard { Text(line, style = MaterialTheme.typography.bodyMedium) }
                        }

                        GdSection(
                            CalendarScreenText.rangeTitle(
                                CalendarScreenText.WEEK_DAYS,
                                weekFrom,
                                weekTo
                            )
                        )
                        for (line in CalendarScreenText.weekLines(events, weekFrom, weekTo, loaded = true)) {
                            GdInfoCard { Text(line, style = MaterialTheme.typography.bodyMedium) }
                        }

                        // 上面两块是「当前视角」（今天、这一周要准备什么），只挑命中今天与本周的事件；
                        // 下面这一块是**全量索引**：这一学期到底有哪些事件、各在哪个月。同一件事因此可能
                        // 出现两处 —— 这是有意的，所以这里先写清分工，免得用户以为是界面画重了。
                        GdSection(CalendarScreenText.ALL_EVENTS_TITLE)
                        Text(
                            text = "上面那两块是当前视角（今天与接下来 7 天）；下面是这次拉到的事件全表，" +
                                "按月份分块，块内按日期先后排。同一件事可能两处都出现。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        for (row in CalendarScreenText.monthRows(events, loaded = true)) {
                            MonthRowView(row)
                        }

                        GdSection("这次拉到什么")
                        Text(
                            text = CalendarScreenText.overviewLine(events, loaded = true),
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "校历来自教务系统，只缓存在这台手机上，" +
                                "不会上传到任何服务器。教务那边改了校历，这里要刷新才会跟着变。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(24.dp))
                    }

                !cacheChecked -> GdLoading("正在读本机缓存的校历")
                loading -> GdLoading("正在从教务拉校历")

                // 会话没开时先给「去登录」这条路：这时 error 里写的也是「还没有登录教务系统」，
                // 画成带重试按钮的错误页等于让用户反复按一个永远不会好的按钮。
                session == null -> GdEmpty(
                    title = "还没有登录教务系统",
                    hint = "登录之后才能从教务拉校历",
                    action = {
                        OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                    }
                )

                error.isNotBlank() -> GdError(
                    message = error,
                    // 登录没了 / 协议对不上就不给重试（9.78.20）
                    retry = if (errorAction == FailureAction.Action.RETRY) ({ fetchTick += 1 }) else null,
                    actionLabel = FailureAction.label(errorAction),
                    onAction = when (errorAction) {
                        FailureAction.Action.LOGIN -> ({ nav.push(Route.UnifiedLogin) })
                        FailureAction.Action.CHECK_SPEC -> ({ nav.push(Route.ProtocolStatus) })
                        else -> null
                    }
                )

                else -> GdEmpty(
                    title = "还没有拉到校历",
                    hint = "教务的区域五和区域六都没回校历，点下面再试一次。",
                    action = {
                        OutlinedButton(onClick = { fetchTick++ }) { Text("重新拉一次") }
                    }
                )
            }
        }
    }
}

/**
 * 「全部事件（按月）」里的一行。
 *
 * 两种样子，靠 `body` 是不是空来分（[CalendarScreenText.monthRows] 保证月份标题行没有 body）：
 * - 月份标题行（「2025 年 9 月 · 共 2 条事件」「日期认不出来的事件」）：一小截加粗的字；
 * - 事件行：行首是完整年月日，后面跟 `名称 · 起止 · 共几天`（有的话还有地点 / 备注 / 延续到几月）。
 *
 * 为什么不把日期、名称各排一列：校历事件名长短差得很远，固定列宽一定截断；
 * 现在这样长名字会自己折行，窄屏上也读得全。
 */
@Composable
private fun MonthRowView(row: CalendarScreenText.MonthRow) {
    if (row.body.isBlank()) {
        Text(
            text = row.lead,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
        )
        return
    }
    GdInfoCard {
        Text(
            text = row.lead + " · " + row.body,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

/**
 * 拉一次校历那一段 HTML。
 *
 * 区域五没回校历就试区域六；两个都不行时把两次的原因都带上（**不许**只说
 * 「没拉到校历」—— 同一句话可能是没登录、可能是状态码不对、也可能是对面改版了）。
 *
 * ⚠️ 这是**同步**方法（OkHttp 的 `execute()`），必须在 `withContext(Dispatchers.IO)` 里调。
 *
 * 可见性是 `internal` 而不是 `private`：`RootViewModel.ensureFirstMonday()` 也用这一个出口
 * （冷启动时自动把「本学期第一周的周一」算出来），**不要再抄一份路径与表单参数过去**。
 */
internal fun fetchCalendarHtml(s: SessionStore.Session): NetResult<String> {
    val http = ZfHttp(s)
    val referer = s.baseUrl + "/jwglxt/xtgl/index_initMenu.html"
    val problems = ArrayList<String>(CALENDAR_PATHS.size)
    for (path in CALENDAR_PATHS) {
        val url = ZfHttp.businessUrl(s.baseUrl, s.route, path)
        // 走 netForm（见 net/NetBodies.kt：这一层是收 NetResult<String> 的唯一入口）
        val r = http.netForm(url, CALENDAR_FORM, referer = referer)
        val html = r.valueOrNull()
        if (html != null && CalendarScreenText.hasCalendar(html)) return NetResult.ok(html)
        // 会话过期要**原样往上传**：让界面把人引到登录页，而不是说成「没拉到校历」
        if (r is NetResult.NeedLogin) return r
        problems.add(
            if (html == null) r.message("拉校历失败")
            else "区域接口回的内容里没有校历数据"
        )
    }
    // 两个区域常常是**同一个原因**（没登录态时两边都回同一个状态码），原样拼起来会变成
    // 「教务系统返回 HTTP 901；教务系统返回 HTTP 901」这种复读 —— 用户还以为试了两种办法。
    val distinct = problems.distinct()
    val text = if (problems.size > 1 && distinct.size == 1) {
        "区域五和区域六都没回校历：" + distinct[0]
    } else {
        distinct.joinToString("；")
    }
    return NetResult.reject(200, text)
}

/**
 * 「本机缓存里的一份校历」：事件 + 那份校历是什么时候拉到的。
 *
 * 只是这一页内部用的小壳子（Room 那边是两张表：事件表 + 拉取时刻表），不往 repo 里塞。
 */
private class CalendarCache(val events: List<CalendarText.Event>, val at: Long)

/**
 * **老版本**的本机缓存：一个偏好文件里按账号存的「编码后的事件」（`events_<账号>` / `at_<账号>`）。
 *
 * ## 为什么删了缓存却还留着这个类
 * 升级上来的手机上，Room 里那张校历表是空的（`MIGRATION_1_2` 只建表、不搬数据），
 * 而偏好里还躺着一份上次拉到的校历。直接丢掉它，用户升级完第一次打开校历就是一片空白、
 * 得重新去教务拉一次（那台机器一次要好几秒）。所以第一次打开这一页时把它搬进 Room，
 * 搬完立刻 [clear]；Room 里已经有记录了（`fetchedAt != null`）就一次都不读它。
 *
 * 为什么用 `contains` 判有没有记录，而不是判字符串空不空：「上次拉到了、一条事件都没有」
 * 与「从来没拉过」在界面上是两句不同的话（见 [CalendarScreenText.NOT_LOADED_ALL]），
 * 所以前者会写一个**空串**下去，靠「key 在不在」区分这两种情况。
 *
 * 这里只放校历，不放任何凭据；Cookie 在 `SessionRepo`、密码在 `CredentialVault`。
 */
private object LegacyCalendarCache {

    private const val FILE = "gongda_calendar"
    private const val KEY_EVENTS = "events_"
    private const val KEY_AT = "at_"

    private fun pref(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 没有记录时回 null（**不是**空列表：空列表表示「上次拉到了、一条都没有」）。 */
    fun take(ctx: Context, accountId: Long): CalendarCache? {
        if (accountId <= 0L) return null
        val p = pref(ctx)
        val key = KEY_EVENTS + accountId
        if (!p.contains(key)) return null
        val text = p.getString(key, "") ?: ""
        return CalendarCache(
            events = CalendarScreenText.parseEncoded(text),
            at = p.getLong(KEY_AT + accountId, 0L)
        )
    }

    /** 搬进 Room 之后再删。删失败也不影响正确性：下次进来会再搬一遍（结果一样）。 */
    fun clear(ctx: Context, accountId: Long) {
        if (accountId <= 0L) return
        pref(ctx).edit()
            .remove(KEY_EVENTS + accountId)
            .remove(KEY_AT + accountId)
            .apply()
    }
}
