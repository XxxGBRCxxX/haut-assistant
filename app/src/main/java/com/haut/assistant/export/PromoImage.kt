package com.haut.assistant.export

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.haut.assistant.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 在 App 内画一张「软件介绍图」（宽 1080、高按格子行数推的 PNG，16 条功能时是 1080×2018），并把它交给系统分享。
 *
 * ## 为什么不用 Compose 截图
 *
 * 截图会把当前主题、字号、深浅色一起截进去，页面上没铺满的地方还会留下白边。
 * 这里用 [Canvas] + [Paint] 自己排：画出来的东西与用户在界面上看到的状态无关，
 * 因此「分享出去的那一张图」在任何设备、任何主题下都长得一样。
 *
 * ## 长的字怎么处理
 *
 * 图上的**每一段字**都过一次 [fitLines]：先按可用宽度折行，折不下就缩字号
 * （每次 2px），缩到下限还放不下就把最后一行截断并加省略号。画布外与叠字
 * 这两种毛病因此从算法上就不会出现。排版是**算出来的**，不是跑一遍看看 ——
 * [fitLines] 与 [wrapByMeasure] 都是零 Android 依赖的纯逻辑，JVM 单测直接钉住。
 *
 * ## 内容从哪来
 *
 * [features] 里的每一条都要能在 `README.md` 第二节「需求条目 → 落点」表里对上
 * （出处逐条写在 [features] 的 KDoc 里），这里**不写 README 里没有的东西**，
 * 也不写「最好用 / 领先」这类话。版本号取 [BuildConfig.VERSION_NAME]，不硬写。
 *
 * ## 文案纪律（这一批定的）
 *
 * 每格说明**最多一句**：一句话说不完的说明，就是还没想清楚。说明只写
 * 「这是什么 / 数据从哪来 / 怎么用」，不写比喻、不写自我辩解式的话。
 * 【只改说明、不动标题】下面这 16 个标题与顺序被 `PromoImageTest` 的三条用例逐字钉着
 * （`功能清单与第二章的条目对得上`、`每一条都有图有名字有说明`、`介绍图的功能清单还是十六条`），
 * 所以这一批只更新每一格的说明文字；**要增删标题或改条数，必须先改那几条测试**，
 * 而且得先在 README 第二节里加上对应的那一行。
 */
object PromoImage {

    /** 画布宽（px）。竖版长图（高见 [HEIGHT]，16 条功能时是 1080×2018），微信 / QQ 发出去不糊。 */
    const val WIDTH = 1080

    /** 底部的免责那一行：与 `README.md` 开头那句「纯本地执行」逐字对齐。 */
    const val PRIVACY_LINE = "数据只在你自己的手机和学校教务系统之间流动，不经过第三方服务器"

    /** 底部的非官方声明：与 `README.md` 开头「不是学校官方软件」那句对齐。 */
    const val UNOFFICIAL_LINE = "不是学校官方软件，与河南工业大学没有隶属关系"

    /** 一个功能格子：一个 emoji + 一个短标题 + 一句人话。 */
    data class Feature(val emoji: String, val title: String, val desc: String)

    /** 排好的一段字：[size] 是最后用的字号（可能比一开始小），[lines] 是折好的行。 */
    data class Fit(val size: Float, val lines: List<String>)

    // ------------------------------------------------------------------ 纯逻辑

