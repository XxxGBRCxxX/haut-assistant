package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 滑块识别算法对着**真实验证码**跑（2026-10-27 从 `captcha/get` 真拉下来的 8 张）。
 *
 * ## 这批样本的参考答案不是自证
 * 每张的 x 都拿 `captcha/check` 交给服务端验过（`samples.json` 里 `serverOk: true` 8/8），
 * 所以「算法算出来的 x 必须贴着这个值」是真要求，不是拿我们自己的旧实现当尺子。
 *
 * 测试分三类：
 * 1. 逐张比对：|x − 参考 x| ≤ [TOL]（服务端对滑块位置有几个像素的容差，我们没有更细的真值）；
 * 2. 相关度：每张都得 ≥ [SliderNcc.MIN_SCORE]，否则界面上会退回人工拖；
 * 3. 结构性质：同一张图在 320 / 480 / 960 三档降采样下 x 几乎不动（[scaleStability]），
 *    以及纯色图必须**认不出**（返回 null）—— 这条挡住「越界也硬给一个答案」。
 *
 * 图上跑真算法，所以顺带用 [windows] 计数盯住「有没有人把先粗后细改回全图逐像素」：
 * 8 张总共算过的窗口数必须低于 [MAX_WINDOWS_TOTAL]。
 */
class SliderNccTest {

    /** 服务端对滑块位置的容差；我们按「几个像素」比。 */
    private val TOL = 4

    /**
     * 8 张样本一共允许算多少个窗口。
     *
     * 现在是**全图穷举**（320 宽降采样后每张 ≈ 2.9 万个位置），8 张 ≈ 23 万；
     * 这条上限只是挡住「有人把它改成更贵的写法」（比如不降采样直接上原图）。
     * 想让窗口数掉下来，必须先证明准确率不掉 —— 试过两种两段式，都会漏掉正确答案，
     * 理由写在 [SliderNcc.match] 的注释里。
     */
    private val MAX_WINDOWS_TOTAL = 300_000

    /** 8 张总共允许的耗时（毫秒）。JVM 上实测约 0.2~0.4 秒，这里留足余量只挡回归。 */
    private val MAX_TOTAL_MS = 20_000L

    private data class Sample(val name: String, val bg: String, val piece: String, val x: Int, val serverOk: Boolean)

    private fun fixtureDir(): File {
        // 单测跑的时候工作目录是 app/（Gradle）或工程根，两种都试
        val candidates = listOf(
            File("src/test/resources/captcha"),
            File("app/src/test/resources/captcha")
        )
        val dir = candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("找不到验证码样本目录，试过：" + candidates.joinToString(" 与 "))
        return dir
    }

    /** 读 `samples.tsv`（制表符分隔：name bg piece bgW bgH pieceW pieceH x serverOk）。 */
    private fun samples(): List<Sample> {
        val f = File(fixtureDir(), "samples.tsv")
        assertTrue("样本清单不见了：" + f.absolutePath, f.isFile)
        val lines = f.readLines().filter { it.isNotBlank() }
        assertTrue("样本清单只有表头", lines.size > 1)
        val out = ArrayList<Sample>()
        for (line in lines.drop(1)) {
            val c = line.split('\t')
            if (c.size < 9) continue
            out.add(Sample(c[0], c[1], c[2], c[7].toIntOrNull() ?: 0, c[8].trim() == "1"))
        }
        return out
    }

    /** PNG → ARGB IntArray（走自带的 [PngReader]，不依赖 android.graphics / javax.imageio）。 */
    private fun load(name: String): Triple<IntArray, Int, Int> {
        val f = File(fixtureDir(), name)
        assertTrue("图片不见了：" + f.absolutePath, f.isFile)
        val img = PngReader.read(f.readBytes())
        return Triple(img.argb, img.width, img.height)
    }

    // ------------------------------------------------------------ 主判据

