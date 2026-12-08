package com.haut.assistant.ai

/**
 * **视频生成的时间轴与排版**（2026-12-02 用户要求「增加生成视频功能」）。
 *
 * ## 能做到什么、做不到什么
 * 本机没有「文生视频」的模型，但有 **MediaCodec 编码器**：
 * 把一串图片（工作区里的截图、`draw.image` 画好的图表、相册里选的照片）
 * 按时间轴排成一段 **H.264 MP4**，可以加标题与页码字幕。
 *
 * | 能做 | 做不到 |
 * | --- | --- |
 * | 图片序列 → MP4（每张停留 N 秒） | 生成画面内容（没有扩散模型） |
 * | 标题、页码、进度字幕 | 转场特效、配乐混流（那要另一套编码与音频管线） |
 * | 竖屏 / 横屏、10–30 fps | 超过 60 秒的长片（手机编码太慢，也没必要） |
 *
 * 这一层是**纯逻辑**（帧数、每帧该用哪张图、字幕文字、文件名），
 * 真正落像素在 `VideoTool`（MediaCodec + MediaMuxer）。分开的好处：
 * 时间轴算错不用上真机，单测就能钉住。
 */
object VideoSpec {

    /** 一段视频的排版参数。 */
    data class Plan(
        /** 图片路径（绝对路径；顺序就是播放顺序）。 */
        val images: List<String>,
        /** 每张图停留多少秒。 */
        val perImageSec: Int = 3,
        /** 帧率。手机编码 24–30 足够，越低越省电。 */
        val fps: Int = 24,
        val width: Int = 1080,
        val height: Int = 1920,
        /** 标题（空就不画）。 */
        val title: String = "",
        /** 要不要画「第 2/5 张」这种字幕。 */
        val caption: Boolean = true
    )

    const val MIN_PER_IMAGE_SEC = 1
    const val MAX_PER_IMAGE_SEC = 10
    const val MIN_FPS = 10
    const val MAX_FPS = 30
    const val MAX_IMAGES = 20
    const val MAX_SECONDS = 60

    /** 规范化：把越界参数夹到允许范围（不报错，只夹）。 */
    fun normalize(p: Plan): Plan = p.copy(
        perImageSec = p.perImageSec.coerceIn(MIN_PER_IMAGE_SEC, MAX_PER_IMAGE_SEC),
        fps = p.fps.coerceIn(MIN_FPS, MAX_FPS),
        width = p.width.coerceIn(240, 2160),
        height = p.height.coerceIn(240, 3840)
    )

    /** 校验：做不了就回一句人话。 */
    fun validate(p: Plan): String? {
        if (p.images.isEmpty()) return "要给图片（images 数组，每项一个路径或工作区文件名）。"
        if (p.images.size > MAX_IMAGES) return "最多 " + MAX_IMAGES + " 张图，现在有 " + p.images.size + " 张。"
        if (totalSeconds(p) > MAX_SECONDS) {
            return "总时长 " + totalSeconds(p) + " 秒，超过上限 " + MAX_SECONDS + " 秒（少放几张或缩短每张停留）。"
        }
        if (p.width % 2 != 0 || p.height % 2 != 0) return "宽高要是偶数（H.264 的要求）。"
        return null
    }

    fun totalSeconds(p: Plan): Int = p.images.size * p.perImageSec.coerceIn(MIN_PER_IMAGE_SEC, MAX_PER_IMAGE_SEC)

    /** 总帧数。 */
    fun frameCount(p: Plan): Int = totalSeconds(p) * p.fps.coerceIn(MIN_FPS, MAX_FPS)

    /** 第 [frame] 帧该显示第几张图（0 基）。越界夹到首尾。 */
    fun imageIndexAt(p: Plan, frame: Int): Int {
        if (p.images.isEmpty()) return 0
        val per = p.perImageSec.coerceIn(MIN_PER_IMAGE_SEC, MAX_PER_IMAGE_SEC) *
            p.fps.coerceIn(MIN_FPS, MAX_FPS)
        val idx = frame / per.coerceAtLeast(1)
        return idx.coerceIn(0, p.images.size - 1)
    }

    /** 第 [frame] 帧在这一张图里走到百分之几（0–1）。 */
    fun progressAt(p: Plan, frame: Int): Double {
        val per = (p.perImageSec.coerceIn(MIN_PER_IMAGE_SEC, MAX_PER_IMAGE_SEC) *
            p.fps.coerceIn(MIN_FPS, MAX_FPS)).coerceAtLeast(1)
        val inImage = frame % per
        return (inImage.toDouble() / per).coerceIn(0.0, 1.0)
    }

    /**
     * 字幕文字。
     *
     * @param frame 当前帧
     * @param titlePrefix 用户给的标题（会原样放在第一行）
     */
    fun captionAt(p: Plan, frame: Int, titlePrefix: String = ""): String {
        if (!p.caption) return titlePrefix.trim()
        val idx = imageIndexAt(p, frame) + 1
        val page = "第 " + idx + "/" + p.images.size + " 张"
        val head = titlePrefix.trim()
        return if (head.isEmpty()) page else head + "  ·  " + page
    }

    /** 输出文件名（`视频-20261202-101010.mp4`）。 */
    fun fileName(title: String, stamp: String): String {
        val base = title.trim().ifBlank { "视频" }
            .map { ch -> if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch }
            .joinToString("").take(20)
        return base + "-" + stamp + ".mp4"
    }

    /** 一次估算的码率（bps）：画面越大给得越多，1 Mbps–8 Mbps 之间。 */
    fun bitrateOf(p: Plan): Int {
        val px = p.width.toLong() * p.height.toLong()
        val raw = (px * p.fps * 0.12).toLong()
        return raw.coerceIn(1_000_000L, 8_000_000L).toInt()
    }

    /** 给人看的一句：`5 张图 · 每张 3 秒 · 24fps · 15 秒`。 */
    fun describe(p: Plan): String =
        p.images.size.toString() + " 张图 · 每张 " + p.perImageSec + " 秒 · " + p.fps + "fps · " +
            totalSeconds(p) + " 秒 · " + p.width + "×" + p.height
}
