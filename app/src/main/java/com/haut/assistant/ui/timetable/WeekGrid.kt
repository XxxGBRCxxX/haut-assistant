package com.haut.assistant.ui.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday

/**
 * WakeUp 风格的周课表网格。
 *
 * ## 这里只画画，不算数
 * 每一格的位置、高度、该不该出现在这一周，全部由 [WeekLayout] 这个纯逻辑类算好，
 * 校历事件该标在列头还是画进格子由 [EventLayer] 算好；本文件只负责把结果摆到屏幕上。
 * 理由写在那两个类的 KDoc 里：课表的 bug 大多是算错而不是画错，算的部分要能单测。
 *
 * ## 一屏七列，只有纵向滚动
 * 周一到周日七列**必须同时看得见**：列宽按屏宽算（[WeekLayout.screenDayWidth]），
 * 左侧节次轴瘦到 [WeekLayout.SCREEN_TIME_AXIS_WIDTH] = 32dp。这一版之前是 78dp 一列
 * 再横向滚动，用户看到的是「周一、周二、周三、周…」，周末永远要滑一下才出来 ——
 * 一张周课表看不见周末，等于没看全。
 *
 * 纵向仍然要滚（第 1~11 节加课间行放不进一屏），行高由 [WeekLayout.rowTops] 按
 * 「这一节到底有没有课」分配，与从前一模一样。
 *
 * ## 没课也要看得见时间（第 1 项）
 * 最左边那条细轴上**每一节都写着节次与起止时刻**，与这一周有没有课**无关**：
 * 有没有课只让那几个节次的数字颜色深一点（`onSurface` 与 `onSurfaceVariant` 的区别）。
 * 空周、某一天没课、某一节没课，这三种情况下课程格子留空、时间轴照常 ——
 * 判据在 [WeekLayout.axisRows] 里（纯逻辑、单测钉着「11 行、每行都带时间」）。
 * 三行字挤进 28dp 的账写在 [AXIS_PERIOD_LINE] 的注释里。
 *
 * ## 窄列上的取舍（有意为之，不是没做完）
 * 一屏七列时一列约 51dp。课块里只写**课名**，「学分 · 学时」那一行在
 * [WeekLayout.COMPACT_DAY_COLUMN_WIDTH] 以下整个不画，课名再降一档字号（下限 9sp）。
 * 理由：51dp 宽两行 12sp 的课名已经占满，再挤一行 9sp 只会被截成「2 学分 3…」这种
 * 看不出是什么的半行；而学分学时是**点开课块**在课程详情页里逐条写着的
 * （那边有整页宽度）。字号不许再小、也不许把课名截成半个字：宁可只写课名，写全它。
 *
 * ## 今天怎么标（第 13 项）
 * 只铺一层浅色底不够 —— 七列并排时七块底色差别很小，用户要眯着眼找。所以今天这一列
 * **描一圈主题色**（列头四边 1.5dp 描边）+ 列头文字加粗 + 列身维持浅色底（[todayTint]）。
 * 描边比「换一个更醒目的底色」好：底色一变，今天这一列与周末那层淡灰就分不清谁是谁，
 * 而且浅色底不会盖住课块本身的颜色。今天认不出来时（[todayColumn] = 0）**一处都不标**。
 *
 * ## 校历事件分两种画法（第 13 项）
 *   · **整天事件**（以天为单位）→ 标在列头上：列头右上角一个小圆点，下面一行小字写事件名，
 *     同一天多条写成「考试周、运动会等 5 项」（总数照实写，不假装只有列出来那几个）。
 *     点这一列列头会把这天的事件原样列出来（[onDayEventClick]）。
 *   · **精确到某天某时间段的事件** → 像课程一样画进格子里，但**长得跟课块不一样**：
 *     直角、次级色描边 + 半透明底、文字用次级色容器上的前景色。课块是实心圆角彩色块，
 *     一眼就能分开「哪节是课、哪件是活动」。两者重叠时活动**画在课块上面** ——
 *     宁可盖住课块，也不能把活动藏起来（用户按课表去参加活动，来晚了才是真出事）。
 *
 * 真实数据里第二条路恒为空：教务这一版的校历字段只有日期，没有当天的起止时刻
 * （判据与理由见 [EventLayer] 的 KDoc）。**不许拿看起来像的时刻凑数**。
 *
 * ## 为什么用 `offset` 摆课块而不是 `Column` 逐行填
 * 一门课可能跨两节、三节甚至四节课（连堂），而每一节的行高取决于**那一节到底有没有课**
 * （见 [WeekLayout.rowTops]）。逐行填空会因为「哪一节属于哪门课」而把逻辑写成一团；
 * 直接给出「这一门的顶在哪、高多少」，剩下的交给 Compose 摆放，代码短且不会错位。
 *
 * ## 为滑动做过的事（每一处都写清理由）
 *   1. **位置与颜色只算一次**：格子顶/高/左/宽在 [WeekLayout.place] 里算，
 *      底色/文字色/字号/副标题在下面的 `blocks` 里算，都挂在 `remember` 上。
 *   2. **横线改成一个 `drawBehind`**：原来是七列各自叠 12 个 Box 当横线（84 个布局节点），
 *      现在每个日列只画一次 —— 节点少了，布局阶段要量的东西就少了，
 *      而画出来的线一模一样（每一节的底边 + 课间行的上下边）。
 *   3. **`key(cell.key)`**：让 Compose 按格子复用节点。切到下一周时大部分格子还在原处，
 *      没有 key 就会把整列节点拆掉重建，滚动位置与点击态也跟着抖。
 *   4. **课间行的高度只由 [WeekLayout.bands] 给**：时间列与七天列都照着同一份带表往下排，
 *      不会出现「界面按 12dp 画、行高按 13dp 算」这种越往下越错位的情况。
 *
 * @param cells 已经按周过滤好的格子（用 [WeekLayout.cells] 得到）
 * @param rule 全局时间规则，用来显示每一节的起止时刻、以及算课间
 * @param week 当前周次，只影响左上角那格的文字；`<= 0` 表示不按周过滤
 * @param todayColumn 今天在第几列（1..7）；**认不出时传 0**，此时不高亮任何一天、
 *   也不自动滚动 —— 默认成周一会让用户以为今天是周一
 * @param dark 深色主题。配色由 [CourseColors] 决定，这里只做传递
 * @param onCellClick 点一个课块
 * @param eventMarks 校历**整天**事件：列号（1..7）→ 那天的名字。由 [EventLayer.marks] 算好；
 *   关掉「显示校历事件」时传空表，这里据此**一个像素都不画**（连表头都不加高）
 * @param onDayEventClick 点某一天的校历角标；为 null（或那天没事件）时表头不可点 ——
 *   留一个点下去没反应的区域是在骗人
 * @param eventBlocks 校历**时段**事件：由 [EventLayer.timedBlocks] 算好，空表就什么都不画
 * @param showBreaks 是否把课间行画进表里（用户开关，见 `Prefs.showBreaks`）。
 *   关掉时表格更紧凑，课程时间一秒都不变
 */
