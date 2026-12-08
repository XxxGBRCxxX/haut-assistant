package com.haut.assistant.reminder

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * 课前提醒的**计划层**：纯逻辑、零 Android 依赖（只用 java.util.Calendar / java.util.TimeZone
 * 与工程自己的 model / time 类），所以整段能在 JVM 单测里跑。这是课前提醒的**唯一真相源**：
 * 界面、开机重排、闹钟调度都从这里拿「该在什么时刻响、响哪一条、通知里写什么」。
 *
 * ## 需求
 * 每节课可独立开启通知，自定义提前 N 分钟推送课前通知（需求文档第 2 节末）。
 *
 * ## 排一条提醒的完整规则（每一条都有单测盯着）
 *   1. 只看 [Course.remindEnabled] 为 true 的课。提前分钟数越界（不在
 *      [MIN_AHEAD_MINUTES]..[MAX_AHEAD_MINUTES] 之间）一律走 [saneAhead] 回落到 15 分钟，
 *      **不因为分钟数不合法就丢掉这门课** —— 丢掉的后果是用户以为开了提醒却永远收不到。
 *   2. 只排**未来 7 天**（含今天，共 7 个自然日，按传入的 [TimeZone] 划天）。
 *      已经过去的课前时刻**不补发**：用户不需要在下午收到「早上 8 点的课快开始了」。
 *   3. 周次过滤：`week <= 0` 不过滤；`week > 0` 时只有
 *      `week in WeekParser.weeks(section.weeks)` 的分段才排。
 *      **空串与认不出的写法一律按「每周都有」处理**：注意 `WeekParser.weeks` 收到空串时
 *      返回的是**空集**，而空串在业务上的含义是「每周都上」（见 WeekParser 的 KDoc），
 *      所以这里必须把空集当成「不过滤」。若照字面写 `week in weeks`，
 *      一门没写周次的课会在 `week > 0` 时彻底收不到提醒，而且界面上开关还亮着。
 *   4. 同一天的课**必须一起喂给 [TimeEngine.buildDay]**：时间引擎要靠「上一门课结束 +
 *      课间休息」把后面的课顺延，单独算一门会把 10:25 的课算成 10:10。
 *      因此参与计算的是**当天所有**分段（不论它开没开提醒）—— 开不开提醒只决定
 *      「这一条要不要排」，不改变当天的作息。
 *   5. 同一门课的不同分段、不同日期各有各的 [Item.key]，key 里带具体的 `yyyy-MM-dd`
 *      （不能只用「课程 + 星期 + 节次」，那样同一天同一分段在不同日期会算成同一个 key，
 *      闹钟互相覆盖）。
 *   6. 结果按 [Item.triggerAt] 升序（同一时刻按 key 排，保证多次调用结果完全一样）。
 *   7. 算不出来的（时间规则不可用、课没有任何可用分段、开始时刻认不出、requestCode 撞码）
 *      **不静默跳过**：全部记进 [Schedule.troubles] 交给调用方去说。
 *      [plan] 只回 items，是给不在意细节的调用方用的便捷重载。
 *
 * ## 一个已知的边界（下一批可以改）
 * 周次过滤用的是**调用方传入的那一个 week**，7 天窗口里跨到下一周的那几天也用它。
 * 所以「周次写得很窄的课」（例如只上第 6-8 周）在周日排下周一时会漏一次、
 * 已经结束的课也可能在那一两天多响一次。窗口 7 天里每个星期几只出现一次，
 * 所以同一分段不会重复排。要根治得把「某个日期属于第几教学周」也传进来
 * （签名里没有这个参数），届时在 [schedule] 里按天分别求 week 即可。
 */
object ReminderPlan {

