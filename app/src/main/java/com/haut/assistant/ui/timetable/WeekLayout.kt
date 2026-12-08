package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection

/**
 * 把「一门门课」变成「一列列格子」的全部算术。**零 Compose 依赖，纯逻辑，可单测。**
 *
 * ## 为什么把算位置单独拎出来
 * 课表是这一版最复杂的一块界面，而它出错的方式**大多不是画错，是算错**：
 * 两门课重叠、第四节课比第三节课矮、节次表少了一行、某一周的课画到别的周去了。
 * 这些错误在 Compose 里极难调试（要去量像素），但作为纯函数却是一行断言的事。
 * 所以布局计算全部在这里，[WeekGrid] 只负责把结果画出来。
 *
 * ## 坐标系统
 *   1. `slot` = 一节课。第 1 节到第 [MAX_PERIOD] 节，**连续编号**，没有「上午/下午」的分界格。
 *   2. 每一节的顶部位置 = 它前面所有节的高度之和（见 [rowTops]）。
 *   3. 一门课占用的高度 = 它覆盖的每一节高度之和 + 中间插进去的那些「课间行」。
 *      **课间行只在用户打开「显示课间」时才插**（关掉时高度 0）—— 时间上的休息已经体现在
 *      [TimeEngine.buildDay] 算出的起止时刻里，界面上再画一段空白只是让它看得见，
 *      所以开关关掉时格子立刻收紧，课程时间一秒都不变。
 *
 * ## 高度从哪来
 * [rowTops] 按**这一节上到底有没有课**来分配高度：[withCourse] 里的节次高、
 * 空节次矮。这是 WakeUp 那类课表的关键观感 —— 早上没课的那些节压扁，
 * 一天的时间轴才塞得进一屏。高度不是时间等比的（时间等比的表格一上午就占满一屏）。
 *
 * ## 屏幕上的宽度是算出来的，导出图的宽度是常量
 * 手机上一屏要放下周一到周日七列，所以七天那一列的宽度由屏宽算出来（[screenDayWidth]），
 * 左侧节次轴另有更窄的 [SCREEN_TIME_AXIS_WIDTH]。导出图是静态长图，宽度不跟着屏幕变，
 * 仍然用 [DAY_COLUMN_WIDTH] 与 [TIME_COLUMN_WIDTH] 这两个常量 —— [place] 的列宽参数
 * 默认值就是 [DAY_COLUMN_WIDTH]，所以不传参数时算出来的位置与从前逐字相同。
 */
object WeekLayout {

    /**
     * 一天最多画到第几节。**就是 [TimeEngine.PERIOD_COUNT]**（河南工业大学本科 11 节），
     * 不是另外编一个数 —— 课表格子能画到第几节、设置页能填到第几节、教务给不给这一节，
     * 必须永远是同一个数，否则「课表上第 12 节没有时间」这类自相矛盾就回来了。
     */
    const val MAX_PERIOD = TimeEngine.PERIOD_COUNT

    /**
     * 有课的那一节的行高（dp）。
     *
     * 96f -> 56f 是「一屏放下第 1~8 节」这笔账里最大的一块：8 行 × 96 光课表就 768dp，
     * 任何手机都得滑。56dp 里还要装得下两行课名（12sp，约 32dp）与一行「学分 · 学时」（9sp，约 12dp），
     * 所以课块自身的内边距也从 5/3dp 收到 4/2dp；再矮就要切课名了（信息不许丢）。
     */
    const val BUSY_ROW_HEIGHT = 56f

    /** 没课的那一节的行高（dp）。故意明显矮：让用户一眼看出「今天几点开始、几点结束」。 */
    const val IDLE_ROW_HEIGHT = 28f

    /** 节次表（最左边那一列）每行的宽度（dp） */
    const val TIME_COLUMN_WIDTH = 52f

    /**
     * 每一天那一列的宽度（dp）。**导出图与不传列宽时的默认值**用这一个：它是常量，
     * 图片宽度才不会跟着屏幕变（[screenDayWidth] 的 KDoc 里写了为什么屏幕上不能用它）。
     */
    const val DAY_COLUMN_WIDTH = 78f

