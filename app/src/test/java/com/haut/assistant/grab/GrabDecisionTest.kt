package com.haut.assistant.grab

import com.haut.assistant.data.repo.GrabStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抢课判据的单测。
 *
 * 这一组的每一条都对应一个**用户会看出来的后果**：
 * 「人数已满」被判成不值得重试 ⇒ 用户以为工具在抢、其实早就停了；
 * 「该课程已选」被判成失败 ⇒ 用户以为没选上、又点一次；
 * 「不在选课时间」被判成值得重试 ⇒ 拿账号白挨风控。
 */
class GrabDecisionTest {

    // ── retryable：什么情况才该继续试 ────────────────────────────────────────

    @Test
    fun `人数已满要继续试，有人退课就有机会`() {
        assertTrue(GrabDecision.retryable("人数已满"))
        assertTrue(GrabDecision.retryable("该教学班选课人数已满"))
        assertTrue(GrabDecision.retryable("容量已满，请选择其他教学班"))
    }

    @Test
    fun `与已选课程冲突要继续试，冲突是这轮没成不是永远不成`() {
        assertTrue(GrabDecision.retryable("与已选课程冲突"))
        assertTrue(GrabDecision.retryable("上课时间冲突"))
    }

    @Test
    fun `没给原因也要继续试`() {
        assertTrue(GrabDecision.retryable(""))
        assertTrue(GrabDecision.retryable("   "))
    }

    @Test
    fun `选课窗口关了就不再试`() {
        assertFalse(GrabDecision.retryable("不在选课时间"))
        assertFalse(GrabDecision.retryable("当前不在选课时间内，不能选课"))
        assertFalse(GrabDecision.retryable("选课时间已结束"))
        assertFalse(GrabDecision.retryable("未到选课时间"))
        assertFalse(GrabDecision.retryable("禁选"))
        assertFalse(GrabDecision.retryable("没有选课权限"))
    }

    @Test
    fun `我们自己的那句兜底文案也要被判成窗口关着`() {
        // 2026-10-15 由子代理读代码发现的真缺陷：`GrabApi.prepare` 拿不到 `do_jxb_id` 时
        // 会用自己的那句「教务没给这个教学班的选课凭证，可能是选课时间还没开始」顶上，
        // 而这句话以前匹配不上 CLOSED_WORDS ⇒ 非选课期的自动抢课会一直重试到次数上限。
        // `GrabApi` 那边改成优先带教务原话，这里把兜底文案也钉住 —— 两边都得修才算完。
        val ours = "教务没给这个教学班的选课凭证，可能是选课时间还没开始"
        assertFalse(GrabDecision.retryable(ours))
        assertFalse(GrabDecision.retryable("选课时间还没开始"))
        assertFalse(GrabDecision.retryable("选课时间未开放"))
        assertFalse(GrabDecision.retryable("本轮选课已结束"))
    }

    @Test
    fun `认不出的原因一律按值得重试处理`() {
        assertTrue(GrabDecision.retryable("系统繁忙，请稍后再试"))
        assertTrue(GrabDecision.retryable("操作失败"))
        assertTrue(GrabDecision.retryable("该教学班已撤销"))
    }

    // ── looksAlreadyPicked：只有明确说「已经有了」才算 ──────────────────────

    @Test
    fun `明确说已经有了才算`() {
        assertTrue(GrabDecision.looksAlreadyPicked("该课程已选"))
        assertTrue(GrabDecision.looksAlreadyPicked("你已经选过该课"))
        assertTrue(GrabDecision.looksAlreadyPicked("请勿重复选课"))
    }

    @Test
    fun `容量字段里的已选不算已经有了`() {
        assertFalse(GrabDecision.looksAlreadyPicked("已选人数 30 / 40"))
        assertFalse(GrabDecision.looksAlreadyPicked("已选人数已满"))
        assertFalse(GrabDecision.looksAlreadyPicked(""))
    }

    @Test
    fun `人数已满不许被误判成已经有了`() {
        // 这一条是关键：认错了会让用户以为选上了，实际上一个位置都没抢到
        assertFalse(GrabDecision.looksAlreadyPicked("人数已满，请选择其他教学班"))
        assertTrue(GrabDecision.retryable("人数已满，请选择其他教学班"))
    }

