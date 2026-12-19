package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtWorkText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class XxtCourseLoaded(
    val works: NetResult<List<XxtWorkText.Task>>,
    val exams: NetResult<List<XxtWorkText.Task>>,
    val points: NetResult<XxtWorkText.PointScan>
)

/** 单门课程详情：只读该课程的作业、考试与任务点，不扫描其他课程。 */
@Composable
fun XxtCourseDetailScreen(course: XxtApi.Course, onBack: () -> Unit, onLogin: () -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf<XxtCourseLoaded?>(null) }
    var tab by remember { mutableIntStateOf(0) }

    LaunchedEffect(round) {
        busy = true
        error = ""
        needLogin = false
        val result = withContext(Dispatchers.IO) {
            val uname = runCatching { XxtAccountStore.list(ctx).firstOrNull()?.uname.orEmpty() }.getOrDefault("")
            if (uname.isBlank()) return@withContext NetResult.NeedLogin("还没有保存过学习通账号，先去「更多 → 学习通」登录一次")
            val session = runCatching { XxtAccountStore.session(ctx, uname) }.getOrNull()
                ?: return@withContext NetResult.NeedLogin("这台设备上没有 $uname 的会话，重新登录一次")
            val api = XxtApi()
            api.restore(session.header)
            val p = api.courseParams(course.courseId, course.classId, course.cpi)
                ?: return@withContext NetResult.Failed("课程主页没打开，拿不到这门课的作业/考试参数")
            val w = api.workTasks(course.courseId, course.classId, p)
            val e = api.examTasks(course.courseId, course.classId, p)
            val t = api.taskPoints(course.courseId, course.classId, p)
            NetResult.ok(XxtCourseLoaded(w, e, t))
        }
        when (result) {
            is NetResult.Ok -> {
                val d = result.data
                loaded = d
                needLogin = d.works is NetResult.NeedLogin || d.exams is NetResult.NeedLogin || d.points is NetResult.NeedLogin
            }
            is NetResult.NeedLogin -> { needLogin = true; error = result.hint }
            is NetResult.Rejected -> error = result.message
            is NetResult.Failed -> error = result.message
        }
        busy = false
    }

    GdPage(title = "课程详情", onBack = onBack) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                busy -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在单独读取这门课的作业、考试与任务点…", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("只请求这一门课，不会扫描其他课程。", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error.isNotBlank() -> GdError(
                    message = error,
                    retry = if (!needLogin) ({ round++ } as () -> Unit) else null,
                    actionLabel = if (needLogin) "去登录" else null,
                    onAction = if (needLogin) onLogin else null
                )
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    Text(course.name.ifBlank { "未命名课程" }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    if (course.teacher.isNotBlank()) Text(course.teacher, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        uri.openUri("https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse" +
                            "?courseid=${course.courseId}&clazzid=${course.classId}" +
                            (if (course.cpi.isNotBlank()) "&cpi=${course.cpi}" else ""))
                    }, modifier = Modifier.fillMaxWidth()) { Text("打开官方章节页（进度以学校为准）") }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("作业") })
                        FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("考试") })
                        FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("任务点") })
                    }
                    Spacer(Modifier.height(8.dp))
                    when (tab) {
                        0 -> XxtTaskBlock("作业", loaded?.works)
                        1 -> XxtTaskBlock("考试", loaded?.exams)
                        else -> XxtPointBlock(loaded?.points)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun XxtTaskBlock(label: String, res: NetResult<List<XxtWorkText.Task>>?) {
    when (res) {
        null -> Text("还没读取到$label。", style = MaterialTheme.typography.bodySmall)
        is NetResult.Ok -> {
            val list = res.data
            Text(if (list.isEmpty()) "这门课没有$label。" else "共 ${list.size} 项$label：" +
                XxtWorkText.summary(list), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (x in list) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(x.name.ifBlank { "（没给标题）" }, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("状态：${x.status.ifBlank { "未知" }}", style = MaterialTheme.typography.bodySmall,
                            color = if (x.todo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        is NetResult.NeedLogin -> Text(res.hint, color = MaterialTheme.colorScheme.error)
        is NetResult.Rejected -> Text(res.message, color = MaterialTheme.colorScheme.error)
        is NetResult.Failed -> Text(res.message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun XxtPointBlock(res: NetResult<XxtWorkText.PointScan>?) {
    when (res) {
        null -> Text("还没读取到任务点。", style = MaterialTheme.typography.bodySmall)
        is NetResult.Ok -> {
            val scan = res.data
            Text("章节 ${scan.chapters} 个，任务点 ${scan.points.size} 个" +
                (if (scan.failedChapters > 0) "，有 ${scan.failedChapters} 章没拉到" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (scan.points.isEmpty()) Text("这门课没读到任务点（可能是没有，或页面结构没认出来）。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in scan.points) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.name.ifBlank { "（没给名称）" }, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("${p.chapter} · ${p.kind} · " + when (p.passed) {
                            true -> "已完成"; false -> "未完成"; null -> "状态未知"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        is NetResult.NeedLogin -> Text(res.hint, color = MaterialTheme.colorScheme.error)
        is NetResult.Rejected -> Text(res.message, color = MaterialTheme.colorScheme.error)
        is NetResult.Failed -> Text(res.message, color = MaterialTheme.colorScheme.error)
    }
}
