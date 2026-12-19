package com.haut.assistant.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.fitness.TiceApi
import com.haut.assistant.fitness.TiceParser
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/** 体测中心：工大体质监测 H5 的验证码登录 + 体测成绩查询。 */
@Composable
fun TiceBlock() {
    val ctx = LocalContext.current
    val api = remember { TiceApi(ctx) }
    val scope = rememberCoroutineScope()
    val nowYear = Calendar.getInstance().get(Calendar.YEAR)
    val years = remember { ((if (nowYear < 2026) 2026 else nowYear) downTo 2022).toList() }
    var year by remember { mutableStateOf(years.first()) }
    var score by remember { mutableStateOf<TiceParser.Score?>(null) }
    var msg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var studentNo by remember { mutableStateOf(Prefs.studentNo(ctx)) }
    var password by remember { mutableStateOf("") }
    var verify by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<ImageBitmap?>(null) }
    var loggedIn by remember { mutableStateOf(Prefs.ticeCookie(ctx).isNotBlank()) }
    var cookieMode by remember { mutableStateOf(false) }
    var cookieText by remember { mutableStateOf("") }

    fun refreshCaptcha() {
        if (loading) return
        scope.launch {
            loading = true
            val t = withContext(Dispatchers.IO) { api.getToken() }
            if (t is NetResult.Ok) {
                val c = withContext(Dispatchers.IO) { api.captcha(t.data) }
                if (c is NetResult.Ok) {
                    val bmp = runCatching { BitmapFactory.decodeByteArray(c.data, 0, c.data.size) }.getOrNull()
                    if (bmp != null) {
                        token = t.data
                        captcha = bmp.asImageBitmap()
                    } else {
                        msg = "验证码图片解析失败，点图片重试。"
                    }
                } else {
                    msg = c.message("验证码加载失败")
                }
            } else {
                msg = t.message("验证码加载失败")
            }
            loading = false
        }
    }

    fun loadScore(y: String) {
        if (loading) return
        scope.launch {
            loading = true
            msg = ""
            val r = withContext(Dispatchers.IO) { api.score(y) }
            when (r) {
                is NetResult.Ok -> {
                    score = r.data
                    loggedIn = true
                }
                is NetResult.NeedLogin -> {
                    score = null
                    loggedIn = false
                    captcha = null
                    token = ""
                    msg = r.hint.ifBlank { "体测系统登录已失效，请重新登录。" }
                }
                else -> msg = r.message("体测成绩查询失败")
            }
            loading = false
        }
    }

    fun loginAndQuery() {
        if (loading) return
        if (studentNo.trim().isBlank() || password.isBlank() || verify.trim().isBlank()) {
            msg = "学号、体测系统密码和图形验证码都要填。"
            return
        }
        if (token.isBlank()) {
            msg = "验证码还没加载，点图片刷新一下。"
            return
        }
        scope.launch {
            loading = true
            msg = ""
            val r = withContext(Dispatchers.IO) {
                api.login(studentNo.trim(), password, verify.trim(), token)
            }
            if (r is NetResult.Ok) {
                Prefs.setStudentNo(ctx, studentNo.trim())
                password = ""
                verify = ""
                loggedIn = true
                val s = withContext(Dispatchers.IO) { api.score(year.toString()) }
                when (s) {
                    is NetResult.Ok -> {
                        score = s.data
                        msg = "已登录体测系统。"
                    }
                    is NetResult.NeedLogin -> {
                        score = null
                        loggedIn = false
                        msg = s.hint.ifBlank { "登录后成绩查询仍提示会话失效。" }
                    }
                    else -> msg = s.message("成绩查询失败")
                }
            } else {
                msg = r.message("体测登录失败")
                captcha = null
                token = ""
                verify = ""
                loading = false
                refreshCaptcha()
                return@launch
            }
            loading = false
        }
    }

    fun loginWithCookie() {
        if (loading) return
        val raw = cookieText.trim()
        if (raw.isBlank()) {
            msg = "先把体测系统的 Cookie 粘贴进来。"
            return
        }
        scope.launch {
            loading = true
            msg = ""
            val ok = withContext(Dispatchers.IO) { api.useCookie(raw) }
            if (!ok) {
                loading = false
                msg = "Cookie 是空的，没能保存。"
                return@launch
            }
            val s = withContext(Dispatchers.IO) { api.score(year.toString()) }
            when (s) {
                is NetResult.Ok -> {
                    score = s.data
                    loggedIn = true
                    cookieText = ""
                    msg = "已用 Cookie 登录体测系统。"
                }
                is NetResult.NeedLogin -> {
                    score = null
                    loggedIn = false
                    msg = s.hint.ifBlank { "Cookie 已失效，请重新从体测系统复制。" }
                }
                else -> {
                    loggedIn = Prefs.ticeCookie(ctx).isNotBlank()
                    msg = s.message("保存了 Cookie，但成绩查询失败")
                }
            }
            loading = false
        }
    }

    fun logout() {
        api.clearSession()
        score = null
        loggedIn = false
        captcha = null
        token = ""
        verify = ""
        msg = "已退出体测系统会话。"
        refreshCaptcha()
    }

    LaunchedEffect(Unit) {
        if (loggedIn) loadScore(year.toString()) else refreshCaptcha()
    }

    GdSection("体测成绩（工大体质监测）")
    Text(
        "数据来自学校「工大体质监测」H5。用学号和体测系统密码登录；HAUT 只保存查询会话 Cookie，不保存密码。图形验证码点图片可刷新。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))

    if (!loggedIn) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (cookieMode) "Cookie 登录" else "登录体测系统",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        cookieMode = !cookieMode
                        msg = ""
                    }) {
                        Text(if (cookieMode) "用账号密码登录" else "用 Cookie 登录")
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (cookieMode) {
                    OutlinedTextField(
                        value = cookieText,
                        onValueChange = { cookieText = it },
                        label = { Text("体测系统 Cookie") },
                        placeholder = { Text("从已登录的体测 H5 请求头里复制 Cookie") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "只保存在这台手机上，用于读取体测成绩；会话过期后重新粘贴即可。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { loginWithCookie() }, enabled = !loading) {
                        Text(if (loading) "正在查询…" else "保存 Cookie 并查询")
                    }
                } else {
                    OutlinedTextField(
                        value = studentNo,
                        onValueChange = { studentNo = it.filter { c -> c.isDigit() }.take(20) },
                        label = { Text("学号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("体测系统密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = verify,
                            onValueChange = { verify = it.filter { c -> c.isLetterOrDigit() }.take(6) },
                            label = { Text("图形验证码") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        captcha?.let { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = "点击刷新验证码",
                                modifier = Modifier.width(110.dp).height(48.dp).clickable { refreshCaptcha() }
                            )
                        } ?: OutlinedButton(onClick = { refreshCaptcha() }, enabled = !loading) {
                            Text(if (loading) "加载中…" else "加载验证码")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { loginAndQuery() }, enabled = !loading) {
                        Text(if (loading) "正在登录…" else "登录并查询")
                    }
                }
            }
        }
    } else {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    years.forEach { y ->
                        if (y == year) {
                            Button(onClick = { year = y; loadScore(y.toString()) }, enabled = !loading) { Text(y.toString()) }
                        } else {
                            OutlinedButton(onClick = { year = y; loadScore(y.toString()) }, enabled = !loading) { Text(y.toString()) }
                        }
                    }
                }
                Row {
                    TextButton(onClick = { loadScore(year.toString()) }, enabled = !loading) { Text("刷新成绩") }
                    TextButton(onClick = { logout() }, enabled = !loading) { Text("退出体测账号") }
                }
            }
        }
    }
    if (msg.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    score?.let { s ->
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                val who = listOf(s.name, s.studentNo).filter { it.isNotBlank() }.joinToString(" · ")
                if (who.isNotBlank()) Text(who, fontWeight = FontWeight.SemiBold)
                val total = if (s.totalScore.isBlank()) "未公布" else s.totalScore
                val grade = if (s.totalGrade.isBlank()) "暂无等级" else s.totalGrade
                Text("总分 " + total + " · " + grade, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val meta = listOf(s.reportType, s.reportDesc).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text("体测状态：" + meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.lackMsg) Text("系统提示：部分项目缺少成绩，可能暂不显示总分。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.freeMsg) Text("系统提示：免测或缓测相关信息以学校体育部门公布为准。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.items.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    s.items.forEach { item ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodyMedium)
                                val raw = if (item.raw.isBlank()) "—" else item.raw
                                val sc = if (item.score.isBlank()) "—" else item.score
                                Text("指标 " + raw + " · 得分 " + sc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(item.grade.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "说明：成绩由学校体测系统返回，HAUT 只做展示，不改写分数，也不替学校认定免测、缓测或毕业结论。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(18.dp))
}
