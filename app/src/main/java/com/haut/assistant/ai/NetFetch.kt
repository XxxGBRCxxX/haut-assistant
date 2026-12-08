package com.haut.assistant.ai

import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * **多线程分段下载**（2026-12-01 用户要求「调用HAUT多线程下载，并显示保存到 xx 目录」）。
 *
 * ## 为什么不直接用系统 DownloadManager
 * 它省事但**看不到分段、也不能指定线程数**，而且任务在系统里、进度回不到我们自己的界面。
 * 这个实现：
 * 1. 先 `HEAD`（拿 Content-Length / Accept-Ranges）；
 * 2. 支持 Range 且文件 > 1 MB 时切成 [threads] 段，多线程写同一个临时文件的不同偏移；
 * 3. 服务器不支持 Range 就老实单线程；
 * 4. 下完把临时文件改名成目标文件，**返回完整路径**（界面会显示"已保存到 …"）。
 *
 * ## 边界
 * - 只写**给定的目录**，不自己挑地方；
 * - 段数上限 8、单文件上限 2 GB（再大不适合在手机上这么干）；
 * - 任何一段失败就整体失败并把已下的临时文件删掉，不留半个文件骗人。
 */
object NetFetch {

    data class Outcome(val ok: Boolean, val path: String, val bytes: Long, val threads: Int, val why: String = "")

    private const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    private const val MIN_SPLIT = 1024L * 1024

    /** 目标文件名：从 URL 猜；猜不出用 `download-<时间戳>`。 */
    fun nameOf(url: String): String {
        val base = url.substringAfterLast('/').substringBefore('?').ifBlank { "" }
        return if (base.isBlank()) "download-" + System.currentTimeMillis()
        else AiText.safeFileName(base, "bin")
    }

    fun fetch(url: String, dir: File, name: String = "", threads: Int = 4, onProgress: ((Int) -> Unit)? = null): Outcome {
        if (!url.startsWith("http")) return Outcome(false, "", 0, 0, "只支持 http(s) 链接")
        val target = File(dir, AiText.safeFileName(name.ifBlank { nameOf(url) }))
        dir.mkdirs()
        val tmp = File(dir, target.name + ".part")
        var total = -1L
        var ranges = false
        runCatching {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"; connectTimeout = 8000; readTimeout = 12000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) haut-assistant")
            }
            c.connect()
            total = c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            ranges = c.getHeaderField("Accept-Ranges")?.contains("bytes", true) == true
            c.disconnect()
        }
        if (total > MAX_BYTES) return Outcome(false, "", 0, 0, "文件太大（$total 字节），超过 2 GB")

        val n = if (ranges && total > MIN_SPLIT) threads.coerceIn(1, 8) else 1
        if (n <= 1) {
            // 单线程
            val ok = runCatching {
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000; readTimeout = 60000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android) haut-assistant")
                }
                c.inputStream.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
                true
            }.getOrDefault(false)
            if (!ok || !tmp.isFile || tmp.length() <= 0) {
                tmp.delete(); return Outcome(false, "", 0, 1, "下载失败（连不上，或者服务器不让下）")
            }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            onProgress?.invoke(100)
            return Outcome(true, target.absolutePath, target.length(), 1)
        }

        // 多线程分段
        val part = total / n
        val pool = Executors.newFixedThreadPool(n)
        val done = java.util.concurrent.atomic.AtomicLong(0)
        val failed = java.util.concurrent.atomic.AtomicReference<String>("")
        RandomAccessFile(tmp, "rw").use { raf -> raf.setLength(total) }
        for (i in 0 until n) {
            val start = i * part
            val end = if (i == n - 1) total - 1 else (start + part - 1)
            pool.execute {
                runCatching {
                    val c = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 60000
                        setRequestProperty("Range", "bytes=$start-$end")
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Android) haut-assistant")
                    }
                    c.inputStream.use { ins ->
                        RandomAccessFile(tmp, "rw").use { out ->
                            out.seek(start)
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val r = ins.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                val now = done.addAndGet(r.toLong())
                                if (total > 0) onProgress?.invoke(((now * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }.onFailure { if (failed.get().isBlank()) failed.set(it.message ?: "分段下载失败") }
            }
        }
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.MINUTES)
        if (failed.get().isNotBlank() || !tmp.isFile || tmp.length() != total) {
            tmp.delete()
            return Outcome(false, "", 0, n, "分段下载失败：" + failed.get().ifBlank { "大小对不上" })
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
        onProgress?.invoke(100)
        return Outcome(true, target.absolutePath, target.length(), n)
    }
}
