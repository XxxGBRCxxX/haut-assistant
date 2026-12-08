package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滑块的模板匹配（`run/SlideMatch.kt`）——2026-11-19 重构后。
 *
 * 用**人造像素**验：造一张有花纹的背景，从它上面抠一块当模板，看能不能找回去。
 */
class SlideMatchTest {

    /**
     * 造一张**位置唯一**的背景。
     *
     * 第一版用的是 `(x*3 + y*7) % 200` —— 那是**周期图案**，同一个值会在好几处重复出现，
     * 于是「最像的位置」有多个、测试必然飘。改成用乘法与异或混出来的伪随机，
     * 保证每一小块的花纹都不一样。
     */
    private fun patterned(w: Int, h: Int): IntArray {
        // 完全随机的灰度：保证任意一小块的花纹都不一样。
        // 试过「公式混出来」的伪随机（乘法+异或）—— 相邻像素太像，匹配还是会飘到别处。
        val rnd = java.util.Random(42L)
        return IntArray(w * h) {
            val g = 20 + rnd.nextInt(200)
            0xFF000000.toInt() or (g shl 16) or (g shl 8) or g
        }
    }

    /** 从 [src] 上抠一块（[tx],[ty] 起，[tw]×[th]），其余透明。 */
    private fun cut(src: IntArray, w: Int, h: Int, tx: Int, ty: Int, tw: Int, th: Int): IntArray {
        val out = IntArray(w * h) { 0 }
        for (y in 0 until th) {
            for (x in 0 until tw) {
                out[(ty + y) * w + (tx + x)] = src[(ty + y) * w + (tx + x)]
            }
        }
        return out
    }

    @Test
    fun `能从背景上找回抠出来的那块`() {
        val w = 200; val h = 120
        val bg = patterned(w, h)
        val pc = cut(bg, w, h, tx = 130, ty = 40, tw = 40, th = 40)
        val r = SlideMatch.find(bg, w, h, pc, w, h)
        assertTrue("应找到", r != null)
        assertEquals("x 应回到 130", 130, r!![0])
        assertEquals("y 应回到 40", 40, r[1])
    }

    @Test
    fun `缺口在左边也找得到`() {
        val w = 200; val h = 120
        val bg = patterned(w, h)
        val pc = cut(bg, w, h, tx = 20, ty = 30, tw = 36, th = 36)
        val r = SlideMatch.find(bg, w, h, pc, w, h)
        assertTrue("应找到", r != null)
        assertTrue("x 应接近 20，实际 " + r!![0], Math.abs(r[0] - 20) <= 2)
    }

    @Test
    fun `alpha 包围盒能量出透明区里那一块`() {
        val w = 100; val h = 80
        val bg = patterned(w, h)
        val pc = cut(bg, w, h, tx = 40, ty = 20, tw = 30, th = 25)
        val box = SlideMatch.opaqueBox(pc, w, h)
        assertTrue("应量出包围盒", box != null)
        assertEquals(40, box!![0])
        assertEquals(20, box[1])
        assertEquals(69, box[2])
        assertEquals(44, box[3])
    }

    @Test
    fun `全透明的模板回 null`() {
        val w = 100; val h = 80
        val bg = patterned(w, h)
        assertNull(SlideMatch.find(bg, w, h, IntArray(w * h), w, h))
    }

    @Test
    fun `模板比背景还大就回 null`() {
        val w = 50; val h = 40
        val bg = patterned(w, h)
        val pc = patterned(200, 200)
        assertNull(SlideMatch.find(bg, w, h, pc, 200, 200))
    }

    @Test
    fun `参数不合法回 null`() {
        assertNull(SlideMatch.find(IntArray(0), 0, 0, IntArray(0), 0, 0))
    }
}