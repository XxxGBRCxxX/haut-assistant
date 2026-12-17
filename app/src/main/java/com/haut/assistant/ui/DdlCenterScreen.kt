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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.planner.DdlStore
import com.haut.assistant.planner.Deadlines
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.platform.ItestSummary
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtWorkText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 跨平台 DDL 中心。
 *
 * 聚合三类来源：本页手动录入（可带截止时间）、学习通未交作业/未完成考试（平台多数不发截止时间，
 * 照实标「平台未给截止时间」）、iTEST 待完成考试计数（只有数量，没有逐场日期）。
 * 平台没有给出的日期不推算；完成勾选仅写本机，不回写学校平台。
 */
@Composable
fun DdlCenterScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Deadlines.Item>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { items = withContext(Dispatchers.IO) { DdlStore.list(ctx) } }

    fun addManual() {
        val t = title.trim()
        if (t.isEmpty()) { status = "先填事项标题。"; return }
        val dueAt = if (due.isBlank()) null else Deadlines.parseDueOrNull(due)
        if (due.isNotBlank() && dueAt == null) {
            status = "时间格式认不出，请写 2026-12-20 23:59 或 12月20日 23:59。"
            return
        }
        val item = Deadlines.Item(
            id = "manual:" + System.currentTimeMillis(),
            title = t,
            source = "手动",
            dueAt = dueAt,
            detail = if (dueAt == null) "未设截止时间" else "手动设定的截止时间"
        )
        scope.launch {
            items = withContext(Dispatchers.IO) { DdlStore.add(ctx, item) }
            title = ""
            due = ""
            status = "已加入 DDL。"
        }
    }

    fun syncPlatforms() {
        if (busy) return
        busy = true
        status = "正在同步学习通与 iTEST 待办…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val incoming = ArrayList<Deadlines.Item>()
                    val notes = ArrayList<String>()
                    val acc = XxtAccountStore.list(ctx).firstOrNull { XxtAccountStore.session(ctx, it.uname) != null }
                    if (acc == null) {
                        notes.add("学习通未登录")
                    } else {
                        val saved = XxtAccountStore.session(ctx, acc.uname)
                        if (saved == null || saved.header.isBlank()) {
                            notes.add("学习通会话为空")
                        } else {
                            val api = XxtApi()
                            if (api.restore(saved.header) <= 0) {
                                notes.add("学习通会话无法恢复")
                            } else {
                                when (val cr = api.courses()) {
                                    is NetResult.Ok -> {
                                        val courses = cr.data
                                        maybeAddCourseDeadlines(api, courses, incoming, notes, acc.uname)
                                    }
                                    else -> notes.add(cr.message("学习通课程没拉到"))
                                }
                            }
                        }
                    }
                    val it = ItestApi(ctx)
                    if (!it.hasSession()) notes.add("iTEST 未登录")
                    else when (val sr = it.summary()) {
                        is NetResult.Ok -> addItest(sr.data, incoming)
                        else -> notes.add(sr.message("iTEST 待办没拉到"))
                    }
                    DdlStore.merge(ctx, incoming) to Triple(incoming.size, notes, incoming)
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                status = "同步失败：" + (outcome.exceptionOrNull()?.message ?: "未知原因")
            } else {
                items = r.first
                val note = r.second.second.joinToString("；")
                val n = r.second.first
                status = if (n == 0) "本次没有新增待办" + (if (note.isBlank()) "。" else "（$note）。")
                else "已同步 $n 条待办" + (if (note.isBlank()) "。" else "；$note。")
            }
            busy = false
        }
    }

    GdBackPage(nav = vm.nav, title = "DDL 中心") { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            GdSection("跨平台待办")
            Text(
                "统一收开放置作业、考试与手动 DDL。平台没给截止时间的只列出来，不猜测日期；学通勾选只记本机。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { syncPlatforms() }, enabled = !busy) { Text(if (busy) "同步中…" else "同步学习通 / iTEST") }
                TextButton(onClick = { items = DdlStore.list(ctx) }) { Text("刷新列表") }
            }
            if (status.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            if (items.isEmpty()) {
                Text("还没有 DDL。可以手动添加，或登录学习通 / iTEST 后点同步。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                items.forEach { entry ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = entry.done, onCheckedChange = {
                            scope.launch { items = withContext(Dispatchers.IO) { DdlStore.toggle(ctx, entry.id) } }
                        })
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(entry.title, fontWeight = FontWeight.Medium, color = if (entry.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            val sub = entry.source + " · " + Deadlines.dueText(entry)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = if (!entry.done && entry.dueAt != null && entry.dueAt < System.currentTimeMillis()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (entry.detail.isNotBlank()) Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            scope.launch { items = withContext(Dispatchers.IO) { DdlStore.remove(ctx, entry.id) } }
                        }) { Text("删除") }
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(18.dp))
            GdSection("手动添加")
            OutlinedTextField(title, { title = it }, label = { Text("事项标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(due, { due = it }, label = { Text("截止时间（可空）") }, placeholder = { Text("2026-12-20 23:59") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = { addManual() }, enabled = title.isNotBlank()) { Text("加入 DDL") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun addItest(s: ItestSummary, out: MutableList<Deadlines.Item>) {
    val n = s.examTodo ?: return
    if (n <= 0) return
    out.add(
        Deadlines.Item(
            id = "itest:exam-todo",
            title = "iTEST $n 场考试待完成",
            source = "iTEST",
            dueAt = null,
            detail = "汇总接口只给了数量，逐场截止时间以 iTEST 考试页为准",
            target = "Itest"
        )
    )
}

private fun maybeAddCourseDeadlines(
    api: XxtApi,
    courses: List<XxtApi.Course>,
    out: MutableList<Deadlines.Item>,
    notes: MutableList<String>,
    account: String
) {
    if (courses.isEmpty()) { notes.add("学习通没有课程"); return }
    var ok = 0
    for (c in courses.take(10)) {
        val wr = api.workTasks(c.courseId, c.classId)
        if (wr is NetResult.Ok) {
            ok++
            for (t in wr.data) if (t.todo) out.add(xxtItem(c.name, c.courseId, "作业", t, account))
        }
        val er = api.examTasks(c.courseId, c.classId)
        if (er is NetResult.Ok) {
            ok++
            for (t in er.data) if (t.todo) out.add(xxtItem(c.name, c.courseId, "考试", t, account))
        }
    }
    if (ok == 0) notes.add("学习通作业与考试都没拉到")
}

private fun xxtItem(course: String, courseId: String, kind: String, t: XxtWorkText.Task, account: String): Deadlines.Item {
    val key = "xxt:" + account + ":" + courseId + ":" + kind + ":" + (t.workId.ifBlank { t.name })
    return Deadlines.Item(
        id = key,
        title = course + " · " + t.name,
        source = "学习通",
        dueAt = null,
        detail = kind + " · " + t.status + " · 截止时间平台未给",
        target = "XxtWork"
    )
}