    /** 星期表头的高度（dp） */
    const val HEADER_HEIGHT = 32f

    /**
     * 手机上左侧那条**细轴**的宽度（dp）。
     *
     * 为什么屏幕上是 32dp 而导出图仍然用 [TIME_COLUMN_WIDTH] = 52dp：
     * 一屏要放下 7 列，这一列每宽 1dp 就要从七天那边各拿走 1dp —— 52dp 时七天只剩 47dp
     * （课名一律只剩两个字的宽度）。32dp 里仍然写得下「第几节」（10sp 的数字）与
     * 「08:30 / 10:05」这样的时刻（8sp 的数字是半角，一行约 20dp），信息一个都没删。
     * 导出图是长图、屏幕宽得多的纸，没有让位给 7 列的压力，所以那边保持 52dp 不动。
     */
    const val SCREEN_TIME_AXIS_WIDTH = 32f

    /** 七列右边留的一点空白（dp），免得最后一列紧贴屏幕边、看着像被切掉。 */
    const val TRAILING_GAP_WIDTH = 2f

    /** 量不出屏宽（首帧、约束无限）时先按这个宽度摆一列，量完马上重算。 */
    const val FALLBACK_DAY_COLUMN_WIDTH = 48f

    /**
     * 比这个宽度还窄的日子列就算「窄列」：课块只写课名，
     * 把「学分 · 学时」那一行挪进点开后的课程详情（有整页宽度的地方）。
     * 理由见 [WeekGrid] 的 KDoc —— 一屏七列时约 51dp，两行课名已经占满，
     * 再挤一行 9sp 的字只会被截成看不出是什么的半行。
     */
    const val COMPACT_DAY_COLUMN_WIDTH = 64f

    /**
     * 屏幕上**每一天那一列**该有多宽（dp）：刚好把 7 天塞进一屏，一列都不用横向滑。
     *
     * 不设下限也不设上限（略宽的手机上列就宽一点，课名更好认）：
     * 一旦往回收，七列加起来就超出屏宽，第 7 列会被裁在屏幕外 —— 那正是这一批要解决的毛病。
     * 屏宽量不出来（`<= 轴宽`、NaN、无穷）时回 [FALLBACK_DAY_COLUMN_WIDTH] 先画着，
     * 量完重算。
     *
     * @param viewportDp 表格能用的宽度（dp），一般就是屏宽
     * @param axisWidth 左侧细轴的宽度，默认 [SCREEN_TIME_AXIS_WIDTH]
     * @param trailing 最右边留白，默认 [TRAILING_GAP_WIDTH]
     */
    fun screenDayWidth(
        viewportDp: Float,
        axisWidth: Float = SCREEN_TIME_AXIS_WIDTH,
        trailing: Float = TRAILING_GAP_WIDTH
    ): Float {
        val usable = viewportDp - axisWidth - trailing
        if (!usable.isFinite() || usable <= 0f) return FALLBACK_DAY_COLUMN_WIDTH
        val day = usable / 7f
        if (!day.isFinite() || day <= 0f) return FALLBACK_DAY_COLUMN_WIDTH
        return day
    }

    /** 这一列窄到课块只能写课名了吗（见 [COMPACT_DAY_COLUMN_WIDTH]）。 */
    fun isCompactDayColumn(dayWidth: Float): Boolean = dayWidth < COMPACT_DAY_COLUMN_WIDTH

    /**
     * 课间行的高度（dp），按 [BreakPlan.Kind] 分三档。
     * 里面只有一行 8sp 的字，所以再高就是浪费；长休息稍微高一点点，让午休/晚饭在表上一眼看出来。
     */
    const val BREAK_SHORT_HEIGHT = 12f
    const val BREAK_LONG_HEIGHT = 13f
    const val BREAK_REST_HEIGHT = 15f

    /** 课间行有多高。界面画、[rowTops] 算高度、单测断言都走这一个出口。 */
    fun breakHeight(kind: BreakPlan.Kind): Float = when (kind) {
        BreakPlan.Kind.SHORT -> BREAK_SHORT_HEIGHT
        BreakPlan.Kind.LONG -> BREAK_LONG_HEIGHT
        BreakPlan.Kind.REST -> BREAK_REST_HEIGHT
    }

