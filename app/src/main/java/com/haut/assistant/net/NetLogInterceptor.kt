package com.haut.assistant.net

import okhttp3.Interceptor
import okhttp3.Response
import okio.Buffer
import java.io.IOException

/**
 * 把每一次 OkHttp 请求记进 [NetLog]。
 *
 * ## 怎么用
 *
 * 每个 `OkHttpClient.Builder()` 后面挂一行：
 *
 * ```kotlin
 * .addInterceptor(NetLogInterceptor("胖乖"))
 * ```
 *
 * `via` 那个参数是给自己看的标签 —— 日志里一眼能分出「这条是闪动的、那条是教务的」。
 *
 * ## 为什么用 `peekBody` 而不是把 body 读出来再包回去（2026-10-27 改）
 *
 * 老写法是 `response.body?.bytes()` 整包读进内存、再用 `ResponseBody.create` 包一份新的还回去。
 * 问题在于**局域网传文件那个 OkHttpClient 也挂着这个拦截器**：下一个 200MB 的包时，
 * 内存里同时存在原包与副本，直接 OOM；而且 `bytes()` 要等整包读完才返回，
 * 下载进度会从 0 直接跳 100。
 *
 * 现在只 `peekBody` 前 [PEEK_LIMIT] 字节做日志，业务代码继续从原 body 读，
 * 流式下载的进度与内存都不受影响。请求体同理：正文超过 [PEEK_LIMIT] 只记大小。
 *
 * 只在 `NetLog.enabled` 为真时读正文；关掉日志就是零开销。
 */
class NetLogInterceptor(private val via: String) : Interceptor {

    /** 日志里**最多**留多少字节正文（请求与响应各算）。 */
    private val peekLimit = 8 * 1024

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val start = System.currentTimeMillis()

        // 请求体（GET 没有）
        val reqBody = readRequestBody(request)

        if (!NetLog.enabled) return chain.proceed(request)

        return try {
            val response = chain.proceed(request)
            val ms = System.currentTimeMillis() - start

            val ct = response.body?.contentType()
            val total = response.body?.contentLength() ?: -1L
            val head = try {
                response.peekBody(peekLimit.toLong()).bytes()
            } catch (e: Exception) {
                ByteArray(0)
            }

            NetLog.add(
                via = via,
                method = request.method,
                url = request.url.toString(),
                status = response.code,
                ms = ms,
                reqHeaders = request.headers.toMap(),
                reqBody = reqBody,
                respBody = describe(head, ct?.toString(), total)
            )
            response
        } catch (e: IOException) {
            val ms = System.currentTimeMillis() - start
            NetLog.add(
                via = via,
                method = request.method,
                url = request.url.toString(),
                status = 0,
                ms = ms,
                reqHeaders = request.headers.toMap(),
                reqBody = reqBody,
                error = (e.message ?: e.javaClass.simpleName)
            )
            throw e
        }
    }

    /**
     * 请求体：小体直接记，大体只记大小。
     *
     * `body.contentLength()` 拿不到（分块上传回 -1）时才真去写进 Buffer ——
     * 这种情况只可能是我们自己的 JSON 请求，不会是文件上传（文件是流式、带长度）。
     */
    private fun readRequestBody(request: okhttp3.Request): String {
        val body = request.body ?: return ""
        val len = try {
            body.contentLength()
        } catch (e: Exception) {
            -1L
        }
        if (len > peekLimit) return "（大请求体，" + len + " 字节，未记录）"
        return try {
            val okioBuf = Buffer()
            body.writeTo(okioBuf)
            val bytes = okioBuf.snapshot().toByteArray()
            if (bytes.size > peekLimit) return "（大请求体，" + bytes.size + " 字节，未记录）"
            describe(bytes, body.contentType()?.toString(), bytes.size.toLong())
        } catch (e: Exception) {
            "（读不出请求体：" + (e.message ?: "未知") + "）"
        }
    }

    /**
     * 把「前若干字节」翻成日志里的一行。
     *
     * 二进制不硬转字符串（转出来是一屏乱码，还会让日志页面卡住），只报大小；
     * 文本被截断时**明说截断**，不然看日志的人会以为回包就这么短。
     */
    private fun describe(bytes: ByteArray, contentType: String?, total: Long): String {
        if (bytes.isEmpty()) return if (total > 0) "（" + total + " 字节，未取正文）" else ""
        val lower = contentType.orEmpty().lowercase()
        val looksBinary = lower.contains("octet-stream") || lower.startsWith("image") ||
            lower.contains("zip") || lower.contains("pdf") || lower.contains("audio") ||
            lower.contains("video") || hasNul(bytes)
        if (looksBinary) return "（二进制，" + (if (total > 0) total else bytes.size.toLong()) + " 字节）"
        val text = String(bytes, Charsets.UTF_8)
        return if (total > bytes.size) {
            text + "…（只记前 " + bytes.size + " 字节，共 " + total + " 字节）"
        } else {
            text
        }
    }

    /** 前 512 字节里有 0x00 就当二进制（UTF-8 正文里不会有 NUL）。 */
    private fun hasNul(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 512)
        for (i in 0 until n) if (bytes[i] == 0.toByte()) return true
        return false
    }
}
