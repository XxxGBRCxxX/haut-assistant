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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AgentTools
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.service.AgentA11yService
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.launch

/**
 * **能力自检页**（2026-11-30 第三批，真机验证用）。
 *
 * 它做的事和「工大 AI」调工具时**一模一样**：每颗按钮都是往 [AgentTools.run] 里丢一次真实调用，
 * 结果原样贴在下面。所以这一页能回答三个问题，而且不用登录、不用大模型：
 *
 * 1. **无障碍服务到底连上没有**（系统开关、服务绑定、能不能读屏）；
 * 2. **点屏幕 / 写字 / 打开应用在这台机器上灵不灵**（`phone.tap` 点的是本页那颗「自检按钮」，
 *    点中了下面的计数会 +1）；
 * 3. **脚本与文件工具在这台机器上能不能用**（`shell.run` 跑 `echo`，`file.list` 列工作区）。
 *
 * 为什么要它：这些能力全是「设备相关」的，模拟器验不了；而真正用的时候又藏在对话里
 * （要先登录教务、要等大模型回话），一旦哪一步不通就说不清是哪一层的问题。
 * 这一页把「设备这一层」单独拎出来验。
 */
@Composable
fun A11yCheckScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val cfg = LocalConfiguration.current
    val screenW = with(density) { cfg.screenWidthDp.dp.roundToPx() }
    val screenH = with(density) { cfg.screenHeightDp.dp.roundToPx() }

    var log by remember { mutableStateOf("") }
    var tapped by remember { mutableStateOf(0) }
    var appName by remember { mutableStateOf("设置") }
    var typeText by remember { mutableStateOf("HAUT自检 123") }
    /** phone.type 写进来的东西落在这里：填上了就说明 ACTION_SET_TEXT 真的生效。 */
    var written by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // 刷新按钮把这颗数 +1 → 下面这几行读数跟着重算（系统设置不会被 Compose 感知）
    var statusTick by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }

    val status = remember(statusTick) {
        Triple(
            AgentA11yService.enabled(ctx),
            AgentA11yService.connected(),
            Prefs.agentShellOn(ctx)
        )
    }
    val caps = remember(statusTick) { AgentA11yService.capabilitiesNow() }
    val gesture = remember(statusTick) { AgentA11yService.canGestureNow() }

    fun append(title: String, r: AgentTools.Result) {
        val head = if (r.ok) "✔ " else "✘ "
        log = (head + title + "\n" + r.text + "\n\n" + log).trim()
    }

    fun run(title: String, tool: String, args: String = "{}") {
        if (busy) return
        busy = true
        scope.launch {
            val r = runCatching { AgentTools.run(ctx, tool, args) }
                .getOrElse {
                    AgentTools.Result(false, "调用抛出异常：" + (it.message ?: it.javaClass.simpleName))
                }
            append(title, r)
            busy = false
        }
    }

    GdBackPage(nav = vm.nav, title = "能力自检") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "每颗按钮都会真的调用一次工具，结果贴在下面。不需要登录、不经过大模型 —— " +
                    "用来确认「设备这一层」通不通。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            GdSection("状态")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "无障碍服务（系统开关）：" + if (status.first) "已开启" else "没开",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "服务连接（进程内）：" + if (status.second) "连着" else "没连上",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "屏幕：" + screenW + " × " + screenH + " px",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "工作区：" + (Prefs.agentWorkspaceName(ctx).ifBlank { "还没选" }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "脚本开关：" + if (status.third) "已打开" else "没打开",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (caps < 0) "能力位：读不到（服务没连上）"
                        else "能力位：" + caps + if (gesture) "（含执行手势）" else "（不含执行手势）",
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            caps < 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                            gesture -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.error
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { statusTick++ }) { Text("刷新状态") }
                        OutlinedButton(onClick = {
                            runCatching { ctx.startActivity(AgentA11yService.settingsIntent()) }
                        }) { Text("去无障碍设置") }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            GdSection("手机操作")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = { run("读当前屏幕", "phone.screen", "{\"max\":800}") }
                ) { Text("读屏幕") }
                Button(
                    enabled = !busy,
                    onClick = {
                        tapped = 0
                        run("点自检按钮", "phone.tap", "{\"text\":\"自检按钮\"}")
                    }
                ) { Text("点「自检按钮」") }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        run(
                            "滑一下（页面会滚动）", "phone.swipe",
                            "{\"x1\":600,\"y1\":1900,\"x2\":600,\"y2\":1100}"
                        )
                    }
                ) { Text("滑一下") }
            }
            Spacer(Modifier.height(6.dp))
            Button(onClick = { tapped++ }) { Text("自检按钮（点我一下：" + tapped + "）") }
            Spacer(Modifier.height(6.dp))
            Text(
                if (tapped > 0) "计数已经变成 " + tapped + " —— phone.tap 真的点到了。"
                else "点上面的「点自检按钮」之后，这里会显示计数变化。",
                style = MaterialTheme.typography.bodySmall,
                color = if (tapped > 0) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = appName, onValueChange = { appName = it },
                    label = { Text("要打开的应用") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = !busy,
                    onClick = {
                        val args = org.json.JSONObject().put("app", appName.trim()).toString()
                        run("打开应用「" + appName.trim() + "」", "phone.open", args)
                    }
                ) { Text("打开") }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = typeText, onValueChange = { typeText = it },
                label = { Text("要写进输入框的字") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = written,
                onValueChange = { written = it },
                label = { Text("写在这里（先聚焦，再让服务写）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runCatching { focus.requestFocus() } }) { Text("聚焦上面的框") }
                Button(
                    enabled = !busy,
                    onClick = {
                        val args = org.json.JSONObject().put("text", typeText).toString()
                        run("往输入框写字", "phone.type", args)
                    }
                ) { Text("写进当前输入框") }
            }
            Text(
                "先点「聚焦上面的框」，再点「写进当前输入框」——那个框里出现字，说明 ACTION_SET_TEXT 有效。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            GdSection("脚本与文件")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        run("跑脚本", "shell.run", "{\"script\":\"echo hello-from-shell; pwd; ls -a\"}")
                    }
                ) { Text("跑一句 echo") }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { run("列工作区", "file.list", "{}") }
                ) { Text("列工作区") }
            }
            Text(
                "脚本在工作目录 filesDir/scripts/ 里跑；文件工具只碰你选的「工作区」。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            if (log.isNotBlank()) {
                GdSection("最近一次结果")
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        log,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