    /** [BreakPlan.Gap] 列表 -> 「第几节之后插多高」，喂给 [rowTops]。 */
    fun breakHeights(gaps: List<BreakPlan.Gap>): Map<Int, Float> {
        if (gaps.isEmpty()) return emptyMap()
        val out = HashMap<Int, Float>(gaps.size)
        for (g in gaps) out[g.afterPeriod] = breakHeight(g.kind)
        return out
    }

    /**
     * 一节课在课表上的位置。
     *
     * @param section 原始分段（带上它自己的周次，界面按周过滤时要用）
     * @param course 所属课程
     * @param day 1..7
     * @param startPeriod / endPeriod 已夹到 1..[MAX_PERIOD]
     */
    data class Cell(
        val course: Course,
        val section: CourseSection,
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        /** 课程在这一周里出现的起始时刻，`HH:mm`；算不出时为空串 */
        val startText: String,
        val endText: String
    ) {
        /** 唯一键：同一门课可能有两段落在同一格（数据脏），用它做 Compose 的 key */
        val key: String get() = "${course.id}#$day#$startPeriod-$endPeriod"

        val periodLabel: String get() = if (startPeriod == endPeriod) "第 $startPeriod 节" else "第 $startPeriod-$endPeriod 节"
    }

    /**
     * 某一天里那几个节次有课 —— 决定行高。
     *
     * @param cells 已经按周过滤过的格子（**必须先过滤再算行高**：
     *   否则一门只在第 3 周上的课会把第 1 周的行撑高，用户看到一片空白的低效版面）
     */
    fun withCourse(cells: List<Cell>): Set<Int> {
        val out = HashSet<Int>()
        for (c in cells) for (p in c.startPeriod..c.endPeriod) out.add(p)
        return out
    }

    /**
     * 每一节相对于课表内容顶部的 y 偏移，以及整张表的高度。
     *
     * @param breaks 「第 p 节之后插多高」的课间行高度（见 [breakHeights]）。
     *   默认没有课间行 ——**导出图片那条路也调这个函数**，不改它就不会被课间开关影响到。
     * @return `tops[period]` = 第 period 节的顶部（1-based，下标 0 空着不管）；
     *   `total` = 整表高度（= 最后一节的底部，含所有课间行）。
     */
    fun rowTops(
        busy: Set<Int>,
        maxPeriod: Int = MAX_PERIOD,
        breaks: Map<Int, Float> = emptyMap()
    ): Pair<FloatArray, Float> {
        val n = maxPeriod.coerceAtLeast(1)
        val tops = FloatArray(n + 2)
        var y = 0f
        for (p in 1..n) {
            tops[p] = y
            y += if (p in busy) BUSY_ROW_HEIGHT else IDLE_ROW_HEIGHT
            // 课间行插在第 p 节与第 p+1 节之间；最后一节之后没有下一节，自然也没有课间。
            if (p < n) y += breaks[p] ?: 0f
        }
        // 最后一节的底部也存进去，避免调用方再加一次
        tops[n + 1] = y
        return tops to y
    }

    /**
     * 表格从上到下的一条条「带」：要么是一节，要么是插在两节之间的课间行。
     *
     * 界面照着它往下画就行 —— 课间行与节次行的高度必须来自同一处，
     * 两边各算一次的话（比如界面自己按 12dp 画、[rowTops] 按 13dp 算）
     * 网格线会一行一行地错开，越往下越对不上。
     *
     * @param gaps 只影响高度的课间列表；空列表 = 不画课间行（开关关掉时就是这个）
     */
    data class Band(
        /** 这一条带顶部的 y（dp，相对表格内容顶部） */
        val top: Float,
        /** 这一条带的高度（dp） */
        val height: Float,
        /** 它属于第几节；课间行算在**它上面那一节**，方便界面按节次对齐 */
        val period: Int,
        /** 课间行才有值；节次行是 null */
        val gap: BreakPlan.Gap? = null
    ) {
        val isBreak: Boolean get() = gap != null
    }

