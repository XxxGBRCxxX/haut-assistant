package com.haut.assistant.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 事件规则的纯逻辑（2026-12-01 用户要求「有人发消息/有通知/电量低时」）。
 *
 * 重点钉**匹配**：应用名筛、关键字筛、两者都空=任何通知；以及非法事件/动作要拒绝。
 */
class EventRulesTest {

    @Test
    fun `编解码往返`() {
        val list = listOf(
            EventRules.Rule(1, EventRules.EV_NOTIFY, app = "微信", keyword = "在吗", action = EventRules.ACT_NOTIFY, text = "有人找你"),
            EventRules.Rule(2, EventRules.EV_BATTERY_LOW, action = EventRules.ACT_REMEMBER, text = "电量低", enabled = false)
        )
        val back = EventRules.decode(EventRules.encode(list))
        assertEquals(2, back.size)
        assertEquals("微信", back[0].app)
        assertEquals("在吗", back[0].keyword)
        assertEquals(EventRules.ACT_REMEMBER, back[1].action)
        assertFalse(back[1].enabled)
    }

    @Test
    fun `通知匹配：应用名 关键字 都要过`() {
        val r = EventRules.Rule(1, EventRules.EV_NOTIFY, app = "微信", keyword = "在吗")
        assertTrue(EventRules.matchNotify(r, "微信", "com.tencent.mm", "张三", "在吗？"))
        assertFalse("应用不对", EventRules.matchNotify(r, "QQ", "com.tencent.mobileqq", "张三", "在吗"))
        assertFalse("关键字不对", EventRules.matchNotify(r, "微信", "com.tencent.mm", "张三", "晚上吃啥"))
        // 规则里写包名也能匹配（应用名对不上时按包名认）
        assertTrue(EventRules.matchNotify(
            r.copy(app = "com.tencent.mm", keyword = ""), "某应用", "com.tencent.mm", "", "hi"
        ))
    }

    @Test
    fun `不筛应用也不筛关键字时任何通知都算`() {
        val r = EventRules.Rule(1, EventRules.EV_NOTIFY)
        assertTrue(EventRules.matchNotify(r, "任何应用", "any.pkg", "标题", "正文"))
    }

    @Test
    fun `非通知事件不会被通知匹配到`() {
        val r = EventRules.Rule(1, EventRules.EV_BATTERY_LOW)
        assertFalse(EventRules.matchNotify(r, "微信", "com.tencent.mm", "a", "b"))
    }

    @Test
    fun `非法事件与动作要拒绝`() {
        assertTrue(EventRules.isValidEvent(EventRules.EV_NOTIFY))
        assertTrue(EventRules.isValidEvent(EventRules.EV_BATTERY_LOW))
        assertFalse(EventRules.isValidEvent("battery_full"))
        assertTrue(EventRules.isValidAction(EventRules.ACT_ASK))
        assertFalse(EventRules.isValidAction("run_shell"))
    }

    @Test
    fun `描述与触发计数`() {
        val r = EventRules.Rule(1, EventRules.EV_CHARGING, mode = "off", action = EventRules.ACT_REMEMBER, text = "拔了")
        val d = EventRules.describe(r)
        assertTrue(d.contains("拔掉充电器"))
        assertTrue(d.contains("拔了"))
        val hit = EventRules.hit(listOf(r), 1)
        assertEquals(1, hit[0].count)
        assertTrue(hit[0].lastAt > 0)
        assertTrue(EventRules.describe(hit[0]).contains("已触发 1 次"))
    }
}
