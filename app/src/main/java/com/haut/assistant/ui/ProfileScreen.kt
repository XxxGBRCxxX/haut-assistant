package com.haut.assistant.ui

import android.icu.util.ChineseCalendar
import android.provider.AlarmClock
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.net.NetResult
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.lib.LibAutoLogin
import com.haut.assistant.lib.PlatformLoginText
import com.haut.assistant.lib.WebVpn
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.gdPressable
import com.haut.assistant.run.DeviceId
import com.haut.assistant.run.SdApi
import com.haut.assistant.run.SunRunProgress
import com.haut.assistant.run.SunRunLoader
import com.haut.assistant.xueshi.XsRule
import com.haut.assistant.xueshi.XsStore
import com.haut.assistant.xueshi.XsTerm
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.ai.NextClass
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.platform.UnipusApi
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 一级 Tab「个人主页」。
 *
 * ## 这一页只做四件事
 * 1. 显示当前账号是谁、会话是什么状态（状态说成「本机的状态」，不冒充教务的答复）
 * 2. 四个常用入口
 * 3. 两个能算出来的统计（本周课程数、成绩门数与平均绩点）
 * 4. 本机缓存了哪几样、各是多少、多久以前拉的，以及最近一次真的从教务拉到数据的时刻
 *
 * ## 两条不肯让步的规矩
 * - 没有账号时整页换成空态，**不画那种头像加四个恒为 0 的空壳统计**
 * - 统计学不出来时显示「…」（还没读到）或「—」（读到了但确实没有 / 算不出），
 *   平均绩点算不出时 `GpaStat.Result.gpa` 就是 null，这时显示「—」而**不是 0**
 */
