package com.haut.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.campusnet.TrafficMonth
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.theme.GdLook
import com.haut.assistant.utilities.UtilityAlert
import com.haut.assistant.utilities.WanxiaoCache
import com.haut.assistant.xueshi.XsTerm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **仪表盘：一键查全部**（2026-11-30 用户要求「电费 宿舍等支持显示在我的页面中，或者增加一个仪表盘功能 一键查询全部数据」）。
 *
 * ## 一次点击、各自独立
 * 四块数据一起来：**校园网（本机这条会话）**、**宿舍电费**、**考试倒计时**、**两个校区天气**。
 * 每一块**各自失败各自说**：天气连不上不该把电费那一块也弄成「失败」，
 * 反过来电费没配房间也不该挡住校园网。
 *
 * ## 为什么校园网这块能真出数
 * 2026-11-30 实测：认证服务器 `172.16.154.130:80` 的 `rad_user_info` 回 JSONP，
 * 带在线 IP、上下行、累计流量与时长（详见 [CampusNetText] 的 KDoc）。
 * 它**只在校园网内可达**，走流量时这里会说「可能不在校园网里」，不当成故障。
 *
 * ## 界面口径（Alpha 9.78.28）
 * 统一走 GdInfoCard：每块一个图标头、主要数值放在正文位置、次要说明压低对比；
 * 学习平台只读数据按平台分卡，失败文案原样保留，不拿空数组冒充「没有课程」。
 */
