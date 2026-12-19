package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.SchoolCookieStore
import com.haut.assistant.campus.XgxtCas
import com.haut.assistant.campus.XgxtHoliday
import com.haut.assistant.campus.XgxtHonor
import com.haut.assistant.campus.XgxtLeave
import com.haut.assistant.campus.XgxtLeaveFlow
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.campus.XgxtWjcf
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.TopTabBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 学工系统四个页面（请假 / 违纪 / 节假日离校 / 荣誉称号）的**原生 App 页**（2026-12-14 重写）。
 *
 * 四页全部走各自的**确定性协议客户端**（[XgxtLeave] / [XgxtWjcf] / [XgxtHoliday] /
 * [XgxtHonor]）：切应用角色 → 调实证过的接口 → 解析 JSON → 用 Compose 画成卡片、
 * 状态标签、分页与筛选。**不再**在这里走「抓脚本猜接口」的旧路，失败就照实说。
 *
 * 仍然只读：提交 / 申诉 / 登记 / 申报这些写操作不在应用里做，页顶留一颗
 * 「去学校官网办理」的入口。
 */
@Composable
fun XgxtNativeScreen(
    page: XgxtPages.Page,
    cookieHeader: String,
    onBack: () -> Unit,
    /**
     * 「用保存的学号密码登一次学工」。null = 没有可用凭据（没勾保存 / 还没登过教务）。
     *
     * 只在用户**点了那颗按钮**时调用一次：一次点击一次密码，不在后台重试。
     */
    onAutoLogin: (suspend () -> XgxtCas.Outcome)? = null
) {
    var showWeb by remember(page.key) { mutableStateOf(false) }
    var round by remember(page.key) { mutableIntStateOf(0) }
    var loginBusy by remember(page.key) { mutableStateOf(false) }
    var loginNote by remember(page.key) { mutableStateOf("") }
    var honorKind by remember(page.key) { mutableStateOf(XgxtHonor.Kind.MY) }
    var honorFilter by remember(page.key) { mutableStateOf(XgxtHonor.Filter.ALL) }
    var state by remember(page.key) { mutableStateOf<Loaded?>(null) }

    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    // 合并「教务会话」与「在校内网页里登录后留下的会话」：
    // 学工与教务同一个后缀、却不是同一张票据，只带教务那几条会落在认证页。
    val fullCookie = remember(page.key, round, cookieHeader) {
        SchoolCookieStore.merge(cookieHeader, SchoolCookieStore.read(ctx))
    }

    LaunchedEffect(page.key, round, fullCookie, honorKind, honorFilter) {
        state = null
        state = withContext(Dispatchers.IO) { loadPage(page.key, fullCookie, honorKind, honorFilter) }
    }

    if (showWeb) {
        EmbeddedWebScreen(page = page, cookieHeader = fullCookie, onBack = {
            // 从网页回来就重读一次：用户很可能刚在那一页登录过
            showWeb = false
            round++
        })
        return
    }

    GdPage(title = page.title, onBack = onBack) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (page.key == "honor") {
                TopTabBar(
                    labels = XgxtHonor.Kind.values().map { it.title },
                    selected = honorKind.ordinal,
                    onPick = { i ->
                        val k = XgxtHonor.Kind.values()[i]
                        if (k != honorKind) {
                            honorKind = k
                            state = null
                        }
                    },
                    title = "荣誉称号分页"
                )
                if (honorKind == XgxtHonor.Kind.INDIVIDUAL) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        XgxtHonor.Filter.values().forEach { f ->
                            FilterChip(
                                selected = f == honorFilter,
                                onClick = {
                                    if (f != honorFilter) {
                                        honorFilter = f
                                        state = null
                                    }
                                },
                                label = { Text(f.label) }
                            )
                        }
                    }
                }
            }
            Box(Modifier.fillMaxSize().weight(1f)) {
                when (val s = state) {
                    null -> GdLoading("正在按学校的协议读数据…")

                    is Loaded.NeedLogin -> NeedLoginPanel(
                        page = page,
                        why = s.why,
                        busy = loginBusy,
                        note = loginNote,
                        canAutoLogin = onAutoLogin != null,
                        onAutoLogin = {
                            val fn = onAutoLogin
                            if (fn != null) {
                                scope.launch {
                                    loginBusy = true
                                    loginNote = ""
                                    when (val r = fn()) {
                                        is XgxtCas.Outcome.Ok -> {
                                            SchoolCookieStore.save(ctx, r.header)
                                            loginNote = ""
                                            round++
                                        }

                                        is XgxtCas.Outcome.NeedCaptcha -> {
                                            loginNote = "这次要验证码，已改走官方页面登录"
                                            showWeb = true
                                        }

                                        is XgxtCas.Outcome.Bad -> loginNote = r.why
                                        is XgxtCas.Outcome.Failed -> loginNote = r.why
                                    }
                                    loginBusy = false
                                }
                            }
                        },
                        onOpenWeb = { showWeb = true },
                        onRetry = { round++ }
                    )

                    is Loaded.Failed -> GdError(
                        message = s.why,
                        retry = { round++ },
                        actionLabel = "去学校官网办理",
                        onAction = { showWeb = true }
                    )

                    is Loaded.Leave -> LeaveBody(
                        page = page, r = s.result,
                        onRetry = { round++ }, onOfficial = { showWeb = true }
                    )

                    is Loaded.Discipline -> DisciplineBody(
                        page = page, r = s.result,
                        onRetry = { round++ }, onOfficial = { showWeb = true }
                    )

                    is Loaded.Holiday -> HolidayBody(
                        page = page, r = s.result,
                        onRetry = { round++ }, onOfficial = { showWeb = true }
                    )

                    is Loaded.Honor -> HonorBody(
                        page = page, r = s.result,
                        onRetry = { round++ }, onOfficial = { showWeb = true }
                    )
                }
            }
        }
    }
}

