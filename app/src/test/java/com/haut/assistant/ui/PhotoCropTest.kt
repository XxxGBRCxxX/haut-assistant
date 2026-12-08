package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PhotoCrop] 的纯逻辑单测：头像裁剪那一套换算**不碰任何 android 类**，
 * 所以屏幕上的手势算出来的位置可在这里一条条钉住。
 *
 * 钉的是三件事：
 * 1. 缩放的下限是「刚好铺满正方形框」（再小就露出白边），上限是不把马赛克放太大；
 * 2. 平移不能把图拖出框外（否则框里会出现空白，用户会以为是图坏了）；
 * 3. 框里那一块到底对应原图的哪些像素 —— 存下来的头像就是它，错一格就是错一格。
 *
 * 测试名一律用反引号包起来写中文描述，**不写半角冒号与斜杠**。
 */
class PhotoCropTest {

    // ------------------------------------------------------------ minScale

    @Test
    fun `铺满正方形框的倍数取长短边里更大的那个`() {
        // 横图：按宽算只铺到 0.24，按高算 0.48，取 0.48 才铺满
        assertEquals(0.48f, PhotoCrop.minScale(1000, 500, 240), 0.0001f)
        // 竖图同理
        assertEquals(0.48f, PhotoCrop.minScale(500, 1000, 240), 0.0001f)
        // 正方形图：两边一样
        assertEquals(2.4f, PhotoCrop.minScale(100, 100, 240), 0.0001f)
    }

    @Test
    fun `尺寸不合法时回一倍而不是除零`() {
        assertEquals(1f, PhotoCrop.minScale(0, 500, 240), 0.0001f)
        assertEquals(1f, PhotoCrop.minScale(500, 0, 240), 0.0001f)
        assertEquals(1f, PhotoCrop.minScale(500, 500, 0), 0.0001f)
        assertEquals(1f, PhotoCrop.minScale(-5, -5, -5), 0.0001f)
    }

    // ------------------------------------------------------------ clampScale

    @Test
    fun `缩放夹在铺满与最大倍数之间`() {
        val min = 0.5f
        assertEquals(min, PhotoCrop.clampScale(0.1f, min), 0.0001f)
        assertEquals(min, PhotoCrop.clampScale(min, min), 0.0001f)
        assertEquals(1.0f, PhotoCrop.clampScale(1.0f, min), 0.0001f)
        assertEquals(
            min * PhotoCrop.MAX_ZOOM_FACTOR,
            PhotoCrop.clampScale(100f, min),
            0.0001f
        )
    }

    @Test
    fun `缩放遇到认不出的数时回铺满那一档`() {
        assertEquals(0.5f, PhotoCrop.clampScale(Float.NaN, 0.5f), 0.0001f)
        // 铺满倍数本身不合法时退到 1 倍，不能把 NaN 传给图片尺寸
        assertEquals(1f, PhotoCrop.clampScale(2f, 0f), 0.0001f)
        assertEquals(1f, PhotoCrop.clampScale(2f, -1f), 0.0001f)
    }

    // ------------------------------------------------------------ clampOffset

    @Test
    fun `平移只能在图比框多出来的那半边里挪`() {
        // 图显示成 480、框 240：每个方向各有 ±120 的余量
        assertEquals(120f, PhotoCrop.clampOffset(500f, 480f, 240f), 0.0001f)
        assertEquals(-120f, PhotoCrop.clampOffset(-500f, 480f, 240f), 0.0001f)
        assertEquals(30f, PhotoCrop.clampOffset(30f, 480f, 240f), 0.0001f)
        assertEquals(0f, PhotoCrop.clampOffset(0f, 480f, 240f), 0.0001f)
    }

    @Test
    fun `图不比框大时一点都不许挪`() {
        assertEquals(0f, PhotoCrop.clampOffset(50f, 200f, 240f), 0.0001f)
        assertEquals(0f, PhotoCrop.clampOffset(-50f, 240f, 240f), 0.0001f)
        assertEquals(0f, PhotoCrop.clampOffset(Float.NaN, 480f, 240f), 0.0001f)
    }

    // ------------------------------------------------------------ cropSource

    @Test
    fun `横图铺满时裁的是中间那一块正方形`() {
        // 1000x500 的图按 0.48 铺满 240 的框：框对应原图 500x500，居中 => 左 250、上 0
        val one = PhotoCrop.cropSource(1000, 500, 240, 0.48f, 0f, 0f)
        assertEquals(PhotoCrop.Src(250, 0, 500), one)
    }

