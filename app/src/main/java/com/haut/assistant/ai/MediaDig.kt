package com.haut.assistant.ai

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * **多模态的「看得懂」那一半**（2026-12-02 用户要求「多模态：尝试适配视频/音频等识别」）。
 *
 * ## 只用 DeepSeek + Android API，这条线的诚实边界
 * 工大那套模型**只吃文字**（图片能不能看取决于学校那台 Dify，本机管不了）；DeepSeek 官方接口
 * 也没有公开的语音/视频识别。所以这里不做「假装看懂」，只做**Android 自己就能拿到的事实**：
 *
 * | 输入 | 拿到什么 | 靠什么 |
 * | --- | --- | --- |
 * | 音频 | 时长、采样率、声道、**响度包络**（是否有人说话 / 有没有大段静音 / 有没有爆音） | `MediaExtractor` + `MediaCodec` 解 PCM |
 * | 视频 | 时长、分辨率、帧率、码率 + **均匀抽帧**（抽出来的图当附件，模型看不看得了由上游决定） | `MediaMetadataRetriever` |
 * | 图片 | 尺寸 + 主色/亮度/对比度（[PromptBack] 用） | `Bitmap` |
 *
 * **不做**：语音转文字（Android 没有离线文件 ASR 的公开 API，`SpeechRecognizer` 只吃麦克风）、
 * 视频内容理解、音频事件分类（警笛/掌声）—— 这些都会在工具回话里明说做不到。
 *
 * 纯逻辑，零 android 依赖（解 PCM 那段在 `MediaDigTool`）。
 */
object MediaDig {

    /** 媒体类型。 */
    enum class Kind { AUDIO, VIDEO, IMAGE, OTHER }

