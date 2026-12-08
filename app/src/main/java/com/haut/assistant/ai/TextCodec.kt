package com.haut.assistant.ai

import java.nio.charset.Charset

/**
 * **文本编码识别**（2026-12-02，B7/B8）：读写文件时别把 GBK 当 UTF-8、别把二进制当文本。
 *
 * ## 为什么要它
 * 校园里拿到的 txt/csv 很多是 **GBK**（教务导出、老电脑记事本），直接按 UTF-8 读会得到一堆
 * `�`；而 zip、png、apk 这类二进制被当文本读，会把整个气泡刷成乱码。
 *
 * ## 判据（保守，宁可说「认不出」也不猜错）
 * 1. **BOM** 最硬：`EF BB BF` = UTF-8，`FF FE` = UTF-16LE，`FE FF` = UTF-16BE；
 * 2. **NUL 字节**（前 8KB 里出现）直接判二进制；
 * 3. 能按 **UTF-8 严格解码**（`CodingErrorAction.REPORT`）→ UTF-8；
 * 4. 否则按 **GBK 严格解码**成功 → GBK；
 * 5. 都不行 → 认不出（调用方如实说，不硬读）。
 */
object TextCodec {

    /** 探测结果。 */
    data class Detected(
        /** `UTF-8` / `GBK` / `UTF-16LE` / `UTF-16BE` / 空 = 认不出。 */
        val charset: String,
        val bom: Int,
        /** 有没有 CRLF（写回时保持原样）。 */
        val crlf: Boolean,
        val binary: Boolean
    )

    /** 只看前多少字节（再长没必要，也不会因为大文件卡住）。 */
    const val SNIFF = 8192

    fun detect(bytes: ByteArray): Detected {
        if (bytes.isEmpty()) return Detected("UTF-8", 0, false, false)
        val head = bytes.copyOfRange(0, minOf(bytes.size, SNIFF))
        // ① BOM
        val bom = when {
            head.size >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
                head[2] == 0xBF.toByte() -> 3
            head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> 2
            head.size >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> 2
            else -> 0
        }
        val body = if (bom > 0) head.copyOfRange(bom, head.size) else head
        // ② NUL → 二进制（UTF-16 的 NUL 很规律，先按 BOM 判过）
        if (bom == 0 && body.any { it == 0.toByte() }) return Detected("", bom, false, true)
        val charset = when {
            bom == 3 -> "UTF-8"
            bom == 2 && head[0] == 0xFF.toByte() -> "UTF-16LE"
            bom == 2 -> "UTF-16BE"
            strict(body, "UTF-8") -> "UTF-8"
            strict(body, "GBK") -> "GBK"
            else -> ""
        }
        val crlf = body.toString(Charsets.ISO_8859_1).contains("\r\n")
        return Detected(charset, bom, crlf, false)
    }

    /** 严格解码这一段能不能过（不 REPLACE）。 */
    private fun strict(bytes: ByteArray, name: String): Boolean = runCatching {
        val cs = Charset.forName(name)
        val dec = cs.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        dec.decode(java.nio.ByteBuffer.wrap(bytes))
        true
    }.getOrDefault(false)

    /** 能不能当文本读（二进制回 false）。 */
    fun isText(bytes: ByteArray): Boolean {
        val d = detect(bytes)
        return !d.binary && d.charset.isNotEmpty()
    }

    /**
     * 按探测结果解码；**认不出就回 null**（调用方说「这文件不是文本/编码认不出」）。
     */
    fun decode(bytes: ByteArray): String? {
        val d = detect(bytes)
        if (d.binary || d.charset.isEmpty()) return null
        val body = if (d.bom > 0) bytes.copyOfRange(d.bom, bytes.size) else bytes
        return runCatching { body.toString(Charset.forName(d.charset)) }.getOrNull()
    }

    /** 按原编码写回（不传 charset 就 UTF-8）；CRLF 原样保留。 */
    fun encode(text: String, charset: String = "UTF-8", bom: Boolean = false): ByteArray {
        val cs = runCatching { Charset.forName(charset.ifBlank { "UTF-8" }) }.getOrElse { Charsets.UTF_8 }
        val body = text.toByteArray(cs)
        if (!bom) return body
        return if (cs.name() == "UTF-8") byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body
        else body
    }

    /** 给用户看的一句：`UTF-8（无 BOM，LF）`。 */
    fun describe(d: Detected): String {
        if (d.binary) return "二进制文件（不按文本读）"
        if (d.charset.isEmpty()) return "编码认不出（既不是 UTF-8 也不是 GBK）"
        return d.charset + (if (d.bom > 0) "（带 BOM）" else "") + (if (d.crlf) "，CRLF" else "，LF")
    }
}
