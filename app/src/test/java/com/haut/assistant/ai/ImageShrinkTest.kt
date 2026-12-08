package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上传前压缩的两处纯逻辑（2026-12-01 用户要求「上传图片时自动压缩」）。
 *
 * 真正的压缩要用 Bitmap，只能在设备上跑；这里钉「采样倍数怎么算」与「哪些算图片」。
 */
class ImageShrinkTest {

    @Test
    fun `采样倍数只用二的幂，且长边压到上限以内`() {
        assertEquals("本来就小，不缩", 1, ImageShrink.sampleSizeOf(800, 600))
        assertEquals("刚好等于上限，也不缩", 1, ImageShrink.sampleSizeOf(1600, 900))
        // 4000x3000：除以 2 得 2000（还 > 1600），再除以 4 只剩 1000（< 1600）→ 取 2，
        // 剩下的零头由后面的 createScaledBitmap 精确缩到 1600
        assertEquals(2, ImageShrink.sampleSizeOf(4000, 3000))
        // 3000x2000：除以 2 就是 1500 ≤ 1600，所以不降采样
        assertEquals(1, ImageShrink.sampleSizeOf(3000, 2000))
        assertEquals(8, ImageShrink.sampleSizeOf(16000, 900))
        // 竖图看长边（高）
        assertEquals(2, ImageShrink.sampleSizeOf(3000, 4000))
        // 脏输入不许崩
        assertEquals(1, ImageShrink.sampleSizeOf(0, 0))
        assertEquals(1, ImageShrink.sampleSizeOf(-5, 100))
    }

    @Test
    fun `按 MIME 与扩展名判断是不是图片`() {
        assertTrue(ImageShrink.looksLikeImage("image/jpeg", null))
        assertTrue(ImageShrink.looksLikeImage("image/png", "x"))
        assertTrue(ImageShrink.looksLikeImage(null, "a.JPG"))
        assertTrue(ImageShrink.looksLikeImage("", "照片.webp"))
        assertFalse("PDF 不压", ImageShrink.looksLikeImage("application/pdf", "a.pdf"))
        assertFalse(ImageShrink.looksLikeImage(null, "note.txt"))
    }

    @Test
    fun `体积文案要写成人话`() {
        assertEquals("2.4 MB → 320 KB", ImageShrink.sizeText(2516582, 327680))
        assertEquals("800 KB → 90 KB", ImageShrink.sizeText(819200, 92160))
    }
}
