package com.haut.assistant.run

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 内置图案模板：不用画、不用选图，点一下就得到一串归一化点列（0..1）。
 *
 * 为什么用代码生成而不是塞 PNG：
 *  · 不用往 APK 里塞几十张图（体积、版权都省事）；
 *  · 点在数学上就是光滑的，轨迹不会因为图片分辨率低而变成锯齿；
 *  · 每个模板都是纯函数，单测可以直接数点、比对形状范围。
 *
 * 输出统一交给 `RunShapePicker` / `normalizedToLatLng` 使用。
 */
object RunPatterns {

    /** 一个模板：名字 + 生成函数。 */
    data class Pattern(val name: String, val build: () -> List<Pair<Float, Float>>)

    /** 全部模板（界面按这个顺序摆按钮）。 */
    val ALL: List<Pattern> get() = listOf(
        // 2026-11-19：对着两条真实阳光跑截图比出来的形状 —— 左右直、上下弯，这才是操场。
        // 纯椭圆（oval）在四个象限都在弯，一眼看得出不是跑道，所以降级到后面。
        Pattern("操场") { track() },
        Pattern("心形") { heart() },
        Pattern("五角星") { star() },
        Pattern("圆形") { circle() },
        Pattern("花瓣") { flower() },
        Pattern("笑脸") { smile() },
        Pattern("HAUT") { letters("HAUT") },
        Pattern("日期") { datePattern() },
        Pattern("锯齿") { zigzag() },
        // 2026-10-28 追加的六个：都是「一笔能写完」的闭合折线，跑起来不会乱跳
        Pattern("三角") { triangle() },
        Pattern("方形") { square() },
        Pattern("菱形") { diamond() },
        Pattern("箭头") { arrow() },
        Pattern("音符") { note() },
        Pattern("月牙") { moon() }
    )

