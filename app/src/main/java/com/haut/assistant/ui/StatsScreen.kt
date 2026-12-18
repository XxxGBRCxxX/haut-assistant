package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.export.ExportUi
import com.haut.assistant.export.ExtraImages
import com.haut.assistant.export.ExtraWriter
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdLineChart
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 学习统计：近 7 天的上课时长 + 各学期的绩点变化。
 *
 * 从个人主页的快捷入口进来（二级页，带返回箭头）。
 *
 * ## 数据来源都是本机
 * 课表取 [com.haut.assistant.data.repo.TimetableRepo.observeCourses]，
 * 成绩取 [com.haut.assistant.data.repo.GradeRepo.observeGrades]，两个 Flow 一起等 ——
 * 只等一个就画，会出现「课表出来了、成绩还在读」时数字闪一下变样。
 *
 * ## 口径上的两处不一致，界面上要说清
 * 1. 这张图里的上课时长是**按日历天**算的（今天往回数 7 天）；
 *    课表页与个人主页里的「本周」是**按你设的教学周**过滤的。两者不是同一回事，
 *    所以文案里写明了，免得用户拿两个数对不上来质疑。
 * 2. 时间全部来自[你设置的上课时间][com.haut.assistant.core.time.TimeEngine]，
 *    教务只给节次编号、没有真实钟点；调休与临时停课看不出来。
 *
 * 这两条在 [StatsChart] 的 `note` 里会原样显示，不是只写在这段注释里。
 *
 * ## 这一页最上面还有一张「今日进度」卡
 * 它回答「现在到底在不在上课」：三种阶段（上课 / 等待上课 / 无课）由 [StatsPhaseText]
 * 从**本机课表 + 你设的上课时间 + 此刻**算出来 —— 没有写死任何时间表。
 * 没课表、不知道今天星期几、上课时间规则读不通时，卡片会明写「算不出来」和缺的是哪一样，
 * **不会硬说一句「今天无课」**。进度条的口径写在 [StatsPhaseText] 的类注释里
 * （今天第一节的开始 → 今天最后一节的结束，为什么会这么画那里也写了）。
 *
 * ## 「导出图片」导的是什么
 * 页面上有什么就画什么：今日进度卡上的每一行、两条曲线（**图上也是折线**，与页面一致）、
 * 以及图上的口径。落盘与分享沿用 `ExtraWriter` 那一套（本机 `filesDir/exports`），
 * 分享面板没起来时界面会说「文件已经存到本机：<真实路径>」，**不会说存到相册**。
 * 图上**没有姓名、学号与身份证号**，每句话都在 [StatsExportText] 里定死（有 JVM 单测钉着）——
 * 与「生成图片」页里那张成绩单不是一回事，那张是带账号标签的。
 */
