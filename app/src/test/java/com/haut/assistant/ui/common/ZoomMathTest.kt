package com.haut.assistant.ui.common

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轨迹预览的缩放几何（`ui/common/ZoomMath.kt`）。
 *
 * 这三条算术只要错一条，用户就会觉得「放大以后图跑了」或者「拖不回来」：
 * - 缩放没夹住 ⇒ 缩到 0 画面全白、缩到无穷 `graphicsLayer` 直接坏掉；
 * - 锚点换算错 ⇒ 放大时想看的那块飞出屏幕；
 * - 平移没夹 ⇒ 能把图拖到只剩一个角。
 */
class ZoomMathTest {

    @Test
    fun `缩放夹在上下限之间`() {
        assertEquals(1f, ZoomMath.clampScale(1f), 1e-6f)
        assertEquals(0.6f, ZoomMath.clampScale(0.01f), 1e-6f)
        assertEquals(6f, ZoomMath.clampScale(999f), 1e-6f)
    }

    @Test
    fun `非有限值与负值不会把画面弄坏`() {
        assertEquals(1f, ZoomMath.clampScale(Float.NaN), 1e-6f)
        assertEquals(1f, ZoomMath.clampScale(Float.POSITIVE_INFINITY), 1e-6f)
        assertEquals(0.6f, ZoomMath.clampScale(-3f), 1e-6f)
    }

    @Test
    fun `上下限写反时退回一个安全区间`() {
        // max < min：把上界当 0.01 那样的下限处理，仍然给一个可用值，不抛异常
        val v = ZoomMath.clampScale(2f, min = 5f, max = 1f)
        assertEquals(5f, v, 1e-6f)
    }

    @Test
    fun `以锚点放大时锚点下的内容不动`() {
        // 内容中心在 (0,0)，锚点偏右 100 像素，放大一倍
        val anchor = Offset(100f, 0f)
        val moved = ZoomMath.zoomAround(Offset.Zero, 1f, 2f, anchor)
        // offset' = offset + anchor * (1 - 2) = (-100, 0)：向左挪，正好让锚点留在原地
        assertEquals(-100f, moved.x, 1e-4f)
        assertEquals(0f, moved.y, 1e-4f)
    }

    @Test
    fun `缩小时平移反向`() {
        val anchor = Offset(60f, -40f)
        val moved = ZoomMath.zoomAround(Offset.Zero, 2f, 1f, anchor)
        assertEquals(60f, moved.x, 1e-4f)
        assertEquals(-40f, moved.y, 1e-4f)
    }

    @Test
    fun `缩放不变时平移不变`() {
        val start = Offset(12f, -7f)
        val moved = ZoomMath.zoomAround(start, 1.5f, 1.5f, Offset(200f, 200f))
        assertEquals(start.x, moved.x, 1e-4f)
        assertEquals(start.y, moved.y, 1e-4f)
    }

    @Test
    fun `没放大时不许拖`() {
        val clamped = ZoomMath.clampOffset(Offset(120f, -120f), 1f, Offset(1000f, 600f))
        assertEquals(0f, clamped.x, 1e-4f)
        assertEquals(0f, clamped.y, 1e-4f)
    }

    @Test
    fun `放大一倍最多拖半个内容宽度`() {
        val size = Offset(1000f, 600f)
        val clamped = ZoomMath.clampOffset(Offset(9999f, -9999f), 2f, size)
        assertEquals(500f, clamped.x, 1e-4f)
        assertEquals(-300f, clamped.y, 1e-4f)
    }

    @Test
    fun `缩小状态下也不许拖`() {
        val clamped = ZoomMath.clampOffset(Offset(200f, 200f), 0.6f, Offset(1000f, 600f))
        assertEquals(0f, clamped.x, 1e-4f)
        assertEquals(0f, clamped.y, 1e-4f)
    }

    @Test
    fun `NaN 的平移量归零，不把画面甩出去`() {
        val clamped = ZoomMath.clampOffset(Offset(Float.NaN, Float.NaN), 2f, Offset(500f, 500f))
        assertEquals(0f, clamped.x, 1e-4f)
        assertEquals(0f, clamped.y, 1e-4f)
        assertTrue("夹取结果必须是有限数", clamped.x.isFinite() && clamped.y.isFinite())
    }
}
