package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * 各平台的登录凭证。
 *
 * ## 和 [CookieScreen] 的分工
 *
 * `CookieScreen` 只管**教务的 Cookie**（它从 `LibHttp` 读）。这一页管的是
 * **第三方平台**：胖乖生活、闪动校园、完美校园。两者不重叠，各读各的。
 *
 * ## 敏感度
 *
 * 这些都等同密码：
 * - 胖乖 `token`（32 位，能查设备、能下单）
 * - 闪动 `token` / `satoken`（能提交跑步记录）
 * - 完美校园只有学号（它的接口不带密码）
 *
 * 所以**默认遮住**，点「显示」才露出来；复制走剪贴板，不弹分享面板。
 *
 * ## 存在哪
 *
 * - 胖乖 token → [CredentialVault]（AndroidKeyStore 加密）
 * - 闪动 / 完美校园 → `Prefs`（这几个平台本身就只存标识，不是密码；
 *   闪动 token 是 JWT，有效期一到就失效）
 *
 * 这条线沿用 `Prefs.kt` 头注里那条：**密码走 Vault，标识走 Prefs**。
 */
@Composable
fun PlatformCredScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current

    var revealed by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    // 每次进页面读一次。Vault 解密是同步的（AndroidKeyStore），量小不用挂线程
    val pgToken = remember {
        runCatching { CredentialVault.load(ctx, "pangguai_token") }.getOrNull().orEmpty()
    }
    val sdToken = remember { Prefs.shandongToken(ctx) }
    val sdSessions = remember {
        // satoken 没有独立的 Prefs 访问器，这里读同名 key；读不到就算了
        runCatching {
            ctx.getSharedPreferences("gongda_prefs", 0).getString("shandong_satoken", "")
        }.getOrNull().orEmpty()
    }
    val sdAccount = remember { Prefs.shandongMobile(ctx) }
    val wxSid = remember { Prefs.wanxiaoSid(ctx) }

    GdBackPage(nav = vm.nav, title = "平台凭证") { inner ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "下面这些等同密码 —— 拿去就能用你的账号操作。" +
                    "复制出去之前想清楚要发给谁。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { revealed = !revealed }) {
                    Text(if (revealed) "全部遮住" else "全部显示")
                }
            }

            Spacer(Modifier.height(4.dp))

            // ── 胖乖生活 ──
            GdSection("胖乖生活")
            CredRow(
                label = "token",
                value = pgToken,
                revealed = revealed,
                hint = if (pgToken.isBlank()) "还没登录。去「胖乖生活」页贴 token 或走验证码。" else "",
                onCopy = {
                    clip.setText(AnnotatedString(pgToken))
                    note = "胖乖 token 已复制"
                }
            )
            Text(
                text = "32 位十六进制。存在 AndroidKeyStore 加密区，不在普通偏好里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            Spacer(Modifier.height(12.dp))

            // ── 闪动校园 ──
            GdSection("闪动校园")
            CredRow(
                label = "账号",
                value = sdAccount,
                revealed = revealed,
                hint = if (sdAccount.isBlank()) "还没绑。在「自动校园跑」页登录。" else "",
                onCopy = { clip.setText(AnnotatedString(sdAccount)); note = "闪动账号已复制" }
            )
            CredRow(
                label = "token",
                value = sdToken,
                revealed = revealed,
                hint = if (sdToken.isBlank()) "还没登录，或者登录态过期了。" else "",
                onCopy = { clip.setText(AnnotatedString(sdToken)); note = "闪动 token 已复制" }
            )
            if (sdSessions.isNotBlank()) {
                CredRow(
                    label = "satoken",
                    value = sdSessions,
                    revealed = revealed,
                    onCopy = { clip.setText(AnnotatedString(sdSessions)); note = "satoken 已复制" }
                )
            }
            Text(
                text = "token 是 JWT，过期就失效；失败一次不会连累账号，重新登录即可。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            Spacer(Modifier.height(12.dp))

            // ── 完美校园 ──
            GdSection("完美校园")
            CredRow(
                label = "学号",
                value = wxSid,
                revealed = revealed,
                hint = if (wxSid.isBlank()) "还没绑。在「平台绑定」里填学号。" else "（这个平台只认学号，没有密码）",
                onCopy = { clip.setText(AnnotatedString(wxSid)); note = "学号已复制" }
            )

            Spacer(Modifier.height(12.dp))

            // ── 其它 ──
            GdSection("其它平台的凭证在哪")
            Text(
                text = "教务系统：在「查看登录凭据」页（那是 Cookie，另一套）。\n" +
                    "学校 AI / 学习通：只在内存里，App 一关就没了，需要重新登录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )

            if (note.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 一行凭证：标签 + 值（可遮）+ 复制。
 *
 * 遮的时候显示前 4 后 4 中间打点，**不是全打花** —— 全打花连自己是哪一条都分不清。
 */
@Composable
private fun CredRow(
    label: String,
    value: String,
    revealed: Boolean,
    hint: String = "",
    onCopy: () -> Unit
) {
    val v = value.trim()
    val shown = when {
        v.isBlank() -> "—"
        revealed -> v
        v.length <= 12 -> "•".repeat(v.length)
        else -> v.take(4) + "•".repeat(minOf(12, v.length - 8)) + v.takeLast(4)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = shown,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (revealed && v.isNotBlank()) FontFamily.Monospace else null
            )
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (v.isNotBlank()) {
            TextButton(onClick = onCopy) { Text("复制") }
        }
    }
}