@Composable
fun DashboardScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId

    var busy by remember { mutableStateOf(false) }
    var at by remember { mutableStateOf("") }
    var study by remember { mutableStateOf<List<com.haut.assistant.platform.StudyCard>>(emptyList()) }
    var studyBusy by remember { mutableStateOf(false) }
    var studyNote by remember { mutableStateOf("") }

    var net by remember { mutableStateOf<CampusNetText.Info?>(null) }
    var water by remember { mutableStateOf<WanxiaoApi.Water?>(null) }
    var waterWhy by remember { mutableStateOf("") }
    var weather by remember { mutableStateOf<CampusApi.Weather?>(null) }
    var weatherCampus by remember { mutableStateOf("") }

    val examLines = remember(accountId) {
        val texts = Prefs.examTexts(ctx, accountId)
        texts.split("\\n").map { it.trim() }.filter { it.isNotEmpty() }
            .map { ExamCountdown.parseItem(ExamPlan.Item(key = it, text = it)) }
    }
    val today = java.time.LocalDate.now()
    val upcoming = ExamCountdown.upcoming(examLines, today)

    fun loadAll(force: Boolean = true) {
        if (busy) return
        busy = true
        scope.launch {
            // 1) 校园网：只有一条只读接口；顺手记一条采样给「流量月报」用
            val info = withContext(Dispatchers.IO) { CampusNetApi.info() }
            net = info
            if (info.ok && info.sumBytes != null) {
                val old = TrafficMonth.decode(Prefs.trafficSamples(ctx))
                val now = TrafficMonth.add(
                    old, TrafficMonth.Sample(System.currentTimeMillis(), info.sumBytes)
                )
                Prefs.setTrafficSamples(ctx, TrafficMonth.encode(now))
            }
            // 2) 电费：拿上次查过的房间直接查；没存过就如实说去水电页查一次
            val sid = Prefs.wanxiaoSid(ctx)
            val verify = Prefs.wanxiaoRoomVerify(ctx)
            if (sid.isBlank() || verify.isBlank()) {
                water = null
                waterWhy = "还没记住你的宿舍：去「更多 → 校园 → 宿舍水电」查一次，之后这里就能一键查。"
            } else {
                val api = WanxiaoApi()
                val key = WanxiaoCache.waterKey(sid, verify)
                val cache = if (!force) HourlyCache.read(ctx, key) else null
                val old = cache?.takeIf { it.fresh }?.let { WanxiaoCache.decodeWater(it.text) }
                if (cache != null && old != null) {
                    water = old
                    waterWhy = "已读 1 小时缓存（" + HourlyCache.timeText(cache.at) + "）；点「一键查全部」立即更新。"
                } else {
                    val r = withContext(Dispatchers.IO) { api.water(sid, verify) }
                    when (r) {
                        is NetResult.Ok -> {
                            water = r.data
                            waterWhy = ""
                            runCatching { HourlyCache.write(ctx, key, WanxiaoCache.encodeWater(r.data)) }
                        }
                        else -> {
                            val stale = if (!force) HourlyCache.read(ctx, key, Long.MAX_VALUE)?.let { WanxiaoCache.decodeWater(it.text) } else null
                            if (stale != null) {
                                water = stale
                                waterWhy = "这次没连上，显示上次缓存：" + r.message("未知原因")
                            } else {
                                water = null
                                waterWhy = "查电费没成功：" + r.message("未知原因")
                            }
                        }
                    }
                }
            }
            // 3) 天气：莲花街（主校区）
            val w = withContext(Dispatchers.IO) {
                CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA)
            }
            weather = w
            weatherCampus = CampusNewsText.CAMPUS_LIANHUA
            at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
            busy = false
        }
    }

    // 首屏自动查一次（2026-12-14）：进仪表盘就有数，不必先点「一键查全部」
    fun loadStudy() {
        if (studyBusy) return
        studyBusy = true
        studyNote = ""
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { com.haut.assistant.platform.StudyReadOnly.load(ctx) } }
            if (r.isSuccess) {
                study = r.getOrNull().orEmpty()
                studyNote = "只读数据 · 各平台独立更新"
            } else {
                studyNote = "学习平台这次没拉到：" + (r.exceptionOrNull()?.message ?: "未知原因")
            }
            studyBusy = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { loadAll(false) }
        loadStudy()
    }

    GdBackPage(nav = vm.nav, title = "仪表盘") { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            DashboardHero(
                busy = busy || studyBusy,
                at = at,
                onRefresh = { loadAll(true); loadStudy() }
            )

            GdSection("学习平台 · 只读", divider = false)
            if (studyBusy && study.isEmpty()) {
                DashboardLoading("正在读学习通、闪动校园与 iTEST…")
            }
            if (studyNote.isNotBlank()) {
                Text(
                    studyNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            study.forEach { card ->
                GdInfoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DashboardIconTile(Icons.Filled.School)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            card.platform,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (card.ok) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                card.headline,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (card.ok) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (card.lines.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                    }
                    card.lines.forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }

            // ── 校园网 ──
            GdSection("校园网")
            GdInfoCard {
                DashboardCardHeader(Icons.Filled.Wifi, "本机会话")
                val n = net
                if (n == null) {
                    DashboardMuted("还没查（点上面那颗按钮）")
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        CampusNetText.summaryLine(n),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    if (n.ok) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            CampusNetText.totalLine(n),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (n.mac.isNotBlank()) {
                            Text(
                                "本机 MAC：" + n.mac,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // **流量月报**（2026-11-30）：服务器只给累计量，没有月账单接口，
                    // 所以这里用自己攒的采样算「本月用量」；样本不够就直说。
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(GdLook.RadiusSection),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "流量月报",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(3.dp))
                            val samples = TrafficMonth.decode(Prefs.trafficSamples(ctx))
                            val monthKey = TrafficMonth.monthKey(System.currentTimeMillis())
                            Text(
                                TrafficMonth.text(TrafficMonth.report(samples, monthKey)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        CampusNetText.DEVICE_LIST_WHY,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ── 宿舍电费 ──
            GdSection("宿舍电费")
            GdInfoCard {
                DashboardCardHeader(Icons.Filled.Bolt, "剩余电量")
                val w = water
                val name = Prefs.wanxiaoRoomName(ctx)
                if (w == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        waterWhy.ifBlank { "还没查（点上面那颗按钮）" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (waterWhy.isBlank()) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.error
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        (name.ifBlank { w.room }) + " · 剩 " +
                            UtilityAlert.trimNum(w.remainYuan ?: 0.0) + " 元",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    val low = UtilityAlert.shouldWarn(
                        w.remainYuan, UtilityAlert.threshold(ctx)
                    )
                    if (low) {
                        Text(
                            "低于你设的提醒额度了，记得充钱。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (w.todayKwh != null) {
                        Text(
                            "今日用电 " + String.format(java.util.Locale.US, "%.2f", w.todayKwh) + " 度",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { vm.nav.push(Route.Utilities) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GdLook.RadiusSection)
                ) { Text("去水电页") }
            }

            // ── 考试倒计时 ──
            GdSection("考试倒计时")
            if (upcoming.isEmpty()) {
                GdInfoCard {
                    DashboardCardHeader(Icons.Filled.Event, "近期安排")
                    Spacer(Modifier.height(8.dp))
                    DashboardMuted(
                        if (examLines.isEmpty())
                            "本机还没有考试安排：后台每天查一次教务，查到会有通知。"
                        else "最近没有还没考的场次。"
                    )
                }
            } else {
                upcoming.take(3).forEach { e ->
                    val left = ExamCountdown.daysLeft(e, today) ?: 0
                    GdInfoCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(GdLook.RadiusSection),
                                color = if (left <= 1) MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.width(60.dp)
                            ) {
                                Text(
                                    when (left) { 0 -> "今天"; 1 -> "明天"; else -> "$left 天" },
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (left <= 1) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onPrimaryContainer,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    ExamCountdown.lineOf(e, today),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ── 学期与假期（2026-11-30）──
            GdSection("学期与假期")
            GdInfoCard {
                DashboardCardHeader(Icons.Filled.CalendarMonth, "本学期进度")
                val termStart = remember(accountId) { Prefs.termClockStartOf(ctx, accountId) }
                val termEnd = remember(accountId) { Prefs.termEndOf(ctx, accountId) }
                val clock = XsTerm.dayClock(termStart, termEnd)
                if (clock == null) {
                    Spacer(Modifier.height(8.dp))
                    DashboardMuted("还不知道这一学期哪天开学，算不出第几天与放假时间。去课表页设一下学期起始。")
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "今天是本学期的第 ${clock.dayIndex} 天 · 共 ${clock.totalDays} 天",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { clock.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (clock.remainingDays > 0) "距放假还有 ${clock.remainingDays} 天"
                        else "学期已经结束了",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (clock.remainingDays in 1..14) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ── 天气 ──
            GdSection("天气")
            GdInfoCard {
                DashboardCardHeader(Icons.Filled.WbSunny, "莲花街校区")
                val w = weather
                if (w == null) {
                    Spacer(Modifier.height(8.dp))
                    DashboardMuted("还没查（点上面那颗按钮）")
                } else if (!w.ok) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        w.why,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        CampusNewsText.weatherLine(
                            weatherCampus, w.code, w.temp, w.tMin, w.tMax, w.humidity, w.wind, w.rainProb
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        CampusNewsText.adviceText(w.tMin ?: w.temp ?: 0.0, w.tMax ?: w.temp ?: 0.0, w.code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "校园网这几项只在校园网里查得到（认证服务器在校内网段）；" +
                    "电费要先去水电页查过一次，这里才记得你住哪间。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DashboardIconTile(icon: ImageVector, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.12f),
        modifier = Modifier.size(36.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun DashboardCardHeader(icon: ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DashboardIconTile(icon)
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DashboardMuted(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun DashboardLoading(note: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(note, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DashboardHero(busy: Boolean, at: String, onRefresh: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(GdLook.RadiusLarge),
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(GdLook.RadiusSection),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Cloud,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "一眼看全部",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "校园网、电费、学习平台与天气，各查各的，互不耽误。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRefresh,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(GdLook.RadiusSection)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "正在刷新…" else "刷新全部")
            }
            if (at.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "校园信息更新于 $at",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                )
            }
        }
    }
}
