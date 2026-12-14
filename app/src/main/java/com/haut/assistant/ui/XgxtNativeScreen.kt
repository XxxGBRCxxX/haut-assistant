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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.SchoolCookieStore
import com.haut.assistant.campus.XgxtCas
import com.haut.assistant.campus.XgxtClient
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.campus.XgxtWjcf
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 请假 / 违纪 / 场地预约的**原生页**（2026-12-08 用户要求：协议写进 app 层，别只套网页）。
 *
 * ## 两层
 *
 * - 主层是原生列表：由 [XgxtClient] 走一遍学工系统的协议（CAS 落地 → 从它自己的脚本里
 *   认接口 → 读 JSON），**读到的字段原样画出来**；
 * - 底层是官方网页（[EmbeddedWebScreen]）：读不到接口、或者用户要**提交**的时候用。
 *   提交动作永远只在网页那一层发生 —— 这一层一个写请求都没有。
 *
 * ## 为什么不是「一进来就直接原生」
 *
 * 学工系统那两个页面的接口名不由我们决定，也没有实证过的回包样例。所以这一页
 * 先跑协议：拿得到就画表，拿不到就直接说「读不到接口」，并给出切到网页的按钮，
 * **不摆一张空白页假装在读**。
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
    // 要不要看官方网页：true 时整页换成 WebView，返回键先退回原生层
    var showWeb by remember(page.key) { mutableStateOf(false) }
    var round by remember(page.key) { mutableIntStateOf(0) }
    var outcome by remember(page.key, round) { mutableStateOf<XgxtClient.Outcome?>(null) }
    var loginBusy by remember(page.key) { mutableStateOf(false) }
    var loginNote by remember(page.key) { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val ctx = androidx.compose.ui.platform.LocalContext.current

    // 合并「教务会话」与「在校内网页里登录后留下的会话」：
    // 学工与教务同一个后缀、却不是同一张票据，只带教务那几条会落在认证页。
    val fullCookie = androidx.compose.runtime.remember(page.key, round, cookieHeader) {
        SchoolCookieStore.merge(cookieHeader, SchoolCookieStore.read(ctx))
    }

    LaunchedEffect(page.key, round, fullCookie) {
        outcome = null
        outcome = withContext(Dispatchers.IO) { loadOutcome(page, fullCookie) }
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
        Box(Modifier.fillMaxSize().padding(inner)) {
            when (val o = outcome) {
                null -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在按学校系统的协议读数据…", style = MaterialTheme.typography.bodyMedium)
                }

                is XgxtClient.Outcome.Ok -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Banner(page.note)
                        Text(
                            "读的是学校自己的接口：${o.path}（${o.records.size} 条）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                        if (page.key == "discipline") {
                            Text(
                                if (o.records.isEmpty()) XgxtWjcf.EMPTY_NOTE else XgxtWjcf.CODE_NOTE,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { round++ }) { Text("重读") }
                            OutlinedButton(onClick = { showWeb = true }) { Text("官方网页（提交用）") }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    items(o.records.size) { i ->
                        RecordCard(o.records[i])
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }

                else -> Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val why = when (o) {
                        is XgxtClient.Outcome.NeedLogin -> o.why
                        is XgxtClient.Outcome.NoEndpoint -> o.why
                        is XgxtClient.Outcome.Failed -> o.why
                        else -> ""
                    }
                    Text(why, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    if (loginBusy) {
                        CircularProgressIndicator(modifier = Modifier.height(28.dp))
                        Spacer(Modifier.height(8.dp))
                    }
                    if (loginNote.isNotBlank()) {
                        Text(
                            loginNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (onAutoLogin != null) {
                            Button(enabled = !loginBusy, onClick = {
                                scope.launch {
                                    loginBusy = true
                                    loginNote = ""
                                    when (val r = onAutoLogin.invoke()) {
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
                            }) { Text("用保存的学号密码登录") }
                        }
                        Button(onClick = { showWeb = true }) { Text("在应用里登录一次") }
                        OutlinedButton(onClick = { round++ }) { Text("重试") }
                    }
                    if (o is XgxtClient.Outcome.NeedLogin) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "登录就是在官方页面上输一次学号密码，登录完会自动回到这一页重读；" +
                                "应用只把会话留在本机，不替你提交任何东西。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        page.banner,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}

/**
 * 这一页该走哪条路读数据（2026-12-14：违纪页改用实证过的确定性接口）。
 *
 * - 违纪：先走 [XgxtWjcf]（接口名、请求体、成功码都是实测出来的）；
 *   只有它**真失败**时才退回 [XgxtClient] 的「抓脚本猜接口」—— 那一步是留给
 *   学校哪天换了接口的情形，猜不到就如实报错，不假装在读。
 * - 别的页：仍然走猜。
 */
private fun loadOutcome(page: XgxtPages.Page, cookieHeader: String): XgxtClient.Outcome {
    if (page.key != "discipline") return XgxtClient.load(page, cookieHeader)
    return when (val r = XgxtWjcf.load(cookieHeader)) {
        is XgxtWjcf.Result.Ok ->
            XgxtClient.Outcome.Ok(r.rows.map { it.toRecord() }, XgxtWjcf.SHOW_PATH)

        // 成功了但没有记录：画成「0 条」+ 那句说明，不画成失败
        is XgxtWjcf.Result.Empty -> XgxtClient.Outcome.Ok(emptyList(), XgxtWjcf.SHOW_PATH)

        is XgxtWjcf.Result.NeedLogin -> XgxtClient.Outcome.NeedLogin(r.why)
        is XgxtWjcf.Result.Failed -> XgxtClient.load(page, cookieHeader)
    }
}

/** 顶部那句说明：与网页版同一句，免得两个入口说法不一致。 */@Composable
private fun Banner(note: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * 一条记录：标题一行、字段若干行。
 *
 * 字段名与值**都照后端原样**（见 [XgxtClient.Record] 的说明）：这一层没实证过回包，
 * 翻译字段名等于替学校编语义。
 */
@Composable
private fun RecordCard(record: XgxtClient.Record) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                record.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            for ((k, v) in record.fields) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(
                        k,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    Text(v, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
