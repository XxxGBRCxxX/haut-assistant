package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.UnipusCourseProgress
import com.haut.assistant.campus.UnipusProgressParse
import com.haut.assistant.campus.UnipusShelfBook
import com.haut.assistant.campus.UnipusShelfClass
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.UnipusApi
import com.haut.assistant.platform.UnipusAuth
import com.haut.assistant.platform.UnipusProgressApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.PageScrollHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** U校园原生登录 + GUI 选课（账号密码走 USSO，课程列表走我的书架）。只读，不提交学习进度。 */
@Composable
fun UnipusScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val nav = vm.nav
    val api = remember { UnipusApi(ctx) }
    val scope = rememberCoroutineScope()
    var account by remember {
        mutableStateOf(Prefs.loginPhone(ctx).ifBlank { Prefs.studentNo(ctx) })
    }
    fun savedPwd(acct: String): String = runCatching {
        if (acct.isBlank()) "" else SecureStore.passwordOf(ctx, acct.trim() + ".unipus")
    }.getOrDefault("")
    var password by remember { mutableStateOf(savedPwd(account)) }
    var logged by remember { mutableStateOf(api.savedCookie().isNotBlank()) }
    var books by remember { mutableStateOf<List<UnipusShelfBook>?>(null) }
    var selected by remember { mutableStateOf(Prefs.unipusTracked(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var progressFor by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<UnipusCourseProgress?>(null) }
    var progressBusy by remember { mutableStateOf(false) }
    var progressMsg by remember { mutableStateOf("") }
    var expandedUnits by remember { mutableStateOf(setOf<String>()) }

    fun loadShelf(silent: Boolean = false) {
        if (busy) return
        busy = true
        if (!silent) message = "正在读取书架课程…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.shelf() }
            when (r) {
                is NetResult.Ok -> {
                    books = r.data
                    logged = true
                    message = if (r.data.isEmpty()) "书架返回空列表；当前账号下没有可显示的课程。" else ""
                }
                is NetResult.NeedLogin -> {
                    logged = false
                    books = null
                    message = r.hint.ifBlank { "U校园登录态已失效，请重新登录" }
                }
                is NetResult.Rejected -> message = "U校园书架没拉到：" + r.message
                is NetResult.Failed -> message = "U校园书架没拉到：" + r.message
            }
            busy = false
        }
    }

    fun login() {
        if (busy) return
        val acct = account.trim()
        if (acct.isBlank() || password.isBlank()) {
            message = "先填写 U校园 账号（手机号/学号）和密码。"
            return
        }
        busy = true
        message = "正在登录 U校园 统一认证…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { UnipusAuth.login(ctx, acct, password) }
            when (r) {
                is NetResult.Ok -> {
                    runCatching { SecureStore.putPassword(ctx, acct + ".unipus", password) }
                    logged = true
                    message = "登录成功：" + r.data.nickname + "，正在读取课程…"
                    busy = false
                    loadShelf()
                }
                is NetResult.NeedLogin -> { message = r.hint; busy = false }
                is NetResult.Rejected -> { message = r.message; busy = false }
                is NetResult.Failed -> { message = r.message; busy = false }
            }
        }
    }

    fun toggleClass(c: UnipusShelfClass) {
        val k = c.trackKey
        val next = if (selected.contains(k)) selected - k else selected + k
        selected = next
        Prefs.setUnipusTracked(ctx, next)
    }

    fun loadProgress(b: UnipusShelfBook) {
        if (progressBusy) return
        val inst = b.instance.trim()
        if (inst.isBlank()) {
            progressFor = ""
            progress = null
            progressMsg = "这本教材没有课程实例 ID，读不到任务点"
            return
        }
        progressFor = inst
        progressBusy = true
        progress = null
        progressMsg = "正在读取课程任务点与进度…"
        expandedUnits = emptySet()
        scope.launch {
            val r = withContext(Dispatchers.IO) { UnipusProgressApi(ctx).load(inst) }
            when (r) {
                is NetResult.Ok -> {
                    progress = r.data
                    progressMsg = if (r.data.total == 0) "课程树里没有可显示的任务点" else ""
                }
                is NetResult.NeedLogin -> {
                    logged = false
                    progressMsg = r.hint.ifBlank { "U校园登录态已失效，请重新登录" }
                }
                is NetResult.Rejected -> progressMsg = "任务点没读到：" + r.message
                is NetResult.Failed -> progressMsg = "任务点没读到：" + r.message
            }
            progressBusy = false
        }
    }

    LaunchedEffect(Unit) {
        if (api.savedCookie().isNotBlank()) loadShelf(true)
    }

    GdBackPage(nav, "U校园课程") { padding: PaddingValues ->
        PageScrollHost("U校园课程") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GdInfoCard {
                    Text("U校园账号登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "用 USSO（统一认证）直接登录，登录后从「我的书架」列出你的课程和班级；点课程即可勾选追踪。登录只保存票据和账号密码（加密），不提交作业或学习进度。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = account, onValueChange = { account = it },
                        label = { Text("U校园账号（手机号或学号）") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("U校园密码") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { login() }, enabled = !busy) {
                            Text(if (busy) "处理中…" else if (logged) "重新登录并刷新" else "登录并读取课程")
                        }
                        OutlinedButton(onClick = { loadShelf() }, enabled = !busy && logged) {
                            Text("刷新课程")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { nav.push(Route.WebEmbed("platform-unipus")) }) {
                            Text("打开 U校园网页")
                        }
                    }
                    Text(
                        if (logged) "登录态：已保存" else "登录态：未登录",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (logged) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (message.isNotBlank()) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (message.contains("成功")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }

                val list = books
                if (list != null && list.isNotEmpty()) {
                    GdSection("我的课程（已选 ${selected.size} 门追踪）")
                    for (b in list) {
                        GdInfoCard {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        b.name, style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { loadProgress(b) },
                                        enabled = !progressBusy && logged
                                    ) {
                                        Text(if (progressBusy && progressFor == b.instance) "读取中…" else "学习进度")
                                    }
                                }
                                if (b.classes.isEmpty()) {
                                    Text("这个教材下没有返回班级", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    for (c in b.classes) {
                                        val on = selected.contains(c.trackKey)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = on, onCheckedChange = { toggleClass(c) })
                                            Column(Modifier.weight(1f)) {
                                                Text(c.courseName.ifBlank { b.name }, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    listOf(c.className, if (c.classId.isNotBlank()) "班级 ${c.classId}" else "")
                                                        .filter { it.isNotBlank() }.joinToString(" · "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            OutlinedButton(onClick = { toggleClass(c) }) {
                                                Text(if (on) "取消追踪" else "追踪")
                                            }
                                        }
                                    }
                                }
                                if (progressFor == b.instance) {
                                    val pg = progress
                                    if (pg != null) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "已学任务 ${pg.done}/${pg.total} · 学习进度 ${pg.percentOneDecimal}%",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        LinearProgressIndicator(
                                            progress = { if (pg.total <= 0) 0f else pg.done.toFloat() / pg.total },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            "任务点（点单元展开，只读）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        for (u in pg.units) {
                                            val open = expandedUnits.contains(u.id)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        expandedUnits = if (open) expandedUnits - u.id else expandedUnits + u.id
                                                    }
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                Text(if (open) "▾ " else "▸ ", style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    u.title, style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    "${u.done}/${u.total} · ${u.percent}%",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (open) {
                                                for (p in u.points) {
                                                    Row(
                                                        verticalAlignment = Alignment.Top,
                                                        modifier = Modifier.padding(start = 18.dp, top = 2.dp, bottom = 2.dp)
                                                    ) {
                                                        Text(
                                                            if (p.done) "✓" else "○",
                                                            color = if (p.done) MaterialTheme.colorScheme.primary
                                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            style = MaterialTheme.typography.bodySmall
                                                        )
                                                        Spacer(Modifier.height(0.dp))
                                                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                                            Text(
                                                                p.title,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = if (p.done) MaterialTheme.colorScheme.onSurface
                                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                            val meta = buildList {
                                                                add(UnipusProgressParse.kindText(p.kind))
                                                                if (p.durationSeconds > 0) add("学习 ${p.durationSeconds} 秒")
                                                                add(if (p.done) "已完成" else "未完成")
                                                            }.joinToString(" · ")
                                                            Text(
                                                                meta,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else if (progressMsg.isNotBlank()) {
                                        Text(
                                            progressMsg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (list != null && list.isEmpty()) {
                    Text("书架里没有课程。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (!logged) {
                    Text("还没有登录：填上面的账号和密码后点「登录并读取课程」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 更多页里的紧凑入口：显示已追踪的课程数量，点击进入选择页。 */
@Composable
fun UnipusMoreStrip(onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val tracked = Prefs.unipusTracked(ctx)
    GdInfoCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("U校园追踪课程", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (tracked.isEmpty()) "还没有选择追踪课程 · 点这里选择"
                    else "已选择 ${tracked.size} 门 · 在个人主页信息面板只读显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("选择", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}