    /**
     * 按顶点列表插值出一圈闭合折线（[perSeg] 每段点数）。
     *
     * 所有「多边形类」模板都走它：顶点是手写的，密度由 [n] 控制，避免每个形状各写一份采样循环。
     */
    fun closedPolygon(verts: List<Pair<Float, Float>>, n: Int = 160): List<Pair<Float, Float>> {
        if (verts.size < 3) return emptyList()
        val perSeg = Math.max(2, n / verts.size)
        val out = ArrayList<Pair<Float, Float>>(perSeg * verts.size + 1)
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            for (j in 0 until perSeg) {
                val t = j.toFloat() / perSeg
                out.add((a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t))
            }
        }
        out.add(verts[0])
        return out
    }

    /** 等边三角形（顶点朝上）。 */
    fun triangle(n: Int = 150): List<Pair<Float, Float>> = closedPolygon(
        listOf(0.5f to 0.06f, 0.94f to 0.9f, 0.06f to 0.9f), n
    )

    /** 正方形。 */
    fun square(n: Int = 160): List<Pair<Float, Float>> = closedPolygon(
        listOf(0.1f to 0.1f, 0.9f to 0.1f, 0.9f to 0.9f, 0.1f to 0.9f), n
    )

    /** 菱形。 */
    fun diamond(n: Int = 160): List<Pair<Float, Float>> = closedPolygon(
        listOf(0.5f to 0.05f, 0.95f to 0.5f, 0.5f to 0.95f, 0.05f to 0.5f), n
    )

    /** 右向箭头（箭头头部 + 尾杆，一笔连成）。 */
    fun arrow(n: Int = 150): List<Pair<Float, Float>> = closedPolygon(
        listOf(
            0.06f to 0.42f, 0.58f to 0.42f, 0.58f to 0.2f, 0.94f to 0.5f,
            0.58f to 0.8f, 0.58f to 0.58f, 0.06f to 0.58f
        ), n
    )

    /** 音符（八分音符：符头 + 符干 + 符尾）。 */
    fun note(n: Int = 140): List<Pair<Float, Float>> {
        val head = (0 until Math.max(24, n / 3)).map { i ->
            val a = 2 * PI * i / Math.max(24, n / 3)
            (0.3f + 0.2f * cos(a)).toFloat() to (0.78f - 0.14f * sin(a)).toFloat()
        }
        val out = ArrayList<Pair<Float, Float>>(head.size + 24)
        out.addAll(head)
        out.add(0.5f to 0.78f)
        out.add(0.5f to 0.12f)   // 符干
        out.add(0.86f to 0.22f)  // 符尾
        out.add(0.86f to 0.4f)
        return out
    }

    /** 月牙（外弧 + 内弧，一笔连成）。 */
    fun moon(n: Int = 160): List<Pair<Float, Float>> {
        val half = Math.max(12, n / 2)
        val out = ArrayList<Pair<Float, Float>>(half * 2)
        for (i in 0 until half) {
            val a = -PI / 2 + PI * i / half
            out.add((0.5f + 0.4f * cos(a)).toFloat() to (0.5f + 0.4f * sin(a)).toFloat())
        }
        for (i in 0 until half) {
            val a = PI / 2 - PI * i / half
            out.add((0.72f + 0.28f * cos(a)).toFloat() to (0.5f + 0.36f * sin(a)).toFloat())
        }
        return out
    }

    // ────────────────────────── 基础形状 ──────────────────────────

    /** 心形（参数方程），点列闭合。 */
    fun heart(n: Int = 240): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(n)
        for (i in 0 until n) {
            val t = 2 * PI * i / n
            val x = 16 * sin(t).pow3()
            val y = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)
            // 心形的 x 范围约 ±16，y 约 ±17；归一化到 0..1（y 翻过来）
            out.add(((x / 32.0) + 0.5).toFloat() to (0.5 - (y / 34.0)).toFloat())
        }
        return out
    }

    /** 五角星（外顶点 5 个，内顶点 5 个，连线闭合）。 */
    /**
     * 五角星（[points] 个尖）。
     *
     * ## 以前这里是错的
     * 旧实现是 `r = if (i % 2 == 0) 0.42 else 0.17` —— **按采样序号**交替内外半径，
     * 而角度是按 `i` 连续变的，于是 200 个点被切成 100 个尖角的「齿轮」，
     * 预览里看起来是一堆放射状斜线（用户 2026-10-27 的截图就是这个）。
     *
     * 现在先把 [points]×2 个顶点（外/内交替、每步 180°/points）算出来，
     * 再沿相邻顶点**等分插值**出 [n] 个点 —— 形状是真正的星，点数也可控。
     */
    fun star(points: Int = 5, n: Int = 200): List<Pair<Float, Float>> {
        val p = points.coerceIn(3, 12)
        val verts = ArrayList<Pair<Float, Float>>(p * 2)
        for (k in 0 until p * 2) {
            val angle = PI / 2 - k * PI / p
            val r = if (k % 2 == 0) 0.46 else 0.19
            verts.add(((0.5 + r * cos(angle)).toFloat()) to ((0.5 - r * sin(angle)).toFloat()))
        }
        val segs = verts.size
        val perSeg = Math.max(2, n / segs)
        val out = ArrayList<Pair<Float, Float>>(perSeg * segs + 1)
        for (i in 0 until segs) {
            val a = verts[i]
            val b = verts[(i + 1) % segs]
            for (j in 0 until perSeg) {
                val t = j.toFloat() / perSeg
                out.add((a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t))
            }
        }
        out.add(verts[0])   // 收尾回第一个尖，闭合
        return out
    }

    /** 圆。 */
    fun circle(n: Int = 180, r: Double = 0.4): List<Pair<Float, Float>> =
        (0 until n).map { i ->
            val a = 2 * PI * i / n
            (0.5 + r * cos(a)).toFloat() to (0.5 - r * sin(a)).toFloat()
        }

    /** 花瓣（玫瑰线 r = cos(2θ)）。 */
    fun flower(n: Int = 240): List<Pair<Float, Float>> =
        (0 until n).map { i ->
            val a = 2 * PI * i / n
            val r = 0.40 * cos(2 * a)
            (0.5 + r * cos(a)).toFloat() to (0.5 - r * sin(a)).toFloat()
        }

    /** 笑脸：外圈 + 两个眼睛点位（作为同一串点，跑起来像描轮廓）。 */
    fun smile(n: Int = 200): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            out.add((0.5 + 0.38 * cos(a)).toFloat() to (0.5 - 0.38 * sin(a)).toFloat())
        }
        // 嘴：下半圆
        for (i in 0..n / 3) {
            val a = PI + PI * i / (n / 3)
            out.add((0.5 + 0.22 * cos(a)).toFloat() to (0.42 - 0.22 * sin(a)).toFloat())
        }
        return out
    }

    /**
     * 字母/数字：每个字符用折线拼出来，横向排开。
     *
     * 2026-10-27 调整：每个字符**铺满自己那一格**（以前还乘了 0.8，字形只占格宽的八成，
     * 四个数字排出来的总宽 0.68 还比字高 0.72 小 —— 日期模板就成了竖条）。
     */
    fun letters(text: String): List<Pair<Float, Float>> {
        val chars = text.uppercase().filter { glyphOf(it) != null }
        if (chars.isEmpty()) return emptyList()
        val slot = 0.92f / chars.length
        val out = ArrayList<Pair<Float, Float>>()
        chars.forEachIndexed { idx, c ->
            val g = glyphOf(c) ?: return@forEachIndexed
            val ox = 0.04f + slot * idx
            g.forEach { (gx, gy) -> out.add((ox + gx * slot) to (0.1f + gy * 0.8f)) }
        }
        return out
    }

    /**
     * 一个字符的笔画点列（归一化 0..1）。
     *
     * 以前这里只有 `H/A/U/T` 四个字母，而「日期」模板传进来的是纯数字 —— 全被过滤掉，
     * 于是那个按钮点下去永远「没生成点」。现在数字走 [DIGIT_SEGS] 的七段式折线。
     */
    private fun glyphOf(c: Char): List<Pair<Float, Float>>? {
        LETTERS[c]?.let { return it }
        val segs = DIGIT_SEGS[c] ?: return null
        val out = ArrayList<Pair<Float, Float>>()
        for (s in segs.toCharArray()) {
            val (p0, p1) = segmentOf(s) ?: continue
            // 每段插 4 个点，画出来是实线而不是只有两个端点
            for (k in 0..3) {
                val t = k / 3f
                out.add(
                    (p0.first + (p1.first - p0.first) * t) to
                        (p0.second + (p1.second - p0.second) * t)
                )
            }
        }
        return out
    }

    private val LETTERS = mapOf(
        'H' to listOf(0f to 0f, 0f to 1f, 0f to 0.5f, 1f to 0.5f, 1f to 0f, 1f to 1f),
        'A' to listOf(0f to 1f, 0.5f to 0f, 1f to 1f, 0.2f to 0.65f, 0.8f to 0.65f),
        'U' to listOf(0f to 0f, 0f to 0.8f, 0.5f to 1f, 1f to 0.8f, 1f to 0f),
        'T' to listOf(0f to 0f, 1f to 0f, 0.5f to 0f, 0.5f to 1f)
    )

    /** 七段数码管的段：A 顶横 / B 右上竖 / C 右下竖 / D 底横 / E 左下竖 / F 左上竖 / G 中横。 */
    private fun segmentOf(s: Char): Pair<Pair<Float, Float>, Pair<Float, Float>>? = when (s) {
        'A' -> (0.15f to 0.05f) to (0.85f to 0.05f)
        'B' -> (0.85f to 0.05f) to (0.85f to 0.5f)
        'C' -> (0.85f to 0.5f) to (0.85f to 0.95f)
        'D' -> (0.15f to 0.95f) to (0.85f to 0.95f)
        'E' -> (0.15f to 0.5f) to (0.15f to 0.95f)
        'F' -> (0.15f to 0.05f) to (0.15f to 0.5f)
        'G' -> (0.15f to 0.5f) to (0.85f to 0.5f)
        else -> null
    }

    private val DIGIT_SEGS = mapOf(
        '0' to "ABCDEF",
        '1' to "BC",
        '2' to "ABGED",
        '3' to "ABGCD",
        '4' to "FGBC",
        '5' to "AFGCD",
        '6' to "AFGECD",
        '7' to "ABC",
        '8' to "ABCDEFG",
        '9' to "ABCDFG"
    )

    /** 日期图案：把今天写成 MMDD，按字母那套描一遍（数字走七段折线）。 */
    fun datePattern(): List<Pair<Float, Float>> {
        val cal = java.util.Calendar.getInstance()
        val mm = String.format(java.util.Locale.ROOT, "%02d", cal.get(java.util.Calendar.MONTH) + 1)
        val dd = String.format(java.util.Locale.ROOT, "%02d", cal.get(java.util.Calendar.DAY_OF_MONTH))
        return letters(mm + dd)
    }

    /**
     * 操场：一个**压扁的椭圆**（长宽比 0.62），就是学校跑道的形状。
     *
     * ## 为什么它是默认
     * 2026-11-19 用真账号在**自由跑**提交成功的那一条（`runRecordCode=26111917451590201`），
     * 用的就是这个形状：围栏内切椭圆的 75%、绕 4.85 圈、2006 m / 670 s / 1630 步，
     * 服务端 `code=0` 收下，记录列表里原样是 `totalTime=670, totalStep=1630`。
     * 而用户 2026-10-29 那条真实记录是 672 s / 1671 步 —— 两者几乎一样。
     *
     * ## 与其它图案的区别
     * 心形/五角星/笑脸那些是「跑出一条好看的线」，人在操场上跑不出那种形状；
     * 椭圆是**人真的会跑的路线**，所以它更适合「不想被发现」而不是「想发朋友圈」。
     *
     * @param n 采样点数（默认 240，绕一圈够平滑）
     * @param squash 纵向压扁比例（0.62 ≈ 400m 跑道的长宽比；1.0 就是正圆）
     */
    fun oval(n: Int = 240, squash: Float = 0.62f): List<Pair<Float, Float>> =
        (0 until n).map { i ->
            val th = 2.0 * Math.PI * i / n
            val x = 0.5 + 0.46 * Math.cos(th)
            val y = 0.5 + 0.46 * squash * Math.sin(th)
            x.toFloat().coerceIn(0f, 1f) to y.toFloat().coerceIn(0f, 1f)
        }

    /**
     * 跑道形（stadium）：**左右两条直道 + 上下两个半圆**。
     *
     * ## 为什么不是椭圆
     * 2026-11-19 对着用户两条真实阳光跑的截图比：真实轨迹左右两侧是**直的**，
     * 上下两端才是弯的。纯椭圆在四个象限都在弯，一眼就能看出不是操场。
     *
     * ## 几何：按**真实 400m 标准跑道**，不按围栏比例硬套
     * | 量 | 值 |
     * |---|---|
     * | 弯道半径 R | 36.5 m |
     * | 直道 D | 84.39 m |
     * | 周长 | 2D + 2πR ≈ 398 m |
     * | 长轴 | D + 2R = 157.4 m |
     * | 短轴 | 2R = 73 m |
     * | **长宽比** | **2.156 : 1** |
     * | **直道占周长** | **42.2%** |
     *
     * 2026-11-19 第一版按「围栏 217×129 的 75%」反推，得到 R=48.4 / D=65.2 ——
     * 直道只占 30%，画出来像椭圆（用户截图指出的「过于圆滑」就是这个）。
     * 而且围栏是**场地范围**（含跑道外圈缓冲区），取 75% 会铺到跑道外侧。
     * 改成真实跑道尺寸后：南北占围栏 72%、东西占 57%，四周都留边。
     *
     * 归一化：长轴 0.92（halfH=0.46）→ 短轴 = 0.92/2.156 = 0.4269 → r = 0.2134
     * → squash = 0.2134/0.46 = **0.464**。
     *
     * @param n 采样点数（默认 480；直道与弯道按弧长比例分配）
     * @param squash 东西/南北的宽度比（0.62 ≈ 129/217 的七五折后比例）
     */
    fun track(n: Int = 480, squash: Float = 0.464f): List<Pair<Float, Float>> {
        val halfH = 0.46f                    // 南北半高（归一化）
        val r = halfH * squash               // 弯道半径 = 东西半宽
        val halfD = halfH - r                // 单侧直道的一半长度
        val straight = 4.0 * halfD           // 两条直道总长（归一化单位）
        val curve = 2.0 * Math.PI * r        // 两个半圆总长
        val total = straight + curve
        val nStraight = Math.max(8, Math.round(n * (straight / total)).toInt())
        val nCurve = Math.max(8, (n - 2 * nStraight) / 2)

        val out = ArrayList<Pair<Float, Float>>(n + 4)
        val cx = 0.5f
        val cy = 0.5f

        // **从左下角起步、逆时针**（2026-11-19 按用户手绘图改）：
        // 下弯道（左→右）→ 右直道（下→上）→ 上弯道（右→左）→ 左直道（上→下）
        //
        // 原来是「右直道先走」，起点落在右侧，跑入跑出引线也就接在右边 ——
        // 用户图1 指出「引线在右侧横着进来」，不像人从场边走进操场。

        // ① 下端半圆：圆心 (cx, cy-halfD)，从左侧（左下角）转到右侧
        for (i in 0 until nCurve) {
            val th = Math.PI + Math.PI * i / nCurve
            out.add(
                (cx + r * Math.cos(th).toFloat()) to
                    (cy - halfD + r * Math.sin(th).toFloat())
            )
        }
        // ② 右侧直道：从下往上
        for (i in 0 until nStraight) {
            val u = i.toFloat() / nStraight
            out.add((cx + r) to (cy - halfD + 2 * halfD * u))
        }
        // ③ 上端半圆：圆心 (cx, cy+halfD)，从右侧转到左侧
        for (i in 0 until nCurve) {
            val th = Math.PI * i / nCurve
            out.add(
                (cx + r * Math.cos(th).toFloat()) to
                    (cy + halfD + r * Math.sin(th).toFloat())
            )
        }
        // ④ 左侧直道：从上往下，回到左下角
        for (i in 0 until nStraight) {
            val u = i.toFloat() / nStraight
            out.add((cx - r) to (cy + halfD - 2 * halfD * u))
        }
        return out
    }

    /** 锯齿：最省事的"看起来像跑了"的形状，适合测流程。 */
    fun zigzag(n: Int = 120): List<Pair<Float, Float>> =
        (0 until n).map { i ->
            val x = i.toFloat() / n
            val y = if (i % 2 == 0) 0.25f else 0.75f
            x to y
        }

    private fun Double.pow3(): Double = this * this * this
}