    /** 一条待提醒的课。 */
    data class Item(
        val courseId: Long,
        val courseName: String,
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val startText: String,
        val endText: String,
        val room: String,
        /** 该在什么时刻响（epoch 毫秒，本地时区） */
        val triggerAt: Long,
        /** 通知正文里写「还有 N 分钟上课」用的 N */
        val aheadMinutes: Int,
        /** 稳定且唯一的 requestCode（同一门课同一天同一分段每天都固定） */
        val requestCode: Int,
        /** 同一门课同一天同一分段用来互相覆盖的 key */
        val key: String
    )

    /**
     * 排不出来的那一条。**失败路径必须说失败**：调用方可以拿它去界面提示或写日志，
     * 而不是让用户对着一盏亮着的开关等到天荒地老。
     */
    data class Trouble(val courseId: Long, val courseName: String, val reason: String)

    /** 一次排程的完整结果：排出来的条目 + 排不出来的原因。 */
    data class Schedule(val items: List<Item>, val troubles: List<Trouble>)

    /** 提前分钟数的合法区间：早于 1 分钟没有意义，晚于 2 小时不是「课前提醒」。 */
    const val MIN_AHEAD_MINUTES = 1
    const val MAX_AHEAD_MINUTES = 120

    /** 提前分钟数不合法时的兜底值。 */
    const val DEFAULT_AHEAD_MINUTES = 15

    /** 一次只排这么多天（含今天）。 */
    const val WINDOW_DAYS = 7

    /**
     * 提前分钟数不合法时的兜底（回 15）。界面可以把「传进来的是多少、算出来的是多少」
     * 摆在一起提示用户，见 [saneAhead] 的返回值。
     */
    fun saneAhead(minutes: Int): Int =
        if (minutes in MIN_AHEAD_MINUTES..MAX_AHEAD_MINUTES) minutes else DEFAULT_AHEAD_MINUTES

    /**
     * requestCode 的稳定算法：FNV-1a 32 位哈希，最后 `and 0x7FFFFFFF` 保证非负。
     *
     * 为什么不用 `String.hashCode()`：它在 Java 里有定义但**跨版本/跨实现没有承诺**，
     * 而且负数 requestCode 在部分厂商 ROM 上 `AlarmManager` 行为不一致
     * （有的直接不响）。为什么不用「按 key 排序取序号」：那种做法在课表变动之后
     * 会让同一条提醒换号，旧闹钟就撤不掉了。纯函数哈希的取舍是同 key 恒定、
     * 不同 key 有小概率撞（7 天窗口里几十条，撞的概率约百万分之一）；
     * 真撞了由 [schedule] 记一条 trouble 并少排一条，不静默。
     */
    fun requestCodeOf(key: String): Int {
        var hash = 0x811C9DC5.toInt()
        val bytes = key.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    /**
     * 星期几的人话写法：1..7 -> 周一..周日。
     * **越界回空串，不回「周一」** —— 回落到周一等于把周日的课说成周一，
     * 那比什么都不说更糟。
     */
    fun dayName(day: Int): String = when (day) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> ""
    }

    /**
     * 通知正文里「还有多久」那一段。只陈述事实，不带命令口吻
     * （无障碍读屏会把命令式的话念得很紧张）。
     */
    fun remainingText(minutes: Int): String = when {
        minutes > 0 -> "还有 $minutes 分钟"
        minutes == 0 -> "马上开始"
        else -> "已经过了 ${-minutes} 分钟"
    }

    /** 通知标题，形如「快上课了：高等数学」。 */
    fun titleOf(item: Item): String = "快上课了：${item.courseName}"

    /**
     * 通知正文：**几点的课、还有多久、在哪** 三件事都要说清，形如
     * 「10:10 开始（还有 15 分钟）· 教三楼 302」。
     * 地点没填时直说「教室还没填」，**不编一个教室**。
     */
    fun textOf(item: Item): String {
        val room = item.room.trim().ifEmpty { "教室还没填" }
        return "${item.startText} 开始（${remainingText(item.aheadMinutes)}）· $room"
    }

