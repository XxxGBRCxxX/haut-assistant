package com.haut.assistant.ui.runninglog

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.run.RunLog
import com.haut.assistant.run.RunLogStore

/**
 * 「跑步」页的日志面板（2026-11-19）。
 *
 * ## 2026-11-19 重写成极简版
 * 用户报「切到日志就闪退」。原版用了 `LinearProgressIndicator(progress = { … })` 与
 * `FilterChip` —— 这两个在新版 Material3 才有 lambda 版签名，编译能过、
 * 在旧运行时上会抛 `NoSuchMethodError`（典型的「编译通过、一进页面就崩」）。
 *
 * 现在**只用最基础的 Text / Card / OutlinedButton 三样**：
 * 进度用一行文字表达（「本周 3/5，还差 2 次」），筛选用手写的小按钮。
 * 少几个控件，但不会再崩。
 */
@Composable
fun RunningLogPane() {
    val ctx = LocalContext.current

    // 读盘放在 remember 里；读失败回空表（不抛）
    var list by remember {
        mutableStateOf(runCatching { RunLogStore.all(ctx) }.getOrDefault(emptyList()))
    }
    var goal by remember { mutableStateOf(runCatching { Prefs.runGoalPerWeek(ctx) }.getOrDefault(0)) }
    var filter by remember { mutableStateOf("") }

    val done = runCatching { RunLog.thisWeekCount(list) }.getOrDefault(0)
    val byKind = runCatching { RunLog.countByKind(list) }.getOrDefault(emptyMap())
    val shown = if (filter.isBlank()) list else list.filter { it.kind == filter }

    Column(
        Modifier
            .fillMaxWidth()
            // **不要再套 verticalScroll**（2026-11-20 修「日志页闪退」的真因）。
            //
            // 这一页是被 `RunScreen` 里那个 `Column(Modifier.verticalScroll(...))`
            // 直接调用的。Compose 里**可滚动容器不许嵌在另一个同方向的可滚动容器里** ——
            // 外层给的高度约束是 Infinity，内层拿 Infinity 去测量就会抛
            // `IllegalStateException: Vertically scrollable component was measured with
            //  an infinity maximum height constraints`，表现就是一切到日志页立刻闪退。
            //
            // 以前那版「重写」只把 `LinearProgressIndicator(progress = { … })` 与
            // `FilterChip` 换掉了（那两个确实会在旧运行时抛 NoSuchMethodError），
            // **但没注意这层嵌套** —— 所以改完还是崩，只是崩的原因换了。
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        // ── 本周目标（一行字，不用进度条）──
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("本周跑步目标", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    runCatching { RunLog.progressText(done, goal) }.getOrDefault(""),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                Text("每周跑几次", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (g in listOf(0, 2, 3, 4, 5)) {
                        OutlinedButton(
                            onClick = {
                                goal = g
                                runCatching { Prefs.setRunGoalPerWeek(ctx, g) }
                                list = runCatching { RunLogStore.all(ctx) }.getOrDefault(emptyList())
                            }
                        ) { Text(if (g == 0) "不设" else g.toString()) }
                    }
                }
            }
        }

        // ── 累计 ──
        Spacer(Modifier.height(10.dp))
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("累计（只算成功的）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    "阳光跑 " + (byKind[RunLog.KIND_SUN] ?: 0) + " 次　" +
                        "自由跑 " + (byKind[RunLog.KIND_FREE] ?: 0) + " 次　" +
                        "活动跑 " + (byKind[RunLog.KIND_ACTIVITY] ?: 0) + " 次",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (list.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "还没有记录。去「自由跑」刷一次，这里就有了。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ── 筛选 ──
        if (list.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { filter = "" }) { Text("全部") }
                OutlinedButton(onClick = { filter = RunLog.KIND_SUN }) { Text("阳光") }
                OutlinedButton(onClick = { filter = RunLog.KIND_FREE }) { Text("自由") }
                OutlinedButton(onClick = { filter = RunLog.KIND_ACTIVITY }) { Text("活动") }
            }
        }

        // ── 列表 ──
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Text(
                if (list.isEmpty()) "还没有记录" else "这个类型下没有记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            for (e in shown.take(60)) {
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            runCatching { RunLog.title(e) }.getOrDefault(""),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            runCatching { RunLog.subtitle(e) }.getOrDefault(""),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (e.ok) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (shown.size > 60) {
                Text("只显示最近 60 条（共 " + shown.size + " 条）", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                runCatching { RunLogStore.clear(ctx) }
                list = runCatching { RunLogStore.all(ctx) }.getOrDefault(emptyList())
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("清空本机日志（不影响服务端成绩）") }
        Spacer(Modifier.height(24.dp))
    }
}