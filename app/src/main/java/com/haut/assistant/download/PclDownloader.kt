package com.haut.assistant.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 多线程分段下载器（按 PCL-CE 的 `AdaptiveRangeDownloader` 的思路做的，2026-10-23）。
 *
 * 参考的是 PCL-CE 里那几个常量与策略，不是照抄代码（它是 C#/WPF，这里是 Kotlin/Android）：
 *
 * | PCL-CE | 这里 | 说明 |
 * | --- | --- | --- |
 * | `SmallFileThreshold = 4 MiB` | 同 | 小于它直接单流，不做 Range 探测 |
 * | `TargetSegmentSize = 8 MiB` | 同 | 初始分段大小 |
 * | `MaxSegmentCount = 1024` | 同 | 段数上限 |
 * | `BufferSize = 64 KiB` | 同 | 读写缓冲 |
 * | 慢连接检测（8 秒 < 50 KB/s 且剩余 > 1 MiB 就拆段） | 同 | 拆成两半塞回队列 |
 * | 每段最多重试 2 次、退避 250–1000ms | 同 | |
 * | 先 `SetLength` 预分配、最后校验写入字节数 | 同 | 不完整就报错，不冒充成功 |
 *
 * 写盘方式：先写 `<目标>.part`，用 `RandomAccessFile.seek` 按段偏移写；全部完成后改名成目标文件。
 * 这样取消/失败时删掉 `.part` 即可，不会留下半个文件冒充成品。
 */
object PclDownloader {

    private const val SMALL_FILE_THRESHOLD = 4L * 1024 * 1024
    private const val TARGET_SEGMENT = 8L * 1024 * 1024
    private const val MAX_SEGMENTS = 1024
    private const val BUFFER = 64 * 1024
    private const val SLOW_CHECK_MS = 8_000L
    private const val SLOW_SPEED = 50L * 1024
    private const val SLOW_SPLIT_LEFT = 2L * 1024 * 1024
    private const val MIN_RESTART_REMAIN = 1L * 1024 * 1024
    private const val MAX_RETRY = 2

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private data class Segment(var start: Long, var end: Long, var done: Long = 0, var retry: Int = 0)

    /** 探测结果：size = -1 表示拿不到长度；ranged = 是否支持 Range。 */
    data class Probe(val size: Long, val ranged: Boolean, val finalUrl: String)