/** 一页读完之后的四种内容 + 两种失败。 */
private sealed class Loaded {
    data class Leave(val result: XgxtLeave.Result) : Loaded()
    data class Discipline(val result: XgxtWjcf.Result) : Loaded()
    data class Holiday(val result: XgxtHoliday.Result) : Loaded()
    data class Honor(val result: XgxtHonor.Result) : Loaded()
    data class NeedLogin(val why: String) : Loaded()
    data class Failed(val why: String) : Loaded()
}

/**
 * 这一页该走哪个协议客户端（2026-12-14 全部改为确定性协议，不再回退「猜接口」）。
 */
private fun loadPage(
    key: String,
    cookieHeader: String,
    honorKind: XgxtHonor.Kind,
    honorFilter: XgxtHonor.Filter
): Loaded = when (key) {
    "leave" -> when (val r = XgxtLeave.load(cookieHeader)) {
        is XgxtLeave.Result.NeedLogin -> Loaded.NeedLogin(r.why)
        is XgxtLeave.Result.Failed -> Loaded.Failed(r.why)
        is XgxtLeave.Result.Ok -> Loaded.Leave(r)
        is XgxtLeave.Result.Empty -> Loaded.Leave(r)
    }

    "discipline" -> when (val r = XgxtWjcf.load(cookieHeader)) {
        is XgxtWjcf.Result.NeedLogin -> Loaded.NeedLogin(r.why)
        is XgxtWjcf.Result.Failed -> Loaded.Failed(r.why)
        is XgxtWjcf.Result.Ok -> Loaded.Discipline(r)
        is XgxtWjcf.Result.Empty -> Loaded.Discipline(r)
    }

    "holiday" -> when (val r = XgxtHoliday.load(cookieHeader)) {
        is XgxtHoliday.Result.NeedLogin -> Loaded.NeedLogin(r.why)
        is XgxtHoliday.Result.Failed -> Loaded.Failed(r.why)
        is XgxtHoliday.Result.Ok -> Loaded.Holiday(r)
    }

    "honor" -> when (val r = XgxtHonor.load(honorKind, cookieHeader, honorFilter)) {
        is XgxtHonor.Result.NeedLogin -> Loaded.NeedLogin(r.why)
        is XgxtHonor.Result.Failed -> Loaded.Failed(r.why)
        is XgxtHonor.Result.Ok -> Loaded.Honor(r)
        is XgxtHonor.Result.Empty -> Loaded.Honor(r)
    }

    else -> Loaded.Failed("这个页面还没有原生协议，暂时只能去学校官网看。")
}

// ------------------------------------------------------------------ 共用组件