@Composable
fun StatsScreen(vm: RootViewModel) {
    GdBackPage(vm.nav, title = "数据中心") { padding ->
    val accountId = vm.ui.accountId
    if (accountId == 0L) {
        Box(Modifier.fillMaxSize().padding(padding)) {
            GdEmpty(
                title = "还没有登录",
                hint = "登录之后才有课表与成绩可统计",
                action = {
                    Button(onClick = { vm.nav.push(Route.UnifiedLogin) }) { Text("去登录") }
                }
            )
        }
        return@GdBackPage
    }

    // 转成可空再收：collectAsState 的初值必须跟流元素同型，
    // 直接 initial = emptyList() 就分不清「还在读」和「本机真的没有课」。
    val coursesFlow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by coursesFlow.collectAsState(initial = null)
    val gradesFlow = remember(accountId) {
        vm.repo.grades.observeGrades(accountId).map { it as List<Grade>? }
    }
    val grades by gradesFlow.collectAsState(initial = null)

    val loadedCourses = courses
    val loadedGrades = grades
    if (loadedCourses == null || loadedGrades == null) {
        Box(Modifier.fillMaxSize().padding(padding)) {
            GdLoading("正在读本机课表与成绩")
        }
        return@GdBackPage
    }

    val classSeries = StatsChart.classMinutesByDay(
        courses = loadedCourses,
        rule = vm.ui.timeRule,
        week = vm.ui.week
    )
    val gpaSeries = StatsChart.gpaByTerm(loadedGrades)

    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // 本机真的什么都没有时不画图：一张什么都不画的图与「导出失败」用户分不清
    val blocked = StatsExportText.blocker(loadedCourses, loadedGrades)

    fun exportStats() {
        // 时刻在这一刻取一次，之后不再重算 —— 否则图上的「现在几点」会与页面差出一段
        val phase = StatsExportText.phaseOf(
            courses = loadedCourses,
            rule = vm.ui.timeRule,
            week = vm.ui.week,
            cal = Calendar.getInstance()
        )
        val progress = StatsPhaseText.progressOf(phase)
        val plan = ExtraImages.stats(
            phase = phase,
            progress = progress,
            series = listOf(classSeries, gpaSeries)
        )
        busy = true
        note = ""
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                ExtraWriter.write(ctx, plan, StatsExportText.FILE_BASE, StatsExportText.WHAT)
            }
            note = when (outcome) {
                is ExtraWriter.Outcome.Ok -> ExportUi.ok(
                    outcome,
                    ExtraWriter.share(ctx, outcome.file) == null
                )

                is ExtraWriter.Outcome.Fail -> ExportUi.fail(outcome)
            }
            busy = false
        }
    }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            GdSection("数据中心", divider = false)
            TrendSection(accountId)
            Spacer(Modifier.height(18.dp))
            GdSection("这学期", divider = false)
            TodayPhaseCard(vm, loadedCourses)
            Spacer(Modifier.height(12.dp))
            // **学期进度**（2026-11-30 用户要求）：今天是本学期第几天、一共多少天、
            // 已过多少、还剩多少。开学日期不知道时如实说，不拿 20 周硬编一个数。
            TermClockCard(vm, accountId)
            Spacer(Modifier.height(18.dp))

            Text(
                text = "下面这些数都是拿本机存着的课表和成绩算的，不上传、也不经过任何服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "上课时长按日历天算（今天往回数 7 天）；课表页和个人主页里的「本周」" +
                    "是按你设的教学周过滤的，两者不是同一回事。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))

            if (StatsChart.isEmptySeries(classSeries) && StatsChart.isEmptySeries(gpaSeries)) {
                // 「本机没数据」与「有数据但按现在的周次/日期算不出来」是两件事：
                // 前者要用户去教务拉一次，后者去拉也没用（曾经把后者也说成「本机既没有课表也没有成绩」，
                // 那时课表里明明躺着 12 门课 —— 所以说真话要说对是哪一种）。
                val noData = blocked != null
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (noData) "本机既没有课表也没有成绩" else "这几天没有可算的课",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (noData) {
                                "先去课表页从教务拉一次课表（或者手动加一门课）；" +
                                    "成绩要等教务那边真的出了成绩才会有。"
                            } else {
                                "本机存着 ${loadedCourses.size} 门课，但今天往回数 7 天里一节都没算出来：" +
                                    "课表页停在某一周时这里也只算那一周（翻回本周再看看），" +
                                    "成绩那边也还没有能算出绩点的课。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        if (noData) Button(onClick = { vm.nav.switchTab(Route.Timetable) }) { Text("去课表页") }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            GdSection("曲线")
            GdLineChart(classSeries)
            Spacer(Modifier.height(28.dp))
            GdLineChart(gpaSeries)
            Spacer(Modifier.height(20.dp))

            GdSection("导出")
            Text(
                text = "可以把这一页导出成一张 PNG 图片：今日进度、上面两条曲线和图上的口径都画进去，" +
                    "上面没有姓名、学号与身份证号，可以直接发给别人。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { exportStats() }, enabled = !busy && blocked == null) {
                Text("导出图片")
            }
            if (blocked != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = blocked,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (busy) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "正在画这张图，画完会叫分享面板。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (note.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
                Spacer(Modifier.height(24.dp))
    }
    }
}

/**
 * **学期进度卡**（2026-11-30 用户要求）。
 *
 * 显示「今天是本学期的第 N 天 · 共 M 天」+ 一条进度条 + 「已过 X%、还剩 Y 天」。
 *
 * ## 两条不糊弄
 * 1. **开学日期不知道就直说**，不拿「20 周」硬编一个第几天 —— 编出来的数
 *    会和校历对不上，比不给更糟；
 * 2. 用的是**校历给的学期最后一天**（拉过校历才有），没有就按 20 周估算，
 *    并且在字里写明「按 20 周估算」，不让人误以为是教务的原话。
 */
@Composable
private fun TermClockCard(vm: RootViewModel, accountId: Long) {
    val ctx = LocalContext.current
    val semester = vm.ui.semester
    val termStart = remember(accountId) { Prefs.termClockStartOf(ctx, accountId) }
    val termEnd = remember(accountId) { Prefs.termEndOf(ctx, accountId) }
    val clock = remember(termStart, termEnd) {
        com.haut.assistant.xueshi.XsTerm.dayClock(termStart, termEnd)
    }
    val exact = remember(termStart, termEnd) {
        com.haut.assistant.xueshi.XsTerm.isExact(termStart, termEnd)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("学期进度", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            if (clock == null) {
                Text(
                    "还不知道这一学期哪天开学，算不出第几天。" +
                        "去课表页设一下学期起始，或者到校历页拉一次校历。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.nav.switchTab(Route.Timetable) }) { Text("去课表页") }
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("第 ${clock.dayIndex} 天", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "  / 共 ${clock.totalDays} 天",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { clock.progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "已过 ${clock.percent}%，还剩 ${clock.remainingDays} 天",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!exact) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "学期最后一天是教务那栏还没拉过时按 20 周估的；到校历页拉一次就准了。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * 「今日进度」卡片。
 *
 * 三件事：现在处于哪个阶段（上课 / 等待上课 / 无课）、今天这段课程时间轴走到哪了、
 * 今天的课一段一段列出来。判定与文案全在 [StatsPhaseText]（纯逻辑，有单测），
 * 这里只负责画。
 *
 * ## 为什么要一颗「刷新」
 * 现在几点、上没上课是**打开这一页那一刻**算的。Compose 不会自己过一分钟重算一次，
 * 用户挂在这一页上等上课时，卡片会一直停在旧时刻 —— 与其显示一个不知道多久以前的判断，
 * 不如给一颗刷新键，让他点一下重新看。**不假装它会自动跳**。
 */
@Composable
private fun TodayPhaseCard(vm: RootViewModel, courses: List<Course>) {
    var tick by remember { mutableStateOf(0) }
    val week = vm.ui.week
    val rule = vm.ui.timeRule
    val phase = remember(courses, week, rule, tick) {
        val cal = Calendar.getInstance()
        StatsPhaseText.decide(
            courses = courses,
            rule = rule,
            week = week,
            dayOfWeek = StatsPhaseText.dayOfWeekOf(cal),
            nowMinutes = StatsPhaseText.minutesOfDay(cal)
        )
    }
    val progress = remember(phase) { StatsPhaseText.progressOf(phase) }

    val stageColor = when (phase.stage) {
        StatsPhaseText.STAGE_IN_CLASS -> MaterialTheme.colorScheme.primary
        StatsPhaseText.STAGE_WAITING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = StatsPhaseText.stageLabel(phase),
                    style = MaterialTheme.typography.labelLarge,
                    color = stageColor
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${phase.dayLabel} ${phase.nowText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { tick++ }) { Text("刷新") }
            }

            Spacer(Modifier.height(4.dp))
            Text(text = phase.headline, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            if (phase.missing) {
                // 缺的是哪一样、为什么不敢下结论，都写出来；不许只说一句「无课」糊过去
                Text(
                    text = phase.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = phase.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            if (progress.hasAxis) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.fraction)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        text = progress.axisStartText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = progress.axisEndText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = progress.caption,
                    style = MaterialTheme.typography.labelLarge,
                    color = stageColor
                )
            } else {
                // 没有轴就不画那根条：一根没有任何标注的空条比不画更让人误会
                Text(
                    text = progress.caption,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = progress.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (phase.spans.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "今天这段轴上的课：",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (span in phase.spans) {
                    Text(
                        text = "${span.periodLabel} ${span.timeLabel} ${span.name}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}