    /**
     * 图上的功能清单，顺序 = 图上从左到右、从上到下。
     *
     * 每一条的出处（`README.md` 第二节）：
     * - 课表 / 上课提醒 → ② 课表、② 课前提醒
     * - 桌面小组件 → ③
     * - 一键抢课 → ④
     * - 成绩与学分 → ⑤
     * - 教务信息 → ⑥（16 个页面）
     * - 全部课程 → ⑥a
     * - 校历 → ⑥b
     * - 学习统计 → ①g
     * - 导出图片与 PDF → ⑤⑥ 的导出出口（`export/`）
     * - 多账号 → 开头第三段「多账号的 Cookie 与缓存互相隔离」、①c
     *
     * 【两边逐字一致】这几行与 `design/intro/make_poster.py` 的 `FEATURES`
     * 必须一字不差（那个脚本出的是母版成品 `design/intro/intro-poster.png`），
     * 改一边就得同步改另一边。
     */
    fun features(): List<Feature> = listOf(
        Feature("📅", "课表", "从教务拉课表，点「本周」跳到当前周"),
        Feature("🧩", "桌面小组件", "两张卡片：当前课与下一节，不打开应用也能看"),
        Feature("⚡", "一键抢课", "后台按时间规则轮询，抢到会通知你"),
        Feature("📊", "成绩与学分", "按学期筛选，算平均绩点"),
        Feature("📋", "教务信息", "16 个常用页面，学籍、预警、公告都在"),
        Feature("📚", "全部课程", "列出这学期选的每一门课"),
        Feature("📆", "校历", "教务校历事件，课表网格表头有角标"),
        Feature("📈", "学习统计", "上课时长与各学期绩点折线图"),
        Feature("⏰", "上课提醒", "课前按你设的分钟数排系统闹钟"),
        Feature("📤", "导出图片与 PDF", "课表、成绩、教务信息都能导出图片"),
        Feature("👥", "多账号", "多个账号的课表与登录凭据各自分开"),
        // 图书馆那一整条线（2026-10-15 那两批落的）：查书、约座位、预约助手、校外走 WebVPN；
        // 1.4.5 收尾又加了「局域网传文件」这一格，现在是 16 条（3 列排 6 行，最后一行一格）。
        Feature("📖", "图书馆查书", "馆藏、借阅趋势与电子版二维码"),
        Feature("🪑", "约座位", "按楼层区域挑座位，研讨间也能约"),
        Feature("🤖", "预约助手", "按周几或某天到点自动约与续约"),
        Feature("🔐", "校外也能查", "校外自动走学校 WebVPN，校内直连"),
        Feature("📡", "局域网传文件", "同一个局域网里两台设备互传，不用数据线")
    )

