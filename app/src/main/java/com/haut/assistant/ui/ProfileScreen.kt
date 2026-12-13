package com.haut.assistant.ui

import android.provider.AlarmClock
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.haut.assistant.ui.common.GdSwitch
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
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
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.lib.LibAutoLogin
import com.haut.assistant.lib.PlatformLoginText
import com.haut.assistant.lib.WebVpn
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.gdPressable
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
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
fun ProfileScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId

    // 一个账号都没有：整页换成空态。统计、头像、同步时刻都没有意义。
    if (accountId == 0L) {
        GdPage(title = "个人主页", onBack = null) { inner ->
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

    // 绩点：库里的成绩算出来才有数字
    var gpa by remember(accountId) { mutableStateOf<GpaStat.Result?>(null) }
    var gpaLoaded by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId) {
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

    GdPage(title = "个人主页", onBack = null) { inner ->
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
            val vpnCtx = LocalContext.current
            var webVpnOn by remember { mutableStateOf(Prefs.webVpnEnabled(vpnCtx)) }
            ProfileAccountCard(
                // 名字仍认不出来时退回学号（displayNameOf 存着的那份是「拼音」这类标签词时会给空串）
                name = shownName.ifBlank { vm.ui.studentNo },
                studentNo = vm.ui.studentNo,
                avatarPath = vm.ui.avatarPath,
                neverLoggedIn = accountLoaded &&
                    account != null &&
                    (account?.lastLoginAt ?: 0L) <= 0L,
                onSwitch = { showAccounts = true },
                onOpen = { nav.push(Route.ProfileDetail) },
                onRelogin = { nav.push(Route.UnifiedLogin) },
                // 原来那张「登录状态」卡整块去掉，三个小项并排同一行（原来那张卡拿本机罐里的
                // Cookie 当登录凭据，那套说法连同那张卡一起删掉了）。
                // 「把图书馆这两个平台登一遍」这颗按钮保留，挪到那一行旁边；
                // 「再问一次状态」改成那一行旁边的「再问一次」。
                loginStatus = {
                    // 2026-11-30：原来那三个小项（教务/OPAC/智慧空间）整块收进「登录状态」页，
                    // 六平台并列、各自带重登与「记住」开关。
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("登录状态", style = MaterialTheme.typography.bodyMedium)
                                // 六个平台名一行排不下会把「校园跑」拆成「校」+「园跑」两行
                                // （2026-12-10 深色复核截图里就是这样）。这里显式分两行，
                                // 断点落在平台之间，不在词中间。
                                Text("教务 · 学习通 · AI\n图书馆 · 完美校园 · 校园跑",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.TextButton(onClick = { nav.push(Route.PlatformStatus) }) {
                                Text("查看")
                            }
                        }
                    }
                },
                // 信息卡片里的「校外走 WebVPN」开关（用户要求把它放进我的信息卡片）。
                // 票据当场问一次：库里的两个站共用一个罐，问哪个都一样。
                // 「上次被弹回登录页」也是当场问一次（它由最近一次经代理的请求记账，
                // 见 lib/LibHttp.kt 的 lastWebVpnNeedsRelogin）。
                webVpn = {
                    ProfileWebVpnGdSwitch(
                        enabled = webVpnOn,
                        ticket = vm.lib.hasWebVpnTicket(),
                        stale = vm.lib.webVpnNeedsRelogin(),
                        onToggle = { on ->
                            // 先把界面跟着拨过去：拨开关本身是同步写偏好 + 推给两个客户端
                            webVpnOn = on
                            vm.lib.setWebVpnEnabled(on)
                        }
                    )
                }
            )

            // 「全部功能」那张卡在 2026-12-10 撤掉了：底栏已经有「校园」这一格，
            // 它进的就是同一页（MoreScreen），同一个去处两个入口只会让人犹豫点哪个。
            // 需要它的地方（老用户习惯）还在：底栏「校园」与设置里的入口都没动。

            GdSection("快捷入口")
            // 统一登录（2026-12-01 用户要求）：我的页也要有一个一眼能点的入口
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.VpnKey,
                    title = "统一登录",
                    subtitle = "教务 / 学习通 / 闪动 / 胖乖",
                    modifier = Modifier.weight(1f),
                    onClick = { vm.nav.push(Route.UnifiedLogin) }
                )
            }
            Spacer(Modifier.height(8.dp))
            // **图书馆与抢课放第一排**（2026-11-30）：这两件事一个学期里天天要用，
            // 而它们的入口此前藏在「更多 → 功能」里（图书馆那一格更是根本点不进去，
            // 见 MoreScreen 里那条修复），要滑好几屏才找得到。
            // 摆在这一页最前面，进「我的」一眼就能点。
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.LocalLibrary,
                    title = "图书馆",
                    subtitle = "书目检索、座位预约、研讨间",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Lib) }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.Search,
                    title = "抢课",
                    subtitle = "选课季狂点那几天用",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Grab) }
            }
            Spacer(modifier = Modifier.height(12.dp))
            // **仪表盘 + 宿舍水电**（2026-11-30）：一键查全部数据，或直接进水电页
            Row(Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.Dashboard,
                    title = "仪表盘",
                    subtitle = "校园网、电费、考试、天气一次查完",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Dashboard) }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.WaterDrop,
                    title = "宿舍水电",
                    subtitle = "余额与今日用电",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Utilities) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                // AI 已经是底部一级 Tab（2026-12-02），这里不再放同一入口的快捷卡；
                // 空出来的位置给「分享课表」，它在本页没有别的入口。
                QuickEntryCard(
                    icon = Icons.Filled.QrCode,
                    title = "分享课表",
                    subtitle = "生成二维码，别人扫码就能导入",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.QrShare) }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.FolderZip,
                    title = "文件工具",
                    subtitle = "压缩解压、Word 转 PDF",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.FileTools) }
            }
            Spacer(Modifier.height(12.dp))
            // 学习资源（2026-12-13）：校内检索与刷题宝典都是本仓的静态页，交给浏览器打开。
            // 放在这一行是为了让「我的」也能一眼到这两个天天用的工具，不必再进「更多」翻分组。
            val studyCtx = LocalContext.current
            fun openStudy(url: String) {
                runCatching {
                    studyCtx.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url)
                        )
                    )
                }
            }
            Row(Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.Search,
                    title = "校内检索",
                    subtitle = "通知、教务、图书馆一起搜",
                    modifier = Modifier.weight(1f)
                ) { openStudy(com.haut.assistant.campus.StudyLinks.SEARCH) }
                Spacer(Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.Description,
                    title = "刷题宝典",
                    subtitle = "按题库刷题、看解析",
                    modifier = Modifier.weight(1f)
                ) { openStudy(com.haut.assistant.campus.StudyLinks.TIKU) }
            }
            Spacer(Modifier.height(12.dp))
            // **考试倒计时**（2026-11-30 用户要求）：把最近几场考试摆在这里，一眼看到「还有几天」。
            // 数据是后台检查考试安排时顺手存下来的那份文本（`Prefs.examTexts`），
            // 这一页不再单独去教务拉一遍 —— 少一次网络请求，也不会因为没网就显示空白。
            val examCtx = androidx.compose.ui.platform.LocalContext.current
            ExamCountdownCard(
                accountId = accountId,
                onOpen = {
                    val sem = Prefs.semester(examCtx, Prefs.curAccountId(examCtx))
                    nav.push(
                        Route.InfoDetail(
                            InfoPages.EXAM_KEY,
                            EXAM_TITLE,
                            InfoPages.examPath(sem.xnm, sem.xqm)
                        )
                    )
                }
            )
            Spacer(modifier = Modifier.height(12.dp))
            // 起床闹钟只记住「上次选的时间」（存在偏好里，重开 App 还在），真正响的是系统时钟
            // （见 launchWakeAlarm —— 自己实现闹钟既重复了系统已有的东西，又会在厂商省电策略下
            // 该响的时候不响）。默认 7:00：多数人的起床时间，选中之后这一次点一下就能改。
            val alarmCtx = LocalContext.current
            var alarmHour by remember { mutableIntStateOf(Prefs.wakeAlarmHour(alarmCtx)) }
            var alarmMinute by remember { mutableIntStateOf(Prefs.wakeAlarmMinute(alarmCtx)) }
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.Grade,
                    title = "成绩查询",
                    subtitle = "按学期看成绩与绩点",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Grades) }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.Description,
                    title = "教务信息",
                    subtitle = "预警、旷课、学分、个人信息",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.InfoList) }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.Schedule,
                    title = "上课时间",
                    subtitle = "节次对应的起止时刻",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.TimeRulePage) }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.Notifications,
                    title = "课前提醒",
                    subtitle = "每门课可单独设置",
                    modifier = Modifier.weight(1f)
                ) { nav.push(Route.Reminders) }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickEntryCard(
                    icon = Icons.Filled.EventNote,
                    title = "考试安排",
                    subtitle = "教务里的考试时间与考场",
                    modifier = Modifier.weight(1f)
                ) {
                    // 就是教务信息里的那一页：走同一条取页/缓存/导出的路，
                    // 不为它单独写一个页面（单独写一套迟早与「教务信息」的解析跑偏）。
                    // 路径要带学年学期：考试表按学期查（见 InfoPages.examPath）
                    val sem = Prefs.semester(examCtx, Prefs.curAccountId(examCtx))
                    nav.push(
                        Route.InfoDetail(
                            InfoPages.EXAM_KEY,
                            EXAM_TITLE,
                            InfoPages.examPath(sem.xnm, sem.xqm)
                        )
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                QuickEntryCard(
                    icon = Icons.Filled.Alarm,
                    title = "起床闹钟",
                    subtitle = "选个时间，交给系统时钟",
                    modifier = Modifier.weight(1f)
                ) {
                    showWakeAlarmPicker(alarmCtx, alarmHour, alarmMinute) { h, m ->
                        alarmHour = h
                        alarmMinute = m
                        // 先记下再拉起系统时钟：用户取消系统那一步，下次进来仍是他刚选的时间
                        Prefs.setWakeAlarm(alarmCtx, h, m)
                        launchWakeAlarm(alarmCtx, h, m)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            // 学校常用软件：充话费、充水电费、接水/洗衣机、校园跑、校园墙这些事都在**别的 App** 里，
            // 这一页只负责把它们找出来、一键打开（缴费与洗衣我们自己做不了，不假装做得了一行都不写）。
            QuickEntryCard(
                icon = Icons.Filled.Apps,
                title = "学校常用软件",
                subtitle = "充话费、水电费、洗衣机、校园跑、校园墙",
                modifier = Modifier.fillMaxWidth()
            ) { nav.push(Route.SchoolApps) }

            GdSection("数据统计")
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
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { nav.push(Route.Stats) }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ShowChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("学习统计", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "近 7 天上课时长、各学期绩点变化，折线图画出来",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            GdSection("本机缓存")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "下面这几样都存在这台手机上，不看也能用。课表与成绩要到各自页面去拉 —— 那里才有一套重新排课、重新算绩点的逻辑，不在这儿另抄一份。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "最近一次同步", style = MaterialTheme.typography.bodyLarge)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = when {
                                    !accountLoaded -> "正在读本机…"
                                    account == null -> "本机找不到这个账号的记录"
                                    else -> profileSyncText(account?.lastSyncAt ?: 0L, nowTick)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        // 这颗按钮**不出网**：它只重新读本机保存的昵称与头像
                        OutlinedButton(
                            onClick = {
                                vm.refreshAccount()
                                cacheNote = "已重新读本机保存的账号资料（昵称、头像）。没有出网，成绩与课表也没动。"
                            }
                        ) {
                            Text("刷新本机资料")
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    CacheRow(
                        title = "个人信息（学籍页）",
                        detail = when {
                            !accountLoaded -> "正在读本机…"
                            cachedPage == null -> "本机还没有这一份，点右边拉一次"
                            (cachedPage?.fetchedAt ?: 0L) <= 0L ->
                                "${cachedPage?.rows?.size ?: 0} 行 · ${cachedPage?.paragraphs?.size ?: 0} 段"
                            else ->
                                "${cachedPage?.rows?.size ?: 0} 行 · ${cachedPage?.paragraphs?.size ?: 0} 段 · " +
                                    profileSyncText(cachedPage?.fetchedAt ?: 0L, nowTick)
                        },
                        action = if (updatingInfo) "正在拉…" else "从教务更新",
                        enabled = !updatingInfo && vm.sessions.current() != null
                    ) {
                        val s = vm.sessions.current()
                        if (s == null) {
                            cacheNote = "还没有登录，先登录再从教务拉。"
                        } else {
                            updatingInfo = true
                            cacheNote = "正在从教务读个人信息…"
                            scope.launch {
                                val out = withContext(Dispatchers.IO) {
                                    runCatching {
                                        InfoApi(s).fetch(
                                            InfoPages.STUDENT_INFO_KEY,
                                            InfoPages.STUDENT_INFO,
                                            "个人信息"
                                        )
                                    }.getOrElse { NetResult.Failed(ZfHttp.translate(it), it) }
                                }
                                val page = out.valueOrNull()
                                if (page == null) {
                                    // 失败就说失败，不拿本机那份旧的冒充刚拉到的
                                    cacheNote = "这次没拉到：" + out.message("教务那边没给东西")
                                } else {
                                    withContext(Dispatchers.IO) { vm.repo.info.save(page, accountId) }
                                    cachedPage = page
                                    cachedChineseName = ProfileDetailText.names(page, vm.ui.studentNo).chinese
                                    rememberRealNameOfPage(vm, page)
                                    // 真的从教务拉到了 —— 「最近一次同步」跟着往前走
                                    vm.touchSync()
                                    nowTick = System.currentTimeMillis()
                                    cacheNote = "已更新：教务给了 " +
                                        "${page.rows.size} 行、${page.paragraphs.size} 段，本机现在存着这一份。"
                                }
                                updatingInfo = false
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    CacheRow(
                        title = "课表",
                        detail = courses?.let { "本机存着 ${it.size} 门课" } ?: "正在读本机…",
                        action = "去课表页",
                        enabled = true
                    ) { nav.switchTab(Route.Timetable) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    CacheRow(
                        title = "成绩",
                        detail = when {
                            !gpaLoaded -> "正在读本机…"
                            gradeCount == 0 -> "本机还没有成绩缓存"
                            else -> "本机存着 $gradeCount 门"
                        },
                        action = "去成绩页",
                        enabled = true
                    ) { nav.push(Route.Grades) }
                    if (cacheNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = cacheNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            GdSection("其他")
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { nav.push(Route.Settings) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "设置", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "本机保存的东西与其他偏好",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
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
    onOpen: () -> Unit,
    onRelogin: () -> Unit,
    loginStatus: @Composable () -> Unit,
    webVpn: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            // 整张卡可点：进「我的信息」看学籍、班级、教务里的入学照片等完整信息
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
            Spacer(modifier = Modifier.height(12.dp))
            loginStatus()
            // 「校外走 WebVPN」开关另起一块：它跟上方那三个平台的状态不是一回事
            // （那三个是「这块平台现在能不能用」，这一颗是「图书馆那两条路允不允许走代理」）。
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))
            webVpn()
            // 从没登录成功过的账号（老版本登录失败时会留下这种记录）要说清它不是个能用的账号，
            // 不然它看起来和正常账号一模一样 —— 用户报的就是这个。
            if (neverLoggedIn) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "这个账号还没有登录成功过。它现在不能用来查课表或成绩，" +
                        "要么重新登录一次，要么在账号管理里把它删掉。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRelogin) {
                    Text("重新登录")
                }
            }
        }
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
