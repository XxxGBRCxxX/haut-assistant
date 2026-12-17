package com.haut.assistant.ui

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.UnipusCourse
import com.haut.assistant.campus.UnipusParse
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.UnipusApi
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * U校园课程（原生读，2026-12-14 第二批：换成真能通的端点）。
 *
 * ## 这一页解决什么
 *
 * 以前想看一眼「我这门课学到哪」要进内嵌网页、滚过一堆推广位、还得找入口。
 * 现在直接读 JSON，一门课一行。
 *
 * ## 为什么还要填一个「课程资源 ID」
 *
 * 2026-12-14 实测：`ucloud.unipus.cn` 的课程列表接口**必须带 `courseResourceId`**，
 * 空体回 `{"code":500,"msg":"server error!"}`；而「一次列出我所有课」的接口
 * （`getMyCourseList` / `getCourseList`）对学生身份回 `{"code":6012,"msg":"permission denied"}`。
 * 也就是说**没有「先列全部」这条路**，只能拿一门课的 ID 去问。
 *
 * 所以这一页只能拿一门课的 ID 去问。**ID 不让用户手抄**（2026-12-14，用户 m02476）：
 * 在内嵌网页里进一次课程，[com.haut.assistant.ui.EmbeddedWebScreen] 就从地址或请求体里
 * 把 `courseResourceId` 捡下来存进加密偏好（见 `platform/UnipusCapture.kt`），
 * 回到这一页直接读；输入框只是自动记不下时的兜底。
 * **没有 ID 时绝不显示「你没有课程」**，而是说清「先去网页里进一次课程」。
 *
 * ## 它不做什么（别让用户误会）
 *
 * - **不代做作业、不刷进度、不提交**：只有列表，`learnState` 里我们不认识的码一个字都不印；
 * - **不管登录**：登录在内嵌页里做（WebView），这一页只读已经存下的 Cookie；
 * - 没 Cookie 时**绝不显示「没有课程」**，而是让人去登一次。
 *
 * ## 三态
 *
 * 加载中（一句话）→ 成功（列表或空表）→ 失败（原因照实说 + 重试 / 去登录）。
 */
