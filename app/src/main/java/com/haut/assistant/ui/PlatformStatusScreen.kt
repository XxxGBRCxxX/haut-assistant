package com.haut.assistant.ui

import com.haut.assistant.BuildConfig
import com.haut.assistant.ui.common.GdSwitch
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * **全平台登录状态**（2026-11-30 用户要求：把原来那三个小项换成一张正经的状态页）。
 *
 * ## 六个平台各自的「登录」含义不一样，所以判据分开写
 * | 平台 | 判据 |
 * |---|---|
 * | 教务（强智） | 会话在不在（`vm.ui.loggedIn`） |
 * | 学习通（超星） | 记住的账号 + 本地会话票据 |
 * | 工大 AI（Dify） | 与教务同一套统一认证，**没有独立会话**（每次现换票） |
 * | 图书馆（OPAC / 智慧空间） | Cookie 罐里有没有票 |
 * | 完美校园（水电） | 记住的学号（接口不需要密码） |
 * | 校园跑（闪动） | 记住的账号 |
 *
 * ## 「记住登录」开关
 * 关掉只影响**下次启动是否自动带凭据**：不会立刻把你踢下线（那太粗暴），
 * 但下次要登录时不会自动填。
 */
@Composable
fun PlatformStatusScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var rememberMap by remember { mutableStateOf(loadRemember(ctx)) }

    fun setRemember(key: String, on: Boolean) {
        val next = LinkedHashMap(rememberMap)
        next[key] = on
        rememberMap = next
        Prefs.setPlatformRemember(ctx, encodeRemember(next))
    }

    GdBackPage(nav = vm.nav, title = "登录状态") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "六个平台的「登录」含义不同，判据也各不相同（见每一项下面的说明）。" +
                    "「记住」关掉只是下次启动不自动带凭据，不会立刻把你踢下线。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            GdSection("平台")

            val xxt = Prefs.xxtUname(ctx)
            val wanxiao = Prefs.wanxiaoSid(ctx)
            val rows = listOf(
                Row(
                    "教务系统", "强智教务（统一身份认证）",
                    if (vm.ui.loggedIn) "已登录" else "未登录",
                    vm.ui.loggedIn,
                    "remember.jwc",
                    "会话在不在"
                ) { vm.nav.push(Route.UnifiedLogin) },
                Row(
                    "学习通", "超星（签到/作业/成绩）",
                    if (xxt.isNotBlank()) "已记账号 " + mask(xxt) else "未登录",
                    xxt.isNotBlank(),
                    "remember.xxt",
                    "本地会话票据"
                ) { vm.nav.switchTab(Route.Xxt) },
                Row(
                    "工大 AI", "chat.haut.edu.cn（Dify）",
                    "与教务同一套统一认证（每次现换票）",
                    Prefs.aiWebToken(ctx).isNotBlank(),
                    "remember.ai",
                    if (Prefs.aiWebToken(ctx).isNotBlank()) "已拿到 Web 票" else "还没有票"
                ) { vm.nav.switchTab(Route.AiChat) },
                Row(
                    "图书馆", "书目系统 / 智慧空间",
                    if (vm.lib.hasWebVpnTicket()) "有票据" else "没有票据",
                    vm.lib.hasWebVpnTicket(),
                    "remember.lib",
                    "Cookie 罐里的票"
                ) { vm.nav.push(Route.Lib) },
                Row(
                    "完美校园", "宿舍水电（只需学号）",
                    if (wanxiao.isNotBlank()) "已记学号 " + mask(wanxiao) else "未记学号",
                    wanxiao.isNotBlank(),
                    "remember.wanxiao",
                    "接口不要密码"
                ) { vm.nav.push(Route.Utilities) },
                Row(
                    "校园跑", "闪动校园（阳光跑/自由跑）",
                    if (Prefs.shandongMobile(ctx).isNotBlank()) "已记账号 " + mask(Prefs.shandongMobile(ctx)) else "未登录",
                    Prefs.shandongMobile(ctx).isNotBlank(),
                    "remember.sd",
                    "本机账号 + 设配号"
                ) { vm.nav.switchTab(Route.Runs) }
            )

            for (r in rows.filter { !BuildConfig.BETA_BUILD || (it.title != "学习通" && it.title != "校园跑") }) {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.title, style = MaterialTheme.typography.bodyMedium)
                                Text(r.subtitle, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                r.status,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (r.on) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 2026-12-01 用户要求：平台内不再各自登录，统一去那一张表单
                            OutlinedButton(onClick = { vm.nav.push(Route.UnifiedLogin) }) {
                                Text("统一登录")
                            }
                            Text("记住", style = MaterialTheme.typography.bodySmall)
                            GdSwitch(
                                checked = rememberMap[r.rememberKey] ?: true,
                                onCheckedChange = { setRemember(r.rememberKey, it) }
                            )
                            Text(r.basis, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            GdSection("协议")
            OutlinedButton(onClick = { vm.nav.push(Route.ProtocolStatus) }) {
                Text("各平台端点与验证状态")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "哪条接口真通了、哪条被拒、哪条压根没打过，都在那一页写着（离线，不发请求）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            Text(
                "「统一登录」是跳到那张表单上，一次把几个平台都登掉；这里只显示状态。" +
                    "密码只进本机保险柜，不做「后台偷偷用你的密码重登」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class Row(
    val title: String,
    val subtitle: String,
    val status: String,
    val on: Boolean,
    val rememberKey: String,
    val basis: String,
    val onRelogin: () -> Unit
)

private fun mask(s: String): String =
    if (s.length <= 4) s else s.substring(0, 3) + "****" + s.takeLast(2)

private fun loadRemember(ctx: android.content.Context): Map<String, Boolean> {
    val raw = Prefs.platformRemember(ctx)
    if (raw.isBlank()) return emptyMap()
    val out = LinkedHashMap<String, Boolean>()
    for (part in raw.split(";")) {
        val i = part.indexOf('=')
        if (i <= 0) continue
        out[part.substring(0, i)] = part.substring(i + 1) == "1"
    }
    return out
}

private fun encodeRemember(m: Map<String, Boolean>): String =
    m.entries.joinToString(";") { it.key + "=" + (if (it.value) "1" else "0") }