    /** 生成日期，形如 `2026-02-14`。 */
    fun dateText(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

    /**
     * 版本行。
     *
     * 版本号为空时**不留一个空的「版本 」** —— 那看起来像图上少印了东西，
     * 所以退回一个明确的「未知版本」。
     */
    fun versionLine(versionName: String, date: String): String {
        val v = versionName.trim().ifEmpty { "未知版本" }
        val d = date.trim()
        return if (d.isEmpty()) "版本 $v" else "版本 $v · 生成于 $d"
    }

    /** 底部三行小字：隐私、非官方、版本号 + 生成日期。顺序就是画在图上的顺序。 */
    fun footerLines(versionName: String, date: String): List<String> = listOf(
        PRIVACY_LINE,
        UNOFFICIAL_LINE,
        versionLine(versionName, date)
    )

    /**
     * 按测出来的宽度折行。
     *
     * [measure] 由调用方给（设备上就是 `Paint.measureText`），所以这里能在 JVM 单测里
     * 用一个假函数跑。规则：
     * - 串里本来就有 `\n` ⇒ 它是**强制换行**，不会被合并；
     * - 每行**至少吃掉一个字符**（哪怕一个字就比整行宽），绝不空转、绝不吐空行；
     * - 断点在窗口后 1/3 有空格时优先落在空格上（「导出图片与 PDF」不会被切成
     *   `P` 与 `DF` 两行）。
     */
    fun wrapByMeasure(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {
        if (text.isEmpty()) return listOf("")
        if (maxWidth <= 0f) return listOf(text)
        val out = ArrayList<String>()
        for (hard in text.split('\n')) {
            if (hard.isEmpty()) {
                out.add("")
                continue
            }
            var i = 0
            while (i < hard.length) {
                var end = i + 1
                while (end < hard.length && measure(hard.substring(i, end + 1)) <= maxWidth) end++
                if (end < hard.length) {
                    val window = end - i
                    val floor = i + (window * 2) / 3
                    var cut = -1
                    for (k in end - 1 downTo floor) {
                        if (hard[k] == ' ') {
                            cut = k
                            break
                        }
                    }
                    if (cut > i) end = cut
                }
                out.add(hard.substring(i, end).trimEnd())
                i = end
                while (i < hard.length && hard[i] == ' ') i++
            }
        }
        return if (out.isEmpty()) listOf("") else out
    }

    /**
     * 把一段字排成「不超过 [maxLines] 行、每行不超过 [maxWidth]」的样子。
     *
     * 先按 [startSize] 折行；行数超了就缩字号（每次 [SIZE_STEP] px），一直缩到
     * [minSize]；缩到下限还是超，就把最后一行截断并加省略号。返回的 [Fit.size]
     * 是**真正该用的字号**，调用方必须照它画，不能自己再定一个。
     */
    fun fitLines(
        text: String,
        maxWidth: Float,
        startSize: Float,
        minSize: Float,
        maxLines: Int,
        measure: (String, Float) -> Float
    ): Fit {
        val body = text.trim()
        if (maxLines <= 0) return Fit(startSize, emptyList())
        if (body.isEmpty()) return Fit(startSize, listOf(""))
        if (maxWidth <= 0f) return Fit(startSize, listOf(body))
        val lo = minSize.coerceAtLeast(1f)
        var size = startSize.coerceAtLeast(lo)
        while (true) {
            val lines = wrapByMeasure(body, maxWidth) { s -> measure(s, size) }
            if (lines.size <= maxLines) return Fit(size, lines)
            if (size <= lo) return Fit(size, clipped(lines, maxLines, maxWidth, size, measure))
            size = (size - SIZE_STEP).coerceAtLeast(lo)
        }
    }

    /** 缩到下限还放不下时：前 [maxLines] - 1 行原样留，最后一行截到放得下再加省略号。 */
    private fun clipped(
        lines: List<String>,
        maxLines: Int,
        maxWidth: Float,
        size: Float,
        measure: (String, Float) -> Float
    ): List<String> {
        val head = lines.take(maxLines - 1).toMutableList()
        val tail = lines.getOrElse(maxLines - 1) { "" }
        var cut = tail.length
        while (cut > 0 && measure(tail.substring(0, cut) + ELLIPSIS, size) > maxWidth) cut--
        head.add(if (cut <= 0) ELLIPSIS else tail.substring(0, cut) + ELLIPSIS)
        return head
    }

    // ------------------------------------------------------------------ 出图

    /**
     * 生成介绍图（高按格子行数推的 PNG，16 条功能时是 1080×2018）。
     *
     * 文件落在 `filesDir/exports` 下（[ExportWriter.exportDir]，也就是 FileProvider
     * 白名单里那一个目录，见 `res/xml/file_paths.xml`）。同名不覆盖：同一分钟里连点
     * 两次会得到 `…-2.png`。
     *
     * @return 写成的文件；**失败回 null**（内存不够、存储写不进去），不抛异常 ——
     *   调用方拿到的是一句话，而不是一个崩溃。
     */
    fun build(ctx: Context): File? {
        val bmp = try {
            Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null
        var made: File? = null
        try {
            render(Canvas(bmp), BuildConfig.VERSION_NAME, dateText())
            val file = target(ctx)
            made = file
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("系统没有把这张图压缩成功")
                }
            }
            return file
        } catch (e: Exception) {
            made?.let { f -> runCatching { f.delete() } }
            return null
        } finally {
            bmp.recycle()
        }
    }

    /**
     * 生成并分享介绍图。
     *
     * 走 [ExportWriter.shareIntent]（`FileProvider` 的 authority 是
     * `包名 + ".files"`，与清单里的 provider 必须一致），系统分享面板由系统弹出。
     *
     * @return **null 表示已经交给系统分享**；非 null 是给用户看的中文错误原话。
     */
    fun share(ctx: Context): String? {
        val file = build(ctx)
            ?: return "介绍图没能生成（可能是内存不够或存储写不进去），稍后再试一次。"
        val intent = ExportWriter.shareIntent(ctx, file, ExportWriter.MIME_PNG)
            ?: return "介绍图已经生成，但系统没有打开分享面板；文件在 ${file.name}。"
        if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            null
        } catch (e: Exception) {
            "没能打开分享面板，稍后再试一次。"
        }
    }

