package com.haut.assistant.ui

import android.content.Context
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs

/**
 * 自动签到 / 每天自动跑 的设置卡片（2026-11-08 用户要求）。
 *
 * ## 这一版做到哪
 * **把参数配好、存下来**（\`Prefs.autoSignOn\` / \`autoRunOn\` 等六项），界面立刻能改、重启还在。
 * **定时触发本身（AlarmManager / 前台服务）下一版接** —— 那要动 Manifest、精确闹钟权限、
 * 保活与通知渠道，和界面改动混在一批里验不过来说不清是谁的问题。
 *
 * ## 两张卡都写着一句实话
 * 「开关打开只是记下了设置，真正定时执行要等下一次更新」—— 不让用户以为现在就会自动跑。
 */
@Composable
fun AutoSignCard(ctx: Context) {
    var on by remember { mutableStateOf(Prefs.autoSignOn(ctx)) }
    var minutes by remember { mutableStateOf(Prefs.autoSignInterval(ctx)) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动签到", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "开着的时候，每过一会儿就去看看有没有新的签到活动，有就按上次填的方式签。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = on,
                    onCheckedChange = { v ->
                        on = v
                        Prefs.setAutoSignOn(ctx, v)
                        // 开/关立刻排或撤闹钟（2026-11-08）
                        runCatching { com.haut.assistant.notify.AutoSignReceiver.reschedule(ctx) }
                    }
                )
            }
            if (on) {
                Spacer(Modifier.height(8.dp))
                Text("多久看一次", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in listOf(1, 3, 5, 10, 15, 30)) {
                        FilterChip(
                            selected = minutes == m,
                            onClick = {
                                minutes = m
                                Prefs.setAutoSignInterval(ctx, m)
                                // 间隔变了要重排：旧闹钟还按老节奏跑
                                runCatching { com.haut.assistant.notify.AutoSignReceiver.reschedule(ctx) }
                            },
                            label = { Text(m.toString() + " 分") }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "每 " + minutes + " 分钟去看一次（23 点到次日 7 点不跑）。" +
                        "要能自动签，得先在「账号」页登录一次；会话存七天，过期会提示你重新登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AutoRunCard(ctx: Context) {
    var on by remember { mutableStateOf(Prefs.autoRunOn(ctx)) }
    var time by remember { mutableStateOf(Prefs.autoRunTime(ctx)) }
    var jitter by remember { mutableStateOf(Prefs.autoRunJitter(ctx)) }
    var distance by remember { mutableStateOf(Prefs.autoRunDistanceM(ctx).toString()) }
    var pace by remember { mutableStateOf(Prefs.autoRunPace(ctx).toString()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("每天自动跑", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "到点就按下面这些参数跑一次（地点、配速、距离沿用本页设置）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = on,
                    onCheckedChange = { v ->
                        on = v
                        Prefs.setAutoRunOn(ctx, v)
                    }
                )
            }
            if (on) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = time,
                        onValueChange = { v ->
                            time = v
                            Prefs.setAutoRunTime(ctx, v)   // 形状不对时 Prefs 自己不写
                        },
                        label = { Text("每天几点（06:30）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (Regex("""^([01]\d|2[0-3]):([0-5]\d)$""").matches(time.trim())) "✓" else "格式要 HH:mm",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (Regex("""^([01]\d|2[0-3]):([0-5]\d)$""").matches(time.trim()))
                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "时刻抖动：±" + jitter + " 分钟（0 = 一秒不差）",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = jitter.toFloat(),
                    onValueChange = { v ->
                        jitter = Math.round(v)
                        Prefs.setAutoRunJitter(ctx, jitter)
                    },
                    valueRange = 0f..60f
                )
                Spacer(Modifier.height(10.dp))
                // ── 自动跑用自己这套（2026-11-08 用户要求「自动跑独立配置」）──
                // 手动跑改参数不影响这里；这里改也不影响手动跑。
                Text("自动跑自己的参数", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = distance,
                        onValueChange = { v ->
                            distance = v
                            v.trim().toIntOrNull()?.let { Prefs.setAutoRunDistanceM(ctx, it) }
                        },
                        label = { Text("距离（米）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = pace,
                        onValueChange = { v ->
                            pace = v
                            v.trim().toIntOrNull()?.let { Prefs.setAutoRunPace(ctx, it) }
                        },
                        label = { Text("配速（秒/公里）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "配速 335 就是 5 分 35 秒；" +
                        (pace.trim().toIntOrNull()?.let { s ->
                            "现在是 " + (s / 60) + " 分 " + (s % 60) + " 秒跑一公里。"
                        } ?: "填数字，比如 335。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "场地沿用页面上当前选中的围栏 —— 围栏编码是服务端给的，手填不现实。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "为什么要抖：每天同一秒起跑，服务端那边一看就是程序。留 15 分钟左右最像人。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "现在只是把设置记下来。真正到点自动起跑要等下一次更新接上后台调度；" +
                        "那之前请仍然手动点「开始跑」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
