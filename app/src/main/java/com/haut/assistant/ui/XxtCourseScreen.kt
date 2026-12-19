package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.xxt.XxtCacheCodec
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 学习通「我的课程」（只读）。
 *
 * ## 为什么只有课程、没有百分比
 *
 * 课程进度在超星是**章节级**的：每一章要 `courseid + clazzid + chapterId + enc`，
 * 百分比还得再读一遍章节树的 `point` 字段。这一页只做能证实的部分 ——
 * 用 [XxtApi.courses] 拿到课程列表，点进去是**官方章节页**（那里显示的就是学校认的进度）。
 *
 * 不编一个「已学 62%」：超星没有一条接口直接回这个数，硬算出来的百分比会和教务/老师那边的惩罚
 * 对不上，比不显示更坏。
 */
@Composable
fun XxtCourseScreen(onBack: () -> Unit, onLogin: () -> Unit) {
    val ctx = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    // 失败类别决定给哪颗按钮（2026-12-14，Alpha 9.78.16）：
    // 以前这里**不管哪种失败都只给「重试」**，可「还没保存过学习通账号」重试一万次也一样。
    var failAction by remember { mutableStateOf(FailureAction.Action.NONE) }
    var courses by remember { mutableStateOf<List<XxtApi.Course>>(emptyList()) }
    var webUrl by remember { mutableStateOf("") }
    var selectedCourse by remember { mutableStateOf<XxtApi.Course?>(null) }
    var cacheAt by remember { mutableStateOf(0L) }

    LaunchedEffect(round) {
        busy = true
        error = ""
        val force = round > 0
        val out: Pair<NetResult<List<XxtApi.Course>>, Long> = withContext(Dispatchers.IO) {
            val uname = runCatching { XxtAccountStore.list(ctx).firstOrNull()?.uname.orEmpty() }
                .getOrDefault("")
            if (uname.isBlank()) return@withContext NetResult.NeedLogin("还没有保存过学习通账号，先去「更多 → 学习通」登录一次") to 0L
            val key = XxtCacheCodec.coursesKey(uname)
            if (!force) {
                val cached = HourlyCache.read(ctx, key)
                if (cached != null && cached.fresh) {
                    XxtCacheCodec.decodeCourses(cached.text)?.let {
                        return@withContext NetResult.ok(it) to cached.at
                    }
                }
            }
            val session = runCatching { XxtAccountStore.session(ctx, uname) }.getOrNull()
                ?: return@withContext NetResult.NeedLogin("这台设备上没有 $uname 的会话，重新登录一次") to 0L
            val api = XxtApi()
            api.restore(session.header)
            val res = api.courses()
            if (res is NetResult.Ok) {
                runCatching { HourlyCache.write(ctx, key, XxtCacheCodec.encodeCourses(res.data)) }
                res to System.currentTimeMillis()
            } else res to 0L
        }
        val res = out.first
        cacheAt = out.second
        failAction = FailureAction.of(res)
        when (res) {
            is NetResult.Ok -> courses = res.data
            is NetResult.NeedLogin -> error = res.hint
            is NetResult.Rejected -> error = res.message
            is NetResult.Failed -> error = res.message
        }
        busy = false
    }

    selectedCourse?.let { c ->
        XxtCourseDetailScreen(course = c, onLogin = onLogin, onBack = { selectedCourse = null })
        return
    }

    if (webUrl.isNotBlank()) {
        EmbeddedWebScreen(
            page = XgxtPages.Page(
                key = "xxt-course",
                title = "课程章节",
                url = webUrl,
                note = "这是学习通官方的章节页，进度以它为准。",
                readOnly = true,
                needJwCookie = false
            ),
            cookieHeader = "",
            onBack = { webUrl = "" }
        )
        return
    }

    GdPage(title = "我的课程", onBack = onBack) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                busy -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在按学习通的协议读课程…", style = MaterialTheme.typography.bodyMedium)
                }

                error.isNotBlank() -> {
                    val retry: (() -> Unit)? = if (failAction == FailureAction.Action.RETRY) {
                        { round++ }
                    } else null
                    val login = failAction == FailureAction.Action.LOGIN
                    GdError(
                        message = error,
                        retry = retry,
                        actionLabel = if (login) FailureAction.label(FailureAction.Action.LOGIN) else null,
                        onAction = if (login) onLogin else null
                    )
                }

                courses.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("这个账号下没有课程", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "如果是刚开学，可能还没选上课；空表就是空表，不是读失败。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "共 ${courses.size} 门。点进课程可单独查看它的作业、考试和任务点；章节进度以学校页面为准。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (cacheAt > 0) {
                                    Text(
                                        "数据缓存 1 小时 · 更新于 " + HourlyCache.timeText(cacheAt) + " · 点刷新立即更新",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton(onClick = { round++ }) { Text("刷新") }
                        }
                    }
                    items(courses) { c ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { selectedCourse = c },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    c.name.ifBlank { "（课程名没给）" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (c.teacher.isNotBlank()) {
                                    Text(
                                        c.teacher,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { selectedCourse = c }) { Text("进入课程") }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }
}
