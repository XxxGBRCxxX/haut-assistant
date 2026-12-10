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
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.runtime.Composable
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
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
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
                    // 每门课 2~3 个请求：默认最多 6 门，够看到「这周要交什么」
                    for (c in courses.take(6)) {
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
                    Triple(courses.size, Triple(w, e, sc), ok)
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
                checkedCourses = minOf(6, r.first)
                note = "查到 " + r.first + " 门课里的 " + checkedCourses + " 门" +
                    if (r.third == 0) "（作业列表一门都没打开 —— 多半是 workEnc 没抠到或会话过期）" else ""
            }
            busy = false
        }
    }

    GdBackPage(nav = vm.nav, title = "学习通待办") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { load() }, enabled = !busy) {
                    Text(if (busy) "正在取…" else "取一次")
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
                1 -> TaskListBlock(exams, "考试", "这门课没有考试")
                else -> {
                    GdSection("综合成绩（学习通统计页抠的）")
                    if (scores.isEmpty()) {
                        Text(
                            "没有取到成绩。" +
                                "学习通那页要 cpi 参数，课程主页没给的时候这里会空 —— 这是接口限制，不是没有成绩。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for ((course, score) in scores) {
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(course, modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium)
                                    Text(score, style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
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
