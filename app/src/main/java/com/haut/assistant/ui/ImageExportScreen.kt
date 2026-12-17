package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.data.repo.Mappers
import com.haut.assistant.export.ExportUi
import com.haut.assistant.export.ExtraImages
import com.haut.assistant.export.ExtraWriter
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「生成图片」页：把本机已经有的数据画成一张能发出去的 PNG。
 *
 * ## 为什么单开一页
 *
 * 成绩页 / 学习统计页 / 教务信息页各自的导出按钮出的是**黑字等宽长图**
 * （`DocBuild` + `ExportWriter.writeImage`），那是别人正在用的老出口，一个字都不能动。
 * 这里出的是 [ExtraImages] 画的那套**带表格底色、带柱状图**的图。其中「学习统计图片」
 * 走的是 [ExtraImages.stats] —— 与学习统计页上那颗「导出图片」**同一个画法**
 * （整页：今日进度 + 两条折线 + 图上的口径，所以那张图是折线，不是柱子），
 * 所以必须有新的入口 —— 不然新画的图谁也点不到。
 *
 * ## 三条规矩
 *
 * 1. **数据没到就说没到**：`null` 是「还没从库里读到」，空列表是「本机确实没有」，
 *    两者的话不一样（见 [ExportUi.gradesBlocker] 与下面的分支）。
 * 2. **落盘位置说实话**：文件在 `filesDir/exports`，不在相册 —— [ExportUi.ok] 里
 *    写的就是绝对路径，这里不许再改写成「已存到相册」。
 * 3. **出图在 IO 线程**：`Bitmap` 画一张一千多像素宽的长图是重活，主线程会卡住界面。
 */
@Composable
fun ImageExportScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    val label = ExportUi.accountLabel(vm.ui.accountName, vm.ui.studentNo)
    val rule = vm.ui.timeRule
    val week = vm.ui.week

    val gradeFlow = remember(accountId) { vm.repo.grades.observeAll(accountId) }
    val gradeEntities by gradeFlow.collectAsState(initial = null)
    val grades: List<Grade>? = gradeEntities?.map { Mappers.grade(it) }

    val courseFlow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by courseFlow.collectAsState(initial = null)

    // 最近缓存过的那一页教务信息（读一次就够了，导出前用户多半刚在信息页里刷新过）
    var pages by remember { mutableStateOf<List<InfoPage>?>(null) }
    LaunchedEffect(accountId) {
        pages = if (accountId == 0L) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { vm.repo.info.all(accountId) }
        }
    }
    val recent = pages?.maxByOrNull { it.fetchedAt }

    var busy by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    /** 画图 + 分享。`plan` 在 IO 线程里造好，分享面板回主线程叫。 */
    fun run(what: String, baseName: String, plan: () -> ExtraImages.Plan?) {
        val made = plan()
        if (made == null) return
        busy = what
        note = ""
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { ExtraWriter.write(ctx, made, baseName, what) }
            note = when (outcome) {
                is ExtraWriter.Outcome.Fail -> ExportUi.fail(outcome)
                is ExtraWriter.Outcome.Ok -> {
                    val shared = ExtraWriter.share(ctx, outcome.file) == null
                    ExportUi.ok(outcome, shared)
                }
            }
            busy = ""
        }
    }

    GdBackPage(nav = vm.nav, title = "生成图片") { inner ->
        com.haut.assistant.ui.common.PageScrollHost("生成图片") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "这里的图都画在你这台手机上，画完存到应用的导出目录，不经过任何服务器。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                GdSection("能出的图")

                ExportRow(
                    icon = Icons.Filled.Grade,
                    title = "成绩单图片",
                    subtitle = gradesSubtitle(grades),
                    enabled = busy.isBlank() && (grades?.isNotEmpty() == true)
                ) {
                    val list = grades.orEmpty()
                    val stat = GpaStat.compute(list)
                    run("成绩单图片", "成绩单") { ExtraImages.grades(list, stat, label) }
                }

                ExportRow(
                    icon = Icons.Filled.BarChart,
                    title = StatsExportText.WHAT,
                    subtitle = statsSubtitle(courses, grades, rule, week),
                    enabled = busy.isBlank() && courses != null && grades != null &&
                        StatsExportText.blocker(courses.orEmpty(), grades.orEmpty()) == null
                ) {
                    // 与学习统计页上那颗「导出图片」**同一个实现** —— 两处各写一套画法，
                    // 迟早会出现同一份数据在两处画得不一样
                    val phase = StatsExportText.phaseOf(
                        courses = courses.orEmpty(),
                        rule = rule,
                        week = week,
                        cal = Calendar.getInstance()
                    )
                    val s = buildStatSeries(courses.orEmpty(), grades.orEmpty(), rule, week)
                    run(StatsExportText.WHAT, StatsExportText.FILE_BASE) {
                        ExtraImages.stats(phase, StatsPhaseText.progressOf(phase), s)
                    }
                }

                ExportRow(
                    icon = Icons.Filled.Description,
                    title = "教务页图片",
                    subtitle = infoSubtitle(pages, recent),
                    enabled = busy.isBlank() && recent != null &&
                        ExportUi.infoBlocker(recent.paragraphs, emptyList(), recent.rows) == null
                ) {
                    val p = recent ?: return@ExportRow
                    run("教务页图片", "教务页") {
                        ExtraImages.infoPage(
                            title = p.title,
                            path = p.path,
                            accountLabel = label,
                            paragraphs = p.paragraphs,
                            fields = emptyList(),
                            tableHeaders = p.headers,
                            tableRows = p.rows
                        )
                    }
                }

                ExportRow(
                    icon = Icons.Filled.School,
                    title = "教务菜单图片",
                    subtitle = "把教务给你的那份菜单列成一张图，那一页里点右上角就能出",
                    enabled = busy.isBlank()
                ) { vm.nav.push(Route.JwSystem) }

                ExportRow(
                    icon = Icons.Filled.Schedule,
                    title = "课表图片",
                    subtitle = "课表页右上角有导出，图上带节次、教室与教师",
                    enabled = busy.isBlank()
                ) { vm.nav.push(Route.Timetable) }

                if (busy.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "正在画$busy，画完会叫分享面板…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (note.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))
        }
        }
    }
}

