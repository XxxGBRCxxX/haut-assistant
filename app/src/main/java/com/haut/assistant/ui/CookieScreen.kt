package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.haut.assistant.lib.LibHttp
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * 「登录凭据」页：把当前账号的 Cookie 列出来，默认只显示圆点。
 *
 * ## 这一页为什么要存在
 * 登录失败时最常见的疑问是「到底登上了没有」。教务的登录要跨两个域、两套 Cookie，
 * 光看「转圈之后跳回登录页」根本判断不出是哪一步没成。把内存里 CookieJar 的实际内容
 * 摊开给用户看，是最直接的证据，也省得他去装抓包工具。
 *
 * 图书馆那两个平台（书目检索与智慧空间）是**另外两条登录**，2026-10-15 第二批起也在这一页上，
 * 见下面「图书馆与智慧空间」那一块。
 *
 * ## 为什么默认是密码条，而且点一下才显示
 * 这些 Cookie 等同于账号本身：屏幕上亮着的时候，旁边路过的人拍一张照就拿走了。
 * 所以默认全遮、要看得自己点；**点整行**而不是点那颗圆点，是为了手指够得着
 * （圆点只有十个字符宽）。
 *
 * ## 说清楚的几件事（都在界面上，不在这个 KDoc 里）
 * 1. 红色卡片说明它为什么敏感；
 * 2. 复制按钮拷出去的是掩码还是原文 —— 复制的瞬间在页面上写明，不靠用户回忆；
 * 3. 这一页的东西不进导出文件、不进日志（与「导出 PDF / 图片」那条路划清界限）；
 * 4. 图书馆那两套凭据与教务那份是**三件独立的东西**，以及「清掉图书馆登录」到底清了什么。
 *
 * 判据与文案全在纯逻辑 [CookieText] 里，这里只负责画。
 */
