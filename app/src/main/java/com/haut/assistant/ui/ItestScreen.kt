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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.platform.ItestSummary
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * iTEST 只读概览：考试与训练待办汇总。
 * 登录凭据只用一次，密码不落盘；落盘的只有会话 Cookie（加密偏好）。
 */
@Composable
fun ItestScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val api = remember { ItestApi(ctx) }
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var logged by remember { mutableStateOf(api.hasSession()) }
    var summary by remember { mutableStateOf<ItestSummary?>(null) }
    var problem by remember { mutableStateOf("") }

    fun read() {
        if (busy) return
        busy = true
        problem = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.summary() }
            when (r) {
                is NetResult.Ok -> { summary = r.data; logged = true }
                else -> {
                    problem = r.message("iTEST 汇总没拉到")
                    if (r is NetResult.NeedLogin) { logged = false; summary = null }
                }
            }
            busy = false
        }
    }

    fun doLogin() {
        if (busy) return
        if (user.isBlank() || pass.isEmpty()) { problem = "手机号/账号和密码都要填。"; return }
        busy = true
        problem = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.login(user, pass) }
            pass = ""
            when (r) {
                is NetResult.Ok -> { summary = r.data; logged = true; problem = "" }
                else -> problem = r.message("iTEST 登录没通过")
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (api.hasSession()) read() }

    GdPage(title = "iTEST 学习", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                "只读查看考试与训练待办，不报名、不提交、不刷进度。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!logged) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("登录 iTEST", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "用手机号和 iTEST 网页版密码登录。密码只用于这一次加密请求，不会保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = user, onValueChange = { user = it.trim().take(32) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("手机号 / 账号") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                        )
                        OutlinedTextField(
                            value = pass, onValueChange = { pass = it.take(64) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("密码") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { doLogin() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text(if (busy) "正在登录…" else "登录并读取")
                            }
                            OutlinedButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.ITEST.key)) }, enabled = !busy) {
                                Icon(Icons.Filled.OpenInNew, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("官方网页")
                            }
                        }
                    }
                }
            }
            if (problem.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(problem, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.ITEST.key)) }) { Text("打开官方网页登录") }
                    }
                }
            }
            if (logged) {
                val s = summary
                if (s != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(s.headline(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            s.lines().forEach { line ->
                                Text(line, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                } else if (!busy) {
                    Text("有登录记录，还没读到汇总。", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { read() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在读取…" else "刷新")
                    }
                    OutlinedButton(onClick = {
                        api.logout(); logged = false; summary = null; problem = ""
                    }, enabled = !busy) { Text("退出登录") }
                }
                TextButton(onClick = { vm.nav.push(Route.WebEmbed(XgxtPages.ITEST.key)) }) { Text("打开 iTEST 官方网页") }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
