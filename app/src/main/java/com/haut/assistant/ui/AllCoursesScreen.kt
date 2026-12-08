package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.flow.map

/** 这一页的标题（需求文档第四节第 3 条）。 */
private const val TITLE = "全部课程"

/** 空态里那句「下一步能做什么」，只说一条真能走通的路。 */
private const val EMPTY_HINT = "先去课表页刷新一次"

/** 没匹配到关键词时的提示抬头。 */
private const val NO_MATCH = "没有匹配的课程"

/** 折叠状态下那行提示，点整张卡就展开。 */
private const val TAP_TO_OPEN = "点一下看上课时间"

/** 这一页开头那句话：这一页是什么、和课表页怎么分工。 */
private const val PAGE_INTRO =
    "这一页列出整个学期有哪些课，不按当前周次过滤。课表页回答的是这一周上什么，" +
        "这一页回答的是这学期有哪些课、每门在哪儿什么时候上。"

/** 理论课那一块的抬头。 */
private const val THEORY_TITLE = "理论课"

/** 特殊课那一块的抬头。 */
private const val SPECIAL_TITLE = "特殊课"

/** 两块的归类依据。 */
private const val BASIS_LABEL = "归类依据"

/** 点开某门课详情的那颗按钮。 */
private const val OPEN_DETAIL = "看课程详情"

/** 一行最多画几段排课，点进详情页再看全（避免一张卡占满一屏）。 */
private const val MAX_ROWS_PER_CARD = 3

/**
 * 「全部课程」：本学期所有课程一屏列完，不按当前周次过滤。
 *
 * ## 与课表页的关系
 * 课表页回答的是「这一周上什么」，这一页回答的是「这学期有哪些课」。
 * 所以这里故意不看 `vm.ui.week`：一门只在第 9 周上的课，在第 3 周打开这一页
 * 也必须看得见，否则用户会以为教务把课弄丢了。
 * 需求文档第四节第 4 条要求「理论课 / 特殊课的清单放在单独一页、不占主页面」，
 * 主页面（课表）上只剩格子，清单整份落在这一页。
 *
 * ## 学期口径
 * 用的是个人主页那一个 `profileSameSemester`，不再写第二套：
 * 手工加的课没有学年学期，它算当前学期，与课表页的归类一致。
 *
 * ## 数据来源
 * 全部来自本机的 Room（`observeCourses` 的 Flow），这一页不联网。
 * 教务的新课要去课表页刷新，这里只负责把本机已有的课列清楚。
 * 归类依据（单独设过时间 / 节次缺了 / 节次跳着）还要读一次 `course` 与
 * `course_section` 两张表的实体，读法与判据都在 [AllCoursesText.tagsOf] 里，
 * 读不到时按「还不知道」处理 —— 界面照常列课，只是不说它属于哪一块。
 *
 * @param onOpen 点某一行时打开它的详情页；参数是课程 id。默认是
 *   `Route.CourseDetail(courseId)`，与课表格子点进去的是同一个页面。
 */