    // ------------------------------------------------------------------ 画

    /** 排版与配色集中在这里；[version] 与 [date] 由调用方传进来（便于以后单独出图）。 */
    private fun render(canvas: Canvas, version: String, date: String) {
        canvas.drawColor(WHITE)

        // ---- 品牌标记：蓝底圆角方块 + 白 H + 右上四角星 ----
        val tile = RectF(M, TILE_TOP, M + TILE, TILE_TOP + TILE)
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        tilePaint.shader = LinearGradient(
            tile.left, tile.top, tile.right, tile.bottom,
            BRAND_DEEP, BRAND_BRIGHT, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tile, TILE_RADIUS, TILE_RADIUS, tilePaint)
        drawMark(canvas, tile)

        // ---- 标题与副标题 ----
        val text = Paint(Paint.ANTI_ALIAS_FLAG)
        text.typeface = Typeface.DEFAULT_BOLD
        text.color = INK
        drawFitted(canvas, TITLE, TITLE_LEFT, TILE_TOP + 88f, WIDTH - M - TITLE_LEFT, TITLE_SIZE, TITLE_MIN, 1, 0f, text)
        text.typeface = Typeface.DEFAULT
        text.color = SUB_INK
        drawFitted(canvas, SUBTITLE, TITLE_LEFT, TILE_TOP + 142f, WIDTH - M - TITLE_LEFT, SUB_SIZE, SUB_MIN, 1, 0f, text)

        // ---- 一条分隔线 ----
        val line = Paint(Paint.ANTI_ALIAS_FLAG)
        line.color = LINE
        canvas.drawRect(M, DIVIDER_Y, WIDTH - M, DIVIDER_Y + 2f, line)

        // ---- 功能格子：每行居中，最后一行不满时不会歪到左边 ----
        val feats = features()
        val cellW = (WIDTH - M * 2f - CELL_GAP * (COLS - 1)) / COLS
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.color = CELL_BG
        for (i in feats.indices) {
            val row = i / COLS
            val col = i % COLS
            val inRow = minOf(COLS, feats.size - row * COLS)
            val rowW = inRow * cellW + (inRow - 1) * CELL_GAP
            val left = (WIDTH - rowW) / 2f + col * (cellW + CELL_GAP)
            val top = GRID_TOP + row * (CELL_H + CELL_GAP)
            canvas.drawRoundRect(
                RectF(left, top, left + cellW, top + CELL_H),
                CELL_RADIUS, CELL_RADIUS, bg
            )
            val f = feats[i]
            text.typeface = Typeface.DEFAULT
            text.color = INK
            text.textSize = EMOJI_SIZE
            canvas.drawText(f.emoji, left + CELL_PAD, top + EMOJI_BASELINE, text)
            text.typeface = Typeface.DEFAULT_BOLD
            text.color = INK
            drawFitted(
                canvas, f.title, left + CELL_PAD, top + CELL_TITLE_BASELINE,
                cellW - CELL_PAD * 2f, CELL_TITLE_SIZE, CELL_TITLE_MIN, 1, 0f, text
            )
            text.typeface = Typeface.DEFAULT
            text.color = SUB_INK
            drawFitted(
                canvas, f.desc, left + CELL_PAD, top + CELL_DESC_BASELINE,
                cellW - CELL_PAD * 2f, CELL_DESC_SIZE, CELL_DESC_MIN, 2, CELL_DESC_LINE_H, text
            )
        }

        // ---- 页脚：三行小字，逐行往下累加，某一行折成两行也不会压到下一行 ----
        canvas.drawRect(M, FOOTER_DIVIDER_Y, WIDTH - M, FOOTER_DIVIDER_Y + 2f, line)
        text.typeface = Typeface.DEFAULT
        text.color = SUB_INK
        var y = FOOTER_TOP
        for (footer in footerLines(version, date)) {
            val fit = fitLines(footer, WIDTH - M * 2f, FOOTER_SIZE, FOOTER_MIN, 2) { s, px ->
                text.textSize = px
                text.measureText(s)
            }
            text.textSize = fit.size
            for (l in fit.lines) {
                y += FOOTER_LINE_H
                canvas.drawText(l, M, y, text)
            }
        }
    }

