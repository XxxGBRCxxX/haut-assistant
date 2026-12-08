package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.widget.TimetableWidget
import com.haut.assistant.ui.common.GdSection

/**
 * 全局上课时间设置。
 *
 * ## 这一页解决什么问题
 * 教务只给节次（第 3-4 节），不给时刻。不同教学楼、不同季节的作息并不一样，
 * 所以必须让用户能改基准时间、单节时长与两种课间休息。
 *
 * ## 为什么预览表必须实时重算
 * 这一页真正有用的地方不是六个输入框，而是「改完立刻看到第 3 节是 09:20」这件事。
 * 只让用户填数字、不给结果，用户就只能保存 → 回课表 → 发现不对 → 再回来改。
 * 所以 [TimeEngine.buildSlots] 的结果跟着表单每一帧重算。
 *
 * ## 认不出的输入怎么办
 * 原样留着、把输入框标红、在顶部逐条说清「哪里不对、现在会怎么算」。
 * **绝不悄悄换成默认值** —— 换掉之后用户看到的摘要与他的输入对不上，
 * 那种错最难查。规则不合法时仍然允许保存（用户可能正改到一半）。
 */
@Composable
fun TimeRuleScreen(vm: RootViewModel) {
    val nav = vm.nav
    val ctx = LocalContext.current

    // 初值只在进这一页时取一次：保存后 vm.ui.timeRule 会变，但那时页面已经退栈了
    val initial = remember { vm.ui.timeRule }

    var morning by remember { mutableStateOf(initial.baseMorning) }
    var afternoon by remember { mutableStateOf(initial.baseAfternoon) }
    var evening by remember { mutableStateOf(initial.baseEvening) }
    var duration by remember { mutableStateOf(initial.durationMinutes.toString()) }
    var breakIn by remember { mutableStateOf(initial.breakInCourse.toString()) }
    var breakBetween by remember { mutableStateOf(initial.breakBetweenCourses.toString()) }
    var tailGap by remember { mutableStateOf(initial.eveningTailGap.toString()) }

    /**
     * 第 [TimeForm.MAX_PERIOD] 节往后的绝对时间这一页画不出来，但也**不该因为用户
     * 改了个单节时长就被抹掉** —— 所以原样带着，保存时一并写回去。
     */
    var beyondForm by remember {
        mutableStateOf(initial.fixedSlots.filterKeys { it > TimeForm.MAX_PERIOD })
    }

    /** 节次号 -> 输入框里的原文。空串表示这一节用基准时间推算。 */
    val slotTexts = remember {
        mutableStateMapOf<Int, String>().apply {
            for (p in 1..TimeForm.MAX_PERIOD) put(p, initial.fixedSlots[p].orEmpty())
        }
    }

    var expanded by remember { mutableStateOf(initial.fixedSlots.isNotEmpty()) }
    var askReset by remember { mutableStateOf(false) }

    val slotMap = LinkedHashMap<Int, String>()
    slotMap.putAll(beyondForm)
    for (p in 1..TimeForm.MAX_PERIOD) {
        val t = slotTexts[p]
        if (!t.isNullOrBlank()) slotMap[p] = t
    }

    val rule = TimeForm.ruleOf(
        morning, afternoon, evening, duration, breakIn, breakBetween, tailGap, slotMap
    )
    val problems = TimeForm.issues(
        morning, afternoon, evening, duration, breakIn, breakBetween, tailGap
    )
    // 兜底：万一还有 sane 判 false、而 issues 没覆盖到的组合，也要说出来而不是照算
    val warnings = if (!rule.sane && problems.isEmpty()) {
        problems + "这套规则算不出正确的时间，请检查上面的输入"
    } else {
        problems
    }
    val preview = TimeEngine.buildSlots(TimeForm.MAX_PERIOD, rule)

    val doReset: () -> Unit = {
        val d = Prefs.DEFAULT_TIME_RULE
        morning = d.baseMorning
        afternoon = d.baseAfternoon
        evening = d.baseEvening
        duration = d.durationMinutes.toString()
        breakIn = d.breakInCourse.toString()
        breakBetween = d.breakBetweenCourses.toString()
        tailGap = d.eveningTailGap.toString()
        for (p in 1..TimeForm.MAX_PERIOD) slotTexts[p] = ""
        beyondForm = emptyMap<Int, String>()
    }

    GdBackPage(
        nav = nav,
        title = "上课时间",
        actions = {
            TextButton(onClick = {
                vm.setTimeRule(rule)
                // 时间规则一改，课表格与小组件上的起止时刻都要重算 ——
                // 桌面小组件自己每 15 分钟醒一次，但用户多半希望它是立刻对的。
                TimetableWidget.refreshQuietly(ctx)
                nav.back()
            }) { Text("保存") }
        }
    ) { inner ->
        com.haut.assistant.ui.common.PageScrollHost("上课时间") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    "默认就是河南工业大学本科的作息：一学期一共 11 节，每节 45 分钟。" +
                        "上午 08:30 开始（第 1-2 节之间歇 5 分钟，第 2-3 节之间是 20 分钟大课间，" +
                        "第 3-4 节之间再歇 5 分钟），第 4 节 12:00 下课；" +
                        "下午 14:30 开始，第 8 节 18:00 下课；晚上 19:30 开始，" +
                        "第 10 节 20:20，第 11 节 21:20（22:05 放学）。" +
                        "下面每一项都能改，改完看最下面的预览。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                GdInfoCard {
                    GdField("现在这套", TimeForm.summary(rule))
                }

                if (warnings.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("这套规则现在算不出正确的时间", style = MaterialTheme.typography.titleSmall)
                            for (w in warnings) {
                                Text(
                                    "· " + w,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            Text(
                                "仍然可以保存：你可能正改到一半。",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ 三个基准时间

                GdSection("基准时间")
                TimeTextField(
                    label = "上午基准时间",
                    value = morning,
                    onValueChange = { morning = it },
                    hint = "第 1 到第 4 节都从这一刻往后推。只认 08:30 或 8:30 这种写法，" +
                        "认不出的会原样留着并标红。"
                )
                TimeTextField(
                    label = "下午基准时间",
                    value = afternoon,
                    onValueChange = { afternoon = it },
                    hint = "第 5 到第 8 节的起点。第 5 节 14:30 起算下来第 8 节正好 18:00 下课。"
                )
                TimeTextField(
                    label = "晚上基准时间",
                    value = evening,
                    onValueChange = { evening = it },
                    hint = "第 9 节起（晚课）的起点。"
                )

                // ------------------------------------------------------------ 时长与休息

                GdSection("时长与休息")
                NumberField(
                    label = "单节时长（分钟）",
                    value = duration,
                    onValueChange = { duration = it },
                    min = TimeForm.DURATION_MIN,
                    max = TimeForm.DURATION_MAX,
                    fallback = TimeForm.DEFAULT_DURATION,
                    hint = "一节课上多久。常用 " + TimeForm.DURATION_MIN + " 到 " + TimeForm.DURATION_MAX +
                        " 分钟，默认 " + TimeForm.DEFAULT_DURATION + " 分钟。"
                )
                NumberField(
                    label = "连堂课间休息（分钟）",
                    value = breakIn,
                    onValueChange = { breakIn = it },
                    min = TimeForm.BREAK_IN_MIN,
                    max = TimeForm.BREAK_IN_MAX,
                    fallback = TimeForm.DEFAULT_BREAK_IN,
                    hint = "同一次课内部，两节之间歇多久（例如第 3 节下课到第 4 节上课）。默认 " +
                        TimeForm.DEFAULT_BREAK_IN + " 分钟。"
                )
                NumberField(
                    label = "大课间（分钟）",
                    value = breakBetween,
                    onValueChange = { breakBetween = it },
                    min = TimeForm.BREAK_BETWEEN_MIN,
                    max = TimeForm.BREAK_BETWEEN_MAX,
                    fallback = TimeForm.DEFAULT_BREAK_BETWEEN,
                    hint = "第 2 节下课到第 3 节上课、第 6 节下课到第 7 节上课这两处的间隔。默认 " +
                        TimeForm.DEFAULT_BREAK_BETWEEN + " 分钟。"
                )
                NumberField(
                    label = "第 10 到 11 节之间（分钟）",
                    value = tailGap,
                    onValueChange = { tailGap = it },
                    min = TimeForm.TAIL_MIN,
                    max = TimeForm.TAIL_MAX,
                    fallback = TimeForm.DEFAULT_TAIL_GAP,
                    hint = "第 11 节很少排；默认 " + TimeForm.DEFAULT_TAIL_GAP +
                        " 分钟，第 10 节 20:20 上课，这样第 11 节 21:20 开始、22:05 放学。"
                )

                // ------------------------------------------------------------ 按节次单独指定

                GdSection("按节次单独指定")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "要单独指定第几节？",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (expanded) "收起" else "展开"
                    )
                }
                if (expanded) {
                    Text(
                        "这里填的时间会覆盖上面三个基准时间，而且只对填了的节次生效。" +
                            "留空的节次照旧按基准时间推算。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (p in 1..TimeForm.MAX_PERIOD) {
                        val text = slotTexts[p].orEmpty()
                        OutlinedTextField(
                            value = text,
                            onValueChange = { slotTexts[p] = it },
                            label = { Text("第 " + p + " 节") },
                            placeholder = { Text("留空 = 按基准推算") },
                            singleLine = true,
                            isError = TimeForm.badTime(text),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        )
                        if (TimeForm.badTime(text)) {
                            Text(
                                TimeForm.timeProblem("第 " + p + " 节", text).orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ 预览

                GdSection("预览（改上面任何一项，这里立刻重算）")
                GdInfoCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("节次", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.6f))
                        Text("开始", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("结束", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    for (p in 1..TimeForm.MAX_PERIOD) {
                        val slot = preview[p] ?: continue
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "第 " + p + " 节" + (if (rule.fixedSlots.containsKey(p)) "（单独指定）" else ""),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1.6f)
                            )
                            Text(slot.first, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(slot.second, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
                OutlinedButton(
                    onClick = { askReset = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("恢复默认") }
                Spacer(Modifier.height(24.dp))
        }
        }
    }

    if (askReset) {
        AlertDialog(
            onDismissRequest = { askReset = false },
            title = { Text("恢复默认时间规则？") },
            text = {
                Text(
                    "表单会变回默认值：上午 08:30、下午 14:30、晚上 19:30，单节 45 分钟，" +
                        "连堂课间 5 分钟，大课间 20 分钟，第 10 到 11 节之间 15 分钟，" +
                        "按节次单独指定的时间全部清空。" +
                        "这一步不保存，你还要自己点右上角的保存。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    doReset()
                    askReset = false
                }) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { askReset = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 一个 HH:mm 输入框。认不出就标红，并在下面写清这一项影响什么。
 *
 * 说明文字单独一行而不是用输入框自带的 supportingText：两行以上的说明在那里会被压缩，
 * 而这里的每一句都是「这一项到底管什么」，压缩掉就等于没写。
 */
@Composable
private fun TimeTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("HH:mm") },
        singleLine = true,
        isError = TimeForm.badTime(value),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    )
    if (TimeForm.badTime(value)) {
        Text(
            TimeForm.timeProblem(label, value).orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    Text(
        hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp)
    )
}

/** 一个只收数字的输入框，越界或认不出都标红并说明现在会按什么算 */
@Composable
private fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    min: Int,
    max: Int,
    fallback: Int,
    hint: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = TimeForm.badNumber(value, min, max),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    )
    val problem = TimeForm.numberProblem(label, value, min, max, fallback)
    if (problem != null) {
        Text(
            problem,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    Text(
        hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp)
    )
}