@Composable
fun ProfileScreen(vm: RootViewModel, onThemeChanged: () -> Unit) {
    val nav = vm.nav
    val accountId = vm.ui.accountId

    // 消息中心（2026-12-14 用户要求：铃铛从 AI 页挪到这一页右上角）
    val msgCtx = LocalContext.current
    var showMsgs by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(Prefs.themeMode(msgCtx)) }
    val cycleTheme = {
        val next = nextThemeMode(themeMode)
        themeMode = next
        Prefs.setThemeMode(msgCtx, next)
        onThemeChanged()
    }
    var infoCells by remember(accountId) { mutableStateOf<Map<InfoKind, InfoCell>?>(null) }
    val act = msgCtx as? com.haut.assistant.MainActivity
    androidx.compose.runtime.LaunchedEffect(act?.openMessages) {
        if (act?.openMessages == true) {
            showMsgs = true
            act.openMessages = false
        }
    }

    // 一个账号都没有：整页换成空态。统计、头像、同步时刻都没有意义。
    if (accountId == 0L) {
    GdPage(
        title = "个人主页",
        onBack = null,
        actions = {
            ThemeModeToggle(mode = themeMode, onToggle = { cycleTheme() })
            com.haut.assistant.ui.common.MsgBell(onOpen = { showMsgs = true })
        }
    ) { inner ->
            Box(modifier = Modifier.fillMaxSize().padding(inner)) {
                GdEmpty(
                    title = "还没有登录",
                    hint = "登录你的教务账号之后，课表、成绩、信息查询都能用",
                    action = {
                        Button(onClick = { nav.push(Route.UnifiedLogin) }) {
                            Text("去登录")
                        }
                    }
                )
            }
        }
        return
    }

    // 账号列表：切换账号的弹窗要用。Flow 先记住，别每次重组都新建一个
    val accountsFlow = remember { vm.repo.accounts.observeAll() }
    val accounts by accountsFlow.collectAsState(initial = emptyList<AccountEntity>())

    var showAccounts by remember { mutableStateOf(false) }

    // 账号记录（最近一次同步的时刻在这里）。异步读，读到之前不显示任何「同步过」的话。
    var account by remember(accountId) { mutableStateOf<AccountEntity?>(null) }
    var accountLoaded by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId) {
        account = withContext(Dispatchers.IO) { vm.repo.accounts.byId(accountId) }
        accountLoaded = true
    }

    // 卡片标题上的名字：**优先中文姓名**。账号里存的那份可能是教务回的拼音名
    // （真账号上是 `Wang Hanning`）；本机缓存里已经有真实的个人信息页时，
    // 就用那一页的中文姓名盖掉，并顺手把中文姓名写进账号资料（英文名绝不写），
    // 这样切到别的页面、下次再进这一页看到的都是中文名。
    var cachedChineseName by remember(accountId) { mutableStateOf("") }
    // 本机缓存的那一份个人信息页（用户 m09842 第 12 项：本机缓存 + 一个「更新」按钮）
    var cachedPage by remember(accountId) { mutableStateOf<InfoPage?>(null) }
    var updatingInfo by remember(accountId) { mutableStateOf(false) }
    var cacheNote by remember(accountId) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(accountId) {
        val cached = withContext(Dispatchers.IO) {
            vm.repo.info.byKey(accountId, InfoPages.STUDENT_INFO_KEY)
        }
        cachedPage = cached
        if (cached != null) {
            cachedChineseName = ProfileDetailText.names(cached, vm.ui.studentNo).chinese
            rememberRealNameOfPage(vm, cached)
        }
    }
    val shownName = ProfileDetailText.displayNameOf(vm.ui.accountName, cachedChineseName)

    // 课表：跟着数据库的 Flow 走 —— 在别的页面加了课、改了周次，回到这里数字要跟着变。
    // 初值 null 表示「还没读到」，界面上显示「…」，不是 0。
    val coursesFlow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses: List<Course>? by coursesFlow.collectAsState(initial = null)
    LaunchedEffect(accountId, courses, vm.ui.week) {
        infoCells = profileInfoPlaceholders()
        launch {
            val c = withContext(Dispatchers.IO) { waterCell(msgCtx) }
            infoCells = infoCells.orEmpty() + (InfoKind.WATER to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { weatherCell() }
            infoCells = infoCells.orEmpty() + (InfoKind.WEATHER to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { netCell() }
            infoCells = infoCells.orEmpty() + (InfoKind.NET to c)
        }
        launch {
            infoCells = infoCells.orEmpty() + (InfoKind.TODAY to todayCell(vm.ui.week))
        }
        launch {
            val c = withContext(Dispatchers.IO) { nextClassCell(msgCtx, courses, vm.ui.week) }
            infoCells = infoCells.orEmpty() + (InfoKind.NEXT to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { messageCell(msgCtx, MessageFeed.Kind.XXT, "学习通收件箱") }
            infoCells = infoCells.orEmpty() + (InfoKind.XXT to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { itestCell(msgCtx) }
            infoCells = infoCells.orEmpty() + (InfoKind.ITEST to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { messageCell(msgCtx, MessageFeed.Kind.EXPRESS, "最新快递") }
            infoCells = infoCells.orEmpty() + (InfoKind.EXPRESS to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { messageCell(msgCtx, MessageFeed.Kind.TAKEOUT, "最新外卖") }
            infoCells = infoCells.orEmpty() + (InfoKind.TAKEOUT to c)
        }
        launch {
            val c = withContext(Dispatchers.IO) { unipusCell(msgCtx) }
            infoCells = infoCells.orEmpty() + (InfoKind.UNIPUS to c)
        }
    }

    // 校园跑进度：只在用户已登录闪动校园时读取平台规则与记录，失败就留空不编数字
    val runCtx = LocalContext.current
    var runProgress by remember(accountId) { mutableStateOf<SunRunProgress?>(null) }
    var runNote by remember(accountId) { mutableStateOf("") }
    val xsTermStart = remember(accountId) { Prefs.termClockStartOf(runCtx, accountId) }
    val xsTermEnd = remember(accountId) { Prefs.termEndOf(runCtx, accountId) }
    var xsHours by remember(accountId, xsTermStart, xsTermEnd) { mutableStateOf<Double?>(null) }
    var xsTermKnown by remember(accountId, xsTermStart, xsTermEnd) { mutableStateOf(true) }
    LaunchedEffect(accountId, xsTermStart, xsTermEnd) {
        val (hours, known) = withContext(Dispatchers.IO) {
            val known = XsTerm.effectiveRange(xsTermStart, xsTermEnd) != null
            if (!known) null to false
            else XsTerm.hoursInTerm(XsStore.load(runCtx, accountId), xsTermStart, xsTermEnd) to true
        }
        xsHours = hours
        xsTermKnown = known
    }
    LaunchedEffect(accountId) {
        val (p, note) = withContext(Dispatchers.IO) {
            val token = Prefs.shandongToken(runCtx)
            val sa = Prefs.shandongSatoken(runCtx)
            if (token.isBlank() || sa.isBlank()) null to "登录闪动校园后显示校园跑进度。"
            else {
                val api = SdApi(token, sa, DeviceId.current(runCtx))
                val loaded = SunRunLoader.load(api)
                loaded.progress to loaded.note
            }
        }
        runProgress = p
        runNote = note
    }

    // 绩点：库里的成绩算出来才有数字
    var gpa by remember(accountId) { mutableStateOf<GpaStat.Result?>(null) }
    // 按学期分开的绩点：保研/评优看的是「学年 + 累计」两种口径，只给累计值说不清变化
    var gpaTerms by remember(accountId) { mutableStateOf<List<GpaStat.TermRow>>(emptyList()) }
    var gpaLoaded by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId) {
        gpaTerms = withContext(Dispatchers.IO) { vm.repo.grades.gradeTerms(accountId) }
        gpa = withContext(Dispatchers.IO) { vm.repo.grades.gpa(accountId) }
        gpaLoaded = true
    }

    // 「刚刚」「N 分钟前」要能自己往上走，不然停在这一页不动就永远显示「刚刚」
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTick = System.currentTimeMillis()
        }
    }

    val week = vm.ui.week
    val semester = vm.ui.semester
    val weekCount: Int? = courses?.let { list ->
        if (week <= 0) {
            null
        } else {
            list.count { it.occursInWeek(week) && profileSameSemester(it.semester, semester) }
        }
    }
    val gradeCount = gpa?.count ?: 0
    val gpaValue = gpa
    // 学期没设过（xnm 与 xqm 都空）时不写「学期()」这种半截话
    val semesterText = if (semester.xnm.isBlank() && semester.xqm.isBlank()) "" else semester.label
    // 平均绩点：还没读到显示「…」，读到了但算不出（gpa 是 null）显示「—」，两种都不许显示 0
    val gpaText: String = if (!gpaLoaded) {
        "…"
    } else {
        gpaValue?.gpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
    }

    // 三处登录状态（用户 2026-10-15 要求；2026-10-16 改成**问服务器**，不再只看本机罐）。
    //
    // 判据分两条路：
    //   · 教务系统 = `vm.ui.loggedIn`（刚才那一次教务请求被接受了）—— 这一项与原来一致，判据没改；
    //   · 图书馆 / 智慧空间 = `LibAutoLogin.probe` 现场打一条**只读**接口问服务器。
    // 为什么不再用 `hasSession()` / `isLoggedIn()`：那两个只看本机罐里有没有 Cookie 或 token，
    // 服务器认不认是另一回事。用户 2026-10-16 报的就是这个 —— 同一台手机上「一键搜索」说
    // 图书馆登录过期，这一页却说三个平台都好着。那是谎话：宁可说「这次没问到」，也不说假话。
    var libRefresh by remember(accountId) { mutableIntStateOf(0) }
    var libBusy by remember(accountId) { mutableStateOf(false) }
    var libNote by remember(accountId) { mutableStateOf("") }
    var probeOpac by remember(accountId) { mutableStateOf(PlatformLoginText.Level.UNKNOWN) }
    var probeWslib by remember(accountId) { mutableStateOf(PlatformLoginText.Level.UNKNOWN) }
    var probeBusy by remember(accountId) { mutableStateOf(false) }
    // 首次进这一页问一次；点「再问一次」或补登完（libRefresh +1）再问一次。
    // 两个探针各自 runCatching，探不到只会回「这次没问到」，**不会**回落到 hasSession() 当成功。
    LaunchedEffect(accountId, libRefresh) {
        probeBusy = true
        val probed = LibAutoLogin.probe(vm.lib)
        probeOpac = probed.opac
        probeWslib = probed.wslib
        probeBusy = false
    }
    // 教务这一项的判据**一个字都没改**：只看「刚才那次教务请求有没有被接受」
    val jwcLevel = if (vm.ui.loggedIn) PlatformLoginText.Level.IN else PlatformLoginText.Level.OUT

    GdPage(
        title = "个人主页",
        onBack = null,
        actions = {
            ThemeModeToggle(mode = themeMode, onToggle = { cycleTheme() })
            com.haut.assistant.ui.common.MsgBell(onOpen = { showMsgs = true })
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            // 信息卡片里那一行「校外走 WebVPN」开关。它与设置页里那一颗**是同一件事、同一份偏好**
            // （`Prefs.webVpnEnabled` 那个键）：这里只读写那一份，**不新建第二份偏好**，
            // 两边谁拨了对方都跟着变。状态由下面 webVpn 那个槽画（读票据要问 vm.lib）。
            ProfileAccountCard(
                // 名字仍认不出来时退回学号
                name = shownName.ifBlank { vm.ui.studentNo },
                studentNo = vm.ui.studentNo,
                avatarPath = vm.ui.avatarPath,
                neverLoggedIn = accountLoaded &&
                    account != null &&
                    (account?.lastLoginAt ?: 0L) <= 0L,
                onSwitch = { showAccounts = true },
                onOpen = { nav.push(Route.ProfileDetail) }
            )

            // 统一登录入口（用户 2026-12-17 要求）：个人页只摆信息卡片，不放功能宫格；
            // 这一张卡把八个平台的登录结果和「统一登录 / 登录状态管理」入口收在同一处。
            GdInfoCard(onClick = { nav.push(Route.UnifiedLogin) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("统一登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (probeBusy) "正在询问平台登录状态…" else PlatformLoginText.row(jwcLevel, probeOpac, probeWslib),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = "打开统一登录", tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "教务、学习通、闪动、图书馆、智慧空间、ITEST、工大 AI 一次登录；学习通 / ITEST 只读提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (libNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(libNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { nav.push(Route.UnifiedLogin) }) { Text("统一登录 / 全平台") }
                    OutlinedButton(onClick = { nav.push(Route.PlatformStatus) }) { Text("登录状态") }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            val cells = infoCells
            if (cells == null) {
                Text(
                    "正在读取宿舍水电、天气、校园网和校园动态…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val openInfo: (InfoKind) -> Unit = { kind ->
                    when (kind) {
                        InfoKind.WATER -> nav.push(Route.Utilities)
                        InfoKind.WEATHER -> nav.push(Route.NewsWeather)
                        InfoKind.NET -> nav.push(Route.CampusNet)
                        InfoKind.XXT -> showMsgs = true
                        InfoKind.EXPRESS -> nav.push(Route.Express)
                        InfoKind.TAKEOUT -> nav.push(Route.Takeout)
                        InfoKind.ITEST -> nav.push(Route.Itest)
                        InfoKind.UNIPUS -> nav.push(Route.Unipus)
                        else -> Unit
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileInfoTile(cells[InfoKind.WATER], Modifier.weight(1f), onClick = { openInfo(InfoKind.WATER) })
                    ProfileInfoTile(cells[InfoKind.WEATHER], Modifier.weight(1f), onClick = { openInfo(InfoKind.WEATHER) })
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileInfoTile(cells[InfoKind.NET], Modifier.weight(1f), onClick = { openInfo(InfoKind.NET) })
                    ProfileInfoTile(cells[InfoKind.TODAY], Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                ProfileInfoTile(cells[InfoKind.NEXT], Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileInfoTile(cells[InfoKind.XXT], Modifier.weight(1f), onClick = { openInfo(InfoKind.XXT) })
                    ProfileInfoTile(cells[InfoKind.ITEST], Modifier.weight(1f), onClick = { openInfo(InfoKind.ITEST) })
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileInfoTile(cells[InfoKind.EXPRESS], Modifier.weight(1f), onClick = { openInfo(InfoKind.EXPRESS) })
                    ProfileInfoTile(cells[InfoKind.TAKEOUT], Modifier.weight(1f), onClick = { openInfo(InfoKind.TAKEOUT) })
                }
                Spacer(Modifier.height(10.dp))
                ProfileInfoTile(cells[InfoKind.UNIPUS], Modifier.fillMaxWidth(), onClick = { openInfo(InfoKind.UNIPUS) })
            }

            // 「全部功能」那张卡在 2026-12-10 撤掉了：底栏已经有「校园」这一格，
            // 它进的就是同一页（MoreScreen），同一个去处两个入口只会让人犹豫点哪个。
            // 需要它的地方（老用户习惯）还在：底栏「校园」与设置里的入口都没动。

            // 2026-12-14 用户要求：这一页只显示「信息」，不再挂功能入口。
            // 原来这里是一大片「快捷入口」（统一登录 / 图书馆 / 抢课 / 闹钟 / 学校常用软件……），
            // 全部撤掉 —— 底栏「校园」与各功能页自己都有入口，同一件事摆两处只会让人犹豫点哪个。
            GdSection("数据统计")
            // 今日课程进度条 + 校园跑进度条（用户 2026-12-17 要求）
            val dayNow = java.time.LocalDate.now().dayOfWeek.value
            val tNow = java.time.LocalTime.now()
            val courseToday = CourseDayProgress.compute(
                courses, week, dayNow, tNow.hour * 60 + tNow.minute,
                TimeEngine.buildSlots(16, Prefs.loadTimeRule(runCtx))
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                ProgressCard(
                    title = "今日课程进度",
                    progressText = courseToday.text,
                    detail = "按本机课表与当前时间计算",
                    percent = courseToday.percent
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            val termClock = remember(xsTermStart, xsTermEnd) {
                XsTerm.dayClock(xsTermStart, xsTermEnd)
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                if (termClock != null) {
                    ProgressCard(
                        title = "学期进度",
                        progressText = "第 ${termClock.dayIndex} 天 / 共 ${termClock.totalDays} 天",
                        detail = "已过 ${termClock.percent}%，还剩 ${termClock.remainingDays} 天",
                        percent = termClock.percent
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("学期进度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("还不知道哪天开学，去课表页或校历页设置学期起始。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                val rp = runProgress
                if (rp != null) {
                    ProgressCard(
                        title = "校园跑进度",
                        progressText = rp.progressText,
                        detail = if (rp.finished) "已达成学校要求" else runDetail(rp),
                        percent = rp.percent
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("校园跑进度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(runNote.ifBlank { "正在读取校园跑进度…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                val hours = xsHours
                if (!xsTermKnown) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("第二课堂学时", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text("还不知道本学期起止日期，去校历页拉一次校历后显示学时进度。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (hours == null) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("第二课堂学时", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text("正在读取学时记录…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    val target = XsTerm.TERM_HOURS
                    val left = XsTerm.remaining(hours)
                    ProgressCard(
                        title = "第二课堂学时",
                        progressText = XsRule.hoursText(hours) + " / " + XsRule.hoursText(target) + " 学时",
                        detail = if (left <= 0.0) "本学期学时要求已达成" else "本学期还差 " + XsRule.hoursText(left) + " 学时",
                        percent = (XsTerm.progress(hours) * 100f).toInt()
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                StatCard(
                    label = "本周课程",
                    value = when {
                        week <= 0 -> "—"
                        weekCount == null -> "…"
                        else -> "$weekCount 门"
                    },
                    hint = when {
                        week <= 0 -> "还没设置当前教学周，去课表页设置"
                        semesterText.isBlank() -> "第 $week 教学周"
                        else -> "第 $week 教学周 · $semesterText"
                    },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(12.dp))
                StatCard(
                    label = "成绩门数",
                    value = when {
                        !gpaLoaded -> "…"
                        gradeCount == 0 -> "—"
                        else -> "$gradeCount 门"
                    },
                    hint = when {
                        !gpaLoaded -> "正在读本机缓存"
                        gradeCount == 0 -> "本机还没有成绩缓存，去成绩页拉一次"
                        else -> "本机已缓存的成绩"
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "平均绩点",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = gpaText,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (!gpaLoaded) "正在读本机缓存" else "按本机缓存的成绩算",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (gpaLoaded && gpaValue != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "总学分 ${creditText(gpaValue.totalCredit)}，其中已获得 ${creditText(gpaValue.earnedCredit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        // 只有数字没有口径等于没说：算法原样带出来
                        Text(
                            text = gpaValue.formula,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (gpaValue.caliber.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = gpaValue.caliber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        // 「最近学期 vs 累计」：只有一个学期时这一句是空串（两个数字必然相同）
                        val termLine = GpaStat.termLine(gpaValue, gpaTerms)
                        if (termLine.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = termLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (gpaLoaded) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "读不出本机的成绩缓存，去成绩页拉一次。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            GdSection("本机缓存")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "以下内容全部来自本机缓存，只在这里展示，不会自动向教务发请求。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ProfileInfoLine(
                        title = "最近一次同步",
                        value = when {
                            !accountLoaded -> "正在读本机…"
                            account == null -> "本机找不到这个账号的记录"
                            else -> profileSyncText(account?.lastSyncAt ?: 0L, nowTick)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ProfileInfoLine(
                        title = "个人信息",
                        value = when {
                            cachedPage == null -> "本机还没有学籍页缓存"
                            else -> "${cachedPage?.rows?.size ?: 0} 行 · ${cachedPage?.paragraphs?.size ?: 0} 段"
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ProfileInfoLine(
                        title = "课表",
                        value = courses?.let { "本机存着 ${it.size} 门课" } ?: "正在读本机…"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ProfileInfoLine(
                        title = "成绩",
                        value = when {
                            !gpaLoaded -> "正在读本机…"
                            gradeCount == 0 -> "本机还没有成绩缓存"
                            else -> "本机存着 $gradeCount 门"
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showAccounts) {
        ProfileAccountDialog(
            accounts = accounts,
            currentId = accountId,
            onPick = { id ->
                showAccounts = false
                vm.switchAccount(id)
            },
            onManage = {
                showAccounts = false
                nav.push(Route.Accounts)
            },
            onDismiss = { showAccounts = false }
        )
    }

    // 消息中心（2026-12-14）：整页盖在个人页上，返回键先关它
    if (showMsgs) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showMsgs = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            com.haut.assistant.ui.MessageCenterPane(
                ctx = msgCtx,
                onClose = { showMsgs = false },
                onOpenTarget = { t ->
                    showMsgs = false
                    vm.openRoute(t)
                }
            )
        }
    }
}

/**
 * 「最近一次同步」说成中文相对时间。
 *
 * 自己写一份、**没有复用别的页面的同类函数**：几份界面文件正在并行改动，
 * 少一处跨文件依赖就少一处编译不过。
 *
 * 0 或负数 = 本机没记过同步时刻，如实说「还没有同步过」，**不许说成「刚刚」**。
 */
internal fun profileSyncText(lastSyncAt: Long, now: Long): String {
    if (lastSyncAt <= 0L) return "还没有同步过"
    val span = now - lastSyncAt
    if (span < 0L) return "刚刚"
    val minutes = span / 60_000L
    if (minutes < 1L) return "刚刚"
    if (minutes < 60L) return "$minutes 分钟前"
    val hours = minutes / 60L
    if (hours < 24L) return "$hours 小时前"
    val days = hours / 24L
    if (days < 2L) return "昨天"
    return "$days 天前"
}

/**
 * 这门课算不算当前学期。
 *
 * 手工加的临时课没有学期（xnm 与 xqm 都空），这种课在课表里是**故意**算进当前学期的
 * （见 TimetableRepo 的注释），这里跟着它走 —— 免得「课表上看得到、统计里数不出来」。
 */
internal fun profileSameSemester(course: Semester, current: Semester): Boolean {
    if (course.xnm.isBlank() && course.xqm.isBlank()) return true
    return course.xnm == current.xnm && course.xqm == current.xqm
}

/** 学分说成一位小数，整数就不带小数点 */
private fun creditText(value: Double): String =
    if (value == value.toLong().toDouble()) "${value.toLong()}" else String.format(Locale.US, "%.1f", value)

/** 头像：有图走 Coil 圆形显示，没图就用显示名的首字当色块 */
@Composable
private fun ProfileAvatar(name: String, avatarPath: String) {
    if (avatarPath.isNotBlank()) {
        AsyncImage(
            model = File(avatarPath),
            contentDescription = "账号头像",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.trim().take(1).ifBlank { "账" },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/**
 * 顶部账号卡：头像、显示名、学号、登录状态那一行（三个小项 + 两颗按钮）、
 * 「校外走 WebVPN」开关、切换账号。
 *
 * 登录状态那一行与 WebVPN 开关这两块都由调用方以槽传进来（[loginStatus] 与 [webVpn]）：
 * 它们要读的状态与要触发的探针都长在 `ProfileScreen` 那一层，塞进来只会让这里的参数越堆越多。
 */
@Composable
private fun ProfileAccountCard(
    name: String,
    studentNo: String,
    avatarPath: String,
    neverLoggedIn: Boolean,
    onSwitch: () -> Unit,
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(name = name, avatarPath = avatarPath)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name.ifBlank { studentNo },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (studentNo.isBlank()) "学号未知" else "学号 $studentNo",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "查看我的信息",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(onClick = onSwitch) {
                    Text("切换账号")
                }
            }
            if (neverLoggedIn) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "这个账号还没有登录成功过，当前展示的只是本机已有的信息。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ProfileInfoLine(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 把中文姓名写进本机账号资料（`AccountEntity.realName`）。
 *
 * 为什么要落库：账号卡片、切换账号的弹窗、导出件的抬头都读 `AccountEntity.label`，
 * 而 `label` 是「显示名 → 真实姓名 → 学号」这么排的；显示名是登录时教务给的，
 * 真账号上给的是拼音名 `Wang Hanning`。不把中文姓名补进 `realName`，
 * 那些地方就永远显示拼音。
 *
 * 三条不肯让步的规矩：
 * - 只有**看着像中文姓名**的字符串才写（[ProfileDetailText.looksChineseName]），
 *   英文名、拼音、学号一律不写；
 * - 已经一样就不写（否则每次进个人主页都白碰一次数据库）；
 * - 写失败不抛异常、也不算这一页的错误：它只是「顺手把名字补齐」，
 *   补不上也不影响页面显示。
 */
internal suspend fun rememberRealName(vm: RootViewModel, name: String) {
    val clean = name.trim()
    if (clean.isEmpty() || !ProfileDetailText.looksChineseName(clean)) return
    val id = vm.ui.accountId
    if (id == 0L) return
    val current = withContext(Dispatchers.IO) { vm.repo.accounts.byId(id) } ?: return
    if (current.realName.trim() == clean || current.displayName.trim() == clean) return
    val saved = withContext(Dispatchers.IO) { vm.repo.accounts.setRealName(id, clean) }
    if (saved) vm.refreshAccount()
}

/** 从一整页教务信息里认中文姓名，认出来才落库（判据见 [rememberRealName]） */
internal suspend fun rememberRealNameOfPage(vm: RootViewModel, page: InfoPage) {
    rememberRealName(vm, ProfileDetailText.names(page, vm.ui.studentNo).chinese)
}

/**
 * 「本机缓存」里的一行：左边是名字与「本机存着多少、多久以前拉的」，右边一颗按钮。
 *
 * 按钮文字由调用方给（「从教务更新」/「去课表页」/「去成绩页」）——
 * 三种动作对用户是三件不同的事，按钮上就得是三句不同的话，
 * 不能统一写成「更新」让用户猜它到底会不会出网。
 */
@Composable
private fun CacheRow(
    title: String,
    detail: String,
    action: String,
    enabled: Boolean = true,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        OutlinedButton(onClick = onAction, enabled = enabled) { Text(action) }
    }
}

/**
 * 信息卡片里的那一行「校外走 WebVPN」开关。
 *
 * ## 它跟设置页那一颗是同一件事
 * 偏好只有一份（`Prefs.webVpnEnabled` 那个键），拨动这里写的就是那一份，
 * [com.haut.assistant.lib.LibClients.setWebVpnEnabled] 会顺手推给图书馆那两个客户端，
 * 不用重启页面。所以这里**不新建第二份偏好**，设置页也没被动过。
 *
 * ## 状态那一句实话
 * 由 [WebVpn.statusText] 给（关着 / **上次被弹回了登录页** / 有票据但过没过期要用了才知道 /
 * 还没登录过），**不是**本页自己另编一套说法；[ticket] 与 [stale] 由调用方当场问
 * `vm.lib.hasWebVpnTicket()` 与 `vm.lib.webVpnNeedsRelogin()`。
 *
 * ⚠️ 「票据还在」那句承诺 2026-10-16 已经删掉：票据约 59 分钟过期，而到期时间落盘就没了
 * （判不了，见 [WebVpn.statusText] 的 KDoc），说「还在」在过期之后就是假话 ——
 * 真机截图里用户正是拿着那句假话去猜「图书馆是不是根本没走代理」。
 * 现在**用过一次就知道**：被弹回登录页时那一档直接写「去「图书馆登录」那一页把 WebVPN 重新登一次」，
 * 这就是用户要的那条重登引导（本页**不再**另补一句，同一件事说两遍用户读到的是两个要求）。
 *
 * 说明句里不写冒号、不出现网址（硬约定）。
 */
@Composable
private fun ProfileWebVpnGdSwitch(
    enabled: Boolean,
    ticket: Boolean,
    stale: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "校外走 WebVPN",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            GdSwitch(checked = enabled, onCheckedChange = onToggle)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            // 直接用 WebVpn.statusText：它自己在「还没登录过」那一档说了要去登一次，
            // 在「上次被弹回了登录页」那一档说了要去重登一次 —— 界面层再复述一句就是同一个意思说两遍。
            text = WebVpn.statusText(enabled, ticket, stale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 三个平台的小项 + 两颗按钮（用户 2026-10-16 的要求）。
 *
 * 三个小项的判据不是本机罐：教务看 `ui.loggedIn`（调用方算好成 [jwc] 传进来），
 * 图书馆与智慧空间看 [LibAutoLogin.probe] 现场问服务器的结果（见 `ProfileScreen` 里那段注释）。
 *
 * ## 为什么整行横向滚动那一套已经不需要了
 * 原来这一行最左边还有一颗「教务会话有效」徽标，加上三个小项就接近一屏宽，于是留了
 * 「整行左右滑」的兜底。现在徽标整个去掉，这一行只剩三个小项（≈199 dp，任何一档屏都放得下），
 * 于是**不再需要横向滚动**；下面那两颗按钮仍然单独一行（三个小项 + 两颗按钮在任何一档屏都放不下）。
 * 一个都不许压成省略号 —— 压到最后分不清哪一项是哪一项，那一行就白画了。
 *
 * ## 下面那句实话
 * 三档状态分别怎么念由 [PlatformLoginText.note] 给（它写明了「这是刚才现问出来的，
 * 不是平台的权威判定」，并且把「这次没问到」与「没登录」分开说）。
 * 探针还在路上时先说「正在问…」，**不许**拿上一轮的结果顶替这一轮。
 * 补登的结果（[libNote]）与掉线自动登录的结果（[autoNote]）各自一行照实说，不吞掉。
 */
@Composable
private fun ProfileLoginStatus(
    jwc: PlatformLoginText.Level,
    opac: PlatformLoginText.Level,
    wslib: PlatformLoginText.Level,
    probing: Boolean,
    libBusy: Boolean,
    libNote: String,
    autoNote: String,
    webVpnNote: String,
    onProbe: () -> Unit,
    onLoginLibraries: () -> Unit
) {
    // 第一行：三个小项（**只用短名**，见 PlatformLoginText.row 的宽度算式：
    // 「教务系统」比「教务」多两个字，1080 屏在 density 3.0 那档就会把「智慧空间」切掉半个）。
    // 「教务会话有效」那颗徽标已经不画了（用户要求这一行只留 教务 / 图书馆 / 智慧空间 三项），
    // 教务那一项的判据一个字都没改：仍然是 `ui.loggedIn` 算出来的 jwc。
    // 这一行**不挂横向滚动** —— 用户看不到「还能滚」就会以为只有两项（2026-10-16 的真机截图就是那样）。
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PlatformStatusItem(PlatformLoginText.SHORT_JWC, jwc, onProbe)
        PlatformStatusItem(PlatformLoginText.SHORT_OPAC, opac, onProbe)
        PlatformStatusItem(PlatformLoginText.SHORT_WSLIB, wslib, onProbe)
    }
    // 第二行：两颗按钮。摆在这一行是算过的（见上面那条注释）：三个小项 ≈ 199 dp，
    // 再挂两颗按钮（80 + 192）在任何一档都放不下，硬塞必然被切掉。
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // 点某一个小项或这颗按钮都重新问一次服务器（不是重新读一眼本机 Cookie 罐）
        TextButton(onClick = onProbe, enabled = !probing && !libBusy) { Text("再问一次") }
        TextButton(onClick = onLoginLibraries, enabled = !probing && !libBusy) {
            Text(if (libBusy) "正在登…" else "把图书馆这两个平台登一遍")
        }
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = if (probing) "正在问图书馆与智慧空间…" else PlatformLoginText.note(jwc, opac, wslib),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    // 这一句说清「现在走的是直连还是学校 WebVPN」（照实说，见 lib/WebVpn.kt 的 routeText）
    if (webVpnNote.isNotBlank()) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = webVpnNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (libNote.isNotBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = libNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
    if (autoNote.isNotBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = autoNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 并排那一行里的一个小项（「图书馆 √」这种）。整块可点：点一下就**再问一次服务器**。
 *
 * 颜色分三档，与 [PlatformLoginText.mark] 的记号配套：能用走 primary 档、
 * 没登录与登录过期走 error 档、**这次没问到走中性色** —— 把「没问到」画成红的，
 * 读屏与低视力用户都会当成「出问题了」，而事实只是我们这次没问到。
 *
 * 读屏软件念的是 [PlatformLoginText.line]（例如「图书馆 · 登录过期」），不是那个记号：
 * `√` / `×` 念出来常常是「根号」「乘号」，用户听不懂它说的是什么。
 */
@Composable
private fun PlatformStatusItem(name: String, level: PlatformLoginText.Level, onClick: () -> Unit) {
    val bg = when (level) {
        PlatformLoginText.Level.IN -> MaterialTheme.colorScheme.primaryContainer
        PlatformLoginText.Level.OUT, PlatformLoginText.Level.EXPIRED -> MaterialTheme.colorScheme.errorContainer
        PlatformLoginText.Level.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when (level) {
        PlatformLoginText.Level.IN -> MaterialTheme.colorScheme.onPrimaryContainer
        PlatformLoginText.Level.OUT, PlatformLoginText.Level.EXPIRED -> MaterialTheme.colorScheme.onErrorContainer
        PlatformLoginText.Level.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = PlatformLoginText.item(name, level),
        // labelMedium 而不是 labelLarge：宽度算式见 PlatformLoginText.row 的 KDoc ——
        // 1080 屏在 density 3.0 那一档，labelLarge 会把第三个「智慧空间」切掉半个字。
        style = MaterialTheme.typography.labelMedium,
        // **不许在小项内部折行**：挤不下时让整行去换行（`Row` 外面是 `Column`），
        // 否则会出现「智慧空 / 间 ？」这种把平台名劈成两半的样子（2026-10-16 真机截图里就是这样）。
        maxLines = 1,
        softWrap = false,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = PlatformLoginText.line(name, level) }
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/**
 * 快捷入口的一块。
 *
 * ## 为什么这里的可点修饰符是 [gdPressable]（2026-10-18 这批）
 * 这块卡原来是「卡片里再套一行 `clickable`」：可点区只有里面那条 Row，卡片自己
 * 左右 14dp 的余地按下去毫无反应，而 Row 的涟漪又被 `Card` 的裁切吃掉一圈，
 * 看着就是「按在卡片边上不知道点没点上」。换成 [gdPressable] 之后
 * **整张卡都是可点区**（修饰符挂在 `Card` 上），按下去整块缩到 0.97、抬手弹回来。
 * 缩放画在绘制层上，所以同一行左右两块卡不会互相挤动。
 *
 * 它自带点击，所以里面那行**不再**挂 `clickable` —— 两个叠着会各点一次。
 */
@Composable
private fun QuickEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(modifier = modifier.gdPressable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 「考试安排」在界面上的标题；取页、缓存、导出都按这一个名字走 */
private const val EXAM_TITLE = "考试安排"

/**
 * 选一个起床时间。
 *
 * 用的是**系统自带的时间选择对话框**，不是自己画一个：[android.app.TimePickerDialog]
 * 在深浅色、字号、无障碍朗读上都跟着系统走，自己画一个只会画成另一个样子。
 */
private fun showWakeAlarmPicker(
    ctx: Context,
    hour: Int,
    minute: Int,
    onPicked: (Int, Int) -> Unit
) {
    android.app.TimePickerDialog(
        ctx,
        { _, h, m -> onPicked(h, m) },
        hour,
        minute,
        true
    ).apply { setTitle("几点叫你起床") }.show()
}

/**
 * 把这一个时间交给系统时钟应用去设成闹钟。
 *
 * ## 为什么把闹钟交给系统，而不是自己实现
 * 自己实现就要自己保证「到点一定响」：那需要前台服务 + 精确闹钟 + 忽略电池优化，
 * 三样都被厂商 ROM 按应用名单管着，毕业答辩那天不响是用户承担后果。
 * 系统时钟应用本来就豁免这些限制，而且用户能自己改铃声、改贪睡、看得见它。
 * 我们只做「省得他翻三次菜单找到时钟」这一段。
 *
 * `EXTRA_SKIP_UI` 明确传 false：让时钟应用自己弹确认页，用户看得见我们替他填了什么。
 */
private fun launchWakeAlarm(ctx: Context, hour: Int, minute: Int) {
    val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, hour)
        putExtra(AlarmClock.EXTRA_MINUTES, minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, WAKE_ALARM_LABEL)
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        ctx.startActivity(i)
    } catch (e: Exception) {
        // 极少见：系统里连一个处理 ACTION_SET_ALARM 的应用都没有（被裁过的 ROM）。
        // 如实说，不假装设上了。
        Toast.makeText(ctx, "这台手机上没找到能设闹钟的时钟应用", Toast.LENGTH_LONG).show()
    }
}

/** 起床闹钟的标签，在系统时钟里就显示这三个字 */
private const val WAKE_ALARM_LABEL = "起床"

/** 一格统计。值由调用方决定，**这里不替它兜底成 0** */
@Composable
private fun StatCard(
    label: String,
    value: String,
    hint: String,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 切换账号的弹窗。
 *
 * 当前账号那一行**点不动**（右下角有「当前账号」四个字）：`switchAccount` 会重新
 * 装一遍会话，拿同一个账号再切一次会把内存里那套热 Cookie 换成空的，
 * 顺手还会让「教务」那一项从「能用」掉回「没登录」—— 那两件事都不是用户想要的。
 */
@Composable
private fun ProfileAccountDialog(
    accounts: List<AccountEntity>,
    currentId: Long,
    onPick: (Long) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换账号") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (accounts.isEmpty()) {
                    Text(
                        text = "本机还没有账号记录，先去登录一个。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                accounts.forEach { item ->
                    val current = item.id == currentId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !current) { onPick(item.id) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = item.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = item.studentNo,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (current) {
                            Text(
                                text = "当前账号",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onManage) { Text("管理账号") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * **考试倒计时卡**（2026-11-30）。
 *
 * 读的是后台检查考试安排时存下来的那几行原文（`Prefs.examTexts`），
 * 用 [com.haut.assistant.exam.ExamCountdown] 抠日期 → 按「还有几天」排。
 *
 * ## 三条不糊弄
 * 1. **没有考试就说没有**（还告诉你可以去考试安排页拉一次），不摆一张空卡；
 * 2. **认不出日期的场次不参与倒计时**，但会在下面单独说「有 N 场没认出来日期」——
 *    否则用户会以为教务少给了；
 * 3. 已考过的不再显示（倒计时只朝前看）。
 */
@androidx.compose.runtime.Composable
private fun ExamCountdownCard(accountId: Long, onOpen: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val texts = androidx.compose.runtime.remember(accountId) {
        com.haut.assistant.data.prefs.Prefs.examTexts(ctx, accountId)
    }
    val exams = androidx.compose.runtime.remember(texts) {
        val lines = texts.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        lines.map {
            com.haut.assistant.exam.ExamCountdown.parseItem(
                com.haut.assistant.exam.ExamPlan.Item(key = it, text = it)
            )
        }
    }
    val today = java.time.LocalDate.now()
    val upcoming = androidx.compose.runtime.remember(exams) {
        com.haut.assistant.exam.ExamCountdown.upcoming(exams, today)
    }
    val undated = exams.count { it.date == null }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("考试倒计时", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onOpen) { Text("全部") }
            }
            if (upcoming.isEmpty()) {
                Text(
                    if (exams.isEmpty())
                        "本机还没有考试安排。后台每天查一次教务，有新考试会通知你；也可以点右上「全部」手动去看。"
                    else
                        "这一学期的考试都已经考完了，或者还没排出来。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                for (e in upcoming.take(3)) {
                    val left = com.haut.assistant.exam.ExamCountdown.daysLeft(e, today) ?: 0
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                com.haut.assistant.exam.ExamCountdown.lineOf(e, today),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            when (left) {
                                0 -> "今天"
                                1 -> "明天"
                                else -> left.toString() + " 天"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (left <= 1) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (upcoming.size > 3) {
                    Text(
                        "还有 " + (upcoming.size - 3) + " 场，点「全部」看。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (undated > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "另有 " + undated + " 条安排里认不出考试日期，没算进倒计时（点「全部」看原文）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


private enum class InfoKind { WATER, WEATHER, NET, TODAY, NEXT, XXT, ITEST, EXPRESS, TAKEOUT, UNIPUS }

private data class InfoCell(val title: String, val main: String, val note: String)

private fun profileInfoPlaceholders(): Map<InfoKind, InfoCell> {
    val titles = mapOf(
        InfoKind.WATER to "宿舍水电",
        InfoKind.WEATHER to "今日天气",
        InfoKind.NET to "校园网流量",
        InfoKind.TODAY to "今日日期",
        InfoKind.NEXT to "下一节课",
        InfoKind.XXT to "学习通收件箱",
        InfoKind.ITEST to "最新 iTEST 考试",
        InfoKind.EXPRESS to "最新快递",
        InfoKind.TAKEOUT to "最新外卖",
        InfoKind.UNIPUS to "U校园课程"
    )
    return titles.mapValues { (_, t) -> InfoCell(t, "读取中…", "正在读取") }
}

private fun messageCell(ctx: Context, kind: MessageFeed.Kind, title: String): InfoCell {
    val list = runCatching { MessageStore.list(ctx) }.getOrDefault(emptyList()).filter { it.kind == kind }
    val latest = list.firstOrNull()
    if (latest == null) return InfoCell(title, "暂无消息", "点开查看全部")
    val unread = list.count { !it.read }
    return InfoCell(title, latest.headline.ifBlank { "有新的消息" }, if (unread > 0) "未读 $unread 条" else "最近更新")
}

private fun unipusCell(ctx: Context): InfoCell {
    val api = UnipusApi(ctx)
    if (api.savedCookie().isBlank()) return InfoCell("U校园课程", "未登录", "点开去网页登录")
    val rid = api.savedResourceId()
    if (rid.isBlank()) return InfoCell("U校园课程", "未设置课程来源", "点开保存课程 ID")
    val tracked = Prefs.unipusTracked(ctx)
    val r = runCatching { api.courses(rid) }.getOrElse {
        NetResult.Failed(it.message ?: "网络不可用", it)
    }
    return when (r) {
        is NetResult.Ok -> {
            val picked = r.data.filter {
                val k = if (it.courseId > 0) "id:${it.courseId}" else "inst:${it.instance}"
                tracked.contains(k)
            }
            if (picked.isEmpty()) InfoCell("U校园课程", "还没有追踪课程", "点开选择课程")
            else {
                val first = picked.first()
                val state = first.line.substringAfter(" · ", "").ifBlank { "只读课程" }
                InfoCell(
                    "U校园课程",
                    first.name,
                    if (picked.size > 1) "已追踪 ${picked.size} 门 · $state" else state
                )
            }
        }
        is NetResult.NeedLogin -> InfoCell("U校园课程", "需要登录", r.hint.ifBlank { "点开重新登录" })
        is NetResult.Rejected -> InfoCell("U校园课程", "暂时读不到", r.message.ifBlank { "点开管理" })
        is NetResult.Failed -> InfoCell("U校园课程", "暂时读不到", r.message.ifBlank { "点开管理" })
    }
}

private fun waterCell(ctx: Context): InfoCell {
    val sid = Prefs.wanxiaoSid(ctx)
    val verify = Prefs.wanxiaoRoomVerify(ctx)
    if (sid.isBlank() || verify.isBlank()) return InfoCell("宿舍水电", "去查一次", "先到水电页绑定宿舍")
    val r = runCatching { WanxiaoApi().water(sid, verify) }.getOrElse {
        NetResult.Failed(it.message ?: "网络不可用", it)
    }
    return when (r) {
        is NetResult.Ok -> {
            val w = r.data
            val kwh = w.remainKwh
            val yuan = w.remainYuan
            if (kwh == null) InfoCell("宿舍水电", "暂无剩余电量", "点开查看详情")
            else {
                val price = w.pricePerKwh
                val note = if (yuan != null) "约 " + String.format(Locale.US, "%.2f", yuan) + " 元电费" +
                    (if (price != null) " · 单价 " + decimal(price, 2) + " 元/度" else "") else "点开查看详情"
                InfoCell("宿舍水电", "剩余 " + decimal(kwh, 2) + " 度", note)
            }
        }
        is NetResult.NeedLogin -> InfoCell("宿舍水电", "需要登录", r.hint.ifBlank { "点开查看详情" })
        is NetResult.Rejected -> InfoCell("宿舍水电", "暂时读不到", r.message.ifBlank { "点开重试" })
        is NetResult.Failed -> InfoCell("宿舍水电", "暂时读不到", r.message.ifBlank { "点开重试" })
    }
}

private fun weatherCell(): InfoCell {
    val w = runCatching {
        CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA)
    }.getOrNull()
    if (w == null) return InfoCell("今日天气", "暂时读不到", "点开天气页")
    if (!w.ok || w.temp == null) return InfoCell("今日天气", "暂时读不到", w.why.ifBlank { "点开天气页" })
    val note = buildList {
        if (w.humidity != null) add("湿度 " + decimal(w.humidity, 0) + "%")
        if (w.wind != null) add("风 " + decimal(w.wind, 0))
        if (w.tMin != null && w.tMax != null) add(decimal(w.tMin, 0) + "~" + decimal(w.tMax, 0) + "°")
    }.joinToString(" · ").ifBlank { "点开查看详情" }
    return InfoCell("今日天气", CampusNewsText.weatherText(w.code) + " " + decimal(w.temp, 1) + "°", note)
}

private fun netCell(): InfoCell {
    val info = runCatching { CampusNetApi.info() }.getOrNull()
        ?: return InfoCell("校园网流量", "暂时读不到", "点开查看详情")
    if (!info.ok) return InfoCell("校园网流量", "暂时读不到", info.why.ifBlank { "点开查看详情" })
    val used = info.sumBytes
    return InfoCell(
        "校园网流量",
        if (used != null) CampusNetText.bytesText(used) else "暂时读不到",
        if (info.online) "当前在线" else "当前未在线"
    )
}

private fun itestCell(ctx: Context): InfoCell {
    val api = ItestApi(ctx)
    if (!api.hasSession()) return InfoCell("最新 iTEST 考试", "未登录", "到 ITEST 页登录后显示")
    return when (val r = api.exams(20, 1)) {
        is NetResult.Ok -> {
            val next = r.data.exams.filter { !it.finished }
                .sortedBy { it.beginAt ?: Long.MAX_VALUE }
                .firstOrNull { it.beginAt != null } ?: r.data.exams.filter { !it.finished }.firstOrNull()
            if (next == null) InfoCell("最新 iTEST 考试", "暂无待考", "有考试安排时会显示在这里")
            else {
                val time = next.beginAt?.let {
                    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(it))
                } ?: "时间待定"
                InfoCell("最新 iTEST 考试", next.name.ifBlank { "未命名考试" }, "开始 " + time)
            }
        }
        is NetResult.NeedLogin -> InfoCell("最新 iTEST 考试", "需要重新登录", r.hint.ifBlank { "到 ITEST 页登录" })
        is NetResult.Rejected -> InfoCell("最新 iTEST 考试", "暂时读不到", r.message.ifBlank { "点开重试" })
        is NetResult.Failed -> InfoCell("最新 iTEST 考试", "暂时读不到", r.message.ifBlank { "点开重试" })
    }
}

private fun nextClassCell(ctx: Context, courses: List<Course>?, week: Int): InfoCell {
    if (courses.isNullOrEmpty()) return InfoCell("下一节课", "还没有课表", "导入课表后显示")
    val rule = Prefs.loadTimeRule(ctx)
    val slots = TimeEngine.buildSlots(16, rule)
    val nowText = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
    val started = (1..16).filter { slots[it]?.first?.let { start -> nowText >= start } == true }.maxOrNull() ?: 0
    val today = LocalDate.now().dayOfWeek.value
    var lesson = NextClass.todayNext(courses, rule, week, today, started)
    var tomorrow = false
    if (lesson == null) {
        val nextDay = if (today == 7) 1 else today + 1
        val nextWeek = if (today == 7) week + 1 else week
        lesson = NextClass.firstOn(courses, rule, nextWeek, nextDay)
        tomorrow = lesson != null
    }
    val l = lesson ?: return InfoCell("下一节课", "暂无后续课程", "点开课表查看本周安排")
    val time = l.start.ifBlank { "第" + l.startPeriod + "节" } + "-" + l.end.ifBlank { "第" + l.endPeriod + "节" }
    val room = l.room.ifBlank { "教室未定" }
    return InfoCell("下一节课", l.name.ifBlank { "未命名课程" }, (if (tomorrow) "明天 " else "今天 ") + time + " · " + room)
}

private fun todayCell(week: Int): InfoCell {
    val date = LocalDate.now()
    val names = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val weekday = names[(date.dayOfWeek.value - 1).coerceIn(0, 6)]
    val parts = ArrayList<String>()
    if (week > 0) parts.add("第 " + week + " 教学周")
    parts.add("今年第 " + date.dayOfYear + " 天")
    parts.add("本月第 " + date.dayOfMonth + " 天")
    parts.add(lunarText(date))
    return InfoCell("今日日期", "${date.monthValue} 月 ${date.dayOfMonth} 日 $weekday", parts.joinToString(" · "))
}

private fun lunarText(date: LocalDate): String {
    return runCatching {
        val cal = ChineseCalendar()
        cal.timeInMillis = java.util.GregorianCalendar(
            date.year, date.monthValue - 1, date.dayOfMonth, 12, 0
        ).timeInMillis
        val month = cal.get(ChineseCalendar.MONTH)
        val day = cal.get(ChineseCalendar.DAY_OF_MONTH)
        val leap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        val months = arrayOf("正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月")
        val days = arrayOf(
            "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
        )
        "农历" + (if (leap) "闰" else "") +
            months.getOrElse(month) { (month + 1).toString() + "月" } +
            days.getOrElse(day - 1) { day.toString() + "日" }
    }.getOrDefault("农历日期暂不可用")
}

private fun decimal(v: Double, digits: Int): String =
    java.math.BigDecimal.valueOf(v).setScale(digits, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

@Composable
private fun ProfileInfoTile(
    cell: InfoCell?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(18.dp)
    Card(
        modifier = modifier
            .height(112.dp)
            .then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    cell?.title ?: "读取中",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (onClick != null) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                cell?.main ?: "…",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                cell?.note ?: " ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 右上角一键切换：跟随系统 → 浅色 → 深色 → 跟随系统；旧版「自动」点一下先回到浅色。 */
internal fun nextThemeMode(mode: String): String = when (mode) {
    Prefs.THEME_LIGHT -> Prefs.THEME_DARK
    Prefs.THEME_DARK -> Prefs.THEME_SYSTEM
    else -> Prefs.THEME_LIGHT
}

private fun themeModeLabel(mode: String): String = when (mode) {
    Prefs.THEME_LIGHT -> "浅色"
    Prefs.THEME_DARK -> "深色"
    Prefs.THEME_AUTO -> "自动"
    else -> "跟随系统"
}

@Composable
private fun ThemeModeToggle(mode: String, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.size(40.dp)) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(initialScale = 0.55f, animationSpec = tween(220))) togetherWith
                    (fadeOut(tween(140)) + scaleOut(targetScale = 0.55f, animationSpec = tween(140)))
            },
            label = "themeModeIcon"
        ) { current ->
            Icon(
                imageVector = when (current) {
                    Prefs.THEME_LIGHT -> Icons.Filled.LightMode
                    Prefs.THEME_DARK -> Icons.Filled.DarkMode
                    else -> Icons.Filled.BrightnessAuto
                },
                contentDescription = "切换显示模式，当前：" + themeModeLabel(current),
                tint = Color.White,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}
