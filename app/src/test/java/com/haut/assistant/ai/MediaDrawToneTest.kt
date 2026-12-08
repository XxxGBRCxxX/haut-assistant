package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.32.0：多模态（元数据/包络）、反推提示词、绘图规格、音频合成。 */
class MediaDrawToneTest {

    // ── MediaDig ──

    @Test
    fun `时间与大小说得清`() {
        assertEquals("0:00", MediaDig.clock(0))
        assertEquals("3:24", MediaDig.clock(204_000))
        assertEquals("1:02:03", MediaDig.clock(3_723_000))
        assertEquals("512 B", MediaDig.sizeText(512))
        assertEquals("1 KB", MediaDig.sizeText(1024))
        assertTrue(MediaDig.sizeText(3L * 1024 * 1024).contains("MB"))
    }

    @Test
    fun `抽帧掐头去尾且不超过 12 张`() {
        val t = MediaDig.frameTimes(100_000, 4)
        assertEquals(4, t.size)
        assertTrue(t.first() >= 8_000)
        assertTrue(t.last() <= 92_000)
        assertEquals(12, MediaDig.frameTimes(100_000, 99).size)
        assertTrue(MediaDig.frameTimes(0, 5).isEmpty())
    }

    @Test
    fun `响度包络归一化，静音段是 0`() {
        val pcm = ShortArray(1000) { if (it < 500) 0 else 16000 }
        val env = MediaDig.envelope(pcm, 10)
        assertEquals(10, env.size)
        assertTrue(env.take(5).all { it == 0 })
        assertEquals(100, env.last())
        assertEquals(0.5, MediaDig.silenceRatio(env, 10), 0.001)
    }

    @Test
    fun `音频结论只说能证明的`() {
        val quiet = List(20) { 0 }
        assertTrue(MediaDig.audioVerdict(quiet).contains("安静"))
        val steady = List(20) { 70 }
        assertTrue(MediaDig.audioVerdict(steady).contains("起伏很小"))
        assertTrue(MediaDig.audioVerdict(emptyList()).contains("没解出音频"))
        assertTrue(MediaDig.HONEST_LIMIT.contains("没有语音转文字"))
    }

    @Test
    fun `包络小图长度与段数一致`() {
        val env = listOf(0, 50, 100, 20)
        assertEquals(4, MediaDig.sparkline(env).length)
    }

    // ── PromptBack ──

    @Test
    fun `颜色与明暗判得对`() {
        assertEquals("近白", PromptBack.colorName(0xFFFFFF))
        assertEquals("近黑", PromptBack.colorName(0x000000))
        assertEquals("红", PromptBack.colorName(0xFF0000))
        assertEquals("绿", PromptBack.colorName(0x00FF00))
        assertEquals("蓝", PromptBack.colorName(0x0000FF))
        assertEquals("暗调", PromptBack.toneOf(30))
        assertEquals("明亮", PromptBack.toneOf(200))
        assertEquals("长竖构图（手机全屏）", PromptBack.aspectOf(1080, 1920))
        assertEquals("竖幅", PromptBack.aspectOf(1080, 1440))
        assertEquals("超宽横构图", PromptBack.aspectOf(1920, 1080))
        assertEquals("横幅", PromptBack.aspectOf(1600, 1200))
    }

    @Test
    fun `图片提示词只写调性，不编内容`() {
        val facts = PromptBack.ImageFacts(
            1080, 1920, 40, 70, listOf(0x101040, 0xFF8030), 30
        )
        val p = PromptBack.imagePrompt(facts)
        assertTrue(p.contains("1080×1920"))
        assertTrue(p.contains("暗调"))
        assertTrue(p.contains("不含画面内容"))
    }

    @Test
    fun `文本提示词能认体裁与人称`() {
        val novel = "“你来了。”他说。“嗯。”我坐下。“今天怎么样？”他问。“还行。”我说。“那作业呢？”" +
            "“写完了。”我抬头看他。“真的？”他笑了。“真的。”我把本子推过去。"
        val facts = PromptBack.textFacts(novel)
        assertTrue(facts.dialogueRatio > 0)
        assertTrue(PromptBack.genreOf(facts).contains("对话"))
        val p = PromptBack.textPrompt(novel)
        assertTrue(p.contains("照着下面的写法"))
        assertTrue(p.contains("人称"))
    }

    @Test
    fun `音视频提示词带响度走势与边界说明`() {
        val p = PromptBack.mediaPrompt("a.mp4", MediaDig.Kind.VIDEO, 30_000, listOf(10, 60, 90, 30), 4)
        assertTrue(p.contains("分镜"))
        assertTrue(p.contains("不要编画面内容"))
    }

