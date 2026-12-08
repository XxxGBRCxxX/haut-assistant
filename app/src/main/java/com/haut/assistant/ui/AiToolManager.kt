package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AgentSpec
import com.haut.assistant.ai.PluginRegistry
import com.haut.assistant.ai.PyLib
import com.haut.assistant.ai.SkillPlan
import com.haut.assistant.ai.ToolPlugin
import com.haut.assistant.data.prefs.Prefs

/**
 * **技能 / 工具管理器**（2026-12-03）。
 *
 * 用户要求（图 11 / 图 12）：
 * - 点「技能管理 / 工具管理」**新开一个弹窗**，一条一条管，不再挤在设置页里；
 * - 每行都是「名字 … 启用 ☐ … 删除」；
 * - 技能与工具**合成同一个功能**（这一页同时列内置工具、我的插件、我的技能）；
 * - 新建支持两种：**提示词**（名字 + 要求，可用 `{{变量}}`）与**代码**（Python）。
 *
 * 为什么单独一个文件：AiChatScreen 已经 5000 行，管理面板再塞进去就没人敢改了。
 * 这一页只读写三处：`Prefs.disabledTools` / `PluginRegistry` / `Prefs.skills`。
 */
@Composable
fun AiToolManagerDialog(
    onClose: () -> Unit,
    toast: (String) -> Unit,
    /** 关掉的工具名（内置 + 插件统一一份）。 */
    disabled: Set<String>,
    onDisabled: (Set<String>) -> Unit
) {
    val ctx = LocalContext.current
    var plugins by remember { mutableStateOf(PluginRegistry.all()) }
    var skills by remember { mutableStateOf(SkillPlan.decode(Prefs.skills(ctx))) }
    // 面板自己的反馈（页面底部那个 toast 在本弹窗后面，看不见）
    var note by remember { mutableStateOf("") }
    fun say(s: String) {
        note = s
        toast(s)
    }

    // 点一行看详情（2026-12-03 用户要求「详细单独管理」）：把模板/代码原样摊开
    var detailPlugin by remember { mutableStateOf<ToolPlugin.Plugin?>(null) }
    var detailSkill by remember { mutableStateOf<SkillPlan.Skill?>(null) }
    // 新建工具：0 = 提示词，1 = 代码
    var tab by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf("") }
    var newBody by remember { mutableStateOf("") }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // ── 顶栏
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onClose) { Text("关闭") }
                    Text("技能 / 工具管理", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "内置 " + AgentSpec.TOOLS.size + " · 插件 " + plugins.size + " · 技能 " + skills.size,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                if (note.isNotBlank()) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().widthIn(max = 820.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    // ── 新建一块
                    item {
                        Card2 {
                            Text("新建工具", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = tab == 0,
                                    onClick = { tab = 0 },
                                    label = { Text("提示词", style = MaterialTheme.typography.labelMedium) }
                                )
                                FilterChip(
                                    selected = tab == 1,
                                    onClick = { tab = 1 },
                                    label = { Text("Python 代码", style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                            OutlinedTextField(
                                value = newName,
                                onValueChange = { newName = it },
                                label = { Text("工具名（中文也行）", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = newBody,
                                onValueChange = { newBody = it },
                                label = {
                                    Text(
                                        if (tab == 0) "要求 / 提示词（可用 {{变量}}）"
                                        else "Python 代码（写在 main() 里；参数从 HAUT_ARGS 环境变量读）",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                minLines = 3,
                                maxLines = 10,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val title = newName.trim()
                                    val body = newBody.trim()
                                    when {
                                        title.isBlank() -> say("先写一个工具名")
                                        body.isBlank() -> say(
                                            if (tab == 0) "要求还是空的：写一句它该干什么" else "代码还是空的"
                                        )
                                        else -> {
                                            // 名字统一 my. 前缀（与内置工具分开）。**中文名也收**：
                                            // 标识只取 ASCII 字母数字，取不到就用时间戳兜底 ——
                                            // 真正对人显示的是 title，别因为起了中文名就报错。
                                            val ascii = title.lowercase()
                                                .filter { it in 'a'..'z' || it in '0'..'9' }
                                            val name = ToolPlugin.normalizeName(
                                                ascii.ifBlank { "tool" + System.currentTimeMillis() % 100000 }
                                            )
                                            if (name.isEmpty()) {
                                                say("这个名字转不出合法标识，换一个")
                                            } else {
                                                val p = ToolPlugin.Plugin(
                                                    name = name,
                                                    title = title,
                                                    desc = if (tab == 0) "提示词工具" else "Python 工具",
                                                    kind = if (tab == 0) ToolPlugin.Kind.TEXT
                                                    else ToolPlugin.Kind.CODE,
                                                    body = body,
                                                    write = tab == 1
                                                )
                                                val bad = ToolPlugin.validate(p)
                                                if (bad.isNotEmpty()) {
                                                    say("没通过校验：" + bad)
                                                } else {
                                                    plugins = PluginRegistry.upsert(ctx, p)
                                                    newName = ""
                                                    newBody = ""
                                                    say("已加工具「" + title + "」")
                                                }
                                            }
                                        }
                                    }
                                }) {
                                    Text(if (tab == 0) "加这个提示词工具" else "加这个代码工具")
                                }
                                OutlinedButton(onClick = {
                                    val js = com.haut.assistant.ai.PluginToolApi.exportJson()
                                    if (js.isBlank() || js == "[]") say("还没有插件可导出")
                                    else {
                                        val path = com.haut.assistant.ui.common.LogExport.writeText(
                                            ctx, "工具插件-" + System.currentTimeMillis() + ".json", js
                                        )
                                        if (path == null) say("导出失败：写不进下载目录")
                                        else {
                                            com.haut.assistant.ui.common.LogExport.shareFile(
                                                ctx, java.io.File(path), "application/json", "工具插件"
                                            )
                                            say("已导出 " + plugins.size + " 个插件")
                                        }
                                    }
                                }) { Text("导出 / 分享") }
                            }
                        }
                    }

                    // ── Python 库（内置模板 + haut.py）
                    item { SectionHeader("Python 库（" + PyLib.SAMPLES.size + "）") }
                    item {
                        Text(
                            "代码工具可以直接 `from haut import arg, say, http_json, read_text, write_text, sha256`" +
                                "（haut.py 与脚本一起落盘，不用自己拼参数与 URL）。下面是现成脚本，点「添加」就变成工具。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(PyLib.SAMPLES.size) { i ->
                        val s = PyLib.SAMPLES[i]
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(
                                    s.desc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(onClick = {
                                val p = ToolPlugin.Plugin(
                                    name = ToolPlugin.normalizeName(s.name),
                                    title = s.title,
                                    desc = s.desc,
                                    kind = ToolPlugin.Kind.CODE,
                                    body = s.code,
                                    write = false
                                )
                                val bad = ToolPlugin.validate(p)
                                if (bad.isNotEmpty()) say("没通过校验：" + bad)
                                else {
                                    plugins = PluginRegistry.upsert(ctx, p)
                                    say("已添加「" + s.title + "」")
                                }
                            }) { Text("添加", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    // ── 我的插件
                    item { SectionHeader("我的插件（" + plugins.size + "）") }
                    if (plugins.isEmpty()) {
                        item {
                            Text(
                                "还没有。上面新建一个：提示词工具不碰系统，代码工具会跑 Python（手机没装解释器时会如实报错）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(plugins.size) { i ->
                        val p = plugins[i]
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { detailPlugin = p }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = p.enabled,
                                onCheckedChange = { on ->
                                    plugins = PluginRegistry.setEnabled(ctx, p.name, on)
                                    say(if (on) "已启用「" + p.title + "」" else "已停用「" + p.title + "」")
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(p.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(
                                    p.name + " · " + ToolPlugin.line(p),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                plugins = PluginRegistry.remove(ctx, p.name)
                                say("已删掉「" + p.title + "」")
                            }) { Text("删除", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    // ── 我的技能（提示词配方，AI 自己也会存）
                    item { SectionHeader("我的技能（" + skills.size + "）") }
                    if (skills.isEmpty()) {
                        item {
                            Text(
                                "还没有。让 AI「存一条技能」就会出现在这里。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(skills.size) { i ->
                        val s = skills[i]
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { detailSkill = s }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(
                                    (s.desc.ifBlank { "（没有说明）" }) + " · 建议工具 " + s.tools.size + " 个",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                skills = skills.filterNot { it.name == s.name }
                                Prefs.setSkills(ctx, SkillPlan.encode(skills))
                                say("已删掉技能「" + s.name + "」")
                            }) { Text("删除", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    // ── 内置工具（一颗一颗开关；不提供删除）
                    item { SectionHeader("内置工具（" + AgentSpec.TOOLS.size + "，可单颗关掉）") }
                    items(AgentSpec.TOOLS.size) { i ->
                        val t = AgentSpec.TOOLS[i]
                        val on = !disabled.contains(t.name)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = on, onCheckedChange = { wantOn ->
                                val next = if (wantOn) disabled - t.name else disabled + t.name
                                onDisabled(next)
                            })
                            Column(Modifier.weight(1f)) {
                                Text(t.name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                Text(
                                    t.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                if (t.effect == AgentSpec.Effect.WRITE) "会改动" else "只读",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (t.effect == AgentSpec.Effect.WRITE)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    // 详情：模板 / 代码原样摊开（点行打开）
    val dp = detailPlugin
    if (dp != null) {
        AlertDialog(
            onDismissRequest = { detailPlugin = null },
            title = { Text(dp.title) },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        dp.name + " · " + ToolPlugin.line(dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        dp.body.ifBlank { "（没有内容）" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            confirmButton = { TextButton(onClick = { detailPlugin = null }) { Text("关闭") } },
            dismissButton = {
                TextButton(onClick = {
                    plugins = PluginRegistry.remove(ctx, dp.name)
                    detailPlugin = null
                    say("已删掉「" + dp.title + "」")
                }) { Text("删除") }
            }
        )
    }

    val ds = detailSkill
    if (ds != null) {
        AlertDialog(
            onDismissRequest = { detailSkill = null },
            title = { Text(ds.name) },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        (ds.desc.ifBlank { "（没有说明）" }) + " · 建议工具 " + ds.tools.size + " 个",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ds.template.ifBlank { "（没有模板）" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            confirmButton = { TextButton(onClick = { detailSkill = null }) { Text("关闭") } },
            dismissButton = {
                TextButton(onClick = {
                    skills = skills.filterNot { it.name == ds.name }
                    Prefs.setSkills(ctx, SkillPlan.encode(skills))
                    detailSkill = null
                    say("已删掉技能「" + ds.name + "」")
                }) { Text("删除") }
            }
        )
    }
}

@Composable
private fun Card2(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

@Composable
private fun SectionHeader(t: String) {
    Text(
        t,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    Spacer(Modifier.height(4.dp))
}

/** 小圆点（登录状态那类提示用得上；本文件里没用到，留着给下一个面板）。 */
@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color, size: Int = 10) {
    Box(Modifier.size(size.dp).background(color, androidx.compose.foundation.shape.CircleShape))
}

/** 让「点空白处」也能当点击目标（导出面板里复用）。 */
@Composable
private fun ClickRow(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().clickable(onClick = onClick)) { content() }
}
