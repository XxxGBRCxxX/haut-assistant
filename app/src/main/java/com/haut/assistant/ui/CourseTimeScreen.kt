package com.haut.assistant.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.launch

/**
 * 单门课的上课时间覆盖。
 *
 * ## 为什么这一页要有
 * 全局规则只能描述「大多数课」：某门课提前半小时开始、某门课一次连上三节、
 * 某门课在两个教学楼之间只隔十分钟 —— 这些都得单独说。
 *
 * ## 口径：留空 = 用全局
 * 五项全是可选的，空着的输入框把全局值写在占位提示里，用户一眼能看到
 * 「留空会用什么」。五项都空 = 这门课没有单独设置，与按「清空覆盖」是同一种状态
 * （[TimeEngine.CourseOverride.empty]），所以这里**不放开关** ——
 * 开关与「有没有填」会打架（开关开着但五项全空算不算覆盖？）。
 *
 * ## 认不出的输入
 * 标红 + 写清「认不出什么、清空就能用全局」，并且**挡住保存**。
 * 这门课与全局页不同：这里每一项都能清空，所以没有「我正改到一半」的借口，
 * 让一个算不出来的值进库比不让保存更糟。
 */
@Composable
fun CourseTimeScreen(vm: RootViewModel, r: Route.CourseTime) {
    val nav = vm.nav
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(false) }
    var course by remember { mutableStateOf<Course?>(null) }
    var startText by remember { mutableStateOf("") }
    var endText by remember { mutableStateOf("") }
    var durationText by remember { mutableStateOf("") }
    var breakInText by remember { mutableStateOf("") }
    var breakBetweenText by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    // 读这门课。读不到就是课已经不在了（被删、或者换了账号），如实说，不画空表单。
    LaunchedEffect(r.courseId, vm.ui.accountId) {
        val c = vm.repo.timetable.course(vm.ui.accountId, r.courseId)
        course = c
        if (c != null) {
            startText = c.override.startTime.orEmpty()
            endText = c.override.endTime.orEmpty()
            durationText = c.override.durationMinutes?.toString().orEmpty()
            breakInText = c.override.breakInCourse?.toString().orEmpty()
            breakBetweenText = c.override.breakBetweenCourses?.toString().orEmpty()
        }
        loaded = true
    }

    val rule = vm.ui.timeRule
    val override = TimeForm.overrideOf(startText, endText, durationText, breakInText, breakBetweenText)
    val problems = TimeForm.overrideIssues(startText, endText, durationText, breakInText, breakBetweenText)

    GdBackPage(
        nav = nav,
        title = "这门课的时间",
        actions = {
            TextButton(
                enabled = loaded && course != null && problems.isEmpty() && !saving,
                onClick = {
                    saving = true
                    saveError = null
                    scope.launch {
                        val ok = vm.repo.timetable.setOverride(r.courseId, override)
                        saving = false
                        if (ok) {
                            nav.back()
                        } else {
                            saveError = "这门课已经不在了，改动没有保存。"
                        }
                    }
                }
            ) { Text("保存") }
        }
    ) { inner ->
        val c = course
    if (!loaded) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(inner)
        ) { GdLoading("正在读这门课") }
        return@GdBackPage
    }
    if (c == null) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(inner)
        ) { GdError("这门课已经不在了") }
        return@GdBackPage
    }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            GdField("课程", c.name)
            Text(
                "默认情况下这门课用全局的上课时间规则。下面每一项都可以单独给这门课设：" +
                    "留空就用全局的值，填了就只对这门课生效，别的课一点不受影响。",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(6.dp))
            GdField("全局规则", TimeForm.summary(rule))

            if (problems.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "下面这几项算不出时间，改好或者清空之后才能保存",
                            style = MaterialTheme.typography.titleSmall
                        )
                        for (p in problems) {
                            Text(
                                "· " + p,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }

            if (saveError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(
                        saveError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // ------------------------------------------------------------ 五项覆盖

            GdSection("只对这门课生效")

            val globalStart = globalStartText(c, rule)
            val globalEnd = globalEndText(c, rule)
            OverrideTimeField(
                label = "开始时间",
                value = startText,
                onValueChange = { startText = it },
                global = globalStart,
                hint = "这门课第一节的上课时刻。留空就按全局规则从节次推算。"
            )
            OverrideTimeField(
                label = "结束时间",
                value = endText,
                onValueChange = { endText = it },
                global = globalEnd,
                hint = "这门课最后一节的下课时刻。留空按「最后一节的开始 + 单节时长」算。"
            )
            OverrideNumberField(
                label = "单节时长（分钟）",
                value = durationText,
                onValueChange = { durationText = it },
                global = rule.durationMinutes.toString(),
                min = TimeForm.DURATION_MIN,
                max = TimeForm.DURATION_MAX,
                hint = "这门课一节课上多久，只影响它自己。"
            )
            OverrideNumberField(
                label = "连堂课间休息（分钟）",
                value = breakInText,
                onValueChange = { breakInText = it },
                global = rule.breakInCourse.toString(),
                min = TimeForm.BREAK_IN_MIN,
                max = TimeForm.BREAK_IN_MAX,
                hint = "这门课自己连着的两节之间歇多久。"
            )
            OverrideNumberField(
                label = "不同课程之间休息（分钟）",
                value = breakBetweenText,
                onValueChange = { breakBetweenText = it },
                global = rule.breakBetweenCourses.toString(),
                min = TimeForm.BREAK_BETWEEN_MIN,
                max = TimeForm.BREAK_BETWEEN_MAX,
                hint = "这门课上完、接着上下一门课之间歇多久。"
            )

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    startText = ""
                    endText = ""
                    durationText = ""
                    breakInText = ""
                    breakBetweenText = ""
                    saveError = null
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("清空覆盖、回到全局") }
            Text(
                "点一下只是把这五项清空，还要点右上角的保存才会生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )

            // ------------------------------------------------------------ 预览

            GdSection("这门课会排在这里")
            val previewRows = previewOf(c, override, rule)
            if (previewRows.isEmpty()) {
                Text(
                    "这门课在课表里还没有分段（没有节次），所以现在画不出具体时刻。" +
                        "上面的设置可以先保存，等课表里有时间了就会生效。",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                for (row in previewRows) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            weekdayLabel(row.first) + "　第 " + row.second.startPeriod + " - " +
                                row.second.endPeriod + " 节",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1.2f)
                        )
                        Text(
                            row.second.start + " - " + row.second.end,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    "这里只算这门课自己的分段：同一天别的课没有算进来，所以某一段的开始时刻" +
                        "可能与最终课表差一点。带上其他课再看一遍，请到课表页。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // ------------------------------------------------------------ 全局入口

            Spacer(Modifier.height(24.dp))
            OutlinedButton(
                onClick = { nav.push(Route.TimeRulePage) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("去改全局上课时间") }
            Spacer(Modifier.height(24.dp))
    }
}
}

/** 这门课最早那一个分段的「全局开始时刻」，用作开始时间输入框的占位提示 */
private fun globalStartText(course: Course, rule: TimeEngine.TimeRule): String {
    val first = course.sections.filter { it.valid }.minByOrNull { it.startPeriod } ?: return ""
    return TimeEngine.toText(TimeEngine.naturalStart(first.startPeriod, rule))
}

/** 这门课最晚那一个分段的「全局结束时刻」 */
private fun globalEndText(course: Course, rule: TimeEngine.TimeRule): String {
    val last = course.sections.filter { it.valid }.maxByOrNull { it.endPeriod } ?: return ""
    return TimeEngine.toText(TimeEngine.naturalStart(last.endPeriod, rule) + rule.durationMinutes)
}

/** 周几的中文说法；认不出的天数如实说是第几天，不猜成周一 */
private fun weekdayLabel(day: Int): String = Weekday.of(day)?.label ?: ("第 " + day + " 天")

/**
 * 这门课每一个分段会占的时刻。
 *
 * ## 为什么用 [TimeEngine.slotRange] 而不是 [TimeEngine.buildDay]
 * `buildDay` 的第一门课一律起于**本半天段的基准时间**（它按「整天从这门课开始」理解），
 * 于是单独拿它算一门第 3-4 节的课会得到 08:30，而全局页的预览写着第 3 节是 10:10 ——
 * 同一个 App 两页对不上。`slotRange` 的 KDoc 就是为这种场合写的：
 * 「在没有任何上下文（不知道前面有没有别的课）时，按公式给出一门课的节次时间」，
 * 而这一页确实只知道这一门课。所以每个分段各算一次，并采纳它的 startTime/endTime 覆盖。
 *
 * 代价是**同一天别的课没有算进来**（`buildDay` 的顺延规则看不到），
 * 所以界面上那段说明必须逐字保留，不能让用户以为这就是最终课表。
 */
private fun previewOf(
    course: Course,
    override: TimeEngine.CourseOverride,
    rule: TimeEngine.TimeRule
): List<Pair<Int, TimeEngine.Slot>> {
    val out = ArrayList<Pair<Int, TimeEngine.Slot>>()
    val sorted = course.sections
        .filter { it.valid }
        .sortedWith(compareBy({ it.day }, { it.startPeriod }))
    for (s in sorted) {
        val ct = TimeEngine.CourseTime(
            key = s.day.toString() + "-" + s.startPeriod.toString(),
            name = course.name,
            startPeriod = s.startPeriod,
            endPeriod = s.endPeriod,
            override = override
        )
        out.add(s.day to TimeEngine.slotRange(ct, rule))
    }
    return out
}

/** 只给这门课用的 HH:mm 输入框；空着不算错，占位提示写清留空会用全局的哪个值 */
@Composable
private fun OverrideTimeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    global: String,
    hint: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(if (global.isBlank()) "留空 = 用全局" else "留空 = 全局 " + global) },
        singleLine = true,
        isError = TimeForm.badTime(value),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    )
    if (TimeForm.badTime(value)) {
        Text(
            TimeForm.timeProblem(label, value).orEmpty() +
                "。清空这一项就会用全局值。",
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

/** 只给这门课用的数字输入框；空着不算错（用全局值） */
@Composable
private fun OverrideNumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    global: String,
    min: Int,
    max: Int,
    hint: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("留空 = 全局 " + global) },
        singleLine = true,
        isError = TimeForm.badNumber(value, min, max),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    )
    val problem = TimeForm.overrideNumberIssue(label, value, min, max)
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