@Composable
fun UnipusCoursesScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val api = remember { UnipusApi(ctx) }
    var state by remember { mutableStateOf<State>(State.Loading) }
    var rid by remember { mutableStateOf(api.savedResourceId()) }
    var tick by remember { mutableStateOf(0) }
    // 「最近进过的课程」：进过第二门课起才有意义，一门时这里只有它自己
    val recent = remember(tick) { api.recentResourceIds() }

    LaunchedEffect(tick) {
        // 从网页回来时这一页会重建，但万一它被留在组合里（导航实现可能缓存），
        // 这里再补一次：手填框空着就拿网页刚替我们记下的那个 ID。
        if (rid.isBlank()) api.savedResourceId().let { if (it.isNotEmpty()) rid = it }
        state = State.Loading
        state = load(ctx, rid)
    }

    GdPage(title = "U校园课程", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("课程 ID 会自动记下", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (rid.isBlank()) {
                            "U校园 没有「列出全部课程」的接口（学生身份会被拒），只能拿一门课的" +
                                "「课程资源 ID」去问。这个 ID 不用你抄：在网页里进一次课程，" +
                                "我们就把地址里那串记下来，回到这页直接读。下面的框留着手填，" +
                                "自动记不下的时候再用。"
                        } else {
                            "已经记下课程资源 ID：$rid（从网页地址或进课程时的请求里捡的）。" +
                                "换了课程就在网页里进一次新课，这里会跟着换。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = rid,
                        onValueChange = { v -> rid = v.filter { it.isDigit() }.take(20) },
                        label = {
                            Text(if (rid.isBlank()) "课程资源 ID（自动记不下时可手填）" else "课程资源 ID（自动记下）")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                api.rememberResourceId(rid)
                                tick += 1
                            },
                            enabled = UnipusApi.looksResourceId(rid)
                        ) {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("读课程")
                        }
                        OutlinedButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.UCAMPUS.key)) }) {
                            Icon(Icons.Filled.OpenInNew, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("去网页进一次课程")
                        }
                    }
                    if (recent.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "最近进过的课程（点一下切过去）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            recent.forEach { id ->
                                AssistChip(
                                    onClick = {
                                        rid = id
                                        api.rememberResourceId(id)
                                        tick += 1
                                    },
                                    label = {
                                        Text(
                                            if (id == rid) "当前课程 $id" else id,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    leadingIcon = if (id == rid) {
                                        {
                                            Icon(
                                                Icons.Filled.Check,
                                                null,
                                                Modifier.size(14.dp)
                                            )
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            when (val s = state) {
                is State.Loading -> Text(
                    "正在问 U校园……",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                is State.Done -> {
                    if (s.list.isEmpty()) {
                        Text(
                            UnipusParse.emptyNote(true),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                    s.list.forEach { c -> CourseCard(c) }
                    if (s.list.isNotEmpty()) {
                        Text(
                            "共 ${s.list.size} 门。进度是否更新以 U校园 页面为准，这里只照它给的字段说。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
                is State.Problem -> Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleSmall)
                        Text(s.detail, style = MaterialTheme.typography.bodySmall)
                        // 按钮跟着失败类别走（2026-12-14，Alpha 9.78.15）：
                        // 登录态没了给「去登录」，协议对不上给「看协议账本」—— 这两类给重试都是骗人的。
                        val label = FailureAction.label(s.action)
                        if (label != null) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = {
                                when (s.action) {
                                    FailureAction.Action.RETRY -> tick += 1
                                    FailureAction.Action.LOGIN ->
                                        vm.nav.push(Route.WebEmbed(XgxtPages.UCAMPUS.key))
                                    FailureAction.Action.CHECK_SPEC ->
                                        vm.nav.push(Route.ProtocolStatus)
                                    FailureAction.Action.FIX_ID ->
                                        vm.nav.push(Route.WebEmbed(XgxtPages.UCAMPUS.key))
                                    FailureAction.Action.NONE -> Unit
                                }
                            }) { Text(label) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseCard(c: UnipusCourse) {
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleSmall)
                val state = UnipusParse.stateText(c.learnState)
                Text(
                    if (state.isBlank()) "平台没标学习状态" else state,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 这一页的三种状态。`Loading` 同时也是「刷新」的触发值。 */
private sealed class State {
    data object Loading : State()
    data class Done(val list: List<UnipusCourse>) : State()
    data class Problem(
        val title: String,
        val detail: String,
        val action: FailureAction.Action = FailureAction.Action.NONE
    ) : State()
}

private suspend fun load(ctx: Context, resourceId: String): State {
    // Cookie 是 WebView 写的：先把 CookieManager 里当前那份捞一遍存下来，
    // 免得用户刚登完还没触发 onPageFinished 就来这一页。
    runCatching {
        UnipusApi.HOSTS.forEach { h ->
            val jar = CookieManager.getInstance().getCookie("https://" + h + "/").orEmpty()
            if (jar.isNotBlank()) SecureStore.putCookie(ctx, h, jar)
        }
    }
    if (!UnipusApi.looksResourceId(resourceId)) {
        return State.Problem(
            "还没有课程资源 ID",
            "在 U校园 网页里进一次课程，这串 ID 会自动记下（地址或进课程的请求里就带着），" +
                "回到这页点「读课程」就行；网页里实在没带出来，再手填一次。" +
                "U校园 不给「列出全部课程」的接口，这一步省不掉。",
            FailureAction.Action.FIX_ID
        )
    }
    val hasCookie = runCatching { UnipusApi(ctx).savedCookie().isNotBlank() }.getOrDefault(false)
    return withContext(Dispatchers.IO) {
        when (val r = UnipusApi(ctx).courses(resourceId)) {
            is NetResult.Ok -> State.Done(r.data)
            is NetResult.NeedLogin -> State.Problem(
                "还没登录 U校园",
                r.hint,
                FailureAction.of(r)
            )
            is NetResult.Rejected -> State.Problem(
                "U校园拒绝了这次请求（HTTP ${r.code}）",
                r.message,
                FailureAction.of(r)
            )
            is NetResult.Failed -> State.Problem(
                "没读到课程列表",
                if (hasCookie) r.message else UnipusParse.emptyNote(false),
                // 带异常 = 网络类，重试有意义；不带 = 形状变了，重试没用，改看协议账本
                FailureAction.of(r)
            )
        }
    }
}