    // ── clip ────────────────────────────────────────────────────────────────

    @Test
    fun `clip 把换行折成空格`() {
        assertEquals("a b", GrabDecision.clip("a\nb"))
        assertEquals("a b", GrabDecision.clip("  a\r\nb  "))
    }

    @Test
    fun `clip 超长留省略号`() {
        val long = "教".repeat(300)
        val out = GrabDecision.clip(long)
        assertEquals(GrabDecision.MAX_MESSAGE_CHARS, out.length)
        assertTrue(out.endsWith("…"))
    }

    @Test
    fun `clip 边界不崩`() {
        assertEquals("", GrabDecision.clip("", max = 0))
        assertEquals("a", GrabDecision.clip("abc", max = 1))
        // 截断之后的总长度仍然不许超过 max（省略号也算一个字符）
        assertEquals("a…", GrabDecision.clip("abc", max = 2))
    }

    // ── 文案 ────────────────────────────────────────────────────────────────

    @Test
    fun `attemptText 把负数与零次数收拾干净`() {
        assertEquals("第 3 次 / 最多 100 次", GrabDecision.attemptText(3, 100))
        assertEquals("第 0 次 / 最多 1 次", GrabDecision.attemptText(-5, 0))
    }

    @Test
    fun `waitingText 整秒不显示小数点`() {
        assertTrue(GrabDecision.waitingText(2, 10, 3000L).contains("等 3 秒"))
        assertTrue(GrabDecision.waitingText(2, 10, 1500L).contains("等 1.5 秒"))
    }

    @Test
    fun `progressText 没人跑就照实说`() {
        assertEquals("没有在跑的任务", GrabDecision.progressText(0))
        assertEquals("正在抢课：2 个任务在跑", GrabDecision.progressText(2))
    }

    @Test
    fun `没抢上时把教务原话带上`() {
        val text = GrabDecision.giveUpText(5, "人数已满")
        assertTrue(text.contains("5"))
        assertTrue(text.contains("人数已满"))
    }

    @Test
    fun `教务没说原因时不许编一个原因`() {
        val text = GrabDecision.giveUpText(5, "")
        assertFalse(text.contains("："))
        assertTrue(text.contains("教务一直没给原因"))
    }

    @Test
    fun `窗口关了的文案说的是没机会不是网络不好`() {
        val text = GrabDecision.closedText("不在选课时间")
        assertTrue(text.contains("选课窗口关了"))
        assertTrue(text.contains("不在选课时间"))
        assertFalse(text.contains("网络"))
    }

    @Test
    fun `登录过期说的是暂停不是失败`() {
        val text = GrabDecision.needLoginText("")
        assertTrue(text.contains("暂停"))
        assertFalse(text.contains("失败"))
    }

    @Test
    fun `成功文案带上课程名`() {
        assertEquals("抢到了：高等数学", GrabDecision.successTitle("高等数学"))
        assertEquals("抢到了：一门课", GrabDecision.successTitle("   "))
    }

    // ── shouldRun：暂停是用户按下的，引擎不许绕过 ───────────────────────────

    @Test
    fun `只有等待中与抢课中会被引擎跑`() {
        assertTrue(GrabDecision.shouldRun(GrabStatus.PENDING))
        assertTrue(GrabDecision.shouldRun(GrabStatus.RUNNING))
    }

    @Test
    fun `用户按的暂停不跑，已经结束的也不跑`() {
        assertFalse(GrabDecision.shouldRun(GrabStatus.PAUSED))
        assertFalse(GrabDecision.shouldRun(GrabStatus.SUCCESS))
        assertFalse(GrabDecision.shouldRun(GrabStatus.FAILED))
        assertFalse(GrabDecision.shouldRun(GrabStatus.CANCELLED))
    }

    @Test
    fun `认不出的状态不跑，宁可让用户多点一次`() {
        assertFalse(GrabDecision.shouldRun(""))
        assertFalse(GrabDecision.shouldRun("WHATEVER"))
    }

    // ── queued（自动接抢）：计划落盘 → 读回 → 重建顺序 ────────────────────────

