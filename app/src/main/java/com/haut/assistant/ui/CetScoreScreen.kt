package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.haut.assistant.cet.CetApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 四六级成绩查询（NEEA 官方当次查询）。
 *
 * 页面只做三件事：显示官方当前查询阶段、用姓名 + 准考证号查当次成绩、提供官方历史查询入口。
 * 官方在查询下线或要求登录时返回的原因原样显示；不把失败显示成 0 分，也不缓存个人信息。
 */
@Composable
fun CetScoreScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var round by remember { mutableStateOf(0) }
    var cfg by remember { mutableStateOf<CetApi.Config?>(null) }
    var cfgErr by remember { mutableStateOf("") }
    var cfgLoading by remember { mutableStateOf(false) }
    var km by remember { mutableStateOf(1) }
    var name by remember { mutableStateOf("") }
    var ticket by remember { mutableStateOf("") }
    var querying by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CetApi.Score?>(null) }
    var queryErr by remember { mutableStateOf("") }

    LaunchedEffect(round) {
        cfgLoading = true
        cfgErr = ""
        val r = withContext(Dispatchers.IO) { CetApi.config() }
        cfgLoading = false
        when (r) {
            is NetResult.Ok -> cfg = r.data
            else -> cfgErr = r.message("读取 NEEA 考试配置失败")
        }
    }

    GdBackPage(
        nav = vm.nav,
        title = "四六级成绩查询",
        actions = { TextButton(onClick = { round++ }) { Text("刷新状态") } }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                GdInfoCard {
                    Text("全国大学英语四、六级考试（CET）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "成绩来自 NEEA 官方当次查询接口；姓名和准考证号只用于本次请求，不保存。" +
                            "历史成绩需要登录 NEEA 账号，可点下方官方入口。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = { uri.openUri("https://cet.neea.edu.cn/cet/") }) {
                        Text("打开官方成绩查询页")
                    }
                }
            }

            if (cfgLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val c = cfg
            if (c != null) {
                item {
                    GdInfoCard {
                        Text(c.name, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text("当前阶段：" + c.stage.label, style = MaterialTheme.typography.bodyMedium)
                        Text(c.stageText(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (cfgErr.isNotBlank()) {
                item {
                    GdInfoCard {
                        Text("官方配置没读到", style = MaterialTheme.typography.titleMedium)
                        Text(cfgErr, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = km == 1, onClick = { km = 1 }, label = { Text("英语四级") })
                    FilterChip(selected = km == 2, onClick = { km = 2 }, label = { Text("英语六级") })
                }
            }
            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("姓名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = ticket,
                    onValueChange = { ticket = it.filter { ch -> !ch.isWhitespace() } },
                    label = { Text("准考证号") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Button(
                    onClick = {
                        scope.launch {
                            querying = true
                            result = null
                            queryErr = ""
                            val r = withContext(Dispatchers.IO) { CetApi.query(km, name, ticket) }
                            querying = false
                            when (r) {
                                is NetResult.Ok -> result = r.data
                                else -> queryErr = r.message("成绩查询失败")
                            }
                        }
                    },
                    enabled = !querying,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (querying) "正在向 NEEA 查询…" else "查询当次成绩") }
            }
            if (querying) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (queryErr.isNotBlank()) {
                item {
                    GdInfoCard {
                        Text("这次没查到", style = MaterialTheme.typography.titleMedium)
                        Text(queryErr, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val s = result
            if (s != null) {
                item {
                    GdInfoCard {
                        Text(s.kmName(), style = MaterialTheme.typography.titleMedium)
                        Text("姓名：${s.name}", style = MaterialTheme.typography.bodySmall)
                        if (s.school.isNotBlank()) Text("学校：${s.school}", style = MaterialTheme.typography.bodySmall)
                        if (s.ticket.isNotBlank()) Text("准考证号：${s.ticket}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Text("总分：${s.total.ifBlank { "—" }}", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "听力 ${s.listening.ifBlank { "—" }} · 阅读 ${s.reading.ifBlank { "—" }} · " +
                                "写作翻译 ${s.writing.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (s.oral.isNotBlank()) Text("口语：${s.oral}", style = MaterialTheme.typography.bodySmall)
                        if (s.note.isNotBlank()) Text("备注：${s.note}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Text(
                    "查询时间与是否允许免登录以 NEEA 页面为准；如果官方提示“服务已下线”，请用上方官方入口查历史成绩。",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 24.dp)
                )
            }
        }
    }
}
