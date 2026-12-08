package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「第一次使用时的权限说明」那一页的纯逻辑（[PermissionPlan]）。
 *
 * 这里钉的是**文案与判据**，不是界面：权限框本身要真机才有，界面上那两条
 * 状态读取（[notificationGranted] / [exactAlarmGranted]）是 Android API，跑不了纯 JVM 单测。
 */
class PermissionPlanTest {

    @Test
    fun `装完第一次要摆一次，看过就不再自动出现`() {
        assertTrue(PermissionPlan.shouldShow(false))
        assertFalse(PermissionPlan.shouldShow(true))
    }

    @Test
    fun `需要点头的只有两条，相册那条只是说明`() {
        assertEquals(2, PermissionPlan.askable.size)
        assertEquals(
            listOf(PermissionPlan.KEY_NOTIFICATION, PermissionPlan.KEY_EXACT_ALARM),
            PermissionPlan.askable.map { it.key }
        )
        assertEquals("", PermissionPlan.PHOTO.ask)
        assertTrue(PermissionPlan.all.contains(PermissionPlan.PHOTO))
    }

    @Test
    fun `每条的键都不重复，键与标题都不能是空的`() {
        val keys = PermissionPlan.all.map { it.key }
        assertEquals(keys.size, keys.distinct().size)
        for (item in PermissionPlan.all) {
            assertTrue("键不能为空", item.key.isNotBlank())
            assertTrue("标题不能为空", item.title.isNotBlank())
            assertTrue("为什么这一句不能为空", item.why.isNotBlank())
        }
    }

    @Test
    fun `要点头的那两条必须写清不给会怎样`() {
        // 判据：说明里要出现「不给 / 不允许 / 不授权」这类后果词 —— 只说好处等于没解释
        for (item in PermissionPlan.askable) {
            val hasCost = item.why.contains("不给") || item.why.contains("不允许") ||
                item.why.contains("不授权")
            assertTrue("「${item.title}」这条必须写清不给会怎样", hasCost)
        }
    }

    @Test
    fun `状态文字按是否允许切换`() {
        assertEquals(PermissionPlan.NOTIFICATION.granted, PermissionPlan.statusOf(true, PermissionPlan.NOTIFICATION))
        assertEquals(PermissionPlan.NOTIFICATION.denied, PermissionPlan.statusOf(false, PermissionPlan.NOTIFICATION))
        // 相册那条两种状态都是「不需要授权」：它本来就不用授权，不该显示成「还没允许」
        assertEquals("不需要授权", PermissionPlan.statusOf(false, PermissionPlan.PHOTO))
        assertEquals("不需要授权", PermissionPlan.statusOf(true, PermissionPlan.PHOTO))
    }

    @Test
    fun `汇总在三种情况下说三种话`() {
        assertEquals("2 项都还没允许", PermissionPlan.summary(0, 2))
        assertEquals("1 / 2 项已允许，其余没允许也能用", PermissionPlan.summary(1, 2))
        assertEquals("2 项都允许了", PermissionPlan.summary(2, 2))
    }

    @Test
    fun `汇总把越界的数字夹住而不是崩`() {
        // 数大了不能吹成「3 / 2 项」，数小了不能变成负数 —— 界面拿到的必须是句人话
        assertEquals("2 项都允许了", PermissionPlan.summary(9, 2))
        assertEquals("2 项都还没允许", PermissionPlan.summary(-3, 2))
        assertEquals("没有需要授权的项目", PermissionPlan.summary(0, 0))
    }

    @Test
    fun `文案里不许出现半角双引号与加粗记号`() {
        // 工程里的 check-quotes 规则就是这么查的：Kotlin 字符串里出现半角双引号会让阅读器
        // （与 check-quotes 脚本）误判字符串边界；界面文案也不许用 Markdown 的加粗
        val texts = listOf(
            PermissionPlan.TITLE, PermissionPlan.INTRO, PermissionPlan.NOTE, PermissionPlan.DONE
        ) + PermissionPlan.all.flatMap { listOf(it.title, it.why, it.ask, it.granted, it.denied) }
        for (t in texts) {
            assertFalse("不该出现半角双引号：$t", t.contains('"'))
            assertFalse("界面文案不该用加粗记号：$t", t.contains("**"))
        }
    }

    @Test
    fun `页首与页尾那两段都要短`() {
        // 这一批用户专门要求「精简客户端层面的介绍文字」：说明超过两句就该拆或删
        assertTrue("页首那段太长了：${PermissionPlan.INTRO.length} 字", PermissionPlan.INTRO.length <= 120)
        assertTrue("页尾那段太长了：${PermissionPlan.NOTE.length} 字", PermissionPlan.NOTE.length <= 100)
    }
}