    @Test
    fun `什么都不给时说清楚要什么`() {
        assertTrue(PromptBack.reverse("x.png").contains("得给我"))
    }

    // ── DrawSpec ──

    @Test
    fun `刻度取整齐的数`() {
        assertEquals(100.0, DrawSpec.niceMax(listOf(88.0)), 0.001)
        assertEquals(1.0, DrawSpec.niceMax(emptyList()), 0.001)
        assertEquals(5, DrawSpec.ticks(4.0).size)
    }

    @Test
    fun `柱子的高度按比例，全 0 不炸`() {
        val bars = DrawSpec.bars(listOf(10.0, 20.0), 20.0)
        assertEquals(2, bars.size)
        assertEquals(0.5f, bars[0][1], 0.001f)
        assertEquals(0f, bars[1][1], 0.001f)
        assertTrue(DrawSpec.bars(listOf(0.0), 0.0).isNotEmpty())
    }

    @Test
    fun `折线的点从左上到右上`() {
        val pts = DrawSpec.linePoints(listOf(0.0, 5.0, 10.0), 10.0)
        assertEquals(0f, pts.first().first, 0.001f)
        assertEquals(1f, pts.first().second, 0.001f)
        assertEquals(0f, pts.last().second, 0.001f)
    }

    @Test
    fun `饼图角度加起来 360，全 0 画不出来`() {
        val slices = DrawSpec.pieSlices(listOf(1.0, 1.0, 2.0))
        assertEquals(360f, slices.last()[1], 0.01f)
        assertTrue(DrawSpec.pieSlices(listOf(0.0, 0.0)).isEmpty())
        assertEquals("50%", DrawSpec.percentText(1.0, listOf(1.0, 1.0)))
    }

    @Test
    fun `数据对不上直接说，不画半张图`() {
        val bad = DrawSpec.Chart(DrawSpec.Kind.BARS, "分", listOf("a"), listOf(1.0, 2.0))
        assertNotNull(DrawSpec.validate(bad))
        val ok = DrawSpec.Chart(DrawSpec.Kind.BARS, "分", listOf("a"), listOf(1.0))
        assertNull(DrawSpec.validate(ok))
        assertNotNull(DrawSpec.validate(DrawSpec.Chart(DrawSpec.Kind.PIE, "p", listOf("a"), listOf(-1.0))))
    }

    @Test
    fun `文件名带类型与时间戳`() {
        val n = DrawSpec.fileName("各科成绩", DrawSpec.Kind.BARS, "20261202-101010")
        assertTrue(n.contains("柱状图"))
        assertTrue(n.endsWith(".png"))
        assertTrue(!n.contains("/"))
    }

    // ── ToneSpec ──

    @Test
    fun `音名换算频率是对的`() {
        assertEquals(440.0, ToneSpec.freqOf("A4")!!, 0.01)
        assertEquals(261.63, ToneSpec.freqOf("C4")!!, 0.1)
        assertEquals(880.0, ToneSpec.freqOf("A5")!!, 0.01)
        assertEquals(0.0, ToneSpec.freqOf("R")!!, 0.001)
        assertNull(ToneSpec.freqOf("H9"))
    }

    @Test
    fun `旋律解析认毫秒，坏输入回 null`() {
        val notes = ToneSpec.parseMelody("C4:200 E4:200 G4:400")!!
        assertEquals(3, notes.size)
        assertEquals(800, ToneSpec.durationMs(notes))
        assertNull(ToneSpec.parseMelody("乱七八糟"))
        assertNull(ToneSpec.parseMelody("C4:0"))
    }

    @Test
    fun `WAV 头是标准的 44 字节 + 双倍采样`() {
        val pcm = ShortArray(100) { 1000 }
        val wav = ToneSpec.wav(pcm)
        assertEquals(44 + 200, wav.size)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wav.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("data", String(wav.copyOfRange(36, 40), Charsets.US_ASCII))
    }

    @Test
    fun `合成出来的采样数与时长对得上，且有声音`() {
        val pcm = ToneSpec.render(listOf(ToneSpec.Note(440.0, 100)), ToneSpec.Wave.SINE)
        assertEquals(ToneSpec.SAMPLE_RATE * 100 / 1000, pcm.size)
        assertTrue(pcm.any { it.toInt() != 0 })
    }

    @Test
    fun `节拍器与预设都拿得到`() {
        assertTrue(ToneSpec.metronome(90, 2).isNotEmpty())
        assertNotNull(ToneSpec.preset("done"))
        assertNull(ToneSpec.preset("不存在"))
        assertTrue(ToneSpec.noise(1).any { it.toInt() != 0 })
    }
}
