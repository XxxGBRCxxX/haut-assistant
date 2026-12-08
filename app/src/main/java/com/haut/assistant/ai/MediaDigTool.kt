package com.haut.assistant.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder

/**
 * **音视频/图片探针**（2026-12-02 用户要求「多模态：尝试适配视频/音频等识别」）。
 *
 * 只做 Android 自己能证明的事（判据与限制写在 [MediaDig] 的类头）：
 * - 元数据：时长 / 画面尺寸 / 码率 / 音轨有没有；
 * - 音频：解成 16 位单声道 PCM → 响度包络 → 「像说话 / 像音乐 / 大半空白」；
 * - 视频：均匀抽帧存成 JPG（界面会把它们当附件上传，模型看不看得了由上游决定）。
 *
 * **所有解码都夹在 runCatching 里**：解不开就返回空，让上层明说「这段解不开」，
 * 而不是把整个工具调用炸掉、或者拿 0 冒充「没声音」。
 */
object MediaDigTool {

    /** 一次最多解多少秒的音频（再长就只算前 3 分钟，够判断「有没有人说话」了）。 */
    private const val MAX_AUDIO_SEC = 180

    /** 视频最多抽几帧。 */
    private const val MAX_FRAMES = 6

    /**
     * 探测一个媒体文件。
     *
     * @param file 已经落到本地磁盘的文件（SAF 的先拷到缓存，见 [staged]）
     * @param frameDir 抽帧放哪儿
     */
    fun probe(file: File, frameDir: File): MediaDig.Report {
        val name = file.name
        val kind = MediaDig.kindOf(name)
        val mmr = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        val extra = LinkedHashMap<String, String>()
        try {
            runCatching { mmr.setDataSource(file.absolutePath) }
            durationMs = runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
            width = runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            }.getOrDefault(0)
            height = runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            }.getOrDefault(0)
            runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            }.getOrNull()?.let { extra["码率"] = (it / 1000).toString() + " kbps" }
            runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            }.getOrNull()?.let { extra["格式"] = it }
            runCatching {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            }.getOrNull()?.let { extra["有音轨"] = if (it == "yes") "有" else "没有" }

            if (kind == MediaDig.Kind.IMAGE) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (width <= 0) width = opts.outWidth
                if (height <= 0) height = opts.outHeight
            }
        } finally {
            runCatching { mmr.release() }
        }

        var audioNote = ""
        var env: List<Int> = emptyList()
        var frames: List<String> = emptyList()
        var facts: PromptBack.ImageFacts? = null

        when (kind) {
            MediaDig.Kind.AUDIO -> {
                val pcm = runCatching { decodePcm(file, MAX_AUDIO_SEC) }.getOrDefault(ShortArray(0))
                if (pcm.isEmpty()) {
                    audioNote = "这段音频解不开（编码不认，或者文件是坏的）"
                } else {
                    env = MediaDig.envelope(pcm, 28)
                    audioNote = MediaDig.audioVerdict(env) + "；解出 " + (pcm.size / 22050) + " 秒声音"
                }
            }
            MediaDig.Kind.VIDEO -> {
                val mmr2 = MediaMetadataRetriever()
                try {
                    runCatching { mmr2.setDataSource(file.absolutePath) }
                    if (!frameDir.isDirectory) frameDir.mkdirs()
                    for ((i, at) in MediaDig.frameTimes(durationMs, MAX_FRAMES).withIndex()) {
                        val bmp = runCatching {
                            mmr2.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }.getOrNull() ?: continue
                        val out = File(frameDir, "帧-" + (i + 1) + "-" + at + ".jpg")
                        runCatching {
                            FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                        }
                        bmp.recycle()
                        if (out.length() > 0) frames = frames + out.absolutePath
                    }
                } finally {
                    runCatching { mmr2.release() }
                }
                val pcm = runCatching { decodePcm(file, 30) }.getOrDefault(ShortArray(0))
                if (pcm.isNotEmpty()) {
                    env = MediaDig.envelope(pcm, 24)
                    audioNote = MediaDig.audioVerdict(env) + "（只听了前 30 秒）"
                } else {
                    audioNote = "没解出音轨（可能本来就没有声音）"
                }
            }
            MediaDig.Kind.IMAGE -> facts = imageFacts(file)
            else -> {}
        }

        return MediaDig.Report(
            name = name, kind = kind, durationMs = durationMs, width = width, height = height,
            extra = extra, audio = audioNote, env = env, frames = frames, facts = facts
        )
    }

    /**
     * 把「用户给的东西」弄成本地文件：给了绝对路径就用它，给了工作区名字就拷到缓存。
     *
     * 返回 null 表示找不到（上层要说清是哪种找不到）。
     */
    fun staged(ctx: Context, name: String, path: String): File? {
        if (path.isNotBlank()) {
            val f = File(path)
            if (f.isFile) return f
        }
        if (name.isBlank()) return null
        val direct = File(name)
        if (direct.isFile) return direct
        val tree = com.haut.assistant.data.prefs.Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return null
        val bytes = Workspace.readBytesIn(ctx, tree, "", name.trim().substringAfterLast('/'), 128 * 1024 * 1024)
            ?: return null
        val dir = File(ctx.cacheDir, "media").apply { mkdirs() }
        val out = File(dir, name.trim().substringAfterLast('/'))
        FileOutputStream(out).use { it.write(bytes) }
        return out
    }

    // ────────────────────────── 解码 ──────────────────────────

    /**
     * 解成 16 位 PCM（取第一路音轨、声道混成一路）。
     *
     * 全程 runCatching：某些机器上没这个解码器，直接回空数组，不抛。
     */
    fun decodePcm(file: File, maxSeconds: Int): ShortArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) return ShortArray(0)
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return ShortArray(0)
            val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else 1
            val want = rate * maxSeconds
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val out = ShortArray(want.coerceAtLeast(rate))
            var filled = 0
            val info = MediaCodec.BufferInfo()
            var eos = false
            var guard = 0
            while (!eos && filled < out.size && guard < 200000) {
                guard++
                val inIdx = codec.dequeueInputBuffer(8000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)
                    if (buf == null) {
                        eos = true
                    } else {
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 8000)
                if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val shorts = ShortArray(info.size / 2)
                        buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        var i = 0
                        while (i < shorts.size && filled < out.size) {
                            // 多声道就取第一声道（判断「有没有人说话」够用）
                            out[filled++] = shorts[i]
                            i += channels
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
            }
            return out.copyOf(filled)
        } catch (t: Throwable) {
            return ShortArray(0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    // ────────────────────────── 图片 ──────────────────────────

    /** 读一张图的可测量事实（尺寸、亮度、对比、主色、边缘密度）。解不出来回 null。 */
    fun imageFacts(file: File, maxSide: Int = 96): PromptBack.ImageFacts? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide) }
        val src = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val bmp = Bitmap.createScaledBitmap(src, maxSide, maxSide.coerceAtLeast(1) * src.height / src.width.coerceAtLeast(1), true)
        if (bmp !== src) src.recycle()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        var sum = 0.0
        val buckets = HashMap<Int, Int>()
        for (p in px) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            sum += (r * 299 + g * 587 + b * 114) / 1000.0
            val key = ((r / 48) shl 8) or ((g / 48) shl 4) or (b / 48)
            buckets[key] = (buckets[key] ?: 0) + 1
        }
        val mean = sum / px.size
        var varSum = 0.0
        for (p in px) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val l = (r * 299 + g * 587 + b * 114) / 1000.0
            varSum += (l - mean) * (l - mean)
        }
        val contrast = Math.sqrt(varSum / px.size).toInt()
        val palette = buckets.entries.sortedByDescending { it.value }.take(5).map { e ->
            val k = e.key
            val r = ((k shr 8) and 0xF) * 48 + 24
            val g = ((k shr 4) and 0xF) * 48 + 24
            val b = (k and 0xF) * 48 + 24
            (r shl 16) or (g shl 8) or b
        }
        var edges = 0
        var samples = 0
        for (y in 1 until h) {
            for (x in 1 until w) {
                val i = y * w + x
                val l = lum(px[i])
                val diff = kotlin.math.abs(l - lum(px[i - 1])) + kotlin.math.abs(l - lum(px[i - w]))
                samples++
                if (diff > 48) edges++
            }
        }
        PromptBack.ImageFacts(
            width = bounds.outWidth, height = bounds.outHeight,
            brightness = mean.toInt().coerceIn(0, 255), contrast = contrast.coerceIn(0, 255),
            palette = palette, edgePercent = if (samples == 0) 0 else edges * 100 / samples
        )
    }.getOrNull()

    private fun lum(p: Int): Int {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    private fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
        var s = 1
        var ww = w
        var hh = h
        while (ww / 2 >= maxSide && hh / 2 >= maxSide) {
            ww /= 2; hh /= 2; s *= 2
        }
        return s
    }
}
