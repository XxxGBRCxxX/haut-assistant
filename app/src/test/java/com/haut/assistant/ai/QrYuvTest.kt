package com.haut.assistant.ai

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.64.0：相机帧（NV21 亮度平面）识别 —— 合成平面，不碰相机。 */
class QrYuvTest {

    private fun planeOf(text: String, size: Int = 256): Triple<ByteArray, Int, Int> {
        val m = QrDecodeCore.encode(text, size)!!
        val w = m.width
        val h = m.height
        val data = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            data[y * w + x] = if (m.get(x, y)) 0 else 0xFF.toByte()
        }
        return Triple(data, w, h)
    }

    @Test
    fun `亮度平面能认出二维码`() {
        val (data, w, h) = planeOf("hello-haut")
        val hit = QrYuv.decode(data, w, h)
        assertNotNull(hit)
        assertTrue(hit!!.text == "hello-haut")
    }

    @Test
    fun `中文也行`() {
        val (data, w, h) = planeOf("签到：高数4136")
        val hit = QrYuv.decode(data, w, h)
        assertNotNull(hit)
    }

    @Test
    fun `尺寸不对回 null，不崩`() {
        assertNull(QrYuv.decode(ByteArray(0), 0, 0))
        assertNull(QrYuv.decode(ByteArray(10), 100, 100))
    }

    @Test
    fun `全白帧认不出`() {
        val w = 64
        val h = 64
        val white = ByteArray(w * h) { 0xFF.toByte() }
        assertNull(QrYuv.decode(white, w, h))
    }
}