    /** 把 [rowTops] 的坐标摊成一条条带（含课间行）。 */
    fun bands(
        busy: Set<Int>,
        maxPeriod: Int = MAX_PERIOD,
        gaps: List<BreakPlan.Gap> = emptyList()
    ): List<Band> {
        val n = maxPeriod.coerceAtLeast(1)
        val byPeriod = HashMap<Int, BreakPlan.Gap>(gaps.size)
        for (g in gaps) byPeriod[g.afterPeriod] = g
        val out = ArrayList<Band>(n + gaps.size)
        var y = 0f
        for (p in 1..n) {
            val h = if (p in busy) BUSY_ROW_HEIGHT else IDLE_ROW_HEIGHT
            out.add(Band(top = y, height = h, period = p))
            y += h
            if (p < n) {
                val g = byPeriod[p] ?: continue
                val bh = breakHeight(g.kind)
                out.add(Band(top = y, height = bh, period = p, gap = g))
                y += bh
            }
        }
        return out
    }

    /**
     * 左侧节次轴上的一行：**第几节 + 这一节的起 + 止**。
     *
     * 它跟「这一节有没有课」**没有关系** —— 有没有课只影响 [busy] 这一个旗标
     * （界面拿它决定节次那几个数字的颜色深浅）。之所以把这两件事分开，
     * 是因为从前界面直接把「有课」当成「写不写结束时刻」的条件：
     * 一节课都没有的那一周、某一天没课、某一节没课，这三种情况下左侧就只剩一个开始时刻，
     * 而用户打开课表最想知道的恰恰是「几点到几点」。
     *
     * @param startText / endText 这一节的起止时刻（`HH:mm`）。时刻表来自 [TimeEngine.buildSlots]，
     *   **算不出来时留空串**（界面就少写那一行），绝不在这里编一个时间。
     */
    data class AxisRow(
        val period: Int,
        val startText: String,
        val endText: String,
        /** 这一节上有没有课。**只影响颜色深浅，不影响写不写时间。** */
        val busy: Boolean = false
    ) {
        /** 这一行到底写不写得全起止时刻（两样都有才算）。 */
        val hasTime: Boolean get() = startText.isNotEmpty() && endText.isNotEmpty()

        /**
         * 这一行从上到下要画的字：节次、开始、结束。
         * 时刻算不出来（空串）时那一行**整个不画**，不留一个空行占位置。
         */
        val lines: List<String>
            get() = listOf(period.toString(), startText, endText).filter { it.isNotEmpty() }
    }

    /**
     * 把 [TimeEngine.buildSlots] 那张表摊成节次轴上的一行行。
     *
     * 三条：
     *   1. **每一节都有一行**（1..[maxPeriod]，默认 11 节），与这一周有没有课完全无关 ——
     *      「没课也要显示时间」就是这一条；
     *   2. 时刻是 [TimeEngine] 的当前规则算出来的（用户改过上课时间规则就跟着变），
     *      这一层不另算一套；
     *   3. 时刻表里查不到这一节（脏数据、规则改到一半）时**留空**，界面少画一行就是了。
     *
     * @param slots 节次 -> (起, 止)，来自 [TimeEngine.buildSlots]
     * @param busy 有课的节次（[withCourse] 的结果），只用来标记，不用来删行
     */
    fun axisRows(
        slots: Map<Int, Pair<String, String>>,
        busy: Set<Int>,
        maxPeriod: Int = MAX_PERIOD
    ): List<AxisRow> {
        val n = maxPeriod.coerceAtLeast(1)
        val out = ArrayList<AxisRow>(n)
        for (p in 1..n) {
            val slot = slots[p]
            out.add(
                AxisRow(
                    period = p,
                    startText = slot?.first.orEmpty(),
                    endText = slot?.second.orEmpty(),
                    busy = p in busy
                )
            )
        }
        return out
    }

    /** 某一格的高度：它覆盖的每一节之和。 */
    fun cellHeight(
        tops: FloatArray,
        startPeriod: Int,
        endPeriod: Int,
        busy: Set<Int>,
        maxPeriod: Int = MAX_PERIOD
    ): Float {
        val a = startPeriod.coerceIn(1, maxPeriod)
        val b = endPeriod.coerceIn(a, maxPeriod)
        return tops[b + 1] - tops[a]
    }

