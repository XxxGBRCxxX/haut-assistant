package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.grab.GrabDecision
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import java.util.Locale

/** 轮询间隔的滑杆上限。再往上拖就不是抢课了（几分钟一次，等于放着不管）。 */
private const val MAX_GRAB_INTERVAL_MS = 30000L

/** 滑杆步进。与 `Prefs.MIN_GRAB_INTERVAL_MS` 同是 500 的整数倍，所以端点正好落在刻度上。 */
private const val INTERVAL_STEP_MS = 500L

/** 建议的最短间隔。低于它要明确警告，见 [RISK_NOTE]。 */
private const val RECOMMENDED_MIN_INTERVAL_MS = 3000L

private const val MAX_GRAB_ATTEMPTS = 1000

/**
 * 轮询间隔的滑杆下限与建议值、以及下面几项的边界，全部取自**唯一真相源**：
 *   - 下限用 `Prefs.MIN_GRAB_INTERVAL_MS`（不再在这页抄一个 1000）；
 *   - 抖动上限/步进/出厂默认、自动接抢的门数边界用 `GrabText` 与 `GrabDecision` 里的常量。
 * 这样做是因为这几项现在**同时出现在抢课主页的建任务对话框与这一页**，
 * 各写一份就一定会有一天两边不一样。
 */

/** 间隔的风险提示。这句话是**必需**的，不是装饰：短间隔的代价落在用户的 IP 上。 */
private const val RISK_NOTE =
    "间隔太短容易被教务判定为异常请求，可能封掉你的 IP；建议 3 秒以上。"

/**
 * 抢课设置：轮询间隔、最大尝试次数，以及「抢课到底是怎么跑的」。
 *
 * ## 这两个值是「默认值」，不是「开关」
 * 它们存在 [Prefs] 里，新建任务时由调用方带进 `GrabRepo.create`。
 * 同一张设置页里必须把这件事说清楚，否则用户改完会以为**正在跑的任务**
 * 也跟着变了 —— 每个任务还各自记着一份当时的间隔与上限（任务列表那一行
 * 显示的就是它自己那一份），这一页改的是下一次新建时用的值。
 *
 * ## 为什么读写偏好放在这里而不是 ViewModel
 * [Prefs] 在这两项上不是 suspend（SharedPreferences 的读走内存、写是 `apply()`），
 * 值也只被这一页和「新建任务」那一处用，没有跨页共享的需要，所以不进 `UiState`。
 * 初值放 `remember`：拖动滑杆时的每一帧都去读盘太浪费，而且中途被别处一写，
 * 手上的值会跳回去。
 */
