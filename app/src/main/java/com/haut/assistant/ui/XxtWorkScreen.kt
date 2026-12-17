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

private data class CourseRow(
    val name: String,
    val works: Int,
    val doneWorks: Int,
    val exams: Int,
    val doneExams: Int,
    val points: Int,
    val passedPoints: Int,
    val knownPoints: Int,
    val chapters: Int,
    val failedChapters: Int,
    val opened: Boolean
)

private data class WorkLoad(
    val total: Int,
    val works: List<Triple<String, String, XxtWorkText.Task>>,
    val exams: List<Triple<String, String, XxtWorkText.Task>>,
    val points: List<Triple<String, String, XxtWorkText.Point>>,
    val rows: List<CourseRow>,
    val opened: Int,
    val notice: NetResult<List<XxtNoticeList.Notice>>
)

/**
 * **学习通：课程 / 作业 / 考试 / 任务点（只读）**。
 *
 * 先扫描课程列表，再逐门课取课程主页参数，依次查作业、考试与章节任务点；
 * 不再调用综合成绩页，也不推算分数。
 *
 * ## 只读
 * 这一页只做 GET：不交作业、不考试、不提交任务点、不改状态。
 * 任务点扫描失败的章节会在课程行里明确标注，不把它当成已完成。
 */
@Composable
fun XxtWorkScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var works by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var exams by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var points by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Point>>>(emptyList()) }
    var rows by remember { mutableStateOf<List<CourseRow>>(emptyList()) }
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
        note = "正在先扫描课程，再逐门课检查作业、考试与任务点…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val api = XxtApi().also { it.restore(saved.header) }
                    val courses = when (val cr = api.courses()) {
                        is NetResult.Ok -> cr.data
                        is NetResult.Failed -> error(cr.message)
                        is NetResult.Rejected -> error(cr.message)
                        else -> error("学习通会话需要重新登录一次")
                    }
                    val w = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val e = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val pts = ArrayList<Triple<String, String, XxtWorkText.Point>>()
                    val rs = ArrayList<CourseRow>()
                    var opened = 0
                    // 先扫描课程，再逐门课扫描；每门课只取一次课程主页参数后复用到作业、考试和任务点。
                    for (c in courses) {
                        val p = api.courseParams(c.courseId, c.classId)
                        val ws = if (p != null) {
                            opened++
                            (api.workTasks(c.courseId, c.classId, p) as? NetResult.Ok)?.data.orEmpty()
                        } else emptyList()
                        val es = if (p != null) {
                            (api.examTasks(c.courseId, c.classId, p) as? NetResult.Ok)?.data.orEmpty()
                        } else emptyList()
                        val scan = if (p != null) {
                            (api.taskPoints(c.courseId, c.classId, p) as? NetResult.Ok)?.data
                        } else null
                        val cps = scan?.points.orEmpty()
                        for (t in ws) w.add(Triple(c.name, c.courseId, t))
                        for (t in es) e.add(Triple(c.name, c.courseId, t))
                        for (pt in cps) pts.add(Triple(c.name, c.courseId, pt))
                        rs.add(
                            CourseRow(
                                name = c.name,
                                works = ws.size,
                                doneWorks = ws.count { it.status == "已完成" },
                                exams = es.size,
                                doneExams = es.count { it.status == "已完成" },
                                points = cps.size,
                                passedPoints = cps.count { it.passed == true },
                                knownPoints = cps.count { it.passed != null },
                                chapters = scan?.chapters ?: 0,
                                failedChapters = scan?.failedChapters ?: 0,
                                opened = p != null
                            )
                        )
                    }
                    val nres = XxtNoticeApi.fetch(saved.header)
                    WorkLoad(courses.size, w, e, pts, rs, opened, nres)
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                note = "扫描中断：" + (outcome.exceptionOrNull()?.message ?: "未知原因")
            } else {
                totalCourses = r.total
                works = r.works
                exams = r.exams
                points = r.points
                rows = r.rows
                when (val nr = r.notice) {
                    is NetResult.Ok -> { notices = nr.data; noticeWhy = "" }
                    is NetResult.Failed -> { notices = emptyList(); noticeWhy = nr.message }
                    is NetResult.Rejected -> { notices = emptyList(); noticeWhy = nr.message }
                    else -> { notices = emptyList(); noticeWhy = "学习通会话需要重新登录一次" }
                }
                checkedCourses = r.opened
                note = "课程 " + r.total + " 门，成功打开课程主页 " + r.opened + " 门" +
                    if (r.opened == 0 && r.total > 0) "（多半是会话过期或页面改版）" else ""
            }
            busy = false
        }
    }

    // 首屏自动查一次（2026-12-14 用户要求：进页面就有，不用先点一下）
    LaunchedEffect(Unit) { runCatching { load() } }

    GdBackPage(nav = vm.nav, title = "学习通课程与待办") { padding ->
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
                for ((i, label) in listOf(
                    "课程 " + rows.size,
                    "作业 " + works.size,
                    "考试 " + exams.size,
                    "任务点 " + points.size
                ).withIndex()) {
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) })
                }
            }

            Spacer(Modifier.height(10.dp))
            when (tab) {
                0 -> if (rows.isEmpty()) {
                    Text(
                        "还没有课程数据。点「刷新全部」重新扫描；会话过期时会在这里说明原因。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    for (c in rows) {
                        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Text(c.name.ifBlank { "未命名课程" }, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(4.dp))
                                if (!c.opened) {
                                    Text("课程主页没打开：可能没有权限、会话过期或页面改版。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("作业 " + c.doneWorks + "/" + c.works + " 已完成 · 考试 " +
                                        c.doneExams + "/" + c.exams + " 已完成",
                                        style = MaterialTheme.typography.bodySmall)
                                    val pointLine = when {
                                        c.chapters == 0 -> "任务点：课程里没找到章节 id"
                                        c.points == 0 && c.failedChapters == 0 -> "任务点：已扫描 " + c.chapters + " 章，回包里没有任务点"
                                        else -> "任务点：已过 " + c.passedPoints + "/" + c.points + "（状态可识别 " +
                                            c.knownPoints + " 项，扫描 " + c.chapters + " 章" +
                                            (if (c.failedChapters > 0) "，失败 " + c.failedChapters + " 章" else "") + "）"
                                    }
                                    Text(pointLine, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                1 -> TaskListBlock(works, "作业", "这门课没有作业")
                2 -> Column {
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
                    GdSection("按课程看任务点")
                    if (points.isEmpty()) {
                        Text(
                            "还没有任务点数据。任务点需要按课程逐章查询；如果所有课程都为空，多半是课程页没有给出章节 id 或会话过期。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for ((course, list) in points.groupBy { it.first }) {
                            val cps = list.map { it.third }
                            Spacer(Modifier.height(6.dp))
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(course, style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.height(4.dp))
                                    Text("已过 " + cps.count { it.passed == true } + "/" + cps.size +
                                        " · 状态可识别 " + cps.count { it.passed != null } + " 项",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    for (pt in cps) {
                                        val mark = when (pt.passed) {
                                            true -> "已通过"
                                            false -> "未通过"
                                            null -> "状态未知"
                                        }
                                        Text("· " + pt.chapter + "｜" + pt.kind + "｜" + pt.name + "（" + mark + "）",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(start = 4.dp, top = 3.dp))
                                    }
                                }
                            }
                        }
                        Text("任务点只做读取扫描，不会提交或修改学习进度；状态未识别的条目照实标注，不推算为已完成。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    "任务点按课程逐章只读扫描，不提交、不修改学习进度；状态未识别会照实标注。" +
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
