package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.campusnet.SrunLogin
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 校园网一键连接：走学校深澜门户的真实登录，不只是打开认证页。 */
@Composable
fun CampusNetScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedNo = remember { Prefs.studentNo(ctx) }
    var user by remember { mutableStateOf(savedNo) }
    var pass by remember {
        mutableStateOf(runCatching {
            SecureStore.passwordOf(ctx, savedNo + ".net").ifBlank { SecureStore.passwordOf(ctx, savedNo) }
        }.getOrDefault(""))
    }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在检查当前是否在线…") }
    var okState by remember { mutableStateOf<Boolean?>(null) }
    var netInfo by remember { mutableStateOf<CampusNetText.Info?>(null) }

    suspend fun check() {
        val pair = withContext(Dispatchers.IO) {
            SrunLogin.online() to CampusNetApi.info()
        }
        okState = pair.first.first
        status = pair.first.second
        netInfo = pair.second
    }
    suspend fun loginOnce(auto: Boolean) {
        if (busy) return
        if (user.isBlank() || pass.isBlank()) {
            if (okState == false && auto) status += "；已连上校园网但还没登录，填账号密码后点「一键连接」"
            return
        }
        busy = true
        status = if (auto) "检测到已连接校园网但尚未登录，正在自动登录…" else "正在向学校门户提交登录…"
        val r = withContext(Dispatchers.IO) { SrunLogin.login(user, pass) }
        okState = r.first
        status = r.second
        if (r.first) SecureStore.putPassword(ctx, user.trim() + ".net", pass)
        netInfo = withContext(Dispatchers.IO) { CampusNetApi.info() }
        busy = false
    }

    LaunchedEffect(Unit) {
        check()
        // 连着校园网 Wi-Fi 但还没认证时，有账号密码就直接代登录一次；失败仍显示认证服务器原话。
        if (okState == false && status.contains("不在线") && user.isNotBlank() && pass.isNotBlank()) {
            loginOnce(auto = true)
        }
    }

    GdBackPage(nav = vm.nav, title = "校园网一键连接") { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            GdSection("连接状态")
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = when (okState) { true -> MaterialTheme.colorScheme.primary; false -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurfaceVariant }
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { busy = true; scope.launch { check(); busy = false } }, enabled = !busy) { Text("检查在线") }
                Button(
                    onClick = { scope.launch { loginOnce(auto = false) } },
                    enabled = !busy && user.isNotBlank() && pass.isNotBlank()
                ) { Text(if (busy) "处理中…" else "一键连接") }
            }
            Spacer(Modifier.height(18.dp))
            GdSection("流量")
            val info = netInfo
            if (info == null) {
                Text("正在读取校园网流量…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (info.ok) {
                Text(CampusNetText.summaryLine(info), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(CampusNetText.totalLine(info), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(info.why.ifBlank { "暂时读不到校园网流量" }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(18.dp))
            GdSection("校园网账号")
            Text(
                "账号密码只保存在本机加密存储里，用于学校深澜门户认证；连上后不会再读取其他数据。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(user, { user = it }, label = { Text("学号 / 校园网账号") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                pass, { pass = it }, label = { Text("校园网密码") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "只在校园网内可用；不在校内或没有连接校园 Wi-Fi 时，认证服务器不可达，这里会照实说明。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
