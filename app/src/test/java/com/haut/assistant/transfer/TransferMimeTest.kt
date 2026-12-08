package com.haut.assistant.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TransferMime] 的纯逻辑单测。
 *
 * 这一层的**唯一承诺**是「认不出就说认不出」：回 `application/octet-stream` 永远是对的
 * （对端会得到一个存下来的动作），回一个像模像样的错类型才会让对端干出怪事。
 * 所以这里花的力气大半在**认不出的那几种**上：没有扩展名、扩展名不认识、
 * 只有开头的点、结尾就是一个点。
 *
 * 另外钉住一条：文本类**不带 charset**。中文文本有可能是 GBK 存的，
 * 声明成 utf-8 会把好好的中文变成乱码 —— 那是我们猜出来的错。
 */
class TransferMimeTest {

    @Test
    fun `认出常见的图片与视频`() {
        assertEquals("image/png", TransferMime.of("a.png"))
        assertEquals("image/jpeg", TransferMime.of("a.jpg"))
        assertEquals("image/jpeg", TransferMime.of("a.jpeg"))
        assertEquals("video/mp4", TransferMime.of("a.mp4"))
    }

    @Test
    fun `认出安装包与压缩包`() {
        assertEquals("application/vnd.android.package-archive", TransferMime.of("gongda.apk"))
        assertEquals("application/zip", TransferMime.of("a.zip"))
    }

    @Test
    fun `认出 Office 那几种`() {
        assertEquals("application/pdf", TransferMime.of("报告.pdf"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            TransferMime.of("a.docx")
        )
        assertEquals("application/vnd.ms-excel", TransferMime.of("a.xls"))
    }

    @Test
    fun `扩展名不分大小写`() {
        assertEquals("image/png", TransferMime.of("A.PNG"))
        assertEquals("application/pdf", TransferMime.of("A.Pdf"))
    }

    @Test
    fun `认不出的扩展名回二进制流`() {
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of("a.qqq"))
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of("备份.未知"))
    }

    @Test
    fun `没有扩展名回二进制流`() {
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of("README"))
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of(""))
    }

    @Test
    fun `只有开头的点不算扩展名`() {
        // .gitignore 是一个文件名，它的「扩展名」不是 gitignore
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of(".gitignore"))
    }

    @Test
    fun `结尾就是一个点时不猜`() {
        assertEquals(TransferMime.OCTET_STREAM, TransferMime.of("a."))
    }

    @Test
    fun `文本类不带 charset`() {
        val text = TransferMime.of("a.txt")
        assertEquals("text/plain", text)
        assertTrue("不许声明编码", !text.contains("charset"))
        assertEquals("text/plain", TransferMime.of("日志.log"))
        assertEquals("text/plain", TransferMime.of("a.csv"))
    }

    @Test
    fun `认不出的写法只有一种`() {
        assertEquals("application/octet-stream", TransferMime.OCTET_STREAM)
    }
}
