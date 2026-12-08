package com.haut.assistant.export

import androidx.compose.ui.graphics.toArgb
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.ui.timetable.CourseColors
import com.haut.assistant.ui.timetable.WeekLayout

/**
 * 把一周课表**画成一张图**的排版计划。
 *
 * ## 为什么先出一份「计划」再画
 *
 * 画布（`Canvas`）只能在设备上跑，而课表图最要紧的几件事都是纯几何问题：
 * 七列宽度对不对、课块有没有压到相邻的列、同一天两段课会不会叠在一起、
 * 今天那一列有没有被标出来。这些能算的都不该交给「跑一遍看看」。
 * 所以这里把要画的东西算成一张 [Plan]（一组 [Op]），
 * [ExportWriter] 只负责照着画 —— 计划能在 JVM 单测里逐条钉住。
 *
 * ## 与课表页共用同一套几何与配色
 *
 * 行高、列宽、格子位置全部取自 [WeekLayout]，颜色取自 [CourseColors]。
 * 用户在手机上看到的排版与导出的图**必须是同一套数字**，否则会出现
 * 「图上第 3-4 节在第二行、手机上在第三行」这种没法解释的差别。
 *
 * ## 单位
 *
 * [Plan] 里所有坐标都是**像素**，而 [WeekLayout] 与字号是 dp/sp。
 * 两者之间只差一个 [scale]（每 dp 多少像素）。默认 3 相当于按 3 倍图导出，
 * 在手机上放大看仍然清晰，文件大小也还能接受。
 */
object TimetableImage {

    /** 页脚每行最多几个半角字宽（与字号是估算关系，宁可少写几个字也别溢出去）。 */
    const val FOOTER_CHARS = 58

    /** 默认每 dp 多少像素。3 倍图：1080 宽的手机上看得清，又不会大到发不出去。 */
    const val DEFAULT_SCALE = 3f

    /** 一个矩形（像素坐标，左上右下）。 */
    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * 一条绘制指令。
     *
     * [Text.maxWidth] 为 0 表示不限制；不为 0 时渲染层要**裁剪**到这条宽度
     * （课程名可能很长，画到隔壁列上比截断难看得多）。
     * [Text.centered] 为真时 [Text.x] 是这一行的中心点。
     */
    sealed interface Op {
        data class Fill(val rect: Rect, val color: Int, val radius: Float = 0f) : Op
        data class Stroke(val rect: Rect, val color: Int, val width: Float) : Op
        data class Text(
            val x: Float,
            val y: Float,
            val size: Float,
            val text: String,
            val color: Int,
            val bold: Boolean = false,
            val centered: Boolean = false,
            val maxWidth: Float = 0f
        ) : Op
    }

    /** 一张要画的图：尺寸 + 按顺序执行的指令（后面的盖在前面上面）。 */
    data class Plan(val width: Int, val height: Int, val ops: List<Op>)