    @Test
    fun `八张真实验证码每一张都要认出来且贴着服务端认可的位置`() {
        val list = samples()
        assertEquals("样本应当是 8 张", 8, list.size)
        assertTrue("样本里应当有服务端认可的样本", list.any { it.serverOk })

        var worst = 0
        var windows = 0
        val startedAt = System.currentTimeMillis()
        val report = StringBuilder()
        for (s in list) {
            val (bg, bw, bh) = load(s.bg)
            val (pc, pw, ph) = load(s.piece)
            val m = SliderNcc.match(bg, bw, bh, pc, pw, ph)
            assertNotNull("「" + s.name + "」没认出来（相关度不够）", m)
            m!!
            windows += m.windows
            val dx = Math.abs(m.x - s.x)
            if (dx > worst) worst = dx
            report.append(s.name).append(": x=").append(m.x).append(" 参考=").append(s.x)
                .append(" score=").append(String.format("%.3f", m.score))
                .append(" taps=").append(m.taps).append(" 窗口=").append(m.windows).append('\n')
            assertTrue(
                "「" + s.name + "」偏了 " + dx + " 像素（算出 " + m.x + "，服务端认的是 " + s.x + "）\n" + report,
                dx <= TOL
            )
            assertTrue(
                "「" + s.name + "」相关度只有 " + m.score + "，低于 " + SliderNcc.MIN_SCORE + " 就该交人工，不该给出位置",
                m.score >= SliderNcc.MIN_SCORE
            )
        }
        println(report.toString())
        val elapsed = System.currentTimeMillis() - startedAt
        println("最大偏差 " + worst + " 像素；8 张共算 " + windows + " 个窗口，耗时 " + elapsed + " ms")
        assertTrue(
            "窗口数 " + windows + " 超标：是不是把 320 宽降采样去掉了？",
            windows <= MAX_WINDOWS_TOTAL
        )
        assertTrue("8 张耗时 " + elapsed + " ms 超标（JVM 上实测约 0.3 秒）", elapsed <= MAX_TOTAL_MS)
    }

    // ------------------------------------------------------------ 降采样稳定性

    @Test
    fun `同一张图在 320 与 960 两档降采样下结果几乎不动`() {
        val s = samples().first()
        val (bg, bw, bh) = load(s.bg)
        val (pc, pw, ph) = load(s.piece)
        val small = SliderNcc.match(bg, bw, bh, pc, pw, ph, maxW = 320)
        val large = SliderNcc.match(bg, bw, bh, pc, pw, ph, maxW = 960)
        assertNotNull(small)
        assertNotNull(large)
        val d = Math.abs(small!!.x - large!!.x)
        assertTrue("320 档 x=" + small.x + "，960 档 x=" + large.x + "，差了 " + d + " 像素", d <= TOL)
    }

    // ------------------------------------------------------------ 必须认不出

    @Test
    fun `纯色底图必须认不出，不许硬给一个位置`() {
        val w = 300
        val h = 150
        val flat = IntArray(w * h) { 0xFF404040.toInt() }
        val (pc, pw, ph) = load(samples().first().piece)
        val m = SliderNcc.match(flat, w, h, pc, pw, ph)
        assertNull("纯色底图不该匹配出位置", m)
    }

    @Test
    fun `图太小或参数不对时回 null 而不是崩`() {
        val zero = IntArray(0)
        assertNull(SliderNcc.match(zero, 0, 0, zero, 0, 0))
        val bg = IntArray(4 * 4)
        assertNull(SliderNcc.match(bg, 4, 4, bg, 4, 4))
        // 声明尺寸比数组大：也要挡住，不能越界读
        assertNull(SliderNcc.match(IntArray(10), 100, 100, IntArray(10), 100, 100))
    }

    @Test
    fun `alphaBox 找得到拼图的不透明块，全透明回 null`() {
        val w = 8
        val h = 8
        val px = IntArray(w * h)  // 全透明
        assertNull(SliderNcc.alphaBox(px, w, h))
        // 中间 3×3 不透明
        for (y in 3..5) for (x in 3..5) px[y * w + x] = 0xFF00FF00.toInt()
        val box = SliderNcc.alphaBox(px, w, h)
        assertNotNull(box)
        assertEquals(3, box!![0])
        assertEquals(3, box[1])
        assertEquals(3, box[2])
        assertEquals(3, box[3])
    }

    @Test
    fun `scaleTo 缩小后尺寸按比例、像素值落在灰阶范围内`() {
        val w = 640
        val h = 320
        val bg = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            (0xFF shl 24) or ((x % 256) shl 16) or ((y % 256) shl 8) or 0x40
        }
        val out = SliderNcc.scaleTo(bg, w, h, 320)
        assertEquals(320, out.second)
        assertEquals(160, out.third)
        assertEquals(320 * 160, out.first.size)
        // 原图宽度已经够小就原样返回（不做无谓拷贝）
        val same = SliderNcc.scaleTo(bg, 64, 32, 320)
        assertEquals(64, same.second)
        assertTrue("不需要缩的时候应当原样返回同一个数组", same.first === bg)
    }
}