@Composable
fun AllCoursesScreen(vm: RootViewModel, onOpen: (Long) -> Unit = { it: Long ->
    vm.nav.push(Route.CourseDetail(it))
}) {
    val accountId = vm.ui.accountId
    val semester = vm.ui.semester

    // 跟着数据库的 Flow 走：在别的页面加了课、改了周次，这一页要立刻跟着变。
    // 初值 null 表示「还没读到」，这时显示加载中 —— 不能先闪一句
    // 「这个学期还没有课」，那是把「还没读完」说成了「真的没有」。
    val flow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by flow.collectAsState(initial = null)
    val all = courses ?: emptyList()

    // 归类证据（单独设过时间 / 节次缺了 / 节次跳着）跟课程表一样是 Flow：
    // 在别的页面改了这门课的时间覆盖，这一页的分块立刻跟着变，不会停在旧结论上。
    // 初值给空证据 = 「还不知道」，这时所有课都落在理论课那一块并写明判据 ——
    // 不先猜一个结论出来。
    val tags by remember(accountId) {
        vm.repo.timetable.observeTags(accountId)
    }.collectAsState(initial = AllCoursesText.CourseTags())

    val mine = remember(all, semester) {
        all.filter { profileSameSemester(it.semester, semester) }
    }
    val rows = remember(mine, tags) { AllCoursesText.rowsOf(mine, tags) }
    var query by remember { mutableStateOf("") }
    val shown = remember(rows, query) { AllCoursesText.filter(rows, query) }
    val theory = remember(shown) { AllCoursesText.printRows(shown) }
    val special = remember(shown) { AllCoursesText.specialRows(shown) }
    // 展开状态按 courseId 记：列表重排（课表变了）之后，展开的还是同一门课。
    val open = remember { mutableStateMapOf<Long, Boolean>() }
    val credits = AllCoursesText.creditSum(mine)

    GdBackPage(nav = vm.nav, title = TITLE, actions = {}) { inner ->
            when {
                courses == null -> GdLoading("正在读本机课表")

                mine.isEmpty() -> GdEmpty(
                    title = AllCoursesText.summaryText(rows),
                    hint = EMPTY_HINT
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "head") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = PAGE_INTRO,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = summaryWithCredit(AllCoursesText.summaryText(rows), credits),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                label = { Text("搜索课程、教师、教室") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (shown.isEmpty()) {
                        item(key = "nomatch") {
                            Text(
                                text = NO_MATCH + "：「" + query.trim() + "」换个词试试。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 两块的分法、判据与「认不出来算理论课」都写在 AllCoursesText 里，
                    // 这里只负责画。两块各自抬头，一块空着就不画那一块。
                    if (theory.isNotEmpty()) {
                        item(key = "theory-head") {
                            BlockHead(
                                title = THEORY_TITLE,
                                note = AllCoursesText.THEORY_NOTE,
                                count = theory.size
                            )
                        }
                        items(items = theory, key = { it.courseId }) { row ->
                            CourseCard(
                                row = row,
                                expanded = open[row.courseId] == true,
                                onToggle = { open[row.courseId] = !(open[row.courseId] ?: false) },
                                onOpen = { onOpen(row.courseId) }
                            )
                        }
                    }
                    if (special.isNotEmpty()) {
                        item(key = "special-head") {
                            BlockHead(
                                title = SPECIAL_TITLE,
                                note = AllCoursesText.SPECIAL_NOTE,
                                count = special.size
                            )
                        }
                        items(items = special, key = { it.courseId }) { row ->
                            CourseCard(
                                row = row,
                                expanded = open[row.courseId] == true,
                                onToggle = { open[row.courseId] = !(open[row.courseId] ?: false) },
                                onOpen = { onOpen(row.courseId) }
                            )
                        }
                    }
                    item(key = "basis") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            GdSection(BASIS_LABEL)
                            Text(
                                text = AllCoursesText.SPECIAL_RULE,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
    }
}

/**
 * 一块的抬头：块名、这一块几门课、这块收的是哪些课。
 */
@Composable
private fun BlockHead(title: String, note: String, count: Int) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        GdSection(title + "（" + count + " 门）")
        Text(
            text = note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 顶上那一行：汇总后面按需接一句总学分。总学分为空（一门都没填）时一个字都不加。 */
private fun summaryWithCredit(summary: String, credit: String): String =
    if (credit.isBlank()) summary else summary + " / 共 " + credit + " 学分"

/**
 * 一门课一张卡。点整张卡展开或收起，收起时只留一句「点一下看上课时间」，
 * 展开后逐行显示每一段的上课时间与地点。
 *
 * 展开内容用 [AllCoursesText.detailLines]，没有分段时它给的是
 * 「这门课还没有排课」—— 界面上绝不画一行空白的假时间。
 *
 * [row] 的 [AllCoursesText.Row.specialReason] 非空时要**照着念出来**：
 * 用户只看到课被塞进「特殊课」那一堆、却不知道为什么，会以为应用认错了。
 */
@Composable
private fun CourseCard(
    row: AllCoursesText.Row,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "展开或收起这一门课的排课") { onToggle() }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            val meta = metaText(row)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            if (row.specialReason.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "为什么算特殊课：" + row.specialReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(8.dp))
            if (expanded) {
                Text(
                    text = AllCoursesText.sectionCountText(row),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val lines = AllCoursesText.detailLines(row)
                for (line in lines.take(MAX_ROWS_PER_CARD)) {
                    Text(text = line, style = MaterialTheme.typography.bodyMedium)
                }
                if (lines.size > MAX_ROWS_PER_CARD) {
                    Text(
                        text = "还有 " + (lines.size - MAX_ROWS_PER_CARD) + " 段，点下面的按钮看全。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (row.note.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "备注：" + row.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = TAP_TO_OPEN,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onOpen) { Text(OPEN_DETAIL) }
        }
    }
}

/**
 * 卡片第二行：这一门课最要紧的几样一次写完 —— 老师、地点、节次、周次、学分、
 * 每周学时、几段排课。空的那几项直接不占位置，不写「暂无」。
 *
 * 与 [AllCoursesText.listLine] 是同一个口径（都是「空的不占位置」），
 * 但这里只讲**第一段**的时间地点，段数单独报一个数；用户点「看课程详情」
 * 能看到每一段的时刻。
 */
private fun metaText(row: AllCoursesText.Row): String {
    val parts = ArrayList<String>(6)
    if (row.teacher.isNotBlank()) parts.add(row.teacher)
    val first = row.sections.firstOrNull()
    if (first != null) {
        if (first.room.isNotBlank()) parts.add(first.room)
        val head = listOf(
            AllCoursesText.dayName(first.day),
            AllCoursesText.periodText(first.startPeriod, first.endPeriod)
        ).filter { it.isNotBlank() }.joinToString(" ")
        if (head.isNotBlank()) parts.add(head)
    }
    if (row.weeks.isNotBlank()) parts.add(row.weeks)
    if (row.credit.isNotBlank()) parts.add(row.credit + " 学分")
    if (row.hours.isNotBlank()) parts.add(row.hours)
    parts.add("共 " + row.sections.size + " 段")
    return parts.joinToString(" · ")
}