    /**
     * 把品牌标记画进蓝底方块。
     *
     * 形状**逐字照抄** `res/drawable/ic_launcher_foreground.xml`（那个文件是只读的）：
     * 三条 H 的矩形 + 一个四角星，外层那个 `<group>` 的 `scaleX/Y=0.189`、
     * `translateX=-2.385`、`translateY=11.193` 也照抄。这里不解析 XML —— 路径是常量，
     * 编译期就定死了，运行时少一步 IO。
     */
    private fun drawMark(canvas: Canvas, tile: RectF) {
        val k = tile.height() * MARK_FILL / MARK_CONTENT_H
        val save = canvas.save()
        canvas.translate(tile.centerX(), tile.centerY())
        canvas.scale(k, k)
        canvas.translate(-MARK_CENTER_X, -MARK_CENTER_Y)
        canvas.translate(MARK_GROUP_DX, MARK_GROUP_DY)
        canvas.scale(MARK_GROUP_SCALE, MARK_GROUP_SCALE)
        val white = Paint(Paint.ANTI_ALIAS_FLAG)
        white.color = WHITE
        canvas.drawRect(186f, 156f, 220f, 356f, white)
        canvas.drawRect(292f, 156f, 326f, 356f, white)
        canvas.drawRect(220f, 238f, 292f, 274f, white)
        canvas.drawPath(starPath(), white)
        canvas.restoreToCount(save)
    }

    /** 四角星（与矢量图里的 `M382,98 … z` 同一条路径）。 */
    private fun starPath(): Path {
        val p = Path()
        p.moveTo(382f, 98f)
        p.lineTo(389.425f, 120.575f)
        p.lineTo(412f, 128f)
        p.lineTo(389.425f, 135.425f)
        p.lineTo(382f, 158f)
        p.lineTo(374.575f, 135.425f)
        p.lineTo(352f, 128f)
        p.lineTo(374.575f, 120.575f)
        p.close()
        return p
    }

    /**
     * 画一段会自动缩字号 / 折行 / 截断的字。
     *
     * [baseline] 是**第一行的基线**；多行时每行再加一个 [lineHeight]。
     */
    private fun drawFitted(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        maxWidth: Float,
        startSize: Float,
        minSize: Float,
        maxLines: Int,
        lineHeight: Float,
        paint: Paint
    ) {
        val fit = fitLines(text, maxWidth, startSize, minSize, maxLines) { s, px ->
            paint.textSize = px
            paint.measureText(s)
        }
        paint.textSize = fit.size
        for (i in fit.lines.indices) {
            canvas.drawText(fit.lines[i], x, baseline + i * lineHeight, paint)
        }
    }