    fun probe(url: String): Probe {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("目标返回 HTTP " + resp.code)
            val cr = resp.header("Content-Range")   // bytes 0-0/12345
            val total = cr?.substringAfterLast('/')?.toLongOrNull()
            val ranged = resp.code == 206 && total != null && total > 0
            val len = resp.body?.contentLength()?.takeIf { it > 0 } ?: total ?: -1
            return Probe(if (ranged) total!! else len, ranged, url)
        }
    }

    /**
     * 下载一个文件。**会阻塞到完成**，调用方放在 IO 线程里。
     *
     * @param onProgress (已下载字节, 总字节或 -1, 速度 B/s, 活跃段数)
     */
    suspend fun download(
        url: String,
        target: File,
        threads: Int = 8,
        onProgress: (Long, Long, Long, Int) -> Unit = { _, _, _, _ -> }
    ) = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val p = probe(url)
        val total = p.size
        if (!p.ranged || total < SMALL_FILE_THRESHOLD) {
            downloadSingle(url, target, onProgress)
            return@withContext
        }

        val part = File(target.path + ".part")
        part.delete()
        val raf = RandomAccessFile(part, "rw")
        raf.setLength(total)

        val count = ((total + TARGET_SEGMENT - 1) / TARGET_SEGMENT).coerceIn(1, MAX_SEGMENTS.toLong()).toInt()
        val segSize = (total + count - 1) / count
        val queue = Channel<Segment>(Channel.UNLIMITED)
        var id = 0
        var s = 0L
        while (s < total) {
            val e = minOf(total - 1, s + segSize - 1)
            queue.trySend(Segment(s, e))
            id++
            s += segSize
        }

        val doneBytes = AtomicLong(0)
        val active = AtomicLong(0)
        val workerCount = minOf(id, threads.coerceIn(1, 16))
        var pending = id

        val startedAt = System.currentTimeMillis()
        var lastBytes = 0L
        var lastTick = startedAt

        try {
            coroutineScope {
                // 进度报送：每 400ms 一次，速度用滑动窗口近似
                val ticker = launch {
                    while (true) {
                        val now = System.currentTimeMillis()
                        val cur = doneBytes.get()
                        val dt = (now - lastTick).coerceAtLeast(1)
                        val speed = if (dt >= 400) ((cur - lastBytes) * 1000 / dt).also {
                            lastBytes = cur; lastTick = now
                        } else 0L
                        onProgress(cur, total, speed, active.get().toInt())
                        delay(400)
                    }
                }

                repeat(workerCount) {
                    launch {
                        while (true) {
                            val seg = queue.tryReceive().getOrNull() ?: break
                            active.incrementAndGet()
                            try {
                                runSegment(raf, url, seg, doneBytes, onProgress, total) { extra ->
                                    // 拆分：把剩下的一半塞回队列
                                    if (extra != null) queue.trySend(extra)
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (seg.retry < MAX_RETRY) {
                                    seg.retry++
                                    delay(Random.nextLong(250, 1000))
                                    queue.trySend(seg)
                                } else {
                                    throw e
                                }
                            } finally {
                                active.decrementAndGet()
                                pending--
                            }
                        }
                    }
                }

                // 队列空了但还有人在跑时，worker 会退出；用「等所有人」收口
                while (pending > 0) delay(200)
                ticker.cancel()
            }

            if (doneBytes.get() != total) {
                throw IllegalStateException("分段下载不完整：写入 ${doneBytes.get()}，应为 $total")
            }
            raf.close()
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(total, total, 0, 0)
        } catch (e: Throwable) {
            runCatching { raf.close() }
            part.delete()
            throw e
        }
    }

    private suspend fun runSegment(
        raf: RandomAccessFile,
        url: String,
        seg: Segment,
        doneBytes: AtomicLong,
        onProgress: (Long, Long, Long, Int) -> Unit,
        total: Long,
        requeue: (Segment?) -> Unit
    ) = withContext(Dispatchers.IO) {
        var offset = seg.start + seg.done
        if (offset > seg.end) return@withContext

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Range", "bytes=" + offset + "-" + seg.end)
            .header("Accept-Encoding", "identity")
            .build()

        http.newCall(req).execute().use { resp ->
            if (resp.code != 206 && resp.code != 200) throw IllegalStateException("分段 HTTP " + resp.code)
            val body = resp.body ?: throw IllegalStateException("没有响应体")
            val buf = ByteArray(BUFFER)
            var lastSampleAt = System.currentTimeMillis()
            var sampleBytes = 0L

            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    synchronized(raf) {
                        raf.seek(offset)
                        raf.write(buf, 0, n)
                    }
                    offset += n
                    seg.done += n
                    doneBytes.addAndGet(n.toLong())
                    sampleBytes += n

                    // 慢连接检测：8 秒不到 50 KB/s，且剩余还够拆，就拆一半给别人
                    val now = System.currentTimeMillis()
                    if (now - lastSampleAt >= SLOW_CHECK_MS) {
                        val rate = sampleBytes * 1000 / (now - lastSampleAt).coerceAtLeast(1)
                        val remain = seg.end - offset + 1
                        if (rate < SLOW_SPEED && remain > MIN_RESTART_REMAIN && remain > SLOW_SPLIT_LEFT) {
                            val mid = offset + remain / 2
                            requeue(Segment(mid, seg.end))
                            seg.end = mid - 1
                        }
                        lastSampleAt = now
                        sampleBytes = 0
                    }
                }
            }
        }
    }

    private suspend fun downloadSingle(
        url: String,
        target: File,
        onProgress: (Long, Long, Long, Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Encoding", "identity").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP " + resp.code)
            val body = resp.body ?: throw IllegalStateException("没有响应体")
            val total = body.contentLength()
            val part = File(target.path + ".part")
            part.delete()
            var done = 0L
            var lastAt = System.currentTimeMillis()
            var lastBytes = 0L
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastAt >= 400) {
                            val speed = (done - lastBytes) * 1000 / (now - lastAt)
                            onProgress(done, if (total > 0) total else -1, speed, 1)
                            lastAt = now
                            lastBytes = done
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            part.renameTo(target)
            onProgress(done, if (total > 0) total else done, 0, 0)
        }
    }

    private const val UA = "Mozilla/5.0 (Linux; Android 14) PCL-Downloader/1.0"
}
