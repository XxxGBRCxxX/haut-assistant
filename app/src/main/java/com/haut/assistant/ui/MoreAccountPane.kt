package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.GdSwitchRow

/**
 * **更多 → 账号**这一格（2026-12-01 重建）。
 *
 * ## 为什么单独一个文件
 * 原来它嵌在 `MoreScreen.kt` 里，2026-12-01 我重排「功能」分组的脚本按行替换时
 * 把这一整段连带删掉了（编译不报错、界面空白）。搬出来独立成文件，
 * 以后再动分组也不会波及它。
 *
 * ## 这一格放什么
 * 只放「与这台手机上的账号有关」的东西：当前账号 / 学号 / 登录状态、
 * 记住密码与自动登录两个开关、两条去二级页的入口（账号管理、登录凭据）、退出登录。
 * 平台各自的登录不在这里 —— 统一在「统一登录」那一页。
 */
@Composable
fun MoreAccountPane(vm: RootViewModel, onBack: (() -> Unit)? = null, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    var keepPassword by remember { mutableStateOf(Prefs.keepPassword(ctx)) }
    var autoRelogin by remember { mutableStateOf(Prefs.autoRelogin(ctx)) }

    // 顶栏与「功能」那一格**共用同一条**（2026-12-08 修）：
    // 以前这一格没有 GdPage，直接一块 Column —— 于是顶部的「更多」标题栏与
    // 功能/账号那条分页一起不见了，切到账号就再也切不回功能。
    // 现在包一层 GdPage，LocalSubBar 照旧由 MoreScreen 注入，两格长得一样。
    com.haut.assistant.ui.common.GdPage(title = "更多", onBack = onBack) { inner ->
    Column(
        Modifier.fillMaxSize()
            .padding(inner)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        GdSection("当前账号")
        GdInfoCard {
            GdField("当前账号", vm.ui.accountName.ifBlank { "未登录" })
            GdField("学号", vm.ui.studentNo.ifBlank { "还没有" })
            // loggedIn 只说明「本机这次启动被教务确认过没有」，刚启动时也会是未登录，
            // 所以提示要说清这一点，别让用户白登一次。
            GdField(
                "登录状态",
                if (vm.ui.loggedIn) "已登录"
                else "未登录（刚启动也这样，拉一次课表就会确认）"
            )
        }

        Spacer(Modifier.height(10.dp))
        GdSection("凭据")
        GdInfoCard {
            GdSwitchRow(
                label = "记住密码",
                description = "会话过期时用保险柜里那份密码自动重登一次；关掉只是不再自动填。",
                checked = keepPassword,
                onCheckedChange = { on -> keepPassword = on; vm.setKeepPassword(on) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            GdSwitchRow(
                label = "自动登录",
                description = "启动时如果还记着密码，就直接登一次，不用你点。",
                checked = autoRelogin,
                onCheckedChange = { on -> autoRelogin = on; vm.setAutoRelogin(on) }
            )
        }

        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { vm.nav.push(Route.Accounts) }) {
                Text("账号管理（多账号 / 切换）")
            }
            TextButton(onClick = { vm.nav.push(Route.CookiePage) }) {
                Text("查看登录凭据（Cookie / 票据）")
            }
            TextButton(onClick = onLogout) {
                Text("退出登录", color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "退出登录会清掉本机保存的会话与密码，云端的数据不会动；下次要用再登一次。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
    }
    }
}