@Composable
private fun NeedLoginPanel(
    page: XgxtPages.Page,
    why: String,
    busy: Boolean,
    note: String,
    canAutoLogin: Boolean,
    onAutoLogin: () -> Unit,
    onOpenWeb: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(why, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.height(28.dp))
            Spacer(Modifier.height(8.dp))
        }
        if (note.isNotBlank()) {
            Text(
                note,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
        }
        if (canAutoLogin) {
            Button(
                enabled = !busy,
                onClick = onAutoLogin,
                modifier = Modifier.fillMaxWidth()
            ) { Text("用保存的学号密码登录") }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(
            onClick = onOpenWeb,
            modifier = Modifier.fillMaxWidth()
        ) { Text("在应用里登录一次") }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) { Text("重试") }
        Spacer(Modifier.height(10.dp))
        Text(
            "登录就是在官方页面上输一次学号密码，登录完会自动回到这一页重读；" +
                "应用只把会话留在本机，不替你提交任何东西。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            page.banner,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/** 页顶那张说明卡：一句说明 + 刷新 / 去官网办理。 */
@Composable
private fun PageToolbar(page: XgxtPages.Page, onRefresh: () -> Unit, onOfficial: () -> Unit) {
    GdInfoCard {
        Text(
            page.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onRefresh) { Text("刷新") }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onOfficial) { Text("去学校官网办理") }
        }
    }
}

@Composable
private fun SourceNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
    )
}