    /**
     * 从课表算出「从 [afterMillis] 起 7 天内」该响的提醒，按 [Item.triggerAt] 升序。
     *
     * 想拿到「哪几条排不出来」的调用方请用 [schedule]。
     *
     * @param courses 当前账号的全部课程（**包括没开提醒的**：当天的作息要它们一起算），
     *   顺序无所谓，内部按天重新组织。
     * @param week 当前教学周；`<= 0` 表示不按周次过滤。
     * @param rule 全局时间规则（[TimeEngine.TimeRule]）；规则不可用时一条都不排，
     *   原因在 [Schedule.troubles] 里。
     * @param afterMillis 排程的「现在」（epoch 毫秒）。
     * @param zone 划天用的时区，默认本机时区；单测里传固定时区才可复现。
     */
    fun plan(
        courses: List<Course>,
        week: Int,
        rule: TimeEngine.TimeRule,
        afterMillis: Long,
        zone: TimeZone = TimeZone.getDefault()
    ): List<Item> = schedule(courses, week, rule, afterMillis, zone).items

    /** 与 [plan] 同一件事，但同时回「哪几条排不出来、为什么」。 */
    fun schedule(
        courses: List<Course>,
        week: Int,
        rule: TimeEngine.TimeRule,
        afterMillis: Long,
        zone: TimeZone = TimeZone.getDefault()
    ): Schedule {
        val troubles = ArrayList<Trouble>()

        // 规则不可用时不能照算：TimeEngine.buildDay 在基准时间认不出时会拿 0 顶替，
        // 排出来的会是「凌晨 00:00 的课」，那是编出来的时间而不是算不出来的时间。
        if (!rule.sane) {
            troubles.add(
                Trouble(
                    0L,
                    "",
                    "课表时间规则不可用（上午 ${rule.baseMorning}、下午 ${rule.baseAfternoon}、" +
                        "晚上 ${rule.baseEvening}，单节 ${rule.durationMinutes} 分钟，" +
                        "课内休息 ${rule.breakInCourse} 分钟，课间休息 ${rule.breakBetweenCourses} 分钟），" +
                        "这一轮一条课前提醒都排不出来，请先去设置里把时间改对"
                )
            )
            return Schedule(emptyList(), troubles)
        }

        // 开了提醒、却没有任何可用分段的课：用户以为开着提醒，实际上永远收不到。
        for (c in courses) {
            if (!c.remindEnabled) continue
            if (c.sections.none { it.valid }) {
                troubles.add(
                    Trouble(
                        c.id,
                        c.name,
                        "这门课开了课前提醒，但没有一段可用的上课时间（星期不在 1..7，或结束节次早于起始节次），这一轮排不出来"
                    )
                )
            }
        }

        val items = ArrayList<Item>()
        val firstDay = startOfDay(afterMillis, zone)

        for (offset in 0 until WINDOW_DAYS) {
            val day = Calendar.getInstance(zone)
            day.timeInMillis = firstDay
            day.add(Calendar.DAY_OF_MONTH, offset)

            val dateText = dateTextOf(day)
            val today = isoDayOf(day)

            // 当天所有分段（不论开没开提醒）一起进时间引擎，作息才算得对
            val times = ArrayList<TimeEngine.CourseTime>()
            val owners = LinkedHashMap<String, Pair<Course, CourseSection>>()
            for (c in courses) {
                for ((index, s) in c.sections.withIndex()) {
                    if (!s.valid) continue
                    if (s.day != today) continue
                    if (week > 0 && !weekAllows(s.weeks, week)) continue
                    val key = engineKeyOf(c.id, dateText, s, index)
                    times.add(
                        TimeEngine.CourseTime(
                            key = key,
                            name = c.name,
                            startPeriod = s.startPeriod,
                            endPeriod = s.endPeriod,
                            override = c.override.takeIf { ov -> !ov.empty }
                        )
                    )
                    owners[key] = c to s
                }
            }
            if (times.isEmpty()) continue

            val slots = LinkedHashMap<String, TimeEngine.Slot>()
            for (slot in TimeEngine.buildDay(times, rule)) slots[slot.key] = slot

            for ((key, owner) in owners) {
                val course = owner.first
                val section = owner.second
                if (!course.remindEnabled) continue

                val slot = slots[key]
                if (slot == null) {
                    troubles.add(
                        Trouble(
                            course.id,
                            course.name,
                            "时间引擎没有给出 ${dateText} ${section.startPeriod}-${section.endPeriod} 节这一段的起止时刻，这一条排不出来"
                        )
                    )
                    continue
                }
                val startMinutes = TimeEngine.toMinutes(slot.start)
                if (startMinutes == null) {
                    troubles.add(
                        Trouble(
                            course.id,
                            course.name,
                            "算不出 ${dateText} 这一段的开始时刻（时间引擎回的是 ${slot.start}），这一条排不出来"
                        )
                    )
                    continue
                }

                val ahead = saneAhead(course.remindMinutes)
                val trigger = Calendar.getInstance(zone)
                trigger.timeInMillis = day.timeInMillis
                trigger.add(Calendar.MINUTE, startMinutes - ahead)
                val triggerAt = trigger.timeInMillis

                // 过去的课前时刻不补发：下午收到「早上 8 点的课快开始了」只会让人莫名其妙
                if (triggerAt <= afterMillis) continue

                items.add(
                    Item(
                        courseId = course.id,
                        courseName = course.name,
                        day = section.day,
                        startPeriod = section.startPeriod,
                        endPeriod = section.endPeriod,
                        startText = slot.start,
                        endText = slot.end,
                        room = section.room,
                        triggerAt = triggerAt,
                        aheadMinutes = ahead,
                        requestCode = requestCodeOf(key),
                        key = key
                    )
                )
            }
        }

        items.sortWith(compareBy({ it.triggerAt }, { it.key }))

        // requestCode 撞了的话，两条闹钟共用一个 PendingIntent，后一条会把前一条顶掉，
        // 用户却以为两条都排上了。与其静默丢一条，不如少排一条并记下原因。
        val seen = HashMap<Int, String>()
        val out = ArrayList<Item>(items.size)
        for (item in items) {
            val previous = seen.put(item.requestCode, item.key)
            if (previous != null && previous != item.key) {
                troubles.add(
                    Trouble(
                        item.courseId,
                        item.courseName,
                        "这一条的提醒编号（${item.requestCode}）跟「$previous」算出来是同一个，" +
                            "两条闹钟会互相覆盖，所以只排了先到的那一条"
                    )
                )
                continue
            }
            out.add(item)
        }

        return Schedule(out, troubles)
    }