    /** 队列里一门课的一行。`createdAt` 默认同批（建任务那一刻是同一毫秒）—— 这正是难点。 */
    private fun row(id: Long, label: String, createdAt: Long = 1000L) =
        GrabDecision.QueueRow(id = id, label = label, createdAt = createdAt)

    @Test
    fun `计划写进日志再读回来，课名与顺序都不变`() {
        val plan = GrabDecision.QueuePlan(
            startRank = 1,
            courses = listOf(
                GrabDecision.QueueCourse("高等数学", "张三", "周一 1-2"),
                GrabDecision.QueueCourse("线性代数", "李四", "周二 3-4"),
                GrabDecision.QueueCourse("概率论", "王五", "周三 5-6")
            ),
            more = 3
        )
        val line = GrabDecision.queueLogText(plan)
        assertTrue(line.startsWith(GrabDecision.QUEUE_LOG_MARK))
        // 计划里只写「后面那几门」：第一门就是正在抢的那一门，不必再写在计划里
        assertEquals(listOf("线性代数", "概率论"), GrabDecision.queueFromLog(listOf(line), 3))
    }

    @Test
    fun `队列里只有一门时不写计划，引擎也就没得可接`() {
        val plan = GrabDecision.QueuePlan(1, listOf(GrabDecision.QueueCourse("高等数学")), more = 3)
        assertEquals("", GrabDecision.queueLogText(plan))
        assertEquals(null, GrabDecision.queueFromLog(listOf(GrabDecision.queueLogText(plan)), 1))
    }

    @Test
    fun `任务数比计划里写的课还少就说这条队列已经变了，不许瞎接`() {
        val plan = GrabDecision.QueuePlan(
            1,
            listOf(
                GrabDecision.QueueCourse("高等数学"),
                GrabDecision.QueueCourse("线性代数"),
                GrabDecision.QueueCourse("概率论")
            ),
            more = 3
        )
        val line = GrabDecision.queueLogText(plan)
        // 用户把排队中的一门删了：表里只剩 2 条，计划里写着 2 门后面还有课 ⇒ 对不上
        assertEquals(null, GrabDecision.queueFromLog(listOf(line), 1))
        assertEquals(listOf("线性代数", "概率论"), GrabDecision.queueFromLog(listOf(line), 2))
    }

    @Test
    fun `没有计划日志、日志里没有计划那行、任务数为零都读不出来`() {
        assertEquals(null, GrabDecision.queueFromLog(emptyList(), 3))
        assertEquals(null, GrabDecision.queueFromLog(listOf("随便一条日志"), 3))
        assertEquals(null, GrabDecision.queueFromLog(listOf(GrabDecision.QUEUE_LOG_MARK), 3))
        assertEquals(null, GrabDecision.queueFromLog(listOf(GrabDecision.QUEUE_LOG_MARK + " 从第 1 门开始："), 3))
        assertEquals(null, GrabDecision.queueFromLog(listOf(GrabDecision.QUEUE_LOG_MARK + " 从第 1 门开始：线性代数"), 0))
    }

    @Test
    fun `同一毫秒建出来的几条任务也能排出一条确定的顺序`() {
        // 数据库回的是 ORDER BY createdAt DESC，而这四条 createdAt 完全一样 ——
        // 顺序只能由「计划里写的课名」定，绝不能靠数据库给的先后。
        val rows = listOf(
            row(4L, "概率论"),
            row(1L, "高等数学"),
            row(3L, "线性代数"),
            row(2L, "大学物理")
        )
        val chain = GrabDecision.queueChain(
            headId = 1L,
            rows = rows,
            names = listOf("线性代数", "概率论")
        )
        assertEquals(listOf(1L, 3L, 4L), chain)
    }

    @Test
    fun `队列里删掉一门之后，后面的仍然按计划接上，不会跳错门`() {
        val rows = listOf(row(1L, "高等数学"), row(3L, "线性代数"), row(4L, "概率论"))
        // 第 2 门（大学物理）被删了：计划里它还在，但表里已经没有它
        val chain = GrabDecision.queueChain(1L, rows, listOf("大学物理", "线性代数", "概率论"))
        assertEquals(listOf(1L, 3L, 4L), chain)
    }