    /**
     * 排一张课表图。
     *
     * @param courses 当前账号的全部课程（内部会按 [week] 过滤）
     * @param title 图左上角的大字（通常是「课表」）
     * @param subtitle 第二行（账号 / 学期 / 第几周）
     * @param todayDay 今天是一周里的第几天（1=周一…7=周日）；**传 0 表示不标今天**
     *   —— 导出的是给别人看的一周课表，用户没要求标今天时不该出现一个「今」字
     */
    fun plan(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        title: String,
        subtitle: String,
        footer: String,
        todayDay: Int,
        scale: Float = DEFAULT_SCALE,
        maxPeriod: Int = WeekLayout.MAX_PERIOD
    ): Plan {
        val s = if (scale > 0.1f) scale else DEFAULT_SCALE
        val margin = 16f * s
        val titleSize = 21f * s
        val subtitleSize = 12f * s
        val headerSize = 12f * s
        val dayColW = WeekLayout.DAY_COLUMN_WIDTH * s
        val timeColW = WeekLayout.TIME_COLUMN_WIDTH * s
        val headerH = WeekLayout.HEADER_HEIGHT * s
        val footerSize = 9f * s
        // 页脚为空时必须**一条都不产生**：`ExportLayout.wrap("")` 会回一个空串，
        // 照着画就是图上多出一行看不见、却占着位置的空文字（图片出口的调用方
        // 会以为页脚写了东西）。没写页脚就既不画字、也不给它留高度。
        val footerLines = if (footer.isBlank()) emptyList() else ExportLayout.wrap(footer.trim(), FOOTER_CHARS)
        val footerH = footerLines.size * (footerSize * 1.6f)

        val cells = WeekLayout.cells(courses, week, rule, maxPeriod)
        val busy = WeekLayout.withCourse(cells)
        val (tops, totalDp) = WeekLayout.rowTops(busy, maxPeriod)

        // 行高：WeekLayout 给的是 dp，乘完 scale 就是像素。最后一行的下沿单独加一
        // 条底线宽度，否则表格底部会缺一条边。
        val rowTop = FloatArray(maxPeriod + 2)
        for (i in 0..maxPeriod + 1) rowTop[i] = tops[i.coerceAtMost(tops.size - 1)] * s
        val contentTop = margin + titleSize * 1.6f + subtitleSize * 1.7f + headerH
        val tableH = totalDp * s
        val footerTop = contentTop + tableH + 10f * s
        val width = (margin * 2f + timeColW + dayColW * 7f).toInt()
        val height = (footerTop + footerH + margin).toInt()

        val ops = ArrayList<Op>()
        val primary = 0xFF0B4C8C.toInt()
        val onSurface = 0xFF1B1B1F.toInt()
        val onSurfaceVariant = 0xFF5A5F66.toInt()
        val grid = 0x1F000000
        val weekendTint = 0x08000000
        val todayTint = 0x1A0B4C8C
        val nowDark = false

        // ---- 标题 ----
        ops.add(Op.Text(margin, margin + titleSize, titleSize, title, onSurface, bold = true))
        if (subtitle.isNotBlank()) {
            ops.add(
                Op.Text(
                    margin,
                    margin + titleSize * 1.6f + subtitleSize,
                    subtitleSize,
                    subtitle,
                    onSurfaceVariant
                )
            )
        }

        // ---- 表头 ----
        val headerTop = contentTop - headerH
        ops.add(Op.Fill(Rect(margin, headerTop, margin + timeColW + dayColW * 7f, contentTop), 0xFFFFFFFF.toInt()))
        ops.add(Op.Stroke(Rect(margin, headerTop, margin + timeColW + dayColW * 7f, contentTop), grid, 1f * s))
        for (d in 1..7) {
            val left = margin + timeColW + (d - 1) * dayColW
            if (d == todayDay) {
                ops.add(Op.Fill(Rect(left, headerTop, left + dayColW, contentTop), todayTint))
            }
            val wd = Weekday.of(d)
            val label = wd?.label ?: "第 $d 天"
            ops.add(
                Op.Text(
                    x = left + dayColW / 2f,
                    y = headerTop + headerH * 0.68f,
                    size = headerSize,
                    text = if (d == todayDay) "今$label" else label,
                    color = if (d == todayDay) primary else onSurface,
                    bold = d == todayDay,
                    centered = true
                )
            )
        }

        // ---- 周末底色与今天底色（先铺底，再画线与课时块）----
        for (d in 1..7) {
            val left = margin + timeColW + (d - 1) * dayColW
            val weekend = Weekday.of(d)?.let { it in Weekday.WEEKEND } ?: false
            if (weekend) {
                ops.add(Op.Fill(Rect(left, contentTop, left + dayColW, contentTop + tableH), weekendTint))
            }
            if (d == todayDay) {
                ops.add(Op.Fill(Rect(left, contentTop, left + dayColW, contentTop + tableH), todayTint))
            }
        }

        // ---- 每一节的时间文字（时间列）----
        val slotText = TimeEngine.buildSlots(maxPeriod, rule)
        for (p in 1..maxPeriod) {
            val top = contentTop + rowTop[p]
            val bottom = contentTop + rowTop[p + 1]
            val h = bottom - top
            val label = "第 $p 节"
            val size = if (busy.contains(p)) 10f * s else 9f * s
            ops.add(
                Op.Text(
                    x = margin + timeColW / 2f,
                    y = top + if (busy.contains(p)) h * 0.36f else h * 0.62f,
                    size = size,
                    text = label,
                    color = if (busy.contains(p)) onSurface else onSurfaceVariant,
                    bold = busy.contains(p),
                    centered = true,
                    maxWidth = timeColW - 4f * s
                )
            )
            val range = slotText[p]
            if (busy.contains(p) && range != null) {
                ops.add(
                    Op.Text(
                        x = margin + timeColW / 2f,
                        y = top + h * 0.72f,
                        size = 8f * s,
                        text = "${range.first}-${range.second}",
                        color = onSurfaceVariant,
                        centered = true,
                        maxWidth = timeColW - 4f * s
                    )
                )
            }
        }

        // ---- 网格线 ----
        ops.add(Op.Stroke(Rect(margin, contentTop, margin + timeColW + dayColW * 7f, contentTop + tableH), grid, 1f * s))
        for (p in 1..maxPeriod) {
            val y = contentTop + rowTop[p]
            ops.add(
                Op.Stroke(
                    Rect(margin, y, margin + timeColW + dayColW * 7f, y + 0.01f),
                    grid,
                    0.6f * s
                )
            )
        }
        for (d in 0..7) {
            val x = margin + timeColW + d * dayColW
            ops.add(
                Op.Stroke(
                    Rect(x, contentTop, x + 0.01f, contentTop + tableH),
                    grid,
                    0.6f * s
                )
            )
        }

        // ---- 课时块 ----
        val blockCells = cells.sortedWith(compareBy({ it.day }, { it.startPeriod }))
        for (c in blockCells) {
            val left = margin + timeColW + (c.day - 1) * dayColW
            val top = contentTop + rowTop[c.startPeriod] + 2f * s
            val bottom = contentTop + rowTop[c.endPeriod + 1] - 2f * s
            if (bottom <= top) continue
            val color = CourseColors.base(c.course.name, c.course.colorOverride, nowDark)
            val argb = color.toArgb()
            val fg = CourseColors.on(color).toArgb()
            val inset = 3f * s
            ops.add(
                Op.Fill(
                    Rect(left + inset, top, left + dayColW - inset, bottom),
                    argb,
                    radius = 7f * s
                )
            )
            val pad = inset + 4f * s
            val nameSize = CourseColors.titleSizeSp(c.course.name) * s
            val subSize = CourseColors.subSizeSp(c.course.name) * s
            var y = top + nameSize * 1.35f
            val maxW = dayColW - pad * 2f
            ops.add(
                Op.Text(
                    x = left + pad,
                    y = y,
                    size = nameSize,
                    text = c.course.name,
                    color = fg,
                    bold = true,
                    maxWidth = maxW
                )
            )
            val room = c.section.room.trim()
            if (room.isNotEmpty()) {
                y += subSize * 1.55f
                ops.add(Op.Text(left + pad, y, subSize, room, fg, maxWidth = maxW))
            }
            val marks = buildList {
                if (!c.course.override.empty) add("时间已改")
                if (c.course.remindEnabled) add("提醒 ${c.course.remindMinutes} 分")
            }
            if (marks.isNotEmpty() && y + subSize * 1.6f < bottom) {
                ops.add(
                    Op.Text(
                        left + pad,
                        y + subSize * 1.55f,
                        CourseColors.subSizeSp(c.course.name).coerceAtLeast(9f) * s * 0.92f,
                        marks.joinToString("　"),
                        fg,
                        maxWidth = maxW
                    )
                )
            }
        }

        // ---- 页脚 ----
        var fy = footerTop + footerSize
        for (line in footerLines) {
            ops.add(Op.Text(margin, fy, footerSize, line, onSurfaceVariant, maxWidth = width - margin * 2f))
            fy += footerSize * 1.6f
        }

        return Plan(width, height, ops)
    }
}
