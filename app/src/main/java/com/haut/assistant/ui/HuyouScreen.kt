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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.haut.assistant.ui.common.GdBackPage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.huyou.HuyouBrush
import com.haut.assistant.huyou.HuyouClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 「狐友刷浏览」页（2026-12-10）。
 *
 * 三步：**认出帖子 → 设目标 → 发上报**。界面只做这三件事，并且把三件容易误会的事写在明面上：
 * 浏览数不是实时指标（落账 20~25 秒）、批量档一次记 20 条但更容易被清洗、
 * 发完查不到涨幅时先说「落账有延迟」，不说「成功」也不说「失败」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HuyouScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    val client = remember { HuyouClient() }

    var link by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("100") }
    var speedKey by remember { mutableStateOf(HuyouBrush.SPEEDS.first().key) }
    var running by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf("") }
    var feedId by remember { mutableStateOf("") }
    var beforeText by remember { mutableStateOf("") }
    var cancel by remember { mutableStateOf(AtomicBoolean(false)) }

    val speed = HuyouBrush.speedOf(speedKey)
    val need = target.toIntOrNull()?.coerceIn(0, HuyouBrush.MAX_TARGET) ?: 0

    GdBackPage(nav = vm.nav, title = "狐友刷浏览") { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                "贴一条狐友帖子的链接（或直接填帖子号）。不登录、不用装狐友，靠匿名埋点上报。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = link,
                onValueChange = { link = it; feedId = "" },
                label = { Text("帖子链接 / 帖子号") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        val id = HuyouBrush.parseFeedId(link)
                        feedId = id
                        if (id.isEmpty()) {
                            note = "没认出帖子号：链接里要带 feedId，或者直接贴 15 位以上的数字。"
                            beforeText = ""
                        } else {
                            note = "正在读这条帖子的现状…"
                            scope.launch {
                                val ex = withContext(Dispatchers.IO) { client.exposure(id) }
                                val t = withContext(Dispatchers.IO) { client.title(id) }
                                beforeText = if (ex < 0) "当前浏览数：没读到" else "当前浏览数：$ex"
                                note = if (t.isEmpty()) "认出帖子号 $id" else "认出：$t"
                            }
                        }
                    },
                    enabled = !running
                ) { Text("认出帖子") }
                Spacer(Modifier.height(0.dp))
                if (feedId.isNotEmpty()) {
                    Text(
                        "  $feedId",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (note.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall)
            }
            if (beforeText.isNotEmpty()) {
                Text(beforeText, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))
            Text("目标浏览数", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = target,
                onValueChange = { v ->
                    // 超上限就**在输入时钳住**（用户 m10312 的截图：填 10000、正文却说上限 5000，两处打架）
                    val digits = v.filter { it.isDigit() }.take(5)
                    val n = digits.toIntOrNull() ?: 0
                    target = if (n > HuyouBrush.MAX_TARGET) HuyouBrush.MAX_TARGET.toString() else digits
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text("上限 ${HuyouBrush.MAX_TARGET}（填多了按上限算）；一批算一次任务，不是一次刷满") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            Text("速度", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HuyouBrush.SPEEDS.forEach { sp ->
                    FilterChip(
                        selected = speed.key == sp.key,
                        onClick = { speedKey = sp.key },
                        enabled = !running,
                        label = { Text(sp.label) },
                        colors = FilterChipDefaults.filterChipColors()
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${speed.note}；预计 ${HuyouBrush.humanDuration(HuyouBrush.etaSeconds(need, speed))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val id = HuyouBrush.parseFeedId(link).ifEmpty { feedId }
                        if (id.isEmpty() || need <= 0) {
                            note = "先认出帖子号、把目标写大于 0。"
                            return@Button
                        }
                        feedId = id
                        running = true
                        sent = 0
                        cancel = AtomicBoolean(false)
                        val flag = cancel
                        note = "开始发…"
                        scope.launch {
                            val n = client.sweep(id, need, speed, flag) { done -> sent = done }
                            running = false
                            note = if (flag.get()) {
                                "已停：这次成功发出 $n 条"
                            } else {
                                "发完 $n 条（目标 $need）。浏览数要等 20~25 秒才落账。"
                            }
                        }
                    },
                    enabled = !running
                ) { Text(if (running) "正在发…" else "开始") }
                OutlinedButton(
                    onClick = {
                        cancel.set(true)
                        note = "正在停（当前这一条会发完）…"
                    },
                    enabled = running
                ) { Text("停止") }
                OutlinedButton(
                    onClick = {
                        if (feedId.isEmpty()) return@OutlinedButton
                        note = "正在查…"
                        val before = beforeText.filter { it.isDigit() }.toIntOrNull() ?: -1
                        scope.launch {
                            val after = withContext(Dispatchers.IO) { client.exposure(feedId) }
                            note = HuyouBrush.settleText(before, after, sent)
                        }
                    },
                    enabled = !running && feedId.isNotEmpty()
                ) { Text("查一次") }
            }

            Spacer(Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        HuyouBrush.progressText(sent, need, speed),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "一次上报 = 1 条浏览；批量档一次请求里重复同一个帖子号 20 次，" +
                            "所以快，但也最容易被平台清洗。落账有延迟，别拿「还没涨」当失败。",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
