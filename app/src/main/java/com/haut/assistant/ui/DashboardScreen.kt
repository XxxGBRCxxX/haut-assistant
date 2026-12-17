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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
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
        texts.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            .map { ExamCountdown.parseItem(ExamPlan.Item(key = it, text = it)) }
    }
    val today = java.time.LocalDate.now()
    val upcoming = ExamCountdown.upcoming(examLines, today)

    fun loadAll() {
        if (busy) return
        busy = true
        scope.launch {
            // 1) 校园网：只有一条只读接口；顺手记一条采样给「流量月报」用
            val info = withContext(Dispatchers.IO) { CampusNetApi.info() }
            net = info
            if (info.ok && info.sumBytes != null) {
                val old = com.haut.assistant.campusnet.TrafficMonth.decode(Prefs.trafficSamples(ctx))
                val now = com.haut.assistant.campusnet.TrafficMonth.add(
                    old, com.haut.assistant.campusnet.TrafficMonth.Sample(System.currentTimeMillis(), info.sumBytes)
                )
                Prefs.setTrafficSamples(ctx, com.haut.assistant.campusnet.TrafficMonth.encode(now))
            }
            // 2) 电费：拿上次查过的房间直接查；没存过就如实说去水电页查一次
            val sid = Prefs.wanxiaoSid(ctx)
            val verify = Prefs.wanxiaoRoomVerify(ctx)
            if (sid.isBlank() || verify.isBlank()) {
                water = null
                waterWhy = "还没记住你的宿舍：去「更多 → 校园 → 宿舍水电」查一次，之后这里就能一键查。"
            } else {
                val api = WanxiaoApi()
                val r = withContext(Dispatchers.IO) { api.water(sid, verify) }
                when (r) {
                    is NetResult.Ok -> { water = r.data; waterWhy = "" }
                    else -> { water = null; waterWhy = "查电费没成功：" + r.message("未知原因") }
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
        runCatching { loadAll() }
        loadStudy()
    }

    GdBackPage(nav = vm.nav, title = "仪表盘") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Card(shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("一眼看全部", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(4.dp))
                    Text("校园网、电费、学习平台与天气，各查各的，互不耽误。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { loadAll(); loadStudy() }, enabled = !busy && !studyBusy) {
                            Text(if (busy || studyBusy) "正在刷新…" else "刷新全部")
                        }
                        if (busy || studyBusy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                    }
                    if (at.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("校园信息更新于 $at", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            GdSection("学习平台 · 只读")
            if (studyBusy && study.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.height(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.padding(4.dp))
                    Text("正在读学习通、闪动校园、U校园与 iTEST…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (studyNote.isNotBlank()) {
                Text(studyNote, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            study.forEach { card ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(card.platform, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f))
                            Text(card.headline, style = MaterialTheme.typography.labelMedium,
                                color = if (card.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        card.lines.forEach { line ->
                            Spacer(Modifier.height(3.dp))
                            Text(line, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // ── 校园网 ──
            Spacer(Modifier.height(12.dp))
            GdSection("校园网")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val n = net
                    if (n == null) {
                        Text("还没查（点上面那颗按钮）", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(CampusNetText.summaryLine(n), style = MaterialTheme.typography.bodyMedium)
                        if (n.ok) {
                            Spacer(Modifier.height(4.dp))
                            Text(CampusNetText.totalLine(n), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (n.mac.isNotBlank()) {
                                Text("本机 MAC：" + n.mac, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        // **流量月报**（2026-11-30）：服务器只给累计量，没有月账单接口，
                        // 所以这里用自己攒的采样算「本月用量」；样本不够就直说。
                        Spacer(Modifier.height(6.dp))
                        val samples = com.haut.assistant.campusnet.TrafficMonth.decode(Prefs.trafficSamples(ctx))
                        val monthKey = com.haut.assistant.campusnet.TrafficMonth.monthKey(System.currentTimeMillis())
                        Text("流量月报", style = MaterialTheme.typography.labelMedium)
                        Text(
                            com.haut.assistant.campusnet.TrafficMonth.text(
                                com.haut.assistant.campusnet.TrafficMonth.report(samples, monthKey)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            CampusNetText.DEVICE_LIST_WHY,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ── 宿舍电费 ──
            Spacer(Modifier.height(12.dp))
            GdSection("宿舍电费")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val w = water
                    val name = Prefs.wanxiaoRoomName(ctx)
                    if (w == null) {
                        Text(waterWhy.ifBlank { "还没查（点上面那颗按钮）" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (waterWhy.isBlank()) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.error)
                    } else {
                        Text(
                            (name.ifBlank { w.room }) + " · 剩 " +
                                com.haut.assistant.utilities.UtilityAlert.trimNum(w.remainYuan ?: 0.0) + " 元",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        val low = com.haut.assistant.utilities.UtilityAlert.shouldWarn(
                            w.remainYuan, com.haut.assistant.utilities.UtilityAlert.threshold(ctx)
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
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { vm.nav.push(Route.Utilities) }) { Text("去水电页") }
                }
            }

            // ── 考试倒计时 ──
            Spacer(Modifier.height(12.dp))
            GdSection("考试倒计时")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    if (upcoming.isEmpty()) {
                        Text(
                            if (examLines.isEmpty())
                                "本机还没有考试安排：后台每天查一次教务，查到会有通知。"
                            else "最近没有还没考的场次。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        for (e in upcoming.take(3)) {
                            val left = ExamCountdown.daysLeft(e, today) ?: 0
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    Text(ExamCountdown.lineOf(e, today),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    when (left) { 0 -> "今天"; 1 -> "明天"; else -> left.toString() + " 天" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (left <= 1) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // ── 学期与假期（2026-11-30）──
            Spacer(Modifier.height(12.dp))
            GdSection("学期与假期")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val termEnd = remember(accountId) { Prefs.termEndOf(ctx, accountId) }
                    val clock = com.haut.assistant.xueshi.XsTerm.dayClock(
                        vm.ui.semester.startDate, termEnd
                    )
                    if (clock == null) {
                        Text(
                            "还不知道这一学期哪天开学，算不出第几天与放假时间。去课表页设一下学期起始。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "今天是本学期的第 " + clock.dayIndex + " 天 · 共 " + clock.totalDays + " 天",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { clock.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (clock.remainingDays > 0) "距放假还有 " + clock.remainingDays + " 天"
                            else "学期已经结束了",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (clock.remainingDays in 1..14) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ── 天气 ──
            Spacer(Modifier.height(12.dp))
            GdSection("天气")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val w = weather
                    if (w == null) {
                        Text("还没查（点上面那颗按钮）", style = MaterialTheme.typography.bodyMedium)
                    } else if (!w.ok) {
                        Text(w.why, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(
                            CampusNewsText.weatherLine(
                                weatherCampus, w.code, w.temp, w.tMin, w.tMax, w.humidity, w.wind, w.rainProb
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            CampusNewsText.adviceText(w.tMin ?: w.temp ?: 0.0, w.tMax ?: w.temp ?: 0.0, w.code),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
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
