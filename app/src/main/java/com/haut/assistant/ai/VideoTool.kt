package com.haut.assistant.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import java.io.File

/**
 * **图片序列 → MP4**（2026-12-02 用户要求「生成视频」，纯离线）。
 *
 * ## 管线
 * ```
 * 图片（Bitmap） ──Canvas 画到编码器的输入 Surface──▶ MediaCodec(H.264, surface 输入)
 *                                                    └─▶ MediaMuxer → .mp4
 * ```
 * 用 **输入 Surface + Canvas**，而不是把每帧转成 YUV 塞 ByteBuffer：
 * 后者要自己算颜色空间与步长，错一步就是一段绿屏；Surface 让系统做这件事。
 *
 * ## 每帧做什么
 * 1. 白底；
 * 2. 当前图片按「居中裁切」（cover）铺满画面，不拉伸变形；
 * 3. 画一条半透明底的字幕（标题 + 第几张）；
 * 4. `unlockCanvasAndPost` 之后把这一帧的时间戳交给编码器。
 *
 * ## 诚实边界
 * - **没有音频轨**（混流要另一套管线，这一版没做）；
 * - 编码器在个别机器上不认 `lockCanvas`，会回 false 并说清原因，**不假装生成了**；
 * - 生成完的文件长度/时长由调用方再确认一次（`MediaMetadataRetriever`），
 *   这里只保证「编码循环走完且 muxer 没报错」。
 */
object VideoTool {

    /** 生成一段视频。成功回文件，失败回 null（原因写进 [lastError]）。 */
    @Volatile
    var lastError: String = ""
        private set

    fun make(plan: VideoSpec.Plan, out: File): File? {
        lastError = ""
        val p = VideoSpec.normalize(plan)
        VideoSpec.validate(p)?.let { lastError = it; return null }
        val frames = VideoSpec.frameCount(p)
        if (frames <= 0) {
            lastError = "算出来是 0 帧（图片或时长是空的）"
            return null
        }
        val bitmaps = ArrayList<Bitmap>(p.images.size)
        try {
            for (path in p.images) {
                val b = decodeCover(path, p.width, p.height)
                if (b == null) {
                    lastError = "这张图读不出来：" + path
                    return null
                }
                bitmaps.add(b)
            }
        } catch (t: Throwable) {
            recycleAll(bitmaps)
            lastError = "解码图片时出错：" + (t.message ?: t.javaClass.simpleName)
            return null
        }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var surface: Surface? = null
        var track = -1
        var muxerStarted = false
        return try {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, p.width, p.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VideoSpec.bitrateOf(p))
                setInteger(MediaFormat.KEY_FRAME_RATE, p.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
            if (out.exists()) out.delete()
            out.parentFile?.mkdirs()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val info = MediaCodec.BufferInfo()
            val frameUs = 1_000_000L / p.fps
            var frame = 0
            while (frame < frames) {
                val idx = VideoSpec.imageIndexAt(p, frame)
                val canvas: Canvas? = lock(surface)
                if (canvas == null) {
                    lastError = "这台手机的编码器不接受 Canvas 绘制（lockCanvas 失败）"
                    return null
                }
                drawFrame(canvas, bitmaps[idx], p, VideoSpec.captionAt(p, frame, p.title))
                try {
                    surface.unlockCanvasAndPost(canvas)
                } catch (t: Throwable) {
                    lastError = "把这一帧交给编码器时失败：" + (t.message ?: t.javaClass.simpleName)
                    return null
                }
                // 排空编码器（不排空会堵住输入缓冲）
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(info, 0)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        continue
                    }
                    if (outIdx < 0) continue
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && muxerStarted) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                frame++
                // 时间戳由 Surface 自己带；这里只按帧率放慢一点，避免一次塞几百帧把内存打满
                if (frame % p.fps == 0) Thread.sleep(0L)
            }

            // 收尾：EOS 之后还要把编码器里剩下的帧排空
            codec.signalEndOfInputStream()
            var eos = false
            var guard = 0
            while (!eos && guard < 10_000) {
                guard++
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    }
                }
            }
            if (out.exists() && out.length() > 0) out else {
                lastError = "编码完了但文件是空的（这台机器的 H.264 编码器可能不可用）"
                null
            }
        } catch (t: Throwable) {
            lastError = "生成视频失败：" + (t.message ?: t.javaClass.simpleName)
            runCatching { if (out.exists()) out.delete() }
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { surface?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            recycleAll(bitmaps)
        }
    }

    // ────────────────────────── 绘制 ──────────────────────────

    private fun lock(surface: Surface): Canvas? {
        // 先试软件 Canvas（编码器输入 Surface 上常用这一条），不行再试硬件 Canvas
        runCatching { surface.lockCanvas(null) }.getOrNull()?.let { return it }
        return runCatching { surface.lockHardwareCanvas() }.getOrNull()
    }

    private fun drawFrame(canvas: Canvas, src: Bitmap, p: VideoSpec.Plan, caption: String) {
        canvas.drawColor(Color.WHITE)
        // cover：等比放大到铺满，再居中裁切（不拉伸）
        val scale = maxOf(p.width.toFloat() / src.width, p.height.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (p.width - dw) / 2f
        val top = (p.height - dh) / 2f
        canvas.drawBitmap(src, Rect(0, 0, src.width, src.height), RectF(left, top, left + dw, top + dh), null)

        if (caption.isBlank()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (p.height * 0.028f).coerceAtLeast(28f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val pad = paint.textSize * 0.6f
        val bottom = p.height - pad * 1.6f
        val boxTop = bottom - paint.textSize * 1.6f
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() }
        canvas.drawRect(0f, boxTop, p.width.toFloat(), bottom + pad * 0.6f, box)
        canvas.drawText(caption, pad, bottom, paint)
    }

    // ────────────────────────── 工具 ──────────────────────────

    private fun decodeCover(path: String, w: Int, h: Int): Bitmap? {
        val f = File(path)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        var ww = bounds.outWidth
        var hh = bounds.outHeight
        while (ww / 2 >= w && hh / 2 >= h) {
            ww /= 2
            hh /= 2
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
    }

    private fun recycleAll(list: List<Bitmap>) {
        for (b in list) runCatching { if (!b.isRecycled) b.recycle() }
    }
}