    /**
     * 按周过滤 + 算出所有格子。
     *
     * ## 关键规则：周次认不出时怎么处理
     * [CourseSection.weeks] 为空串（教务偶尔就这么给）意味着**每周都有**。
     * 认不出具体周次（[WeekParser.parse] 返回的 `weeks` 为空、但原文非空）时
     * **也按「每周都有」处理** —— 把课藏起来比多显示一门课更糟：
     * 藏起来用户会以为「教务没排课」，去教务网站一看明明有，从此不信这个 App。
     *
     * @param week <= 0 表示「不按周过滤」（显示全部）
     */
    fun cells(
        courses: List<Course>,
        week: Int,
        rule: TimeEngine.TimeRule,
        maxPeriod: Int = MAX_PERIOD
    ): List<Cell> {
        val out = ArrayList<Cell>()
        for (c in courses) {
            val slots = slotsOf(c, rule)
            for (s in c.sections) {
                if (!s.valid) continue
                if (s.startPeriod > maxPeriod) continue
                if (week > 0 && !occursIn(s, week)) continue
                val end = s.endPeriod.coerceAtMost(maxPeriod)
                val slot = slots.firstOrNull { it.startPeriod == s.startPeriod && it.endPeriod == end }
                out.add(
                    Cell(
                        course = c,
                        section = s,
                        day = s.day,
                        startPeriod = s.startPeriod,
                        endPeriod = end,
                        startText = slot?.start.orEmpty(),
                        endText = slot?.end.orEmpty()
                    )
                )
            }
        }
        return out
    }

    /**
     * 这一门课在它出现的那些天里的时间安排，**按天分组**。
     *
     * 用的是 [TimeEngine.buildDay]：它把「上一门课 12:00 下课、下一门课按 20 分钟休息
     * 推到 12:20」这种连锁关系算进去了。逐段单独算（[TimeEngine.slotRange]）会对
     * 同一天的每一段都从基准时间起算，出现「上午第 1 节 08:30、第 3 节也是 08:30」的错。
     *
     * 同一天有两个分段时只取第一段的起止 —— 课表格本来就一格一课，
     * 分成两格展示要靠两条 [Cell]，而不是把两个时间塞进一行。
     */
    fun slotsOf(course: Course, rule: TimeEngine.TimeRule): List<TimeEngine.Slot> {
        val byDay = LinkedHashMap<Int, MutableList<TimeEngine.CourseTime>>()
        for (s in course.sections) {
            if (!s.valid) continue
            byDay.getOrPut(s.day) { ArrayList() }.add(
                TimeEngine.CourseTime(
                    key = "${course.id}#${s.slotKey}",
                    name = course.name,
                    startPeriod = s.startPeriod,
                    endPeriod = minOf(s.endPeriod, MAX_PERIOD),
                    override = course.override.takeIf { !it.empty }
                )
            )
        }
        // buildDay 只处理「一天」，所以按天各跑一次再拼起来。
        // 跨天拼起来会让「周三的课」影响「周一的课」的起始时间 —— 那是错的。
        val out = ArrayList<TimeEngine.Slot>()
        for ((_, list) in byDay) out.addAll(TimeEngine.buildDay(list, rule))
        return out
    }

    /**
     * 一个分段是否出现在这一周。
     *
     * 空串 = 每周；非空但解析不出 = 也按每周（见 [cells] 的注释）。
     * **单双周要真的生效**：[WeekParser.parse] 已经按单双过滤过 `weeks`，
     * 所以这里只看集合里有没有这一周就够了。
     */
    fun occursIn(section: CourseSection, week: Int): Boolean {
        val raw = section.weeks.trim()
        if (raw.isEmpty()) return true
        val parsed = WeekParser.parse(raw)
        if (!parsed.ok) return true
        return week in parsed.weeks
    }

    /**
     * 课表格左上角那格该写什么。
     *
     * 有周次就写「第 N 周」；没有就写月份 —— **不写「周次」两个字占位**，
     * 那看起来像界面还没加载完。
     */
    fun weekLabel(week: Int): String = if (week > 0) "第 $week 周" else "本学期"

