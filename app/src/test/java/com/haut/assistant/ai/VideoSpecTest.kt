package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.35.0：视频生成的时间轴（纯逻辑）。
 *
 * 真正编码在 `VideoTool`（要 MediaCodec），这里钉的是「算得对不对」：
 * 帧数、第 N 帧用哪张图、字幕、参数夹紧、文件名。
 */
class VideoSpecTest {

    private val five = VideoSpec.Plan(
        images = (1..5).map { "/sdcard/a$it.jpg" },
        perImageSec = 3, fps = 24, width = 1080, height = 1920, title = "演示"
    )

    @Test
    fun `帧数与总时长`() {
        assertEquals(15, VideoSpec.totalSeconds(five))
        assertEquals(15 * 24, VideoSpec.frameCount(five))
    }

    @Test
    fun `每张图按顺序平均分帧`() {
        // 3 秒 × 24fps = 每张 72 帧
        assertEquals(0, VideoSpec.imageIndexAt(five, 0))
        assertEquals(0, VideoSpec.imageIndexAt(five, 71))
        assertEquals(1, VideoSpec.imageIndexAt(five, 72))
        assertEquals(4, VideoSpec.imageIndexAt(five, 72 * 4 + 10))
        // 越界夹到最后一帧
        assertEquals(4, VideoSpec.imageIndexAt(five, 999_999))
    }

    @Test
    fun `单张图时任何帧都是它`() {
        val one = five.copy(images = listOf("/a.jpg"))
        assertEquals(0, VideoSpec.imageIndexAt(one, 0))
        assertEquals(0, VideoSpec.imageIndexAt(one, 71))
    }

    @Test
    fun `进度在零到一之间`() {
        assertEquals(0.0, VideoSpec.progressAt(five, 0), 0.001)
        assertTrue(VideoSpec.progressAt(five, 36) in 0.4..0.6)
        assertTrue(VideoSpec.progressAt(five, 71) <= 1.0)
    }

    @Test
    fun `字幕带标题与第几张`() {
        assertTrue(VideoSpec.captionAt(five, 0, "演示").contains("第 1/5 张"))
        assertTrue(VideoSpec.captionAt(five, 0, "演示").contains("演示"))
        assertTrue(VideoSpec.captionAt(five, 72, "").contains("第 2/5 张"))
        assertEquals("", VideoSpec.captionAt(five.copy(caption = false), 0, ""))
        assertEquals("演示", VideoSpec.captionAt(five.copy(caption = false), 0, "演示"))
    }

    @Test
    fun `参数被夹到允许范围`() {
        val weird = five.copy(perImageSec = 99, fps = 200, width = 3, height = 99999)
        val n = VideoSpec.normalize(weird)
        assertEquals(VideoSpec.MAX_PER_IMAGE_SEC, n.perImageSec)
        assertEquals(VideoSpec.MAX_FPS, n.fps)
        assertTrue(n.width >= 240)
        assertTrue(n.height <= 3840)
    }

    @Test
    fun `校验：空图、太多图、超时长、奇数宽都要拦`() {
        assertNotNull(VideoSpec.validate(five.copy(images = emptyList())))
        assertNotNull(VideoSpec.validate(five.copy(images = (1..21).map { "/x$it.jpg" })))
        assertNotNull(VideoSpec.validate(five.copy(images = (1..20).map { "/x$it.jpg" }, perImageSec = 10)))
        assertNotNull(VideoSpec.validate(five.copy(width = 1081)))
        assertNull(VideoSpec.validate(five))
    }

    @Test
    fun `码率在 1 到 8 Mbps 之间`() {
        assertTrue(VideoSpec.bitrateOf(five) in 1_000_000..8_000_000)
        val big = five.copy(width = 2160, height = 3840, fps = 30)
        assertEquals(8_000_000, VideoSpec.bitrateOf(big))
        val small = five.copy(width = 240, height = 240, fps = 10)
        assertEquals(1_000_000, VideoSpec.bitrateOf(small))
    }

    @Test
    fun `文件名去掉危险字符`() {
        val n = VideoSpec.fileName("a/b:c*?", "20261202-101010")
        assertTrue(n.endsWith(".mp4"))
        assertTrue(!n.contains("/"))
        assertTrue(!n.contains(":"))
        assertTrue(VideoSpec.fileName("", "s").startsWith("视频"))
    }

    @Test
    fun `描述一句话说清`() {
        val d = VideoSpec.describe(five)
        assertTrue(d.contains("5 张图"))
        assertTrue(d.contains("15 秒"))
        assertTrue(d.contains("1080×1920"))
    }
}
