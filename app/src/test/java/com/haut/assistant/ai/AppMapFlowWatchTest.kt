package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.32.0：app.map 导航图、流程编排、值守规则、协议提交登记表。 */
class AppMapFlowWatchTest {

    @Test
    fun `地图里页面与工具都在，查页面能拿到 key`() {
        val all = AppMap.nodes()
        assertTrue("页面应当至少有 20 个", AppMap.pages().size >= 20)
        assertTrue("工具应当超过 120 个", AppMap.tools().size > 120)
        assertEquals(AppMap.pages().size + AppMap.tools().size, all.size)
        assertEquals("timetable", AppMap.pageKeyOf("课表"))
        assertEquals("lib", AppMap.pageKeyOf("图书馆借阅"))
    }

    @Test
    fun `查关键词能同时命中页面与工具`() {
        val hits = AppMap.find("文件")
        assertTrue(hits.any { it.kind == AppMap.KIND_PAGE })
        assertTrue(hits.any { it.kind == AppMap.KIND_TOOL && it.id.startsWith("file.") })
    }

    @Test
    fun `查不到时不编，直接说地图里没有`() {
        val text = AppMap.text("完全不存在的关键词xyz")
        assertTrue(text.contains("没有"))
        assertTrue(AppMap.find("完全不存在的关键词xyz").isEmpty())
    }

    @Test
    fun `流程存了能读回来，顺序不变`() {
        val steps = listOf(
            FlowPlan.Step("微信", "打开聊天列表", "看有没有红点"),
            FlowPlan.Step("学习通", "进课程签到"),
            FlowPlan.Step("", "按返回")
        )
        assertNull(FlowPlan.validate(steps))
        val flow = FlowPlan.Flow(1, "早八前", steps, 1000L)
        val back = FlowPlan.decode(FlowPlan.encode(listOf(flow)))
        assertEquals(1, back.size)
        assertEquals("早八前", back[0].name)
        assertEquals(3, back[0].steps.size)
        assertEquals("微信", back[0].steps[0].app)
        assertEquals("看有没有红点", back[0].steps[0].expect)
        assertEquals("按返回", back[0].steps[2].action)
    }

    @Test
    fun `流程校验：空步骤与超长都要拦`() {
        assertNotNull(FlowPlan.validate(emptyList()))
        val many = (1..FlowPlan.MAX_STEPS + 1).map { FlowPlan.Step("", "第 " + it + " 步") }
        assertNotNull(FlowPlan.validate(many))
        assertNotNull(FlowPlan.validate(listOf(FlowPlan.Step("微信", "  "))))
    }

    @Test
    fun `同名流程是覆盖，不是冒出两条`() {
        val a = FlowPlan.Flow(1, "睡前", listOf(FlowPlan.Step("", "关灯")), 1000L)
        val b = FlowPlan.Flow(2, "睡前", listOf(FlowPlan.Step("", "充电"), FlowPlan.Step("", "关灯")), 2000L)
        val list = FlowPlan.add(FlowPlan.add(emptyList(), a), b)
        assertEquals(1, list.size)
        assertEquals(2, list[0].steps.size)
    }

    @Test
    fun `同样的待办不会因为名字重复而丢`() {
        val a = FlowPlan.Flow(1, "甲", listOf(FlowPlan.Step("", "做事")), 1000L)
        val b = FlowPlan.Flow(2, "乙", listOf(FlowPlan.Step("", "做事")), 2000L)
        assertEquals(2, FlowPlan.add(FlowPlan.add(emptyList(), a), b).size)
    }

    @Test
    fun `坏存档丢掉，好存档留下`() {
        val good = FlowPlan.Flow(1, "好", listOf(FlowPlan.Step("", "做")), 1000L)
        val raw = FlowPlan.encode(listOf(good)) + "\n乱写的一行\n1\u0001\u0001"
        val back = FlowPlan.decode(raw)
        assertEquals(1, back.size)
        assertEquals("好", back[0].name)
    }