@Composable
fun GrabRulesScreen(vm: RootViewModel) {
    val ctx = LocalContext.current

    // remember 里读一次偏好。存的值可能超出滑杆范围（被旧版本或别处写过），
    // 这时**不改动它**：滑杆画在端点，文字如实显示真实值，用户不动就不写坏东西。
    val storedInterval = remember { Prefs.grabIntervalMs(ctx) }
    val storedAttempts = remember { Prefs.grabMaxAttempts(ctx) }
    val storedJitter = remember { Prefs.grabJitterMs(ctx) }
    val storedAutoNext = remember { Prefs.grabAutoNext(ctx) }
    val storedRounds = remember { Prefs.grabAutoNextRounds(ctx) }
    var intervalMs by remember { mutableStateOf(storedInterval) }
    var maxAttempts by remember { mutableStateOf(storedAttempts) }
    var jitterMs by remember { mutableStateOf(storedJitter) }
    var autoNext by remember { mutableStateOf(storedAutoNext) }
    var rounds by remember { mutableStateOf(storedRounds) }

    GdBackPage(nav = vm.nav, title = "抢课设置") { pad ->
        com.haut.assistant.ui.common.PageScrollHost("抢课设置") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // ---------------------------------------------------------- 轮询间隔
                GdSection("轮询间隔")
                Text(intervalText(intervalMs), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${intervalMs} 毫秒",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = intervalMs.coerceIn(Prefs.MIN_GRAB_INTERVAL_MS, MAX_GRAB_INTERVAL_MS).toFloat(),
                    onValueChange = { raw ->
                        val ms = snapInterval(raw)
                        if (ms != intervalMs) {
                            intervalMs = ms
                            Prefs.setGrabIntervalMs(ctx, ms)
                        }
                    },
                    valueRange = Prefs.MIN_GRAB_INTERVAL_MS.toFloat()..MAX_GRAB_INTERVAL_MS.toFloat(),
                    steps = ((MAX_GRAB_INTERVAL_MS - Prefs.MIN_GRAB_INTERVAL_MS) / INTERVAL_STEP_MS).toInt() - 1
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "1 秒",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "30 秒",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(RISK_NOTE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                if (intervalMs < RECOMMENDED_MIN_INTERVAL_MS) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "现在的间隔比建议的 3 秒还短。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(4.dp))
                // 「下限 1 秒」的理由必须如实写出来：再快不是更努力，是更容易被教务封 IP。
                Text(GrabText.MIN_INTERVAL_NOTE, style = MaterialTheme.typography.bodyMedium)

                // ---------------------------------------------------------- 最大尝试次数
                GdSection("最大尝试次数")
                Text(attemptsText(maxAttempts), style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = maxAttempts.coerceIn(1, MAX_GRAB_ATTEMPTS).toFloat(),
                    onValueChange = { raw ->
                        val n = snapAttempts(raw)
                        if (n != maxAttempts) {
                            maxAttempts = n
                            Prefs.setGrabMaxAttempts(ctx, n)
                        }
                    },
                    valueRange = 1f..MAX_GRAB_ATTEMPTS.toFloat()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "1 次",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$MAX_GRAB_ATTEMPTS 次",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "到达上限之后，任务会停下来并标记成「失败」——不会无声无息地自己停。" +
                        "它最后一次尝试的结果会留在任务的最近一条消息里。",
                    style = MaterialTheme.typography.bodyMedium
                )

                // ---------------------------------------------------------- 随机延迟（抖动）
                GdSection("随机延迟（抖动）")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GdSwitch(
                        checked = jitterMs > 0L,
                        onCheckedChange = { on ->
                            // 拨到「开」时用上次的值；第一次开就是出厂默认（没记过上次的值，不假装有）。
                            val next = if (on) {
                                if (jitterMs > 0L) jitterMs else GrabText.DEFAULT_JITTER_MS
                            } else {
                                0L
                            }
                            jitterMs = next
                            Prefs.setGrabJitterMs(ctx, next)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(GrabText.jitterText(jitterMs), style = MaterialTheme.typography.titleMedium)
                }
                if (jitterMs > 0L) {
                    Text(
                        text = "$jitterMs 毫秒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = jitterMs.toFloat(),
                        onValueChange = { raw ->
                            val ms = snapJitter(raw)
                            if (ms != jitterMs) {
                                jitterMs = ms
                                Prefs.setGrabJitterMs(ctx, ms)
                            }
                        },
                        valueRange = 0f..GrabText.JITTER_MAX_MS.toFloat(),
                        steps = (GrabText.JITTER_MAX_MS / GrabText.JITTER_STEP_MS).toInt() - 1
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "0 毫秒",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${GrabText.JITTER_MAX_MS} 毫秒",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = everyRoundText(intervalMs, jitterMs),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = GrabText.JITTER_OFF_NOTE,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 这一句是需求里点名要写清的：抖动是「别让自己看起来像机器」，
                // 不是「把间隔调小一点偷偷多试几次」。逐字取自 GrabText.JITTER_WHY。
                Text(GrabText.JITTER_WHY, style = MaterialTheme.typography.bodyMedium)

                // ---------------------------------------------------------- 自动接着抢下一门
                GdSection("没抢到就自动接着抢下一门")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GdSwitch(
                        checked = autoNext,
                        onCheckedChange = { on ->
                            autoNext = on
                            Prefs.setGrabAutoNext(ctx, on)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (autoNext) "开着" else "关着",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (autoNext) {
                        "这一门判定为没抢到之后，会按待选列表的顺序自动把下一门接着排上，" +
                            "最多再抢 $rounds 门。"
                    } else {
                        "关着：这一门没抢到就停在这里，不会自己换课。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                Text("最多再抢几门", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "$rounds 门",
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(
                    value = rounds.toFloat(),
                    onValueChange = { raw ->
                        val n = snapRounds(raw)
                        if (n != rounds) {
                            rounds = n
                            Prefs.setGrabAutoNextRounds(ctx, n)
                        }
                    },
                    valueRange = GrabDecision.QUEUE_MIN_MORE.toFloat()..GrabDecision.QUEUE_MAX_MORE.toFloat(),
                    steps = GrabDecision.QUEUE_MAX_MORE - GrabDecision.QUEUE_MIN_MORE - 1
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "${GrabDecision.QUEUE_MIN_MORE} 门",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${GrabDecision.QUEUE_MAX_MORE} 门",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "一门判定为没抢到之后才轮到下一门。判定用的是教务给的回复原文：" +
                        "「不在选课时间」这类说法会被当成窗口关了，任务停下、不再往后接；" +
                        "「人数已满」这类说法会继续试。本机不自己发明成功条件。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "队列里的每一门在「抢课任务」页各占一行，谁在抢、谁在排队、谁没抢到都看得到。" +
                        "如果某一门先抢到了，后面还在排的直接收尾、不再去打扰教务。",
                    style = MaterialTheme.typography.bodyMedium
                )

                // ---------------------------------------------------------- 这两项用在哪
                GdSection("这些值用在哪")
                Text(
                    text = "它们是新建抢课任务时的默认值。每个任务还会把自己当时的间隔与上限各记一份，" +
                        "任务列表里那一行的「已试 N 次 / 上限 M 次」读的就是它自己那一份。",
                    style = MaterialTheme.typography.bodyMedium
                )

                // ---------------------------------------------------------- 它是怎么跑的
                GdSection("抢课是怎么工作的")
                Text(
                    text = "本机会按上面的间隔，反复执行同一套流水线：展开教学班详情 → 前置校验 → 提交选课。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "每次提交要用的动态参数都必须当场重新获取，取不到这一次就作废 —— 这些参数没法缓存，也不能提前算好。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "能不能选上，取决于教务服务端的冲突校验和课程人数的实时变化。" +
                        "本机看不到别人的选课动作，也预判不了冲突，只能把服务端返回的原文显示出来。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "抢课期间要保持网络通畅。会话过期时任务会停下来并提示需要重新登录，" +
                        "不会拿空密码一直试 —— 那只会把账号试到锁定。",
                    style = MaterialTheme.typography.bodyMedium
                )

                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { vm.nav.push(Route.GrabTasks) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("去任务列表") }
                Spacer(Modifier.height(24.dp))
        }
        }
    }
}

/**
 * 把滑杆的浮点值吸附到 500 毫秒的刻度上。
 *
 * 为什么要吸附：`Prefs` 里存的是毫秒整数，滑杆给的是连续浮点，
 * 直接 `toLong()` 会存下 2874 这种用户没打算设过、也没法复现的值。
 */
private fun snapInterval(raw: Float): Long {
    val snapped = ((raw.toLong() + INTERVAL_STEP_MS / 2) / INTERVAL_STEP_MS) * INTERVAL_STEP_MS
    return snapped.coerceIn(Prefs.MIN_GRAB_INTERVAL_MS, MAX_GRAB_INTERVAL_MS)
}

/** 尝试次数吸附到整数；上限 1000 已经够宽，再细分没有意义。 */
private fun snapAttempts(raw: Float): Int = raw.toInt().coerceIn(1, MAX_GRAB_ATTEMPTS)

/** 「每 3 秒试一次」；不是整秒时保留一位小数，说清楚不是 4 秒。 */
private fun intervalText(ms: Long): String =
    if (ms % 1000L == 0L) {
        "每 ${ms / 1000} 秒试一次"
    } else {
        "每 ${String.format(Locale.US, "%.1f", ms / 1000.0)} 秒试一次"
    }

/** 上限 0 在实体里的含义是「不限」，如实说出来而不是显示「上限 0 次」。 */
private fun attemptsText(n: Int): String =
    if (n <= 0) "不限次数" else "最多试 $n 次"

/**
 * 抖动吸附到 [GrabText.JITTER_STEP_MS] 的刻度上，并夹在 0 到 [GrabText.JITTER_MAX_MS] 之间。
 *
 * 滑杆给的是连续浮点、偏好里存的是毫秒整数，不吸附就会存下 2874 这种
 * 用户没打算设过、也没法复现的值。
 */
private fun snapJitter(raw: Float): Long {
    val snapped = ((raw.toLong() + GrabText.JITTER_STEP_MS / 2) / GrabText.JITTER_STEP_MS) *
        GrabText.JITTER_STEP_MS
    return snapped.coerceIn(0L, GrabText.JITTER_MAX_MS)
}

/**
 * 自动接抢的门数吸附成整数并夹进引擎认的区间。
 *
 * 边界取自 [GrabDecision.QUEUE_MIN_MORE] / [GrabDecision.QUEUE_MAX_MORE]，
 * 不在这页再抄一份：偏好那边（`Prefs.setGrabAutoNextRounds`）也是同一个区间，
 * 三处各写一份的话总有一天会不一样。
 */
private fun snapRounds(raw: Float): Int =
    raw.toInt().coerceIn(GrabDecision.QUEUE_MIN_MORE, GrabDecision.QUEUE_MAX_MORE)

/** 把毫秒说成人看的秒；整秒不带小数，免得把「3 秒」说成「3.0 秒」。 */
private fun waitText(ms: Long): String =
    if (ms % 1000L == 0L) {
        "${ms / 1000} 秒"
    } else {
        String.format(Locale.US, "%.1f", ms / 1000.0) + " 秒"
    }

/**
 * 抖动开着时，这一节要说清的是**范围**而不是某一次的等待值 ——
 * 实际值每一轮都不一样，界面上给一个确切数字就是在骗人。
 * 所以这里只说「落在 A 到 B 之间」，并点明下一轮会重新抽。
 */
private fun everyRoundText(intervalMs: Long, jitterMs: Long): String {
    val low = intervalMs.coerceAtLeast(Prefs.MIN_GRAB_INTERVAL_MS)
    val jitter = jitterMs.coerceIn(0L, GrabText.JITTER_MAX_MS)
    val high = low + jitter
    return "每一轮实际等待都落在 " + waitText(low) + " 到 " + waitText(high) + " 之间：" +
        "间隔 " + waitText(low) + " ＋ 随机 " + jitter + " 毫秒以内的抖动。" +
        "下一轮会重新抽一次，不会一直用同一个数。"
}