@Composable
fun CookieScreen(vm: RootViewModel) {
    // 数据来自内存里的 CookieJar：进出这一页读一次就够（它不会自己变），不订阅、不轮询。
    // 也因此这里**不写任何日志**：Cookie 值的原文一次都不许落到 logcat 里。
    val rows = remember { CookieText.rows(vm.sessions.current()?.cookieJar?.dump().orEmpty()) }
    val keys = rows.map { keyOf(it) }
    var revealed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var note by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val allShown = keys.isNotEmpty() && revealed.containsAll(keys)

    // 图书馆那一侧：Cookie 罐与 token 都躺在 vm.lib 里，**不是 Compose 的可观察状态**，
    // 所以拿 libTick 当刷新键（清掉之后 +1，remember 就会重读一遍），与个人主页那张卡同一套做法。
    //
    // 「登没登上」只认现成的 opac.hasSession() 与 wslib.isLoggedIn()，**不看罐里有没有 Cookie** ——
    // LibCas 的 KDoc 记着那次误判：统一身份认证 mapp 的 Cookie 会跟书目系统的一起落在同一个罐里，
    // 粗判据把「没登上」说成「已登录」，而拿那个会话去调需要登录的接口还是 401（当时点的是「委托预约」，那条老路 2026-10-16 已经改成去智慧空间约座位了）。
    var libTick by remember { mutableStateOf(0) }
    var libNote by remember { mutableStateOf("") }
    var confirmingForget by remember { mutableStateOf(false) }
    val libSites = remember(libTick, vm.ui.accountId) {
        CookieText.sites(
            opac = CookieText.Facts(
                domain = LibHttp.DOMAIN_OPAC,
                loggedIn = vm.lib.opac.hasSession(),
                lines = vm.lib.opac.cookies()
            ),
            wslib = CookieText.Facts(
                domain = LibHttp.DOMAIN_WSLIB,
                loggedIn = vm.lib.wslib.isLoggedIn(),
                lines = vm.lib.wslib.http.snapshot(),
                token = vm.lib.wslib.token
            )
        )
    }

    GdBackPage(
        nav = vm.nav,
        title = "登录凭据",
        actions = {
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(CookieText.copyBlock(rows, allShown)))
                note = if (allShown) {
                    "已经复制到剪贴板：当前复制的是显示后的内容，粘到别处要当心。"
                } else {
                    "已经复制到剪贴板：当前复制的是隐藏后的内容（只有点过「全部显示」才会拷原文）。"
                }
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "复制")
            }
        }
    ) { inner ->
        com.haut.assistant.ui.common.PageScrollHost("登录凭据") {
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
                SensitiveBanner(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))

                // 教务那块与图书馆那块**共用一个滚动区**：两块各占一个自己的滚动条，用户就会
                // 分不清现在滑的是哪一块（这一页本来就长）。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    if (rows.isEmpty()) {
                        // 下面还有图书馆那一块要画，所以这里不再用整屏居中的 GdEmpty（它会把
                        // 下面那块挤出屏幕）。话还是原来那两句，只补上「教务」二字 —— 这一页
                        // 现在不止教务一家的 Cookie 了。
                        Text(
                            text = "本机现在没有保存任何教务 Cookie",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "先在登录页登录一次，登录凭据会加密保存在这台手机上",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = CookieText.summary(rows),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = { revealed = if (allShown) emptySet() else keys.toSet() }) {
                                Text(if (allShown) "全部隐藏" else "全部显示")
                            }
                        }

                        if (note.isNotBlank()) {
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            )
                        }

                        Text(
                            text = "点某一行的值可以显示或隐藏那一条。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = CookieText.exportNote(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )

                        for ((domain, list) in CookieText.group(rows)) {
                            GdSection(domain)
                            for (r in list) {
                                val key = keyOf(r)
                                val shown = revealed.contains(key)
                                CookieRow(
                                    row = r,
                                    shown = shown,
                                    onToggle = {
                                        revealed = if (shown) revealed - key else revealed + key
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }

                    LibrarySection(
                        sites = libSites,
                        revealed = revealed,
                        onToggle = { key ->
                            revealed = if (revealed.contains(key)) revealed - key else revealed + key
                        },
                        note = libNote,
                        onForget = {
                            // 没有账号时**什么都不清**，只说清为什么（清 0 号账号的偏好是白清）
                            if (vm.ui.accountId <= 0L) {
                                libNote = CookieText.noAccountNote()
                            } else {
                                confirmingForget = true
                            }
                        }
                    )

                    Spacer(Modifier.height(24.dp))
            }
        }
        }
    }

    // 清掉之前**问一次**：这件事不可撤销（要重新登），而且用户很容易把它跟「退出登录」
    // 混成同一件事（后者连教务一起退）。所以弹窗里把「什么还能用、什么要重新登」说清。
    if (confirmingForget) {
        AlertDialog(
            onDismissRequest = { confirmingForget = false },
            title = { Text(CookieText.forgetTitle()) },
            text = { Text(CookieText.forgetConfirm()) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingForget = false
                    // 只动图书馆这两套凭据：教务的会话与保险柜里的密码一个字都不碰
                    vm.lib.forget(vm.ui.accountId)
                    // Cookie 罐与 token 都是普通字段，不 +1 界面不会变
                    libTick++
                    libNote = CookieText.forgetDone()
                }) { Text("清掉") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingForget = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 「图书馆与智慧空间」那一块。
 *
 * 两行站点（名字 + 状态 + 内容摘要 + 各自的 Cookie 明细），底下三件事：那句「三件独立」的
 * 实话、「清掉图书馆登录」那颗按钮，以及按钮旁必须说清的边界（只清图书馆这两套，
 * 不动教务的会话，也不动保险柜里的密码）。
 *
 * ## 为什么 Cookie 明细直接复用 [CookieRow]
 * 与教务那边共用同一个组件、同一套展开集合（点一下才显示）：两处各写一套的话，
 * 早晚有一套会忘了「默认遮住」—— 而这类漏遮，用户是察觉不到的。
 */
@Composable
private fun LibrarySection(
    sites: List<CookieText.Site>,
    revealed: Set<String>,
    onToggle: (String) -> Unit,
    note: String,
    onForget: () -> Unit
) {
    GdSection("图书馆与智慧空间")

    for (site in sites) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = site.name, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(6.dp))
                // 状态与「登录凭据」那个小标签一个样式（bodyMedium 后面跟一个 labelSmall），
                // 与个人主页那张登录状态卡同一个口径：已登录 / 没登录，逐字一致。
                Text(
                    text = site.statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (site.loggedIn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
            for (line in site.summaryLines) {
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            // 一条 Cookie 明细都没有时这个循环不画任何东西：**不补一行假的**
            for (r in site.cookies) {
                val key = keyOf(r)
                CookieRow(row = r, shown = revealed.contains(key), onToggle = { onToggle(key) })
                HorizontalDivider()
            }
        }
    }

    Text(
        text = CookieText.independenceNote(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
    )
    Text(
        text = CookieText.forgetNote(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
    OutlinedButton(onClick = onForget, modifier = Modifier.padding(top = 6.dp)) {
        Text(CookieText.forgetButton())
    }
    if (note.isNotBlank()) {
        Text(
            text = note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
    }
}

/** 一条 Cookie 的 key：与 [revealed] 的键一致，也用于判断「是不是全都展开了」。 */
private fun keyOf(row: CookieText.Row): String = row.domain + row.path + row.name

/** 红色提示卡。**这是本页唯一的「警告」出口**，不放别处，免得用户漏看。 */
@Composable
private fun SensitiveBanner(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "高度敏感信息",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = CookieText.sensitiveHint(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

/**
 * 一条 Cookie 的显示行。
 *
 * 值用等宽字体：Cookie 值里 `+` `/` `=` `1` `I` `l` 混在一起，非等宽下容易看错一个字符
 * 而以为「登录用的就是这个值」。名字用 error 色标出登录凭据，普通 Cookie 保持素色 ——
 * 全部标红等于没标。
 */
@Composable
private fun CookieRow(row: CookieText.Row, shown: Boolean, onToggle: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (shown) "隐藏这一条的值" else "显示这一条的值") { onToggle() }
            .padding(vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = row.name, style = MaterialTheme.typography.bodyMedium)
            if (row.sensitive) {
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "登录凭据",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = row.path,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = CookieText.shownValue(row, shown),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = if (row.sensitive) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