@Composable
fun WeekGrid(
    cells: List<WeekLayout.Cell>,
    rule: TimeEngine.TimeRule,
    week: Int,
    todayColumn: Int,
    dark: Boolean,
    onCellClick: (WeekLayout.Cell) -> Unit,
    /** 已星标的课程 id；课程块右上角画实心星。 */
    starredIds: Set<Long> = emptySet(),
    /** 点课程块上的星标；为 null 就不画星（导出图等调用点保持原样）。 */
    onStarToggle: ((Course) -> Unit)? = null,
    eventMarks: Map<Int, EventLayer.DayMark> = emptyMap(),
    onDayEventClick: ((Int) -> Unit)? = null,
    eventBlocks: List<EventLayer.Block> = emptyList(),
    /** 用户自己加的日程块，点击后打开编辑 */
    scheduleBlocks: List<EventLayer.Block> = emptyList(),
    onScheduleClick: ((EventLayer.Block) -> Unit)? = null,
    showBreaks: Boolean = true,
    /**
     * 这一周七天的日期（`11/4` 这种，周一到周日）。给了就画在星期下面；
     * 空表时只画星期 —— 老调用点（导出图等）不用改。
     */
    dayDates: List<String> = emptyList(),
    modifier: Modifier = Modifier
) {
    val maxPeriod = WeekLayout.MAX_PERIOD
    // 行高按「这一周所有课占到的节次」统一决定：同一天里早上有课、下午没课，
    // 不能让下午那几节在别的天变矮 —— 七列的行必须对齐，否则整张表看起来是斜的。
    val busy = remember(cells) { WeekLayout.withCourse(cells) }
    // 课间行只在开关打开时才插：关掉时 gaps 是空表，行高与课间功能加进来之前一模一样。
    val gaps = remember(rule, showBreaks) {
        if (showBreaks) BreakPlan.gaps(rule, maxPeriod) else emptyList()
    }
    val bands = remember(busy, gaps) { WeekLayout.bands(busy, maxPeriod, gaps) }
    // 每一节的顶部（以及整表高度）只算这一次：课块的顶、课间行的高度、自动定位的落点
    // 都读同一份，免得每次重组都把累积加法重跑一遍。
    val rowTops = remember(busy, gaps) {
        WeekLayout.rowTops(busy, maxPeriod, WeekLayout.breakHeights(gaps))
    }
    val tops = rowTops.first
    val slotTexts = remember(rule) { TimeEngine.buildSlots(maxPeriod, rule) }
    // 左侧那条细轴要写的东西（第几节 + 起 + 止），**每一节都有一行**：
    // 有课没课只影响颜色深浅，不影响写不写时间（判据在 [WeekLayout.axisRows]，有单测钉着）。
    val axis = remember(slotTexts, busy, maxPeriod) {
        WeekLayout.axisRows(slotTexts, busy, maxPeriod)
    }
    val axisByPeriod = remember(axis) { axis.associateBy { it.period } }
    // 同一天里时间重叠的课要并排（否则后画的把先画的盖住，用户只看到一门课）。
    val shares = remember(cells) { WeekLayout.shares(cells) }
    val vScroll = rememberScrollState()
    val density = LocalDensity.current.density

    val scheme = MaterialTheme.colorScheme
    val line = scheme.outlineVariant.copy(alpha = 0.34f)
    val todayTint = scheme.primary.copy(alpha = 0.12f)
    val weekTint = scheme.surface.copy(alpha = 0.46f)
    val breakTint = scheme.surfaceVariant.copy(alpha = 0.26f)
    // 校历小圆点与列头角标文字同色，两处说的是同一件事
    val dotColor = scheme.tertiary
    // 时段事件（活动）的配色：与课块刻意不同 —— 直角、次级色描边、半透明底
    val eventFill = scheme.tertiaryContainer.copy(alpha = 0.88f)
    val eventLine = scheme.tertiary
    val eventFg = scheme.onTertiaryContainer
    val scheduleFill = scheme.secondaryContainer.copy(alpha = 0.94f)
    val scheduleLine = scheme.secondary
    val scheduleFg = scheme.onSecondaryContainer

    // 列宽按**实际能给到的宽度**算，不是按屏幕常量：这一层可能被放进带内边距的容器里，
    // 拿屏宽去算会多出几 dp，第 7 列就被挤出可视区。
    BoxWithConstraints(modifier) {
        val axisWidth = WeekLayout.SCREEN_TIME_AXIS_WIDTH
        val dayWidth = WeekLayout.screenDayWidth(maxWidth.value, axisWidth)
        val compact = WeekLayout.isCompactDayColumn(dayWidth)
        // 表头文字（星期几 / 今天 / 校历角标）也只算一次：它每重组一次就要查一次星期表、
        // 拼一次事件名，而重组在切周次与开关课间时都会发生。
        val heads = remember(todayColumn, eventMarks, compact) {
            headsOf(todayColumn, eventMarks, compact, dayDates)
        }
        // 这一周只要有一天挂着事件，表头就统一加高一点：只给有事件的那一列加高，
        // 七列的表头就不一样高了（看着像表格歪了）。
        val hasEvents = heads.any { it.badge.isNotEmpty() }
        val headerHeight = (WeekLayout.HEADER_HEIGHT + if (hasEvents) 16 else 0).dp
        val totalHeight = rowTops.second.dp

        val placed = remember(cells, tops, shares, dayWidth) {
            WeekLayout.place(cells, tops, shares, maxPeriod, dayWidth = dayWidth)
        }
        // 夜里自动换暗色块（2026-12-02）：每分钟对一次钟点，跨 18:00 / 6:00 时自己刷新，
        // 不用等用户切页。只读一个 hour，开销可忽略。
        var nightNow by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(CourseColors.isNight(java.time.LocalTime.now().hour)) }
        val pageVisible = com.haut.assistant.ui.LocalPageVisible.current
        androidx.compose.runtime.LaunchedEffect(pageVisible) {
            while (true) {
                kotlinx.coroutines.delay(60_000)
                // Tab 常驻后课表在后台也在组合里：不可见就别每分钟醒一次
                if (!pageVisible) continue
                val n = CourseColors.isNight(java.time.LocalTime.now().hour)
                if (n != nightNow) nightNow = n
            }
        }
        val blocks = remember(placed, shares, dark, compact, nightNow) {
            blocksOf(placed, shares, dark, compact, nightNow)
        }
        val blocksByDay = remember(blocks) {
            (1..7).map { d -> d to blocks.filter { it.placed.cell.day == d } }
        }
        val eventsByDay = remember(eventBlocks) {
            (1..7).map { d -> d to eventBlocks.filter { it.day == d } }
        }
        val schedulesByDay = remember(scheduleBlocks) {
            (1..7).map { d -> d to scheduleBlocks.filter { it.day == d } }
        }

        // 打开课表（含换周次、开关「显示课间」、转屏）之后重新定位到今天。
        // 用 scrollTo 而不是 animateScrollTo：进页面时慢慢滑过去，用户会以为自己手滑了。
        // 依赖里带上 maxValue 是因为首帧还没有尺寸（0），量完之后要再定位一次。
        //
        // 这里**只滚纵向**：七列现在一屏全在，横向没有可滚的东西了（这正是第 10 项要的结果）。
        LaunchedEffect(todayColumn, cells, showBreaks, vScroll.maxValue) {
            if (todayColumn !in 1..7) return@LaunchedEffect
            val y = WeekLayout.focusY(tops, cells, todayColumn)
            vScroll.scrollTo((y * density).toInt().coerceIn(0, vScroll.maxValue))
        }

        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(vScroll)
        ) {
            Row(Modifier.fillMaxWidth()) {
                // ------------------------------------------------------ 最左边那条细轴：第几节 + 起止时刻
                Column(Modifier.width(axisWidth.dp)) {
                    Box(
                        Modifier.height(headerHeight).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = WeekLayout.axisLabel(week),
                            fontSize = 9.sp,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    // 细轴与七天列都照着同一份 bands 排：课间行插在哪、多高，两边的答案必须一样。
                    for (b in bands) {
                        if (b.isBreak) {
                            Box(
                                Modifier
                                    .height(b.height.dp)
                                    .fillMaxWidth()
                                    .background(breakTint)
                                    .padding(horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                // 拆行这件事收在 BreakPlan.Gap.lines 里（纯逻辑、有单测），界面只负责画。
                                // 每行一个 Text：一行 Text 里塞 "\n" 在 28dp 的行高里会被截掉后半行。
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    for (line in b.gap?.lines.orEmpty()) {
                                        Text(
                                            text = line,
                                            fontSize = 7.5.sp,
                                            lineHeight = 8.5.sp,
                                            maxLines = 1,
                                            textAlign = TextAlign.Center,
                                            overflow = TextOverflow.Clip,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            // 第几节 + 起始 + 结束，**有没有课都写全**（判据在 [WeekLayout.axisRows]）。
                            // 空周、某一天没课、某一节没课，用户最需要的恰恰是「几点到几点」；
                            // 从前这里把结束时刻锁在「这一节有课」上，没课的节次就只剩一个开始时刻。
                            // 三行的行距显式收紧到合计 28dp（= [WeekLayout.IDLE_ROW_HEIGHT]），
                            // 否则第三行会压到下一节去。取舍的账写在 [AXIS_PERIOD_LINE] 的注释里。
                            val row = axisByPeriod[b.period]
                            Box(
                                Modifier.height(b.height.dp).fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    for ((i, text) in row?.lines.orEmpty().withIndex()) {
                                        Text(
                                            text = text,
                                            fontSize = if (i == 0) 10.sp else 8.sp,
                                            lineHeight = if (i == 0) AXIS_PERIOD_LINE else AXIS_TIME_LINE,
                                            fontWeight = if (i == 0) FontWeight.Medium else FontWeight.Normal,
                                            color = if (i == 0 && b.period in busy) {
                                                scheme.onSurface
                                            } else {
                                                scheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ------------------------------------------------------ 七天
                for (head in heads) {
                    val day = head.day
                    val dayBlocks: List<Block> = blocksByDay.getOrElse(day - 1) { 0 to emptyList() }.second
                    val dayEvents: List<EventLayer.Block> =
                        eventsByDay.getOrElse(day - 1) { 0 to emptyList() }.second
                    val daySchedules: List<EventLayer.Block> =
                        schedulesByDay.getOrElse(day - 1) { 0 to emptyList() }.second
                    Column(Modifier.width(dayWidth.dp)) {
                        Box(
                            Modifier
                                .height(headerHeight)
                                .fillMaxWidth()
                                .background(
                                    when {
                                        head.isToday -> scheme.primaryContainer
                                        head.isWeekend -> weekTint
                                        else -> Color.Transparent
                                    }
                                )
                                // 只有这天真有事件、并且宿主给了回调时才可点
                                .then(
                                    if (head.badge.isNotEmpty() && onDayEventClick != null) {
                                        Modifier.clickable { onDayEventClick(day) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .drawBehind {
                                    // 右上角一个小圆点：一眼看出这天有校历事件。**没有事件时什么都不画**
                                    // （不画灰点、也不留空位），画在 drawBehind 里就不多占表头的宽度。
                                    if (head.badge.isNotEmpty()) {
                                        val r = 2.5.dp.toPx()
                                        drawCircle(
                                            color = dotColor,
                                            radius = r,
                                            center = Offset(size.width - r - 2.dp.toPx(), r + 2.dp.toPx())
                                        )
                                    }
                                    // 今天这一列描一圈主题色：七列并排时，一圈线比多铺一层谈底色显眼得多，
                                    // 而且不必跟周末那层淡灰抢「谁更特别」。
                                    if (head.isToday) {
                                        val w = 1.5.dp.toPx()
                                        drawRect(scheme.primary, Offset.Zero, Size(size.width, w))
                                        drawRect(scheme.primary, Offset(0f, size.height - w), Size(size.width, w))
                                        drawRect(scheme.primary, Offset.Zero, Size(w, size.height))
                                        drawRect(scheme.primary, Offset(size.width - w, 0f), Size(w, size.height))
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = head.label,
                                    fontSize = if (compact) 11.sp else 12.sp,
                                    fontWeight = if (head.isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (head.isToday) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                                if (head.date.isNotEmpty()) {
                                    Text(
                                        text = head.date,
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp,
                                        maxLines = 1,
                                        color = if (head.isToday) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                                    )
                                }
                                if (head.badge.isNotEmpty()) {
                                    Text(
                                        text = head.badge,
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        color = if (head.isToday) scheme.onPrimaryContainer else scheme.tertiary
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .height(totalHeight)
                                .fillMaxWidth()
                                .background(if (head.isToday) todayTint else Color.Transparent)
                                // 横线与课间行的底色都在这一处画：七列各自只留一个绘制节点，
                                // 而不是每列再叠 12 个 Box。课块是它的子节点，天然盖在线上。
                                .drawBehind {
                                    val w = size.width
                                    val lw = 1.dp.toPx()
                                    for (b in bands) {
                                        val top = b.top.dp.toPx()
                                        val h = b.height.dp.toPx()
                                        if (b.isBreak) {
                                            drawRect(
                                                color = breakTint,
                                                topLeft = Offset(0f, top),
                                                size = Size(w, h)
                                            )
                                        }
                                        val y = top + h
                                        drawLine(line, Offset(0f, y), Offset(w, y), lw)
                                    }
                                }
                        ) {
                            for (item in dayBlocks) {
                                val c = item.placed.cell
                                key(c.key) {
                                    Box(
                                        Modifier
                                            .offset(x = item.placed.left.dp, y = item.placed.top.dp)
                                            .width(item.placed.width.dp)
                                            .height(item.placed.height.dp)
                                            // 块与块之间留 1dp 缝（2026-12-02 用户反馈「太挤」）：
                                            // 相邻两门课以前是贴着的，看上去像一大块。
                                            .padding(horizontal = 1.5.dp, vertical = 2.dp)
                                            .shadow(4.dp, RoundedCornerShape(12.dp), clip = false)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(item.bg)
                                            .border(0.8.dp, item.fg.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                                            .clickable { onCellClick(c) }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Box(Modifier.fillMaxSize()) {
                                            Column(Modifier.fillMaxWidth().padding(end = if (onStarToggle != null) 11.dp else 0.dp)) {
                                                Text(
                                                    text = c.course.name,
                                                    color = item.fg,
                                                    fontSize = item.titleSp.sp,
                                                    lineHeight = (item.titleSp + 1.5f).sp,
                                                    fontWeight = CourseColors.titleWeight(),
                                                    // 尽量把“高等数学B（一）”“无机及分析化学”这类课名完整显示出来。
                                                    maxLines = if (item.placed.width < 62f) 3 else 4,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                // 有教室就优先把教室写在卡片里；窄列上截断也比完全不显示有用。
                                                if (item.sub.isNotEmpty()) {
                                                    Text(
                                                        text = item.sub,
                                                        color = item.fg.copy(alpha = 0.9f),
                                                        fontSize = item.subSp.sp,
                                                        maxLines = if (item.placed.width < 62f) 1 else 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            if (onStarToggle != null) {
                                                val starred = c.course.id in starredIds
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(15.dp)
                                                        .clickable { onStarToggle(c.course) },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = if (starred) Icons.Filled.Star else Icons.Filled.StarBorder,
                                                        contentDescription = if (starred) "取消星标" else "星标这门课",
                                                        tint = if (starred) Color(0xFFFFD54F) else item.fg.copy(alpha = 0.78f),
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // 校历活动画在课块**上面**：重合时宁可盖住课块，也不能把活动藏起来。
                            // 样式与课块刻意不同 —— 直角、次级色描边、半透明底，不是实心圆角彩色块。
                            for (b in dayEvents) {
                                val a = b.startPeriod.coerceIn(1, maxPeriod)
                                val z = b.endPeriod.coerceIn(a, maxPeriod)
                                val top = tops[a] + 1f
                                val h = tops[z + 1] - 1f - top
                                if (h <= 0f) continue
                                key(b.key) {
                                    Box(
                                        Modifier
                                            .offset(x = 2.dp, y = top.dp)
                                            .width((dayWidth - 4f).coerceAtLeast(1f).dp)
                                            .height(h.dp)
                                            .background(eventFill)
                                            .drawBehind {
                                                val w = 1.dp.toPx()
                                                drawRect(eventLine, Offset.Zero, Size(size.width, w))
                                                drawRect(eventLine, Offset(0f, size.height - w), Size(size.width, w))
                                                drawRect(eventLine, Offset.Zero, Size(w, size.height))
                                                drawRect(eventLine, Offset(size.width - w, 0f), Size(w, size.height))
                                            }
                                            .then(
                                                if (onDayEventClick != null) {
                                                    Modifier.clickable { onDayEventClick(day) }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = b.name,
                                            color = eventFg,
                                            fontSize = 9.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            // 用户日程：用次级色实线块区分校历事件，点击进入编辑
                            for (b in daySchedules) {
                                val a = b.startPeriod.coerceIn(1, maxPeriod)
                                val z = b.endPeriod.coerceIn(a, maxPeriod)
                                val top = tops[a] + 1f
                                val h = tops[z + 1] - 1f - top
                                if (h <= 0f) continue
                                key(b.key) {
                                    Box(
                                        Modifier
                                            .offset(x = 2.dp, y = top.dp)
                                            .width((dayWidth - 4f).coerceAtLeast(1f).dp)
                                            .height(h.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(scheduleFill)
                                            .drawBehind {
                                                val w = 1.dp.toPx()
                                                drawRect(scheduleLine, Offset.Zero, Size(size.width, w))
                                                drawRect(scheduleLine, Offset(0f, size.height - w), Size(size.width, w))
                                                drawRect(scheduleLine, Offset.Zero, Size(w, size.height))
                                                drawRect(scheduleLine, Offset(size.width - w, 0f), Size(w, size.height))
                                            }
                                            .then(
                                                if (onScheduleClick != null) {
                                                    Modifier.clickable { onScheduleClick(b) }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = b.name,
                                            color = scheduleFg,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                // 最右边留一点空白，免得最后一列紧贴屏幕边、看着像被切掉
                Box(Modifier.width(WeekLayout.TRAILING_GAP_WIDTH.dp))
            }
        }
    }
}

/**
 * 节次轴上「第几节」那一行的行距。**与下面两行加起来正好 28dp**
 * （[WeekLayout.IDLE_ROW_HEIGHT]）：没课的节次也要写全「节次 + 起 + 止」三行，
 * 行距按默认值（约 1.2 倍字号）就是 35dp 上下，第三行会压到下一节去。
 *
 * 这是**有意的取舍**：宁可把三行挤紧，也不把结束时刻丢掉 ——
 * 用户就是来看「几点到几点」的（第 1 项）。系统字号放到很大时这三行仍然偏挤，
 * 出现的是「三行挨得紧」而不是「时间不见」。
 */
private val AXIS_PERIOD_LINE = 10.sp

/** 节次轴上开始 / 结束那两行的行距（合计 18dp，见 [AXIS_PERIOD_LINE]）。 */
private val AXIS_TIME_LINE = 9.sp

/**
 * 一块课「画的时候要用到的一切」：位置来自 [WeekLayout.place]，
 * 底色/文字色/字号/副标题在这里一次算好，Composition 里不再重复计算。
 */
private data class Block(
    val placed: WeekLayout.Placed,
    val bg: Color,
    val fg: Color,
    val titleSp: Float,
    val subSp: Float,
    val sub: String
)

/**
 * 把算好的位置配上颜色与字号。纯查表，没有 Compose 状态。
 *
 * @param compact 窄列（一屏七列）时为 true：课名降一档（下限 9sp）、副标题整行不画。
 *   两样都是**有意的取舍**，理由写在 [WeekGrid] 的 KDoc 上。
 */
private fun blocksOf(
    placed: List<WeekLayout.Placed>,
    shares: Map<String, WeekLayout.Share>,
    dark: Boolean,
    compact: Boolean,
    night: Boolean = CourseColors.isNight(java.time.LocalTime.now().hour)
): List<Block> = placed.map { p ->
    val c = p.cell
    val bg = CourseColors.base(c.course.name, c.course.colorOverride, dark, night)
    val share = shares[c.key]
    val titleSp = CourseColors.titleSizeSp(c.course.name)
        .let { if (compact) (it - 1f).coerceAtLeast(10f) else it }
    val subSp = CourseColors.subSizeSp(c.course.name)
    Block(
        placed = p,
        bg = bg,
        fg = CourseColors.on(bg),
        // 并排（半宽）时课名与副标题都再降一档：不降的话课名会被截成半行，
        // 降一档至少写全前几个字。
        titleSp = if (share != null) CourseColors.shareSizeSp(titleSp) else titleSp,
        subSp = if (share != null) CourseColors.shareSizeSp(subSp) else subSp,
        sub = run {
            val room = c.section.room.trim()
            val credits = CourseBlockText.subtitle(c.course.credit, c.course.sections)
            when {
                room.isNotEmpty() && credits.isNotEmpty() -> room + " · " + credits
                room.isNotEmpty() -> room
                else -> credits
            }
        }
    )
}

/** 列头那一行要写什么。 */
private data class DayHead(
    val day: Int,
    val label: String,
    val badge: String,
    val isToday: Boolean,
    val isWeekend: Boolean,
    /** 这一天的日期，形如 `11/4`；没给周一就是空串。 */
    val date: String = ""
)

private fun headsOf(
    todayColumn: Int,
    marks: Map<Int, EventLayer.DayMark>,
    compact: Boolean,
    dayDates: List<String> = emptyList()
): List<DayHead> {
    val max = if (compact) EventLayer.BADGE_MAX_NARROW else EventLayer.BADGE_MAX
    return (1..7).map { d ->
        val weekday = Weekday.of(d)
        val isToday = todayColumn in 1..7 && d == todayColumn
        val isWeekend = weekday != null && weekday in Weekday.WEEKEND
        DayHead(
            day = d,
            label = WeekLayout.dayLabel(weekday?.short ?: "$d", isToday, isWeekend),
            // 日期画在星期下面：11/4、11/5…（周一是 weekMonday，往后推 d-1 天）
            date = dayDates.getOrNull(d - 1).orEmpty(),
            badge = marks[d]?.badge(max).orEmpty(),
            isToday = isToday,
            isWeekend = isWeekend
        )
    }
}

/**
 * 今天在第几列（1 = 周一 … 7 = 周日）。
 *
 * `Calendar.DAY_OF_WEEK` 是 **1 = 周日 … 7 = 周六**，跟本工程的 1 = 周一不一样，
 * 差一格就会「今天的课高亮到昨天那一列」，所以这个换算单独写一个函数并单测。
 */
fun todayColumn(now: java.util.Calendar = java.util.Calendar.getInstance()): Int {
    val d = now.get(java.util.Calendar.DAY_OF_WEEK)
    return if (d == java.util.Calendar.SUNDAY) 7 else d - 1
}

/**
 * 「这一页要标哪一列是今天」的最终答案：**只有正看着本周**才回 1..7，
 * 翻到别的周、看全部周次（`shownWeek = 0`）、或者周次本身算不出来（`nowWeek <= 0`）
 * 一律回 **0 = 一处都不标**（[WeekGrid] 的约定）。
 *
 * 不能直接拿 [todayColumn]：那是「日历上的今天」，不是「这一页显示的那一天」——
 * 翻到第 20 周还把星期三写成「今三」，等于指着别的日期说那就是今天。
 */
fun todayColumnForWeek(
    nowWeek: Int,
    shownWeek: Int,
    now: java.util.Calendar = java.util.Calendar.getInstance(),
): Int = if (nowWeek > 0 && nowWeek == shownWeek) todayColumn(now) else 0