    /** 目标文件：`filesDir/exports/HAUT-软件介绍-<时间戳>.png`，同名自动加序号。 */
    private fun target(ctx: Context): File {
        val dir = ExportWriter.exportDir(ctx)
        val name = ExportPages.fileName(FILE_TITLE, ExportWriter.stamp(), "png")
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 2..200) {
            val c = File(dir, "$base-$i$ext")
            if (!c.exists()) return c
        }
        return File(dir, "$base-${System.currentTimeMillis()}$ext")
    }

    // ------------------------------------------------------------------ 常量

    /** 图上那三行小字里的标题（也用作文件名主干）。 */
    private const val TITLE = "HAUT"
    private const val SUBTITLE = "河南工业大学 · 教务辅助工具"
    private const val FILE_TITLE = "HAUT-软件介绍"
    private const val ELLIPSIS = "…"
    private const val SIZE_STEP = 2f

    // 页边距与品牌区
    private const val M = 84f
    private const val TILE_TOP = 96f
    private const val TILE = 168f
    private const val TILE_RADIUS = 40f
    private const val TITLE_LEFT = M + TILE + 40f
    private const val TITLE_SIZE = 78f
    private const val TITLE_MIN = 48f
    private const val SUB_SIZE = 34f
    private const val SUB_MIN = 22f
    private const val DIVIDER_Y = 348f

    // 功能格子
    private const val COLS = 3
    private const val GRID_TOP = 400f
    private const val CELL_GAP = 24f
    private const val CELL_H = 216f
    private const val CELL_RADIUS = 24f
    private const val CELL_PAD = 24f
    private const val EMOJI_SIZE = 44f
    private const val EMOJI_BASELINE = 66f
    private const val CELL_TITLE_SIZE = 34f
    private const val CELL_TITLE_MIN = 24f
    private const val CELL_TITLE_BASELINE = 116f
    private const val CELL_DESC_SIZE = 24f
    private const val CELL_DESC_MIN = 18f
    private const val CELL_DESC_BASELINE = 158f
    private const val CELL_DESC_LINE_H = 32f

    // 页脚
    private const val FOOTER_SIZE = 26f
    private const val FOOTER_MIN = 18f
    private const val FOOTER_LINE_H = 38f

    // 版式高度按格子行数推 —— 与 design/intro/make_poster.py 的 ROWS / FOOTER_DIVIDER_Y / H
    // 是**同一套公式**：格区从 GRID_TOP 起、每行 CELL_H + CELL_GAP，行后留 FOOTER_GAP 给分隔线，
    // 页脚三行各 FOOTER_LINE_H、末尾再留 FOOTER_BOTTOM。原来这三项写死成 1620 / 1388 / 1404，
    // 于是 15 条时第 5 行压在页脚上、16 条时第 16 格整格落到画布外；现在往 [features] 里加格子，
    // 版自己会长高（16 条 = 6 行，最后一行只有一格）。
    private const val FOOTER_GAP = 48f
    private const val FOOTER_GAP_TOP = 16f
    private const val FOOTER_BOTTOM = 40f
    private val ROWS = (features().size + COLS - 1) / COLS
    private val FOOTER_DIVIDER_Y = GRID_TOP + ROWS * CELL_H + (ROWS - 1) * CELL_GAP + FOOTER_GAP
    private val FOOTER_TOP = FOOTER_DIVIDER_Y + FOOTER_GAP_TOP

    /** 画布高（px）。16 条功能 = 6 行 → 2018；条数一变它跟着变（算式见上面那三个值）。 */
    val HEIGHT = (FOOTER_DIVIDER_Y + 3 * FOOTER_LINE_H + FOOTER_BOTTOM).toInt()

    // 品牌标记：108 视口里内容的中心与高度（由那条 <group> 变换算出来）
    private const val MARK_GROUP_SCALE = 0.189f
    private const val MARK_GROUP_DX = -2.385f
    private const val MARK_GROUP_DY = 11.193f
    private const val MARK_CENTER_X = 54.126f
    private const val MARK_CENTER_Y = 54.096f
    private const val MARK_CONTENT_H = 48.762f

    /** 标记占方块高度的比例（剩下的是留白，圆形遮罩也不会切到角）。 */
    private const val MARK_FILL = 0.62f

    // 颜色：与 res/values/colors.xml、ui/theme/Theme.kt 的品牌色同一个值
    private val WHITE = 0xFFFFFFFF.toInt()
    private val INK = 0xFF0F172A.toInt()
    private val SUB_INK = 0xFF475569.toInt()
    private val CELL_BG = 0xFFF1F5F9.toInt()
    private val LINE = 0xFFE2E8F0.toInt()
    private val BRAND_DEEP = 0xFF1E40AF.toInt()
    private val BRAND_BRIGHT = 0xFF3B82F6.toInt()
}