    @Test
    fun `步骤提示把当前那一步标出来`() {
        val flow = FlowPlan.Flow(1, "测", listOf(FlowPlan.Step("微信", "打开"), FlowPlan.Step("", "点＋")), 0L)
        val p = FlowPlan.stepPrompt(flow, 1)
        assertTrue(p.contains("现在做这一步"))
        assertTrue(p.contains("[微信] 打开"))
        assertTrue(p.contains("一次只做一个动作"))
    }

    @Test
    fun `值守时段跨零点也认`() {
        val r = WatchPlan.Rule(1, "微信", "", fromMin = 22 * 60, toMin = 2 * 60)
        assertTrue(WatchPlan.inWindow(r, 23 * 60))
        assertTrue(WatchPlan.inWindow(r, 60))
        assertTrue(!WatchPlan.inWindow(r, 12 * 60))
    }

    @Test
    fun `值守只认对应应用与关键词`() {
        val r = WatchPlan.Rule(1, "微信", "老师,作业", 0, 1439)
        assertTrue(WatchPlan.match(r, "微信", "老师布置了作业", 600))
        assertTrue(!WatchPlan.match(r, "微信", "外卖到了", 600))
        assertTrue(!WatchPlan.match(r, "支付宝", "老师收款", 600))
        assertTrue(!WatchPlan.match(r.copy(enabled = false), "微信", "老师", 600))
    }

    @Test
    fun `值守日志去重并截断`() {
        var log = emptyList<WatchPlan.Hit>()
        log = WatchPlan.record(log, WatchPlan.Hit(1L, "微信", "作业发了"))
        log = WatchPlan.record(log, WatchPlan.Hit(2L, "微信", "作业发了"))
        assertEquals("同一条通知重复投递只记一次", 1, log.size)
        for (i in 0 until 100) log = WatchPlan.record(log, WatchPlan.Hit(i.toLong(), "QQ", "消息 " + i))
        assertEquals(WatchPlan.MAX_LOG, log.size)
        assertTrue(WatchPlan.report(log).contains("值守记到"))
    }

    @Test
    fun `值守护圈只收规则不误伤`() {
        val a = WatchPlan.Rule(1, "微信", "老师", 480, 1380)
        val list = WatchPlan.add(emptyList(), a)
        assertEquals(1, WatchPlan.add(list, a.copy(id = 9)).size)
    }

    @Test
    fun `协议登记表：接通的有实现，没接通的必须有理由`() {
        assertTrue(ProtocolSubmit.wiredIds().contains("xxt.sign"))
        assertTrue(ProtocolSubmit.wiredIds().contains("run.free"))
        for (a in ProtocolSubmit.ACTIONS) {
            if (!a.wired) assertTrue(a.id + " 没接通就得写清为什么", a.why.isNotBlank())
        }
        assertEquals("xxt.sign", ProtocolSubmit.resolve("学习通", "签到")?.id)
        assertNull(ProtocolSubmit.byId("没有这个动作"))
    }

    @Test
    fun `提交校验：缺参数说缺哪个，没接通说没接通`() {
        val missing = ProtocolSubmit.check("xxt.signOne", emptyMap())
        assertTrue(missing.missing.contains("activeId"))
        val off = ProtocolSubmit.check("wanxiao.repair", mapOf("content" to "灯坏了"))
        assertTrue(off.why.contains("还没接通"))
        val ok = ProtocolSubmit.check("xxt.signOne", mapOf("activeId" to "123"))
        assertTrue(ok.ok)
    }

    @Test
    fun `子代理上限被夹在 8，关掉就是 0`() {
        assertEquals(SubAgentPlan.HARD_LIMIT, SubAgentPlan.clampLimit(99))
        assertEquals(0, SubAgentPlan.clampLimit(0))
        assertEquals(0, SubAgentPlan.limitOf(false, 8))
        assertEquals(8, SubAgentPlan.limitOf(true, 0))
        assertEquals(3, SubAgentPlan.limitOf(true, 3))
        assertNotNull(SubAgentPlan.validate((1..9).map { "问题 $it" }, 8))
        assertNull(SubAgentPlan.validate(listOf("一", "二"), 8))
        assertTrue(SubAgentPlan.promptOf("查 A", "", 1, 2).contains("只回答下面这一个问题"))
    }
}
