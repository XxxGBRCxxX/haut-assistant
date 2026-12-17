package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.platform.ItestSummary
import com.haut.assistant.platform.ItestExamPage
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * iTEST 只读概览：只展示服务端已经给出的考试与训练汇总。
 *
 * 手机号与密码统一在「统一登录」里填写；这一页不再放登录表单。
 * 没有会话时只给一个去统一登录的入口，不保存任何密码。
 * 汇总为空或刷新失败都把原文与下一步照实说，不造考试时间与分数。
 */
@Composable
fun ItestScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val api = remember { ItestApi(ctx) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var logged by remember { mutableStateOf(api.hasSession()) }
    var summary by remember { mutableStateOf<ItestSummary?>(null) }
    var examPage by remember { mutableStateOf<ItestExamPage?>(null) }
    var problem by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var reloginTried by remember { mutableStateOf(false) }

    fun savedCreds(): Pair<String, String>? = runCatching {
        val ph = com.haut.assistant.data.prefs.Prefs.loginPhone(ctx).trim()
        if (ph.isBlank()) return@runCatching null
        val pwd = com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, ph + ".itest")
        if (pwd.isBlank()) null else ph to pwd
    }.getOrNull()

    fun read() {
        if (busy) return
        busy = true
        problem = ""
        scope.launch {
            suspend fun loginAgain(): Boolean {
                if (reloginTried) return false
                reloginTried = true
                val c = savedCreds() ?: return false
                val lr = withContext(Dispatchers.IO) {
                    runCatching { api.login(c.first, c.second) }.getOrElse { NetResult.Failed(it.message ?: "重登失败") }
                }
                return lr is NetResult.Ok
            }
            var r = withContext(Dispatchers.IO) { api.summary() }
            if (r is NetResult.NeedLogin && loginAgain()) {
                r = withContext(Dispatchers.IO) { api.summary() }
            }
            when (r) {
                is NetResult.Ok -> {
                    summary = r.data
                    val er = withContext(Dispatchers.IO) { api.exams() }
                    when (er) {
                        is NetResult.Ok -> { examPage = er.data; logged = true }
                        else -> {
                            examPage = null
                            problem = er.message("iTEST 考试列表没拉到")
                            logged = er !is NetResult.NeedLogin
                        }
                    }
                }
                else -> {
                    problem = r.message("iTEST 汇总没拉到")
                    examPage = null
                    if (r is NetResult.NeedLogin) {
                        logged = false
                        summary = null
                        reloginTried = false
                    }
                }
            }
            loaded = true
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        logged = api.hasSession()
        if (logged) read()
    }

    GdBackPage(vm.nav, "iTEST 学习") { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Text(
                "只读查看考试与训练待办；登录与保存凭据都收在「统一登录」。不报名、不提交、不刷进度。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!logged) {
                GdSection("需要登录")
                GdInfoCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("iTEST 还没有登录会话", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "打开「我的 → 统一登录」，填 iTEST 手机号与密码并完成登录；回到这里点刷新即可读取。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.nav.push(Route.UnifiedLogin) }, modifier = Modifier.weight(1f)) {
                                Text("去统一登录")
                            }
                            OutlinedButton(onClick = { read() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (busy) "正在读取…" else "刷新")
                            }
                        }
                        TextButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.ITEST.key)) }) {
                            Icon(Icons.Filled.OpenInNew, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("打开 iTEST 官方网页")
                        }
                    }
                }
            } else {
                if (problem.isNotBlank()) {
                    GdSection("读取失败")
                    GdInfoCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "若上面写着需要登录，请去统一登录重新登录 iTEST；否则点刷新重试。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                GdSection("考试与训练汇总")
                GdInfoCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val s = summary
                        if (s != null) {
                            Text(s.headline(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            s.lines().forEach { line ->
                                Text(line, style = MaterialTheme.typography.bodyMedium)
                            }
                            val ep = examPage
                            if (ep != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "考试列表（共 " + ep.total + " 场）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (ep.exams.isEmpty()) {
                                    Text("本学期暂时没有考试。", style = MaterialTheme.typography.bodySmall)
                                }
                                for (e in ep.exams) {
                                    val whenText = listOfNotNull(
                                        e.beginAt?.let { itestTime(it) },
                                        e.endAt?.let { "至 " + itestTime(it) }
                                    ).joinToString(" ")
                                    Text(e.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        listOfNotNull(
                                            if (e.finished) "已完成" else "未完成",
                                            whenText.takeIf { it.isNotBlank() },
                                            e.limitMinutes?.let { "限时 " + it + " 分钟" },
                                            e.score?.let { "成绩 " + it }
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else if (busy) {
                            Text("正在读取 iTEST 汇总…", style = MaterialTheme.typography.bodySmall)
                        } else if (!loaded) {
                            Text("还没读汇总，点下方刷新。", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("接口这次没有返回考试或训练条目。", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { read() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在读取…" else "刷新")
                    }
                    OutlinedButton(onClick = { vm.nav.push(Route.UnifiedLogin) }, modifier = Modifier.weight(1f)) {
                        Text("统一登录")
                    }
                }
                TextButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.ITEST.key)) }) {
                    Icon(Icons.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("打开 iTEST 官方网页")
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}


private fun itestTime(ms: Long): String =
    runCatching { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(ms)) }.getOrDefault("")