@Composable
private fun EmptyNotice(note: String) {
    GdInfoCard { Text(note, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun StatusPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * 一张记录卡：标题一行（右上角可带状态标签），下面是「标签 + 值」。
 *
 * @param badgeLabel 这个标签对应的字段会挪到右上角当状态标签，正文里不再重复
 */
@Composable
private fun RecordCard(title: String, fields: List<Pair<String, String>>, badgeLabel: String? = null) {
    val badge = if (badgeLabel == null) null else fields.firstOrNull { it.first == badgeLabel }?.second
    val rest = if (badgeLabel == null) fields else fields.filterNot { it.first == badgeLabel }
    GdInfoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (badge != null && badge.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                StatusPill(badge)
            }
        }
        if (rest.isNotEmpty()) Spacer(Modifier.height(4.dp))
        for ((k, v) in rest) GdField(k, v)
    }
}

// ------------------------------------------------------------------ 请假

/** 请假流程演练：只做本机试算，不向学校提交。 */
@Composable
private fun LeaveFlowCard() {
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var calc by remember { mutableStateOf<XgxtLeaveFlow.Calculation?>(null) }
    GdInfoCard {
        Text(
            "请假流程演练（只在本机算，不提交）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = start,
            onValueChange = { start = it },
            label = { Text("开始时间") },
            placeholder = { Text("2026-11-13 17:00") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = end,
            onValueChange = { end = it },
            label = { Text("结束时间") },
            placeholder = { Text("2026-11-15 19:00") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { calc = XgxtLeaveFlow.calculate(start, end) }) { Text("试算天数与流程") }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { start = ""; end = ""; calc = null }) { Text("清空") }
        }
        val result = calc
        if (result != null) {
            Text(
                result.note,
                style = MaterialTheme.typography.bodyMedium,
                color = if (result.valid) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.error
            )
            if (result.valid) {
                Spacer(Modifier.height(4.dp))
                Text("精简流程：", style = MaterialTheme.typography.labelMedium)
                XgxtLeaveFlow.steps(false).forEach { step ->
                    Text(step, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "销假：在下方已通过的记录里点“在本机模拟销假”，只演示流程，不改学校数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LeaveBody(page: XgxtPages.Page, r: XgxtLeave.Result, onRetry: () -> Unit, onOfficial: () -> Unit) {
    var simulatedKeys by remember(r) { mutableStateOf(setOf<String>()) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { PageToolbar(page, onRetry, onOfficial) }
        item { LeaveFlowCard() }
        when (r) {
            is XgxtLeave.Result.Ok -> {
                item { SourceNote("学校系统接口 · 共 " + maxOf(r.total, r.rows.size) + " 条请假记录") }
                items(r.rows.size) { i ->
                    val row = r.rows[i]
                    val key = row.title + "|" + row.fields.joinToString("|") { it.first + "=" + it.second }
                    val check = XgxtLeaveFlow.cancelCheck(row)
                    val done = key in simulatedKeys
                    val fields = if (done) XgxtLeaveFlow.simulateCancel(row, check).simulatedFields else row.fields
                    Column {
                        RecordCard(row.title, fields, badgeLabel = if (done) "流程" else "审批状态")
                        if (!done) {
                            Text(
                                "流程演练：" + check.why,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (check.allowed) {
                                TextButton(onClick = { simulatedKeys = simulatedKeys + key }) {
                                    Text("在本机模拟销假（不提交）")
                                }
                            }
                        } else {
                            Text(
                                "已在本机模拟销假，学校里的记录没有变化。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            is XgxtLeave.Result.Empty -> item { EmptyNotice(r.note) }
            else -> {}
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ------------------------------------------------------------------ 违纪

@Composable
private fun DisciplineBody(page: XgxtPages.Page, r: XgxtWjcf.Result, onRetry: () -> Unit, onOfficial: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { PageToolbar(page, onRetry, onOfficial) }
        when (r) {
            is XgxtWjcf.Result.Ok -> {
                item { SourceNote("学校系统接口 · 共 " + r.rows.size + " 条违纪处分记录") }
                item { SourceNote(XgxtWjcf.CODE_NOTE) }
                items(r.rows.size) { i ->
                    val row = r.rows[i]
                    RecordCard(row.title, row.fields.filterNot { it.second == row.title })
                }
            }

            is XgxtWjcf.Result.Empty -> item { EmptyNotice(r.note) }
            else -> {}
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ------------------------------------------------------------------ 节假日离校

@Composable
private fun HolidayFlowCard() {
    GdInfoCard {
        Text(
            "节假日离校流程演练（只在本机算，不提交）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        XgxtLeaveFlow.steps(true).forEach { step ->
            Text(step, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "已去掉重复填写与纸质环节；下方向已通过记录可点“在本机模拟销假”，不会改动学校数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HolidayBody(page: XgxtPages.Page, r: XgxtHoliday.Result, onRetry: () -> Unit, onOfficial: () -> Unit) {
    var simulatedKeys by remember(r) { mutableStateOf(setOf<String>()) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { PageToolbar(page, onRetry, onOfficial) }
        item { HolidayFlowCard() }
        when (r) {
            is XgxtHoliday.Result.Ok -> {
                item {
                    GdInfoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "当前登记状态",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(r.statusText)
                        }
                    }
                }
                if (r.rows.isEmpty()) {
                    item { EmptyNotice(XgxtHoliday.EMPTY_NOTE) }
                } else {
                    item { SourceNote("登记历史 · 共 " + r.total + " 条，显示 " + r.rows.size + " 条") }
                    items(r.rows.size) { i ->
                        val row = r.rows[i]
                        val key = row.title + "|" + row.fields.joinToString("|") { it.first + "=" + it.second }
                        val check = XgxtLeaveFlow.holidayCancelCheck(row)
                        val done = key in simulatedKeys
                        val fields = if (done) XgxtLeaveFlow.simulateHolidayCancel(row, check).simulatedFields else row.fields
                        Column {
                            RecordCard(row.title, fields, badgeLabel = if (done) "流程" else "审核状态")
                            if (!done) {
                                Text(
                                    "流程演练：" + check.why,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (check.allowed) {
                                    TextButton(onClick = { simulatedKeys = simulatedKeys + key }) {
                                        Text("在本机模拟销假（不提交）")
                                    }
                                }
                            } else {
                                Text(
                                    "已在本机模拟销假，学校里的登记没有变化。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            else -> {}
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ------------------------------------------------------------------ 荣誉称号

@Composable
private fun HonorBody(page: XgxtPages.Page, r: XgxtHonor.Result, onRetry: () -> Unit, onOfficial: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { PageToolbar(page, onRetry, onOfficial) }
        when (r) {
            is XgxtHonor.Result.Ok -> {
                item { SourceNote("「" + r.kind.title + "」共 " + r.total + " 条，显示 " + r.rows.size + " 条") }
                items(r.rows.size) { i ->
                    val row = r.rows[i]
                    val badgeLabel = row.fields.firstOrNull { it.first == "申请状态" || it.first == "审核状态" }?.first
                    RecordCard(row.title, row.fields, badgeLabel = badgeLabel)
                }
            }

            is XgxtHonor.Result.Empty -> item { EmptyNotice(r.note) }
            else -> {}
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
