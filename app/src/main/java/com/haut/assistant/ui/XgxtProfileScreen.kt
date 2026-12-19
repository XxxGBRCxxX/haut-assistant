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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.SchoolCookieStore
import com.haut.assistant.campus.XgxtClient
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 学工个人信息三页：先走学工协议读数据；接口认不出时只给去官方页，不编字段。 */
@Composable
fun XgxtProfileScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val pages = listOf(XgxtPages.PERSONAL_BASIC, XgxtPages.PERSONAL_HONOR, XgxtPages.PERSONAL_WORK)
    var tab by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<XgxtClient.Outcome?>(null) }
    val page = pages[tab]
    LaunchedEffect(tab, round) {
        busy = true; state = null
        state = withContext(Dispatchers.IO) {
            val cookie = SchoolCookieStore.merge("", SchoolCookieStore.read(ctx))
            if (cookie.isBlank()) XgxtClient.Outcome.NeedLogin("本机没有学工会话，先在应用里登录一次教务或打开官方页登录")
            else XgxtClient.load(page, cookie)
        }
        busy = false
    }
    GdPage(title = "学工个人信息", onBack = { vm.nav.back() }) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pages.forEachIndexed { i, p ->
                        FilterChip(selected = tab == i, onClick = { tab = i; round++ },
                            label = { Text(when (p.key) { "sg-grhx" -> "个人画像"; "sg-gzzm" -> "工作证明"; else -> "我的信息" }) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("只读学工系统；提交、修改和开具证明请到学校系统。", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                when {
                    busy -> GdLoading("正在按学工协议读取${page.title}…")
                    else -> when (val r = state) {
                        is XgxtClient.Outcome.Ok -> {
                            Text("接口：${r.path}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (rec in r.records) {
                                Spacer(Modifier.height(6.dp))
                                GdInfoCard {
                                    Text(rec.title, style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold)
                                    if (rec.fields.isNotEmpty()) Text(
                                        rec.fields.joinToString("\n") { (k, v) -> "$k：$v" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is XgxtClient.Outcome.NeedLogin -> Text(r.why, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        is XgxtClient.Outcome.NoEndpoint -> Text(r.why, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        is XgxtClient.Outcome.Failed -> Text(r.why, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        null -> Text("还没读取。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { round++ }, modifier = Modifier.fillMaxWidth()) { Text("重新读取") }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { vm.nav.push(Route.WebEmbed(page.key)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("打开官方${page.title}页面（登录后可回来重试）")
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
