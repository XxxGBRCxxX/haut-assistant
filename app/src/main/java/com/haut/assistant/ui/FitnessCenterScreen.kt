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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.fitness.Fitness
import com.haut.assistant.fitness.FitnessStore
import com.haut.assistant.run.DeviceId
import com.haut.assistant.run.RunLog
import com.haut.assistant.run.RunLogStore
import com.haut.assistant.run.SdApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 体测中心：校园跑本机记录 + 体测 7 项手动得分。 */
@Composable
fun FitnessCenterScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val last = remember { FitnessStore.load(ctx) }
    var runText by remember { mutableStateOf("正在读取跑步记录…") }
    var platformText by remember { mutableStateOf("") }
    var runProgress by remember { mutableStateOf<com.haut.assistant.run.SunRunProgress?>(null) }
    var runError by remember { mutableStateOf("") }
    var fields by remember { mutableStateOf(List(7) { i -> listOf(last?.bmi, last?.lung, last?.sprint, last?.sitReach, last?.jump, last?.strength, last?.endurance)[i]?.toString() ?: "" }) }
    var result by remember { mutableStateOf(last?.let { Fitness.line(it) } ?: "填完 7 项得分后点保存计算。") }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val (a, b, prog, err) = withContext(Dispatchers.IO) {
            val logs = RunLogStore.all(ctx)
            val week = RunLog.thisWeekCount(logs, System.currentTimeMillis())
            val ok = logs.count { it.ok }
            val local = "本机记录：本周成功 $week 次，累计成功 $ok 次（来自本机跑步日志）。"
            val token = Prefs.shandongToken(ctx)
            val sa = Prefs.shandongSatoken(ctx)
            var plat = "闪动校园还没登录，平台次数暂查不到。"
            var p: com.haut.assistant.run.SunRunProgress? = null
            var e = ""
            if (token.isNotBlank() && sa.isNotBlank()) {
                val api = SdApi(token, sa, DeviceId.current(ctx))
                plat = when (val r = api.todayDone()) {
                    is com.haut.assistant.net.NetResult.Ok -> if (r.data.first) "闪动校园：今天已跑完。" else "闪动校园：今天还没跑完。" + r.data.second.ifBlank { "" }
                    is com.haut.assistant.net.NetResult.NeedLogin -> "闪动校园登录已失效，平台次数没查到。"
                    else -> "闪动校园今天的状态这次没拉到：" + r.message("请稍后再试")
                }
                val rule = api.sunRunRule()
                val rec = api.sunRecords(1, 50)
                if (rule is com.haut.assistant.net.NetResult.Ok && rec is com.haut.assistant.net.NetResult.Ok) {
                    val body = rule.data.optJSONObject("data") ?: rule.data
                    val arr = rec.data.optJSONArray("data")
                        ?: rec.data.optJSONObject("data")?.optJSONArray("list")
                        ?: rec.data.optJSONArray("list")
                    p = com.haut.assistant.run.SunRunProgress.parse(body, arr)
                } else {
                    e = "平台次数这次没拉到，稍后再试。"
                }
            }
            listOf(local, plat, p, e)
        }
        runText = a as String
        platformText = b as String
        runProgress = prog as? com.haut.assistant.run.SunRunProgress
        runError = err as String
    }

    GdBackPage(nav = vm.nav, title = "体测中心") { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            GdSection("校园跑次数")
            Text(runText, style = MaterialTheme.typography.bodyMedium)
            if (platformText.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(platformText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            runProgress?.let { p ->
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.Card {
                    ProgressCard(
                        title = "校园跑进度",
                        progressText = p.progressText,
                        detail = if (p.finished) "已达成学校要求" else runDetail(p) + " · 数据来自闪动校园",
                        percent = p.percent
                    )
                }
            }
            if (runError.isNotBlank()) Text(runError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("平台以闪动校园为准；本机记录只统计这台手机上的提交日志，两者不混在一起。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))

            GdSection("体测成绩（手动录入）")
            Text("请按学校体测表把 7 项折算后的得分填成 0-100 的整数。权重：" + Fitness.weights.joinToString("、") { it.first + " " + it.second + "%" } + "。总分 = 各项得分 × 权重之和。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val labels = listOf("BMI 得分", "肺活量得分", "50 米跑得分", "坐位体前屈得分", "立定跳远得分", "引体向上 / 仰卧起坐得分", "1000 米 / 800 米跑得分")
            fields.indices.forEach { i ->
                OutlinedTextField(
                    value = fields[i],
                    onValueChange = { s -> if (s.length <= 3 && s.all { it.isDigit() }) fields = fields.toMutableList().also { it[i] = s } },
                    label = { Text(labels[i]) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    val nums = fields.map { it.trim().toIntOrNull() }
                    if (nums.any { it == null || it !in 0..100 }) {
                        message = "7 项都要填，且每项在 0-100 之间。"
                        result = "还没算总分。"
                    } else {
                        val r = Fitness.Record(System.currentTimeMillis(), nums[0], nums[1], nums[2], nums[3], nums[4], nums[5], nums[6])
                        FitnessStore.save(ctx, r)
                        result = Fitness.line(r)
                        message = "已保存到本机。"
                    }
                }) { Text("保存并计算") }
            }
            if (message.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(10.dp))
            Text(result, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("说明：这里按常见国家学生体质健康标准权重做加权参考，不替学校认定免测、缓测或毕业结论；最终以学校体育部门公布为准。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }
}