    @Test
    fun `竖图铺满时裁的也是中间那一块`() {
        val one = PhotoCrop.cropSource(500, 1000, 240, 0.48f, 0f, 0f)
        assertEquals(PhotoCrop.Src(0, 250, 500), one)
    }

    @Test
    fun `拖到边上时裁的那块被夹在图内`() {
        val right = PhotoCrop.cropSource(1000, 500, 240, 0.48f, 5000f, 0f)
        assertEquals(0, right.left)
        assertEquals(500, right.size)
        val left = PhotoCrop.cropSource(1000, 500, 240, 0.48f, -5000f, 0f)
        assertEquals(1000 - 500, left.left)
        val down = PhotoCrop.cropSource(500, 1000, 240, 0.48f, 0f, 5000f)
        assertEquals(0, down.top)
        val up = PhotoCrop.cropSource(500, 1000, 240, 0.48f, 0f, -5000f)
        assertEquals(1000 - 500, up.top)
    }

    @Test
    fun `放大之后裁的那块更小`() {
        val wide = PhotoCrop.cropSource(1000, 1000, 240, 0.24f, 0f, 0f)
        assertEquals(1000, wide.size)
        val zoomed = PhotoCrop.cropSource(1000, 1000, 240, 0.48f, 0f, 0f)
        assertEquals(500, zoomed.size)
        assertEquals(250, zoomed.left)
        assertEquals(250, zoomed.top)
    }

    @Test
    fun `裁的方块不会越出原图`() {
        // 框比原图还大时（倍数不合法/图特别小），最多只能裁整张
        val one = PhotoCrop.cropSource(100, 100, 240, 2.4f, 0f, 0f)
        assertEquals(PhotoCrop.Src(0, 0, 100), one)
        assertTrue(one.left + one.size <= 100)
        assertTrue(one.top + one.size <= 100)
    }

    @Test
    fun `裁的方块让出界时也不许出现负的边长`() {
        val one = PhotoCrop.cropSource(300, 200, 240, 0.8f, 999f, -999f)
        assertTrue(one.left >= 0)
        assertTrue(one.top >= 0)
        assertTrue(one.size >= 1)
        assertTrue(one.left + one.size <= 300)
        assertTrue(one.top + one.size <= 200)
    }

    @Test
    fun `尺寸不合法时回一个空的方块而不是崩`() {
        assertEquals(PhotoCrop.Src(0, 0, 0), PhotoCrop.cropSource(0, 500, 240, 1f, 0f, 0f))
        assertEquals(PhotoCrop.Src(0, 0, 0), PhotoCrop.cropSource(500, 500, 0, 1f, 0f, 0f))
    }

    // ------------------------------------------------------------ outSize

    @Test
    fun `存下来的头像最长边不超过上限`() {
        assertEquals(512, PhotoCrop.outSize(1000, 512))
        assertEquals(512, PhotoCrop.outSize(513, 512))
        assertEquals(512, PhotoCrop.outSize(512, 512))
        assertEquals(300, PhotoCrop.outSize(300, 512))
    }

    @Test
    fun `上限不合法时不放大也不缩小`() {
        assertEquals(0, PhotoCrop.outSize(0, 512))
        assertEquals(0, PhotoCrop.outSize(-1, 512))
        assertEquals(300, PhotoCrop.outSize(300, 0))
    }

    // ------------------------------------------------------------ sampleSize

    @Test
    fun `降采样取 2 的幂且让长边不超过上限的两倍`() {
        assertEquals(4, PhotoCrop.sampleSize(4000, 3000, 512))
        assertEquals(2, PhotoCrop.sampleSize(1024, 768, 512))
        assertEquals(1, PhotoCrop.sampleSize(600, 400, 512))
        assertEquals(1, PhotoCrop.sampleSize(1000, 800, 512))
        assertEquals(1, PhotoCrop.sampleSize(512, 512, 512))
    }

    @Test
    fun `解码后长边落在上限的一倍到两倍之间`() {
        for (side in listOf(513, 700, 1024, 1025, 2048, 4096, 12288)) {
            val s = PhotoCrop.sampleSize(side, side, 512)
            val decoded = side / s
            assertTrue("边长 " + side + " 降采样 " + s + " 之后是 " + decoded, decoded < 512 * 2)
            assertTrue("边长 " + side + " 降采样 " + s + " 之后是 " + decoded, decoded >= 512)
        }
    }

    @Test
    fun `尺寸不合法时不降采样`() {
        assertEquals(1, PhotoCrop.sampleSize(0, 500, 512))
        assertEquals(1, PhotoCrop.sampleSize(500, 0, 512))
        assertEquals(1, PhotoCrop.sampleSize(500, 500, 0))
    }
}
