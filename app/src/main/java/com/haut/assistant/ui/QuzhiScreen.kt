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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.QuzhiApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun quzhiWhy(r: NetResult<*>): String = when (r) {
    is NetResult.Ok -> ""
    is NetResult.NeedLogin -> "需要重新登录：" + r.hint
    is NetResult.Rejected -> "服务端拒绝了（" + r.code + "）：" + r.message
    is NetResult.Failed -> r.message
}

/**
 * 趣智校园查询页：手机号 + 密码登录后，只读查看钱包、账号、一卡通与学校项目信息。
 * 页面不提供开阀、充值或下单操作。
 */
@Composable
fun QuzhiScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedPhone = remember { Prefs.quzhiPhone(ctx) }
    var phone by remember { mutableStateOf(savedPhone) }
    var password by remember {
        mutableStateOf(runCatching { SecureStore.passwordOf(ctx, savedPhone + ".quzhi") }.getOrDefault(""))
    }
    var remember by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var line by remember { mutableStateOf("") }
    var overview by remember { mutableStateOf<QuzhiApi.Overview?>(null) }

    fun runQuery() {
        val p = phone.trim()
        val pwd = password
        if (!p.matches(Regex("^1\\d{10}$"))) {
            line = "请先填 11 位手机号"
            return
        }
        if (pwd.isBlank()) {
            line = "请先填趣智校园密码"
            return
        }
        busy = true
        line = "正在登录趣智校园…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                Prefs.setQuzhiPhone(ctx, p)
                if (remember) SecureStore.putPassword(ctx, p + ".quzhi", pwd)
                when (val lr = QuzhiApi().login(p, pwd)) {
                    is NetResult.Ok -> {
                        when (val or = QuzhiApi().overview(lr.data)) {
                            is NetResult.Ok -> "登录成功，已读取 " + or.data.notes.size + " 条提示" to or.data
                            else -> "已登录，但查询失败：" + quzhiWhy(or) to null
                        }
                    }
                    else -> "登录失败：" + quzhiWhy(lr) to null
                }
            }
            if (result.second != null) overview = result.second
            line = result.first
            busy = false
        }
    }

    GdBackPage(vm.nav, "趣智校园") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "登录后只读查询钱包余额、账号绑定、一卡通与学校项目信息；页面不打开水阀、不充值、不提交订单。密码只存在本机加密保险柜。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it.filter { c -> c.isDigit() }.take(11) },
                label = { Text("手机号") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it.take(64) },
                label = { Text("趣智校园密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = remember, onCheckedChange = { remember = it })
                Text("记住密码（加密保存在本机）")
            }
            Button(
                onClick = { runQuery() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "正在查询…" else "登录并查询") }
            if (line.isNotBlank()) {
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            overview?.let { o ->
                Spacer(Modifier.height(6.dp))
                GdSection("查询结果")
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuzhiLine("姓名", o.name)
                        QuzhiLine("学号", o.studentNumber)
                        QuzhiLine("手机号", o.telephone.ifBlank { phone.trim() })
                        QuzhiLine("学校项目", o.projectName)
                        QuzhiLine("钱包余额", o.walletMoney)
                        QuzhiLine("账户实充", o.accountRealMoney)
                        QuzhiLine("赠送余额", o.accountGivenMoney)
                        QuzhiLine("一卡通余额", o.campusAmount)
                        QuzhiLine("一卡通签约状态", o.campusSignStatus)
                    }
                }
                if (o.notes.isNotEmpty()) {
                    Text(
                        "部分子接口没有返回：" + o.notes.joinToString("；"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (o.empty) {
                    Text(
                        "接口通了，但没有解析到可用字段；可能账号未绑定学校项目，或服务端改了回包字段。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    com.haut.assistant.ui.OfficialWebActivity.open(
                        ctx, "趣智校园 App 下载", "https://sj.qq.com/appdetail/1106256103"
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("打开趣智校园官方页面") }
        }
    }
}

@Composable
private fun QuzhiLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            value.ifBlank { "服务器没给这一项" },
            style = MaterialTheme.typography.bodyMedium,
            color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        )
    }
}
