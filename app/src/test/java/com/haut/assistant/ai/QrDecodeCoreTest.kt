package com.haut.assistant.ai

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.62.0：二维码生成与识别（D16）——纯 JVM 往返，不碰相机。 */
class QrDecodeCoreTest {

    @Test
    fun `生成再识别能拿回原文`() {
        val text = "https://chat.haut.edu.cn/ai/测试?x=1"
        val m = QrDecodeCore.encode(text, 320)!!
        val px = QrDecodeCore.pixelsOf(m)
        val hit = QrDecodeCore.decode(m.width, m.height, px)
        assertNotNull(hit)
        assertTrue("识别到的应是原文", hit!!.text == text)
        assertTrue(hit.format.contains("QR"))
    }

    @Test
    fun `空白图认不出，回 null`() {
        val px = IntArray(64 * 64) { 0xFFFFFFFF.toInt() }
        assertNull(QrDecodeCore.decode(64, 64, px))
    }

    @Test
    fun `空文本不生成`() {
        assertNull(QrDecodeCore.encode(""))
    }

    @Test
    fun `坏尺寸不崩`() {
        assertNull(QrDecodeCore.decode(0, 0, IntArray(0)))
        assertNull(QrDecodeCore.decode(10, 10, IntArray(5)))
    }

    @Test
    fun `像素矩阵是黑白两色`() {
        val m = QrDecodeCore.encode("hi", 128)!!
        val px = QrDecodeCore.pixelsOf(m)
        assertTrue(px.all { it == 0xFF000000.toInt() || it == 0xFFFFFFFF.toInt() })
    }
}
