package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.haut.assistant.ui.common.GdSwitch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtNoticeApi
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtNoticeList
import com.haut.assistant.xxt.XxtWorkText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **学习通：作业 / 考试 / 成绩（只读）**（2026-11-30，解析规则取自 `LIXIYAN01/chaoxing-api`）。
 *
 * ## 一次跑完整条链
 * 对每门课：课程主页（抠 `courseid/clazzid/cpi/workEnc/examEnc`）→ 作业列表 → 考试列表。
 * 综合成绩另走 `stat2-ans`（要 `cpi`，所以也先读课程主页）。
 *
 * ## 为什么默认只跑前几门
 * 每门课要打 2~3 个请求，一次全跑十几门既慢又容易被风控。默认跑前 6 门，
 * 结果里写明「只查了 6 门 / 共 N 门」，不假装查全了。
 *
 * ## 只读
 * 这一页**只做 GET**：不交作业、不考试、不改状态。作业详情点开是浏览器里的原页面。
 */
@Composable
fun XxtWorkScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var works by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var exams by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var scores by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var tab by remember { mutableStateOf(0) }
    var checkedCourses by remember { mutableStateOf(0) }
    var totalCourses by remember { mutableStateOf(0) }
    var notices by remember { mutableStateOf<List<XxtNoticeList.Notice>>(emptyList()) }
    var noticeWhy by remember { mutableStateOf("") }
    var openNotice by remember { mutableStateOf("") }

    val uname = Prefs.xxtUname(ctx)

    fun load() {
        if (busy) return
        val saved = XxtAccountStore.session(ctx, uname)
        if (saved == null || saved.header.isBlank()) {
            note = "学习通还没登录（或会话过期）：先到「更多 → 学习 → 学习通」登录一次。"
            return
        }
        busy = true
        note = "正在逐门课取作业与考试…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val api = XxtApi().also { it.restore(saved.header) }
                    val courses = (api.courses() as? NetResult.Ok)?.data ?: emptyList()
                    val w = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val e = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val sc = ArrayList<Pair<String, String>>()
                    var ok = 0
                    // 每门课 2~3 个请求；最多查前 16 门，页面上会写明实际查了几门。
                    for (c in courses.take(16)) {
                        val wr = api.workTasks(c.courseId, c.classId)
                        if (wr is NetResult.Ok) {
                            ok++
                            for (t in wr.data) w.add(Triple(c.name, c.courseId, t))
                        }
                        val er = api.examTasks(c.courseId, c.classId)
                        if (er is NetResult.Ok) {
                            for (t in er.data) e.add(Triple(c.name, c.courseId, t))
                        }
                        val sr = api.overallScore(c.courseId, c.classId)
                        if (sr is NetResult.Ok && sr.data.isNotBlank()) sc.add(c.name to sr.data)
                    }
                    val nres = XxtNoticeApi.fetch(saved.header)
                    Triple(courses.size, Triple(w, e, sc), ok to nres)
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                note = "取的时候出了意外：" + (outcome.exceptionOrNull()?.message ?: "未知原因")
            } else {
                totalCourses = r.first
                works = r.second.first
                exams = r.second.second
                scores = r.second.third
                when (val nr = r.third.second) {
                    is NetResult.Ok -> { notices = nr.data; noticeWhy = "" }
                    is NetResult.Failed -> { notices = emptyList(); noticeWhy = nr.message }
                    is NetResult.Rejected -> { notices = emptyList(); noticeWhy = nr.message }
                    else -> { notices = emptyList(); noticeWhy = "学习通会话需要重新登录一次" }
                }
                checkedCourses = minOf(16, r.first)
                note = "查到 " + r.first + " 门课里的 " + checkedCourses + " 门" +
                    if (r.third.first == 0) "（作业列表一门都没打开 —— 多半是 workEnc 没抠到或会话过期）" else ""
            }
            busy = false
        }
    }

    // 首屏自动查一次（2026-12-14 用户要求：进页面就有，不用先点一下）
    LaunchedEffect(Unit) { runCatching { load() } }

    GdBackPage(nav = vm.nav, title = "学习通成绩与待办") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { load() }, enabled = !busy) {
                    Text(if (busy) "正在取…" else "刷新全部")
                }
                if (busy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
            }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((i, label) in listOf("作业 " + works.size, "考试 " + exams.size, "成绩 " + scores.size).withIndex()) {
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) })
                }
            }

            Spacer(Modifier.height(10.dp))
            when (tab) {
                0 -> TaskListBlock(works, "作业", "这门课没有作业")
                1 -> Column {
                    TaskListBlock(exams, "考试", "这门课没有考试")
                    val examNotices = notices.filter { it.kind == "考试" }
                    if (examNotices.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        GdSection("收件箱里的考试通知")
                        for (n in examNotices) {
                            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(n.title, style = MaterialTheme.typography.bodyMedium)
                                    if (n.deadline.isNotBlank()) {
                                        Text("截止 " + n.deadline, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error)
                                    }
                                    if (n.url.isNotBlank()) {
                                        TextButton(onClick = {
                                            runCatching {
                                                ctx.startActivity(
                                                    android.content.Intent(
                                                        android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse(n.url)
                                                    )
                                                )
                                            }
                                        }) { Text("打开考试页") }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    GdSection("按课程看成绩")
                    val courseNames = (scores.map { it.first } + works.map { it.first } + exams.map { it.first }).distinct()
                    if (courseNames.isEmpty()) {
                        Text(
                            "没有取到任何课程数据。常见原因是会话过期，或课程主页没给 cpi / workEnc / examEnc。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for (course in courseNames) {
                            val total = scores.firstOrNull { it.first == course }?.second?.takeIf { it.isNotBlank() }
                            val ws = works.filter { it.first == course }.map { it.third }
                            val es = exams.filter { it.first == course }.map { it.third }
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(course, style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.height(4.dp))
                                    Text("综合成绩：" + (total ?: "学习通统计页没有给出"), style = MaterialTheme.typography.bodyMedium, color = if (total != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("作业：" + XxtWorkText.summary(ws), style = MaterialTheme.typography.bodySmall)
                                    Text("考试：" + XxtWorkText.summary(es), style = MaterialTheme.typography.bodySmall)
                                    val doneW = ws.count { it.status == "已完成" }
                                    val doneE = es.count { it.status == "已完成" }
                                    Text("已完成：作业 $doneW 项，考试 $doneE 项；待批阅：作业 ${ws.count { it.status == "待批阅" }} 项，考试 ${es.count { it.status == "待批阅" }} 项",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Text("作业与考试的单项得分未在列表接口中给出，这里只展示状态与综合成绩，不推算分数。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // ── 收件箱（学习通通知中心，2026-12-13 实测接口）──
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GdSection("收件箱")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (!busy) load() }) { Text(if (busy) "取…" else "刷新") }
            }
            Text(
                XxtNoticeList.summary(notices),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (noticeWhy.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(noticeWhy, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            for (n in notices.take(8)) {
                val open = openNotice == n.id
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    onClick = {
                        openNotice = if (open) "" else n.id
                        if (open && n.url.isNotBlank()) {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(n.url)
                                    )
                                )
                            }
                        }
                    }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val badgeColor = when (n.kind) {
                                "考试" -> MaterialTheme.colorScheme.error
                                "作业" -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                n.kind,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor
                            )
                            if (!n.read) {
                                Spacer(Modifier.width(6.dp))
                                Text("未读", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(n.time, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(n.title, style = MaterialTheme.typography.bodyMedium)
                        if (n.deadline.isNotBlank()) {
                            Text("截止 " + n.deadline, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                        if (open) {
                            Spacer(Modifier.height(6.dp))
                            if (n.content.isNotBlank()) {
                                Text(n.content, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (n.url.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text("点这一行走浏览器打开", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            if (notices.size > 8) {
                Text("只列了最新 8 条（共 " + notices.size + " 条）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ── 考勤（本机签到日志）2026-11-30 ──
            Spacer(Modifier.height(12.dp))
            GdSection("考勤（本机签到日志）")
            val logEntries = remember { com.haut.assistant.xxt.XxtLog.all(ctx) }
            val att = remember(logEntries) { com.haut.assistant.xxt.XxtAlign.attendance(logEntries) }
            if (!att.hasData) {
                Text("还没有签到记录。自动签到跑过之后这里会有统计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("签过 " + att.sessions + " 场 · 成功 " + att.okCount + " 人次 · 失败 " + att.failCount,
                    style = MaterialTheme.typography.bodyMedium)
                for ((course, n) in att.byCourse.take(5)) {
                    Text("· " + course + "  " + n + " 场",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                com.haut.assistant.xxt.XxtAlign.ATTENDANCE_WHY,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ── 作业提醒开关（2026-11-30）──
            Spacer(Modifier.height(10.dp))
            var notifyOn by remember { mutableStateOf(Prefs.homeworkNotify(ctx)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("每天提醒未交作业", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "查一次作业列表，有没交的就发一条通知；每天只发一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = notifyOn,
                    onCheckedChange = { v ->
                        notifyOn = v
                        Prefs.setHomeworkNotify(ctx, v)
                        if (v) com.haut.assistant.xxt.HomeworkCheck.schedule(ctx)
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "作业与考试列表按学习通给的顺序列出，状态原样照抄（未交 / 未完成 / 待批阅 / 已完成）。" +
                    "这一页只读：不交作业、不改任何状态。" +
                    "作业详情页里没有截止时间字段（实测），所以提醒只说「有几项没交」，不编还剩几天。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 按课程分组、组内按状态分档显示（用户要的「分类按模块显示」）。 */
@Composable
private fun TaskListBlock(
    items: List<Triple<String, String, XxtWorkText.Task>>,
    label: String,
    emptyText: String
) {
    if (items.isEmpty()) {
        Text("还没有数据，点上面的按钮取一次。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val byCourse = items.groupBy { it.first }
    for ((course, list) in byCourse) {
        Spacer(Modifier.height(6.dp))
        GdSection(course)
        val tasks = list.map { it.third }
        Text(XxtWorkText.summary(tasks), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((status, group) in XxtWorkText.groupByStatus(tasks)) {
            Spacer(Modifier.height(4.dp))
            Text(
                status + "（" + group.size + "）",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (status == "未交" || status == "未完成") MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            for (t in group) {
                Text("· " + t.name, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp))
            }
        }
    }
}
