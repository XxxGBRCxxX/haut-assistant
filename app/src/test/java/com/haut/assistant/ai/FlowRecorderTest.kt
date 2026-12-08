package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.53.0：操作录制（D14）。 */
class FlowRecorderTest {

    @Test
    fun `点按与输入记成人话`() {
        assertTrue(FlowRecorder.describe("phone.tap", "{\"text\":\"扫一扫\"}")!!.contains("扫一扫"))
        assertTrue(FlowRecorder.describe("phone.type", "{\"text\":\"你好\"}")!!.contains("输入"))
        assertTrue(FlowRecorder.describe("phone.back", "{}")!!.contains("返回"))
    }

    @Test
    fun `找不到目标就不记`() {
        assertNull(FlowRecorder.describe("phone.tap", "{}"))
        assertNull(FlowRecorder.describe("file.read", "{\"name\":\"a.txt\"}"))
    }

    @Test
    fun `只有录的时候才收`() {
        FlowRecorder.stop()
        FlowRecorder.record("phone.tap", "{\"text\":\"x\"}")
        assertFalse(FlowRecorder.status().contains("x"))
        FlowRecorder.start()
        FlowRecorder.record("phone.tap", "{\"text\":\"y\"}")
        assertTrue(FlowRecorder.status().contains("y"))
        val steps = FlowRecorder.stop()
        assertTrue(steps.any { it.contains("y") })
    }

    @Test
    fun `最多四十步`() {
        FlowRecorder.start()
        for (i in 1..60) FlowRecorder.record("phone.tap", "{\"text\":\"t$i\"}")
        assertTrue(FlowRecorder.stop().size <= FlowRecorder.MAX)
    }
}
