package com.haut.assistant.reminder

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * [ReminderPlan] 的单测：课前提醒的排程规则全部在这里钉住。
 *
 * 约定：
 *   - 时区固定成 Asia/Shanghai（没有夏令时，一年四季都是 UTC+8），
 *     否则同一条断言换个时区跑就会时红时绿。
 *   - 基准日期 2025-03-10（**周一**）、2025-03-12（周三）、2025-03-17（周一）。
 *   - 时刻一律跟着 [TimeEngine.buildDay] 走（ReminderPlan 自己不另算一套），
 *     默认规则下的实测值：当天第一门课从它所在**半天段**的基准时间开始，
 *     上午的节次（1 到 4 节）都是 08:30 起，一段连上 2 节占 95 分钟（45 + 5 + 45），
 *     所以单独的 1-2 节 = 08:30 到 10:05（单独的 3-4 节也是 08:30 到 10:05）；
 *     同一天里 1-2 节之后紧接着 3-4 节时，3-4 节顺延到 10:25 到 12:00
 *     （因为「上一门 10:05 结束 + 课间 20 分钟」比「自然起点 10:10」更晚）。
 */
class ReminderPlanTest {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    // ------------------------------------------------------------ 工具

    /** 按给定日期时间取 epoch 毫秒。 */
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, inZone: TimeZone = zone): Long {
        val c = Calendar.getInstance(inZone)
        c.clear()
        c.set(y, mo - 1, d, h, mi, 0)
        return c.timeInMillis
    }

    /** 2025-03-10（周一）。 */
    private fun monday(h: Int, mi: Int): Long = at(2025, 3, 10, h, mi)

    private fun defaultRule(): TimeEngine.TimeRule = TimeEngine.TimeRule()

    private fun course(
        id: Long,
        name: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        remind: Boolean = true,
        minutes: Int = 15,
        weeks: String = "",
        room: String = "",
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ): Course = Course(
        id = id,
        name = name,
        sections = listOf(
            CourseSection(
                day = day,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                weeks = weeks,
                room = room
            )
        ),
        override = override,
        remindEnabled = remind,
        remindMinutes = minutes
    )

    private fun oneItem(
        courses: List<Course>,
        week: Int = 0,
        rule: TimeEngine.TimeRule = defaultRule(),
        after: Long = monday(0, 0),
        inZone: TimeZone = zone
    ): ReminderPlan.Item {
        val items = ReminderPlan.plan(courses, week, rule, after, inZone)
        assertEquals("期望正好算出 1 条提醒", 1, items.size)
        return items[0]
    }

    /**
     * 故意另写一份 FNV-1a 32 位。requestCodeOf 一旦换了算法，已经排进系统的闹钟
     * 就对不上号、撤不掉了（`AlarmManager.cancel` 认的是 requestCode），
     * 所以这里钉住算法本身，而不只是钉住「稳定」「非负」这两条性质。
     */
    private fun expectedRequestCode(key: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (b in key.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    // ------------------------------------------------------------ 常量与纯工具

    @Test
    fun `提前分钟数的合法区间是 1 到 120，兜底 15`() {
        assertEquals(1, ReminderPlan.MIN_AHEAD_MINUTES)
        assertEquals(120, ReminderPlan.MAX_AHEAD_MINUTES)
        assertEquals(15, ReminderPlan.DEFAULT_AHEAD_MINUTES)
        assertEquals(7, ReminderPlan.WINDOW_DAYS)
    }

    @Test
    fun `dayName 把 1 到 7 说成周一到周日`() {
        assertEquals("周一", ReminderPlan.dayName(1))
        assertEquals("周二", ReminderPlan.dayName(2))
        assertEquals("周三", ReminderPlan.dayName(3))
        assertEquals("周四", ReminderPlan.dayName(4))
        assertEquals("周五", ReminderPlan.dayName(5))
        assertEquals("周六", ReminderPlan.dayName(6))
        assertEquals("周日", ReminderPlan.dayName(7))
    }

    @Test
    fun `dayName 越界回空串而不是回周一`() {
        assertEquals("", ReminderPlan.dayName(0))
        assertEquals("", ReminderPlan.dayName(-1))
        assertEquals("", ReminderPlan.dayName(8))
        assertEquals("", ReminderPlan.dayName(100))
    }

    @Test
    fun `remainingText 三种状态分别是还没到 正好到 已经过了`() {
        assertEquals("还有 15 分钟", ReminderPlan.remainingText(15))
        assertEquals("还有 1 分钟", ReminderPlan.remainingText(1))
        assertEquals("马上开始", ReminderPlan.remainingText(0))
        assertEquals("已经过了 5 分钟", ReminderPlan.remainingText(-5))
    }

    @Test
    fun `saneAhead 放行合法值`() {
        assertEquals(1, ReminderPlan.saneAhead(1))
        assertEquals(15, ReminderPlan.saneAhead(15))
        assertEquals(60, ReminderPlan.saneAhead(60))
        assertEquals(120, ReminderPlan.saneAhead(120))
    }

    @Test
    fun `saneAhead 越界一律回 15`() {
        assertEquals(15, ReminderPlan.saneAhead(0))
        assertEquals(15, ReminderPlan.saneAhead(-1))
        assertEquals(15, ReminderPlan.saneAhead(121))
        assertEquals(15, ReminderPlan.saneAhead(1000))
        assertEquals(15, ReminderPlan.saneAhead(Int.MIN_VALUE))
        assertEquals(15, ReminderPlan.saneAhead(Int.MAX_VALUE))
    }

    @Test
    fun `titleOf 说的是快上课了加课程名`() {
        val item = oneItem(listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2)))
        assertEquals("快上课了：高等数学", ReminderPlan.titleOf(item))
    }

    @Test
    fun `textOf 要说清几点开始 还有多久 在哪`() {
        val item = ReminderPlan.Item(
            courseId = 3,
            courseName = "高等数学",
            day = 1,
            startPeriod = 3,
            endPeriod = 4,
            startText = "10:10",
            endText = "11:45",
            room = "教三楼 302",
            triggerAt = 0L,
            aheadMinutes = 15,
            requestCode = 1,
            key = "k"
        )
        assertEquals("10:10 开始（还有 15 分钟）· 教三楼 302", ReminderPlan.textOf(item))
    }

    @Test
    fun `textOf 没有教室时直说教室还没填，不编一个`() {
        val item = ReminderPlan.Item(
            courseId = 3,
            courseName = "高等数学",
            day = 1,
            startPeriod = 3,
            endPeriod = 4,
            startText = "10:10",
            endText = "11:45",
            room = "   ",
            triggerAt = 0L,
            aheadMinutes = 15,
            requestCode = 1,
            key = "k"
        )
        assertEquals("10:10 开始（还有 15 分钟）· 教室还没填", ReminderPlan.textOf(item))
    }

    @Test
    fun `textOf 只有陈述，没有命令式的话`() {
        val item = ReminderPlan.Item(
            courseId = 3,
            courseName = "高等数学",
            day = 1,
            startPeriod = 3,
            endPeriod = 4,
            startText = "10:10",
            endText = "11:45",
            room = "教三楼 302",
            triggerAt = 0L,
            aheadMinutes = 15,
            requestCode = 1,
            key = "k"
        )
        val text = ReminderPlan.textOf(item)
        for (word in listOf("快去", "赶紧", "抓紧", "现在就去", "请", "别迟到")) {
            assertFalse("正文里不该出现命令式的「$word」：$text", text.contains(word))
        }
    }

    @Test
    fun `requestCodeOf 同一个 key 永远同一个号`() {
        val key = "7#2025-03-10#1-2#0"
        assertEquals(ReminderPlan.requestCodeOf(key), ReminderPlan.requestCodeOf(key))
        val rebuilt = buildString {
            append("7#")
            append("2025-03-10")
            append("#1-2#0")
        }
        assertEquals("内容相同就是同一个号", ReminderPlan.requestCodeOf(key), ReminderPlan.requestCodeOf(rebuilt))
    }

    @Test
    fun `requestCodeOf 永远非负`() {
        for (id in 1L..60L) {
            for (day in 1..7) {
                val code = ReminderPlan.requestCodeOf("$id#2025-03-10#$day-$day#0")
                assertTrue("requestCode 不能是负数：$code", code >= 0)
            }
        }
    }

    @Test
    fun `requestCodeOf 不同的 key 尽量不撞`() {
        val codes = HashSet<Int>()
        var count = 0
        for (id in 1L..20L) {
            for (period in 1..6) {
                val key = "$id#2025-03-1$period#$period-${period + 1}#0"
                codes.add(ReminderPlan.requestCodeOf(key))
                count += 1
            }
        }
        assertEquals("这一批 key 之间不该有撞码", count, codes.size)
    }

    @Test
    fun `requestCodeOf 用的就是 FNV-1a 这套算法`() {
        for (key in listOf("7#2025-03-10#1-2#0", "12#2025-03-17#3-4#1", "1#2025-03-12#1-2#0")) {
            assertEquals(
                "换哈希算法会让已排的闹钟全部撤不掉，必须钉住",
                expectedRequestCode(key),
                ReminderPlan.requestCodeOf(key)
            )
        }
    }

    // ------------------------------------------------------------ 排不排

    @Test
    fun `没有课表就一条都排不出来`() {
        val items = ReminderPlan.plan(emptyList(), 0, defaultRule(), monday(0, 0), zone)
        assertTrue(items.isEmpty())
    }

    @Test
    fun `没开提醒的课不排`() {
        val items = ReminderPlan.plan(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, remind = false)),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertTrue(items.isEmpty())
    }

    @Test
    fun `开了提醒的课在当天排出一条`() {
        val item = oneItem(listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2)))
        assertEquals(1L, item.courseId)
        assertEquals("高等数学", item.courseName)
        assertEquals(1, item.day)
        assertEquals(1, item.startPeriod)
        assertEquals(2, item.endPeriod)
        assertEquals("08:30", item.startText)
        assertEquals("10:05", item.endText)
        assertEquals(15, item.aheadMinutes)
    }

    @Test
    fun `提醒时刻是开始时刻减去提前分钟`() {
        val item = oneItem(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, minutes = 15)),
            after = monday(0, 0)
        )
        assertEquals(monday(8, 15), item.triggerAt)
    }

    @Test
    fun `自定义提前 30 分钟就在 08 点整响`() {
        val item = oneItem(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, minutes = 30))
        )
        assertEquals(30, item.aheadMinutes)
        assertEquals(monday(8, 0), item.triggerAt)
    }

    @Test
    fun `提前到上限 120 分钟也照算`() {
        val item = oneItem(
            listOf(course(1, "早操", day = 1, startPeriod = 1, endPeriod = 1, minutes = 120))
        )
        assertEquals(120, item.aheadMinutes)
        assertEquals(monday(6, 30), item.triggerAt)
    }

    /**
     * 注意一处**跨文件的语义冲突**（主控需要拍板，这里先按本次给的规格实现）：
     * `ui\ReminderScreen.kt` 与 `ui\RemindersScreen.kt` 把 `remindMinutes <= 0` 说成
     * 「不提醒」，而本次交给 ReminderPlan 的规格是「越界走 saneAhead，兜底 15 分钟」。
     * `TimetableRepo.setRemind` 把分钟数夹在 0..120，所以 0 是**存得进去**的值：
     * 界面上调到 0 时界面说「不提醒」，闹钟却会在课前 15 分钟响。两边必须一边倒。
     */
    @Test
    fun `提前分钟数越界时回落到 15 分钟，但提醒不能丢`() {
        val zero = oneItem(listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, minutes = 0)))
        assertEquals(15, zero.aheadMinutes)
        assertEquals(monday(8, 15), zero.triggerAt)

        val huge = oneItem(listOf(course(2, "线性代数", day = 1, startPeriod = 1, endPeriod = 2, minutes = 9999)))
        assertEquals(15, huge.aheadMinutes)
        assertEquals(monday(8, 15), huge.triggerAt)
    }

    @Test
    fun `没有有效分段的课记一条 trouble，而不是静默跳过`() {
        val broken = Course(
            id = 7,
            name = "坏课",
            sections = listOf(CourseSection(day = 0, startPeriod = 1, endPeriod = 2)),
            remindEnabled = true,
            remindMinutes = 15
        )
        val schedule = ReminderPlan.schedule(listOf(broken), 0, defaultRule(), monday(0, 0), zone)
        assertTrue(schedule.items.isEmpty())
        assertFalse("排不出来就必须说出来", schedule.troubles.isEmpty())
        assertEquals(1, schedule.troubles.size)
        assertEquals(7L, schedule.troubles[0].courseId)
        assertEquals("坏课", schedule.troubles[0].courseName)
        assertTrue(
            "原因里要说清是提醒这件事排不出来：${schedule.troubles[0].reason}",
            schedule.troubles[0].reason.contains("提醒")
        )
    }

    @Test
    fun `时间规则不可用时一条都不排并且记一条 trouble`() {
        val bad = TimeEngine.TimeRule(durationMinutes = 500)
        val schedule = ReminderPlan.schedule(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2)),
            0,
            bad,
            monday(0, 0),
            zone
        )
        assertTrue(schedule.items.isEmpty())
        assertEquals(1, schedule.troubles.size)
        assertEquals(0L, schedule.troubles[0].courseId)
        assertTrue(
            "原因里要提到时间规则：${schedule.troubles[0].reason}",
            schedule.troubles[0].reason.contains("时间规则")
        )
    }

    @Test
    fun `一切正常时 troubles 是空的`() {
        val schedule = ReminderPlan.schedule(
            listOf(
                course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2),
                course(2, "线性代数", day = 3, startPeriod = 3, endPeriod = 4)
            ),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertTrue("不该有无缘无故的 trouble：${schedule.troubles}", schedule.troubles.isEmpty())
    }

    // ------------------------------------------------------------ 时间窗口

    @Test
    fun `已经过去的课前时刻不补发`() {
        val items = ReminderPlan.plan(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2)),
            0,
            defaultRule(),
            monday(8, 20),
            zone
        )
        assertTrue("早上 8 点 20 分不该再排 8 点 15 的提醒", items.isEmpty())
    }

    @Test
    fun `提醒时刻正好等于现在时不排，早一毫秒才排`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        val trigger = monday(8, 15)
        assertTrue(ReminderPlan.plan(courseList, 0, defaultRule(), trigger, zone).isEmpty())
        assertEquals(1, ReminderPlan.plan(courseList, 0, defaultRule(), trigger - 1, zone).size)
    }

    @Test
    fun `只排未来 7 天，下下周同一天的课不在窗口里`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        // 周一 00:00 起算，窗口是 03-10 到 03-16，只含 03-10 这一个周一
        val items = ReminderPlan.plan(courseList, 0, defaultRule(), monday(0, 0), zone)
        assertEquals(1, items.size)
        assertTrue("key 里要带具体日期：${items[0].key}", items[0].key.contains("2025-03-10"))
        assertEquals(monday(8, 15), items[0].triggerAt)
    }

    @Test
    fun `从周二起算时排到的是下周一，日期也换成下周一`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        val items = ReminderPlan.plan(courseList, 0, defaultRule(), at(2025, 3, 11, 0, 0), zone)
        assertEquals(1, items.size)
        assertTrue("key 里要带下周一那一天：${items[0].key}", items[0].key.contains("2025-03-17"))
        assertEquals(at(2025, 3, 17, 8, 15), items[0].triggerAt)
    }

    @Test
    fun `同一门课在不同日期算出来的 key 与提醒编号都不同`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        val first = oneItem(courseList, after = monday(0, 0))
        val second = oneItem(courseList, after = at(2025, 3, 11, 0, 0))
        assertNotEquals("跨周的同一门课不能共用 key，否则闹钟互相覆盖", first.key, second.key)
        assertNotEquals(first.requestCode, second.requestCode)
    }

    @Test
    fun `结果按提醒时刻升序`() {
        val items = ReminderPlan.plan(
            listOf(
                course(1, "早课", day = 1, startPeriod = 1, endPeriod = 2),
                course(2, "后一节", day = 1, startPeriod = 3, endPeriod = 4),
                course(3, "周三的课", day = 3, startPeriod = 1, endPeriod = 2)
            ),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertEquals(3, items.size)
        for (i in 1 until items.size) {
            assertTrue(
                "第 $i 条比前一条早：${items[i - 1].triggerAt} -> ${items[i].triggerAt}",
                items[i].triggerAt >= items[i - 1].triggerAt
            )
        }
    }

    @Test
    fun `同样输入算两遍结果完全一样`() {
        val courseList = listOf(
            course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2),
            course(2, "线性代数", day = 3, startPeriod = 3, endPeriod = 4)
        )
        val first = ReminderPlan.plan(courseList, 2, defaultRule(), monday(0, 0), zone)
        val second = ReminderPlan.plan(courseList, 2, defaultRule(), monday(0, 0), zone)
        assertEquals(first, second)
    }

    @Test
    fun `plan 就是 schedule 的 items`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        val schedule = ReminderPlan.schedule(courseList, 0, defaultRule(), monday(0, 0), zone)
        assertEquals(schedule.items, ReminderPlan.plan(courseList, 0, defaultRule(), monday(0, 0), zone))
    }

    @Test
    fun `时区决定怎么划天`() {
        val courseList = listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2))
        val after = monday(0, 0)
        val shanghai = ReminderPlan.plan(courseList, 0, defaultRule(), after, zone)
        val london = ReminderPlan.plan(courseList, 0, defaultRule(), after, utc)
        assertEquals(1, shanghai.size)
        assertEquals(1, london.size)
        assertEquals(monday(8, 15), shanghai[0].triggerAt)
        assertEquals(at(2025, 3, 10, 8, 15, utc), london[0].triggerAt)
        assertNotEquals(shanghai[0].triggerAt, london[0].triggerAt)
    }

    // ------------------------------------------------------------ 周次过滤

    @Test
    fun `week 小于等于 0 时不按周次过滤`() {
        val courseList = listOf(
            course(1, "只上 1 到 4 周的课", day = 1, startPeriod = 1, endPeriod = 2, weeks = "1-4")
        )
        assertEquals(1, ReminderPlan.plan(courseList, 0, defaultRule(), monday(0, 0), zone).size)
        assertEquals(1, ReminderPlan.plan(courseList, -3, defaultRule(), monday(0, 0), zone).size)
    }

    @Test
    fun `week 落在周次里就排`() {
        val courseList = listOf(
            course(1, "只上 1 到 4 周的课", day = 1, startPeriod = 1, endPeriod = 2, weeks = "1-4")
        )
        assertEquals(1, ReminderPlan.plan(courseList, 1, defaultRule(), monday(0, 0), zone).size)
        assertEquals(1, ReminderPlan.plan(courseList, 4, defaultRule(), monday(0, 0), zone).size)
    }

    @Test
    fun `week 不在周次里就不排`() {
        val courseList = listOf(
            course(1, "只上 1 到 4 周的课", day = 1, startPeriod = 1, endPeriod = 2, weeks = "1-4")
        )
        val schedule = ReminderPlan.schedule(courseList, 5, defaultRule(), monday(0, 0), zone)
        assertTrue(schedule.items.isEmpty())
        assertTrue("这不算排不出来，别记 trouble：${schedule.troubles}", schedule.troubles.isEmpty())
    }

    @Test
    fun `周次是空串的课被当成每周都上`() {
        val courseList = listOf(course(1, "没写周次的课", day = 1, startPeriod = 1, endPeriod = 2, weeks = ""))
        assertEquals(1, ReminderPlan.plan(courseList, 8, defaultRule(), monday(0, 0), zone).size)
        assertEquals(1, ReminderPlan.plan(courseList, 30, defaultRule(), monday(0, 0), zone).size)
    }

    @Test
    fun `周次认不出来的课也按每周都上，不能让它永远收不到提醒`() {
        val courseList = listOf(
            course(1, "教务写了未安排", day = 1, startPeriod = 1, endPeriod = 2, weeks = "未安排")
        )
        assertEquals(1, ReminderPlan.plan(courseList, 6, defaultRule(), monday(0, 0), zone).size)
    }

    // ------------------------------------------------------------ 同一天多门课

    @Test
    fun `同一天多门课一起算，后一门按上一门结束顺延`() {
        val items = ReminderPlan.plan(
            listOf(
                course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2),
                course(2, "线性代数", day = 1, startPeriod = 3, endPeriod = 4)
            ),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertEquals(2, items.size)
        val first = items[0]
        val second = items[1]
        assertEquals("高等数学", first.courseName)
        assertEquals("08:30", first.startText)
        assertEquals("10:05", first.endText)
        assertEquals(monday(8, 15), first.triggerAt)

        assertEquals("线性代数", second.courseName)
        assertEquals("上一门 10:05 结束加课间 20 分钟，比自然起点 10:10 更晚", "10:25", second.startText)
        assertEquals("12:00", second.endText)
        assertEquals(monday(10, 10), second.triggerAt)
    }

    @Test
    fun `没开提醒的那门课也参与当天作息的计算`() {
        val items = ReminderPlan.plan(
            listOf(
                course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, remind = false),
                course(2, "线性代数", day = 1, startPeriod = 3, endPeriod = 4, remind = true)
            ),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertEquals(1, items.size)
        assertEquals("线性代数", items[0].courseName)
        assertEquals("10:25", items[0].startText)
        assertEquals(monday(10, 10), items[0].triggerAt)
    }

    @Test
    fun `同一门课两个分段各排一条，互不覆盖`() {
        val two = Course(
            id = 5,
            name = "大学物理",
            sections = listOf(
                CourseSection(day = 1, startPeriod = 1, endPeriod = 2, room = "一教 101"),
                CourseSection(day = 1, startPeriod = 3, endPeriod = 4, room = "一教 102")
            ),
            remindEnabled = true,
            remindMinutes = 15
        )
        val items = ReminderPlan.plan(listOf(two), 0, defaultRule(), monday(0, 0), zone)
        assertEquals(2, items.size)
        assertEquals("08:30", items[0].startText)
        assertEquals("10:25", items[1].startText)
        assertEquals("一教 101", items[0].room)
        assertEquals("一教 102", items[1].room)
        assertNotEquals(items[0].key, items[1].key)
        assertNotEquals(items[0].requestCode, items[1].requestCode)
    }

    @Test
    fun `同一门课在一周里的两天各排一条`() {
        val two = Course(
            id = 6,
            name = "英语",
            sections = listOf(
                CourseSection(day = 1, startPeriod = 1, endPeriod = 2),
                CourseSection(day = 3, startPeriod = 1, endPeriod = 2)
            ),
            remindEnabled = true,
            remindMinutes = 15
        )
        val items = ReminderPlan.plan(listOf(two), 0, defaultRule(), monday(0, 0), zone)
        assertEquals(2, items.size)
        assertEquals(monday(8, 15), items[0].triggerAt)
        assertEquals(at(2025, 3, 12, 8, 15), items[1].triggerAt)
        assertEquals(1, items[0].day)
        assertEquals(3, items[1].day)
    }

    @Test
    fun `所有排出来的提醒编号都不重复`() {
        val items = ReminderPlan.plan(
            listOf(
                course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2),
                course(2, "线性代数", day = 1, startPeriod = 3, endPeriod = 4),
                course(3, "大学物理", day = 2, startPeriod = 1, endPeriod = 2),
                course(4, "英语", day = 3, startPeriod = 3, endPeriod = 4),
                course(5, "体育", day = 5, startPeriod = 5, endPeriod = 6)
            ),
            0,
            defaultRule(),
            monday(0, 0),
            zone
        )
        assertEquals(5, items.size)
        val codes = items.map { it.requestCode }.toSet()
        assertEquals("提醒编号撞了的话两条闹钟会互相覆盖", items.size, codes.size)
    }

    @Test
    fun `课程自己指定的开始时间说了算`() {
        val item = oneItem(
            listOf(
                course(
                    id = 1,
                    name = "调过时间的课",
                    day = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    override = TimeEngine.CourseOverride(startTime = "09:00")
                )
            )
        )
        assertEquals("09:00", item.startText)
        assertEquals(monday(8, 45), item.triggerAt)
    }

    @Test
    fun `地点原样带进提醒`() {
        val item = oneItem(
            listOf(course(1, "高等数学", day = 1, startPeriod = 1, endPeriod = 2, room = "教三楼 302"))
        )
        assertEquals("教三楼 302", item.room)
        assertEquals("08:30 开始（还有 15 分钟）· 教三楼 302", ReminderPlan.textOf(item))
    }

    @Test
    fun `key 里带课程号 日期 节次和分段序号`() {
        val item = oneItem(listOf(course(42, "高等数学", day = 1, startPeriod = 3, endPeriod = 4)))
        assertTrue("key 的开头应当是课程号：${item.key}", item.key.startsWith("42#"))
        assertTrue("key 里要带日期：${item.key}", item.key.contains("2025-03-10"))
        assertTrue("key 里要带节次：${item.key}", item.key.contains("3-4"))
        assertEquals(ReminderPlan.requestCodeOf(item.key), item.requestCode)
    }
}
