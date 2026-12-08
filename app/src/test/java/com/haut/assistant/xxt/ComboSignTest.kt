package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 组合签到（人脸 + 滑块 + 位置）的纯逻辑（`xxt/ComboSign.kt`）。 */
class ComboSignTest {

    @Test
    fun `中英文与符号都能解析`() {
        assertEquals(listOf(ComboSign.Step.LOCATION, ComboSign.Step.SLIDER, ComboSign.Step.FACE), ComboSign.parse("位置+滑块+人脸"))
        assertEquals(listOf(ComboSign.Step.LOCATION, ComboSign.Step.SLIDER, ComboSign.Step.FACE), ComboSign.parse("face+slider+location"))
        assertEquals(listOf(ComboSign.Step.SLIDER, ComboSign.Step.FACE), ComboSign.parse("人脸、滑块"))
        assertEquals(listOf(ComboSign.Step.LOCATION, ComboSign.Step.FACE), ComboSign.parse("位置/人脸"))
    }

    @Test
    fun `顺序固定为位置_滑块_人脸`() {
        assertEquals(
            listOf(ComboSign.Step.LOCATION, ComboSign.Step.SLIDER, ComboSign.Step.FACE),
            ComboSign.parse("人脸+位置+滑块")
        )
    }

    @Test
    fun `重复项只留一个_认不出的词忽略`() {
        assertEquals(listOf(ComboSign.Step.FACE), ComboSign.parse("人脸+face+自拍"))
        assertEquals(emptyList<ComboSign.Step>(), ComboSign.parse(""))
        assertEquals(emptyList<ComboSign.Step>(), ComboSign.parse(null))
        assertEquals(emptyList<ComboSign.Step>(), ComboSign.parse("随便写点什么"))
    }

    @Test
    fun `认不出就回 null_不瞎猜`() {
        assertNull(ComboSign.Step.of("二维码"))
        assertNull(ComboSign.Step.of(""))
        // 只认整词：「滑块验证」这种带后缀的不认，免得把「二维码」里含的字也算进去
        assertNull(ComboSign.Step.of("滑块验证"))
        assertEquals(ComboSign.Step.SLIDER, ComboSign.Step.of(" 手势 "))
    }

    @Test
    fun `缺哪几步与下一步`() {
        val req = ComboSign.parse("位置+滑块+人脸")
        val done = listOf(ComboSign.Step.LOCATION)
        assertEquals(listOf(ComboSign.Step.SLIDER, ComboSign.Step.FACE), ComboSign.missing(req, done))
        assertEquals(ComboSign.Step.SLIDER, ComboSign.next(req, done))
        assertNull(ComboSign.next(req, req))
    }

    @Test
    fun `进度不假装完成_要求为空算零`() {
        val req = ComboSign.parse("位置+人脸")
        assertEquals(0f, ComboSign.progress(req, emptyList()), 1e-6f)
        assertEquals(0.5f, ComboSign.progress(req, listOf(ComboSign.Step.FACE)), 1e-6f)
        assertEquals(1f, ComboSign.progress(req, req), 1e-6f)
        assertEquals(0f, ComboSign.progress(emptyList(), listOf(ComboSign.Step.FACE)), 1e-6f)
    }

    @Test
    fun `说明文字说清几步与还差什么`() {
        val req = ComboSign.parse("位置+滑块+人脸")
        val s = ComboSign.describe(req, listOf(ComboSign.Step.LOCATION))
        assertTrue(s, s.contains("要 3 步"))
        assertTrue(s, s.contains("位置 → 滑块 → 人脸"))
        assertTrue(s, s.contains("还差滑块、人脸"))
        assertTrue(ComboSign.describe(req, req).contains("都完成了"))
        assertTrue(ComboSign.describe(emptyList(), emptyList()).contains("直接提交"))
    }

    @Test
    fun `失败行写清卡在哪一步`() {
        val row = ComboSign.rowOf("张三", BatchSign.Kind.FAILED, ComboSign.Step.FACE, "相机权限没给")
        assertEquals("人脸：相机权限没给", row.note)
        // 没给步骤就只写原因，不硬塞一个「第 0 步」
        assertEquals("网络断了", ComboSign.rowOf("张三", BatchSign.Kind.FAILED, null, "网络断了").note)
        val ok = ComboSign.rowOf("张三", BatchSign.Kind.OK, null, "")
        assertEquals("", ok.note)
        assertEquals("张三", ok.name)
    }

    @Test
    fun `汇总人数与三种结果`() {
        val rows = listOf(
            ComboSign.rowOf("甲", BatchSign.Kind.OK),
            ComboSign.rowOf("乙", BatchSign.Kind.SKIPPED_NO_COURSE),
            ComboSign.rowOf("丙", BatchSign.Kind.FAILED, ComboSign.Step.SLIDER, "滑块没过")
        )
        val s = ComboSign.summary(rows)
        assertTrue(s, s.contains("3 个账号：成功 1"))
        assertTrue(s, s.contains("跳过 1"))
        assertTrue(s, s.contains("失败 1"))
        assertEquals("没有可签到的账号。", ComboSign.summary(emptyList()))
        // 没有跳过/失败就别提，避免「失败 0」这种噪音
        assertFalse(ComboSign.summary(listOf(ComboSign.rowOf("甲", BatchSign.Kind.OK))).contains("失败"))
    }

    @Test
    fun `自拍文件名去掉危险字符且带时间戳`() {
        val n = ComboSign.selfieName("../138**0000/张三", 1733558400000L)
        assertTrue(n, n.startsWith("xxt_selfie_"))
        assertTrue(n, n.endsWith("_1733558400000.jpg"))
        assertFalse(n, n.contains(".."))
        assertFalse(n, n.contains("/"))
        assertFalse(n, n.contains("*"))
        // 空账号也要有个能落盘的名字，不能生成 ".jpg"
        assertTrue(ComboSign.selfieName("", 1L).contains("anon"))
    }

    @Test
    fun `步骤的 key 与标签稳定`() {
        assertEquals("location", ComboSign.Step.LOCATION.key)
        assertEquals("slider", ComboSign.Step.SLIDER.key)
        assertEquals("face", ComboSign.Step.FACE.key)
        assertEquals("位置", ComboSign.Step.LOCATION.label)
        assertEquals("人脸", ComboSign.Step.FACE.label)
    }
}