    // ---------------------------------------------------------------- 内部小工具

    /**
     * 这一周上不上。空集（周次是空串，或认不出的写法）按「每周都上」处理，
     * 见类注释第 3 条 —— `WeekParser.weeks` 对空串回的是空集，不是全周集合。
     */
    private fun weekAllows(raw: String, week: Int): Boolean {
        val weeks = WeekParser.weeks(raw)
        return weeks.isEmpty() || week in weeks
    }

    /**
     * 时间引擎里的 key：同一天里唯一即可。
     * 带上分段序号是为了区分「同一天、同一节次、不同周次/不同教室」的两段
     * （教务真的会这么排），否则它们在引擎里会合成一条、后面取 slot 时互相串。
     */
    private fun engineKeyOf(courseId: Long, dateText: String, section: CourseSection, index: Int): String =
        "$courseId#$dateText#${section.startPeriod}-${section.endPeriod}#$index"

    /** 传进来的时刻所在那一天的 00:00:00.000（按 [zone] 划天）。 */
    private fun startOfDay(millis: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** `Calendar.DAY_OF_WEEK`（周日 = 1）换成教务的 1..7（周一 = 1）。 */
    private fun isoDayOf(cal: Calendar): Int {
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 7 else dow - 1
    }

    /** 键里那句 `yyyy-MM-dd`。用 Locale.US 防止某些区域把数字写成别的字符。 */
    private fun dateTextOf(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )
}