    /**
     * 屏幕上左侧细轴表头那一格写什么（只有 [SCREEN_TIME_AXIS_WIDTH] 宽）。
     *
     * 这里**不写**「第 N 周」四个字：顶部那一栏已经把周次写得清清楚楚，再写一遍既是重复信息、
     * 又塞不进 32dp（会被截成「第 1…」）。只留最要紧的东西：第 12 周写「12 周」，
     * 看全部周次时写「全」。
     *
     * 导出图仍然用 [weekLabel]（纸够宽，抬头写全称更好认）。
     */
    fun axisLabel(week: Int): String = if (week > 0) "$week 周" else "全"

    /** 星期表头文字：今天的那个加「今」字前缀 */
    fun dayLabel(cn: String, isToday: Boolean, isWeekend: Boolean): String =
        if (isToday) "今$cn" else if (isWeekend) cn else cn

    /**
     * 重叠的课要**并排**画，不能互相盖住。
     *
     * @param index 在这个重叠组里排第几个（0 是最左）
     * @param count 这个组一共几门课
     */
    data class Share(val index: Int, val count: Int) {
        /** 占这一天列宽的比例 */
        val widthFraction: Float get() = 1f / count.toFloat()

        /** 距这一天列左边的比例（0 / 1/n / 2/n …） */
        val leftFraction: Float get() = index.toFloat() / count.toFloat()
    }

    /**
     * 算出「哪些格子要并排、各占多宽」。
     *
     * ## 规则（需求文档第七节的要求）
     * 把同一门课里**同一天**的格子按起始节次升序排好，然后贪心地分组：
     * 当前格子只要与**当前组里任意一格**的时间区间相交（`max(起1,起2) <= min(止1,止2)`），
     * 就并进这一组；与组里所有格子都不相交，就另起一组。
     * 组里超过一格时，第 i 格宽度 = `1/n`、左边偏移 = `i/n`。
     *
     * ## 为什么「与任意一格相交就并组」而不是只跟上一格比
     * 一天里 1-2 节、2-3 节、3-4 节三门课：只跟上一格比会把 1-2 与 3-4 分到两组，
     * 于是这两格各占半宽、而中间的 2-3 占满宽，三格在屏幕上互相压住。
     * 按「与组内任意一格相交」分组，这三门课就是一组、各占三分之一 —— 谁也不盖谁。
     *
     * ## 时间区间用节次，不用 `HH:mm`
     * 节次是教务给的原值，时刻是本机时间规则算出来的（用户可以改规则）。
     * 用时刻判断会让「改过时间规则」的用户看到不一样的并排结果，同一个课表两种排法。
     *
     * @return key 是 [Cell.key]（同一门课的两段落在同一格这种脏数据会互相覆盖，
     *   但那种情况下本来也没法分辨应该画给谁）；只有真重叠的格子才在 map 里。
     */
    fun shares(cells: List<Cell>): Map<String, Share> {
        if (cells.size <= 1) return emptyMap()
        // 用 LinkedHashMap 而不是 HashMap：插入顺序就是「按起始节次排好的顺序」，
        // 单测能直接按下标断言 index/leftFraction，界面上也不会因为哈希顺序而左右跳动。
        val out = LinkedHashMap<String, Share>()
        for (day in 1..7) {
            val list = cells.filter { it.day == day }
                .sortedWith(compareBy({ it.startPeriod }, { it.endPeriod }, { it.course.name }))
            if (list.size <= 1) continue
            val groups = ArrayList<MutableList<Cell>>()
            var current = ArrayList<Cell>()
            for (c in list) {
                if (current.isEmpty()) {
                    current.add(c)
                    continue
                }
                val overlaps = current.any { a ->
                    maxOf(a.startPeriod, c.startPeriod) <= minOf(a.endPeriod, c.endPeriod)
                }
                if (overlaps) {
                    current.add(c)
                } else {
                    groups.add(current)
                    current = ArrayList()
                    current.add(c)
                }
            }
            if (current.isNotEmpty()) groups.add(current)
            for (g in groups) {
                if (g.size <= 1) continue
                for ((i, c) in g.withIndex()) out[c.key] = Share(i, g.size)
            }
        }
        return out
    }