    @Test
    fun `队首认不出来就回空表，宁可这一轮到此为止也不乱抢一门`() {
        assertEquals(emptyList<Long>(), GrabDecision.queueChain(99L, listOf(row(1L, "高等数学")), listOf("线性代数")))
        assertEquals(emptyList<Long>(), GrabDecision.queueChain(1L, emptyList(), listOf("线性代数")))
    }

    @Test
    fun `重名的课只认同批建出来的那一条，不抓一条以前的旧任务`() {
        // 用户以前单独建过一条「高等数学」的抢课任务（createdAt 更早），
        // 这次又建了一条以「高等数学」开头的队列 —— 不能被那条旧任务顶掉。
        val rows = listOf(
            row(1L, "高等数学", createdAt = 500L),
            row(2L, "高等数学", createdAt = 2000L),
            row(3L, "线性代数", createdAt = 2000L)
        )
        val chain = GrabDecision.queueChain(2L, rows, listOf("线性代数"))
        assertEquals(listOf(2L, 3L), chain)
    }

    @Test
    fun `两条队列同时在跑时，各认各的队首`() {
        val first = row(1L, "高等数学", createdAt = 1000L)
        val second = row(5L, "大学英语", createdAt = 9000L)
        val owners = listOf(first, second)
        // 第一条队列里的第 2 门：不晚于它的队首只有一个
        assertEquals(first, GrabDecision.ownerOf(row(2L, "线性代数", createdAt = 1000L), owners))
        // 第二条队列里的第 2 门：不晚于它的队首是最新的那个（第二条）
        assertEquals(second, GrabDecision.ownerOf(row(6L, "英语听力", createdAt = 9000L), owners))
        // 队首自己认自己
        assertEquals(second, GrabDecision.ownerOf(second, owners))
        // 比两个队首都早的任务不属于任何一条队列：宁可不接
        assertEquals(null, GrabDecision.ownerOf(row(0L, "旧任务", createdAt = 10L), owners))
    }

    // ── 排队中：引擎写的 PAUSED 与用户按的暂停必须分开 ────────────────────────

    @Test
    fun `排队中那一句说清了排在第几门、一共几门`() {
        val two = GrabDecision.queueWaitText(2, 3)
        assertTrue(two.startsWith(GrabDecision.QUEUE_WAIT_MARK))
        assertTrue(two.contains("第 2 门"))
        assertTrue(two.contains("共 3 门"))
    }

    @Test
    fun `位次与门数给得不合理时照最保守的画，不说出不存在的位置`() {
        assertTrue(GrabDecision.queueWaitText(0, 3).contains("第 1 门"))
        assertTrue(GrabDecision.queueWaitText(5, 3).contains("第 5 门"))
        assertTrue(GrabDecision.queueWaitText(1, 1).contains("等前面那门有结果"))
    }

    @Test
    fun `引擎写的排队算排队，用户自己按的暂停不算`() {
        assertTrue(
            GrabDecision.isQueuedWaiting(
                GrabStatus.PAUSED,
                GrabDecision.queueWaitText(2, 3)
            )
        )
        // 用户自己按的暂停：消息是引擎写的别的句子，认不出来 ⇒ 照旧说「已暂停」
        assertFalse(GrabDecision.isQueuedWaiting(GrabStatus.PAUSED, "需要重新登录"))
        assertFalse(GrabDecision.isQueuedWaiting(GrabStatus.PAUSED, ""))
        // 状态不是暂停时，哪怕消息里带着那个标记也不算（比如已经轮到它了）
        assertFalse(GrabDecision.isQueuedWaiting(GrabStatus.PENDING, GrabDecision.queueWaitText(2, 3)))
        assertFalse(GrabDecision.isQueuedWaiting(GrabStatus.FAILED, GrabDecision.queueWaitText(2, 3)))
    }

    @Test
    fun `接抢那两句都说清了是第 1 门没抢到、接的是哪一门`() {
        val t = GrabDecision.autoNextBeginText("高等数学", "线性代数")
        assertTrue(t.contains("第 1 门"))
        assertTrue(t.contains("高等数学"))
        assertTrue(t.contains("线性代数"))
        assertTrue(GrabDecision.queueEndText(3).contains("3 门"))
        assertTrue(GrabDecision.queueCancelledText("高等数学", 2).contains("2 门"))
    }
}