/**
 * 学习统计那两条曲线。**与学习统计页用同一套算术**（`StatsChart`），
 * 所以同一份数据在两处的数字必须一样；交给 [ExtraImages.stats] 画成折线。
 *
 * 图上**不带账号标签**（`label` 不往这儿传）：那张图是给外人看的，
 * 姓名与学号只出现在成绩单/教务页那几张上。
 */
private fun buildStatSeries(
    courses: List<Course>,
    grades: List<Grade>,
    rule: TimeEngine.TimeRule,
    week: Int
): List<StatsChart.Series> = listOf(
    StatsChart.classMinutesByDay(courses, rule, week),
    StatsChart.gpaByTerm(grades)
)

// ------------------------------------------------------------------ 副标题（纯逻辑）

/** 成绩那行现在能说什么。「还没读到」与「确实没有」分开说（见 [ExportUi.gradesBlocker]）。 */
internal fun gradesSubtitle(grades: List<Grade>?): String = when {
    grades == null -> "正在读本机缓存的成绩…"
    else -> ExportUi.gradesBlocker(grades) ?: "本机缓存了 ${grades.size} 门课，按学期分成几张表"
}

/** 学习统计那行。课表与成绩缺一样都出不了图，缺哪样就说哪样。 */
internal fun statsSubtitle(
    courses: List<Course>?,
    grades: List<Grade>?,
    rule: TimeEngine.TimeRule,
    week: Int
): String = when {
    courses == null || grades == null -> "正在读本机的课表与成绩…"
    courses.isEmpty() && grades.isEmpty() -> "本机既没有课表也没有成绩，画不出统计"
    StatsChart.isEmptySeries(StatsChart.classMinutesByDay(courses, rule, week)) &&
        StatsChart.isEmptySeries(StatsChart.gpaByTerm(grades)) -> "两条曲线都还没有数据，画不出图"
    else -> "上课时长与绩点各一条曲线，数据来自本机缓存"
}

/** 教务页那行。`null` = 还没读出来；空 = 本机确实没缓存过。 */
internal fun infoSubtitle(pages: List<InfoPage>?, recent: InfoPage?): String = when {
    pages == null -> "正在读本机缓存的教务页面…"
    recent == null -> "本机还没缓存过教务页面，先到教务信息里刷新一次"
    else -> {
        // 两种情况都要点名是哪一页，否则用户不知道自己在导什么
        val name = recent.title.trim().ifBlank { recent.key }
        val blocker = ExportUi.infoBlocker(recent.paragraphs, emptyList(), recent.rows)
        if (blocker == null) "画最近看过的「$name」" else "最近看过的「$name」$blocker"
    }
}

// ------------------------------------------------------------------ 行

@Composable
private fun ExportRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