    /**
     * 一块课在表里的最终位置：**位置只算一次**，画的时候不再做除法与查表。
     *
     * 抽出这一层是为了滚动的开销：课块的位置原来是靠 `tops[startPeriod]`
     * 与 [Share.leftFraction] 在 Composition 里现算的，切周次、开关课间、转屏
     * 都会让 20 多个块各算一遍 dp 换算与浮点乘法。同一份算术在 remember 里算一次，
     * 之后 Composition 只走过一份现成的数据。
     *
     * @param inset 课块四周留的空隙（dp）。原来的 `.padding(2.dp)` 就是这个意思：
     *   留白之后才 clip + 铺底色，所以给出去的 left/top 已经把这一圈算进去了。
     */
    data class Placed(
        val cell: Cell,
        /** 课块左上角相对表格内容顶部的 y（dp） */
        val top: Float,
        val height: Float,
        /** 课块左边相对这一天列左边缘的 x（dp） */
        val left: Float,
        val width: Float
    )

    /**
     * 把「顶、高、左、宽」一次算好，交给画的那一层按 `offset` 摆。
     *
     * @param dayWidth 一天那一列的宽度（dp）。屏幕上按屏宽算（见 [screenDayWidth]），
     *   导出图沿用 [DAY_COLUMN_WIDTH]，所以**默认值必须是 [DAY_COLUMN_WIDTH]**：
     *   不传的时候算出来的位置与这一批之前逐字相同。传了瞎数（0、负数、NaN）就退回默认值，
     *   绝不让一列算出 0 宽 —— 那画出来是七个空白天，比位置不准更像坏了
     */
    fun place(
        cells: List<Cell>,
        tops: FloatArray,
        shares: Map<String, Share>,
        maxPeriod: Int = MAX_PERIOD,
        inset: Float = 2f,
        dayWidth: Float = DAY_COLUMN_WIDTH
    ): List<Placed> {
        val colW = if (dayWidth.isFinite() && dayWidth > 0f) dayWidth else DAY_COLUMN_WIDTH
        val out = ArrayList<Placed>(cells.size)
        for (c in cells) {
            val a = c.startPeriod.coerceIn(1, maxPeriod)
            val b = c.endPeriod.coerceIn(a, maxPeriod)
            val rawTop = tops[a] + inset
            val rawHeight = tops[b + 1] - inset - rawTop
            // 高度不到一圈留白（开关课间之后可能出现）就不画，免得画出一条看不出是什么的线
            if (rawHeight <= 0f) continue
            val share = shares[c.key]
            val colLeft = colW * (share?.leftFraction ?: 0f)
            val columnWidth = colW * (share?.widthFraction ?: 1f)
            out.add(
                Placed(
                    cell = c,
                    top = rawTop,
                    height = rawHeight,
                    left = colLeft + inset,
                    width = columnWidth - inset * 2f
                )
            )
        }
        return out
    }

    /**
     * 纵向自动定位该滚到哪（dp）：今天第一门课的顶部，往上留一点余量，
     * 免得课块的圆角贴着视口边缘被切掉。今天没课、或者算不出位置时回 0（表头正下方）。
     */
    fun focusY(tops: FloatArray, cells: List<Cell>, day: Int, margin: Float = 4f): Float {
        val first = cells.filter { it.day == day }.minByOrNull { it.startPeriod } ?: return 0f
        val a = first.startPeriod.coerceIn(1, tops.size - 2)
        return (tops[a] - margin).coerceAtLeast(0f)
    }

    /**
     * 横向自动定位该滚到哪（dp）：让**今天那一列整列可见**，能居中就居中。
     * 视口比一列还窄（极端窄屏）时退成左对齐，至少能看到这一列的开头。
     * 返回的是 dp，调用方乘密度再用滚动状态的上限夹一次。
     */
    fun dayScrollX(day: Int, viewport: Float): Float {
        val d = day.coerceIn(1, 7)
        val left = TIME_COLUMN_WIDTH + (d - 1) * DAY_COLUMN_WIDTH
        return (left - (viewport - DAY_COLUMN_WIDTH) / 2f).coerceAtLeast(0f)
    }
}