    fun kindOf(name: String, mime: String = ""): Kind {
        val n = name.substringAfterLast('.', "").lowercase()
        val m = mime.lowercase()
        return when {
            n in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr", "wma") ||
                m.startsWith("audio/") -> Kind.AUDIO
            n in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "flv", "ts") ||
                m.startsWith("video/") -> Kind.VIDEO
            n in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic") ||
                m.startsWith("image/") -> Kind.IMAGE
            else -> Kind.OTHER
        }
    }

    /** `03:24` / `1:02:03`。 */
    fun clock(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        fun two(v: Long) = (if (v < 10) "0" else "") + v
        return if (h > 0) h.toString() + ":" + two(m) + ":" + two(s) else m.toString() + ":" + two(s)
    }

    fun sizeText(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> bytes.toString() + " B"
    }

    /**
     * 均匀抽帧的时刻（毫秒）。
     *
     * 掐头去尾各 8%：视频头尾常有黑场/片头，抽到就是浪费。
     * `n` 夹在 1..12（12 张图已经够模型看个大概，也够上传限额）。
     */
    fun frameTimes(durationMs: Long, n: Int): List<Long> {
        if (durationMs <= 0) return emptyList()
        val count = n.coerceIn(1, 12)
        val start = (durationMs * 0.08).toLong()
        val end = (durationMs * 0.92).toLong().coerceAtLeast(start + 1)
        if (count == 1) return listOf((start + end) / 2)
        val step = (end - start) / (count - 1).coerceAtLeast(1)
        return (0 until count).map { start + step * it }
    }

    /**
     * 16 位单声道 PCM 的**响度包络**（0–100）。
     *
     * 按 [windows] 段切，每段取 RMS 再归一化到「最响那段 = 100」。
     * 空数组回空表（不编 0）。
     */
    fun envelope(pcm: ShortArray, windows: Int = 24): List<Int> {
        if (pcm.isEmpty() || windows <= 0) return emptyList()
        val w = (pcm.size / windows).coerceAtLeast(1)
        val raw = ArrayList<Double>(windows)
        var i = 0
        while (i < pcm.size) {
            val end = (i + w).coerceAtMost(pcm.size)
            var sum = 0.0
            for (k in i until end) {
                val v = pcm[k].toDouble() / 32768.0
                sum += v * v
            }
            raw.add(sqrt(sum / (end - i).coerceAtLeast(1)))
            i = end
        }
        val peak = raw.maxOrNull() ?: 0.0
        if (peak <= 0.0) return raw.map { 0 }
        return raw.map { (it / peak * 100).toInt().coerceIn(0, 100) }
    }

    /** 静音占比（包络低于 [threshold] 的段数比例）。 */
    fun silenceRatio(env: List<Int>, threshold: Int = 12): Double {
        if (env.isEmpty()) return 0.0
        return env.count { it < threshold }.toDouble() / env.size
    }

    /**
     * 音频的一句话结论（**只说能证明的**）。
     *
     * 判据：静音占比 ≥ 70% → 大半是空白；包络起伏大（标准差高）且中段有连续高段 → 像有人在说话；
     * 起伏很小、从头到尾都很满 → 像音乐/环境声。**不下「是男声/女声」这种没有依据的结论。**
     */
    fun audioVerdict(env: List<Int>): String {
        if (env.isEmpty()) return "没解出音频（可能是视频里没有音轨，或者格式解不开）"
        val silent = silenceRatio(env)
        val avg = env.average()
        val variance = env.map { (it - avg) * (it - avg) }.average()
        val sd = sqrt(variance)
        val sb = StringBuilder()
        sb.append(if (silent >= 0.7) "大部分时间是安静的（静音约 " + (silent * 100).toInt() + "%）"
        else if (silent >= 0.35) "有明显的停顿（静音约 " + (silent * 100).toInt() + "%）"
        else "几乎一直有声音")
        sb.append("；")
        sb.append(
            when {
                avg < 8 -> "整体很轻"
                avg < 25 -> "音量偏小"
                avg < 60 -> "音量正常"
                else -> "音量偏大"
            }
        )
        sb.append("，起伏").append(if (sd >= 22) "很大（像说话，一句一句的）" else if (sd >= 10) "中等" else "很小（像持续的背景声/音乐）")
        return sb.toString()
    }

    /** 包络画成一行小字（给模型看走势，不用图）。 */
    fun sparkline(env: List<Int>): String {
        if (env.isEmpty()) return ""
        val blocks = "▁▂▃▄▅▆▇█"
        return env.joinToString("") { v ->
            val idx = (v.coerceIn(0, 100) * (blocks.length - 1) / 100)
            blocks[idx].toString()
        }
    }

    /**
     * 探针结果（[MediaDigTool.probe] 产出、[summaryOf] 变成给模型看的文字）。
     *
     * @param facts 图片的可测量事实（只有图片才有；给 `prompt.back` 用）
     */
    data class Report(
        val name: String,
        val kind: Kind,
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
        val extra: Map<String, String> = emptyMap(),
        val audio: String = "",
        val env: List<Int> = emptyList(),
        val frames: List<String> = emptyList(),
        val facts: PromptBack.ImageFacts? = null
    )

    /** [Report] → 一段给模型看的话。 */
    fun summaryOf(r: Report): String = summary(
        name = r.name, kind = r.kind, durationMs = r.durationMs, width = r.width, height = r.height,
        extra = r.extra, audio = r.audio, env = r.env, frames = r.frames
    )

    /**
     * 探针结果的文本（工具回给模型的那一段）。
     */
    fun summary(
        name: String,
        kind: Kind,
        durationMs: Long,
        width: Int,
        height: Int,
        extra: Map<String, String> = emptyMap(),
        audio: String = "",
        env: List<Int> = emptyList(),
        frames: List<String> = emptyList(),
        note: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append("文件：").append(name).append("（").append(
            when (kind) {
                Kind.AUDIO -> "音频"
                Kind.VIDEO -> "视频"
                Kind.IMAGE -> "图片"
                Kind.OTHER -> "其它"
            }
        ).append("）\n")
        if (durationMs > 0) sb.append("时长：").append(clock(durationMs)).append("\n")
        if (width > 0 && height > 0) sb.append("画面：").append(width).append("×").append(height).append("\n")
        for ((k, v) in extra) if (v.isNotBlank()) sb.append(k).append("：").append(v).append("\n")
        if (audio.isNotBlank()) sb.append("音频：").append(audio).append("\n")
        if (env.isNotEmpty()) sb.append("响度：").append(sparkline(env)).append("\n")
        if (frames.isNotEmpty()) {
            sb.append("抽帧：").append(frames.size).append(" 张\n")
            for (f in frames.take(12)) sb.append("· ").append(f).append("\n")
        }
        if (note.isNotBlank()) sb.append(note.trim()).append("\n")
        return sb.toString().trim()
    }

    /**
     * 给模型的一句「你要怎么用这些事实」。
     *
     * 本机不会把音视频变成文字；模型拿到的是元数据 + 包络 + 抽出来的图。
     * **它要是被问「这段录音说了什么」，得直说听不出来** —— 这句写在这里，提示词里也写。
     */
    const val HONEST_LIMIT =
        "本机只能给时长、画面尺寸、响度走势与抽出来的图；**没有语音转文字**。" +
            "用户问「录音里说了什么」就直说听不出来，别编。"
}
