package com.haut.assistant.ui

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/** 主页信息卡片（顺序即默认展示顺序）。 */
internal enum class InfoKind(val cardTitle: String) {
    WATER("宿舍水电"),
    WEATHER("今日天气"),
    NET("校园网流量"),
    TODAY("今日日期"),
    NEXT("下一节课"),
    XXT("学习通收件箱"),
    ITEST("最新 iTEST 考试"),
    EXPRESS("最新快递"),
    TAKEOUT("最新外卖"),
    UNIPUS("U校园课程"),
    LIB_RES("图书馆预约"),
    LIB_LOAN("图书馆借阅"),
    WJCF("最新违纪"),
    LEAVE("最近请假"),
    FESTIVAL("节日 / 节气"),
    VENUE("场地提醒"),
    EXAM("最近考试"),
    PANG("胖乖设备"),
    TICE("体测成绩"),
    BMI("BMI / 身高体重"),
    HUYOU("狐友今日热门"),
    DOWNLOAD("下载器进度"),
    CALENDAR("校历下一事件");

    companion object {
        fun of(key: String): InfoKind? = entries.firstOrNull { it.name == key }
    }
}

/** 我的页卡片分组（相似卡片放在一起）。 */
internal enum class InfoGroup(val label: String) {
    STUDY("学习"),
    SCHEDULE("日程"),
    CAMPUS("校园"),
    LIFE("生活"),
    OTHER("其它")
}

/** 节日/节气的本机算法结果。 */
data class FestivalTerm(val name: String, val date: LocalDate, val kind: String)

/**
 * 我的页用到的纯逻辑：节日节气、BMI 与卡片布局偏好。
 *
 * 这里不联网、不读写敏感凭据，方便单测固定住行为。
 */
object ProfileExtras {

    // ------------------------------------------------------------------ 布局偏好

    private const val PREF = "profile_card_layout"
    private const val KEY_ORDER = "order"
    private const val KEY_HIDDEN = "hidden"

    val defaultOrder: List<String> = InfoKind.entries.map { it.name }

    fun labelOf(key: String): String = InfoKind.of(key)?.cardTitle ?: key

    internal fun groupOf(key: String): InfoGroup = when (InfoKind.of(key)) {
        InfoKind.XXT, InfoKind.ITEST, InfoKind.UNIPUS, InfoKind.TICE,
        InfoKind.BMI, InfoKind.DOWNLOAD -> InfoGroup.STUDY
        InfoKind.TODAY, InfoKind.NEXT, InfoKind.EXAM, InfoKind.FESTIVAL,
        InfoKind.CALENDAR, InfoKind.LEAVE, InfoKind.VENUE -> InfoGroup.SCHEDULE
        InfoKind.WATER, InfoKind.NET, InfoKind.LIB_RES, InfoKind.LIB_LOAN,
        InfoKind.WJCF -> InfoGroup.CAMPUS
        InfoKind.WEATHER, InfoKind.EXPRESS, InfoKind.TAKEOUT, InfoKind.PANG,
        InfoKind.HUYOU -> InfoGroup.LIFE
        null -> InfoGroup.OTHER
    }

    /** 补齐缺失卡片，然后把相似卡片归到同一组；组内保留用户调整过的先后顺序。 */
    fun normalize(raw: List<String>): List<String> {
        val present = raw.filter { InfoKind.of(it) != null }.distinct()
        val full = present + defaultOrder.filter { it !in present }
        val index = full.withIndex().associate { it.value to it.index }
        return full.sortedWith(compareBy({ groupOf(it).ordinal }, { index[it] ?: 0 }))
    }

    internal fun groupOrder(order: List<String>): List<Pair<InfoGroup, List<String>>> =
        InfoGroup.entries.map { g -> g to normalize(order).filter { groupOf(it) == g } }
            .filter { it.second.isNotEmpty() }

    fun loadOrder(ctx: Context): List<String> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_ORDER, "").orEmpty()
        val list = if (raw.isBlank()) emptyList() else raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return normalize(list)
    }

    fun loadHidden(ctx: Context): Set<String> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_HIDDEN, "").orEmpty()
        return decodeHidden(raw)
    }

    fun decodeHidden(raw: String): Set<String> =
        raw.split(",").map { it.trim() }.filter { InfoKind.of(it) != null }.toSet()

    fun save(ctx: Context, order: List<String>, hidden: Set<String>) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_ORDER, normalize(order).joinToString(","))
            .putString(KEY_HIDDEN, hidden.filter { InfoKind.of(it) != null }.joinToString(","))
            .apply()
    }

    fun visible(order: List<String>, hidden: Set<String>): List<String> =
        normalize(order).filter { it !in hidden }

    fun move(order: List<String>, key: String, delta: Int): List<String> {
        val list = normalize(order).toMutableList()
        val same = list.withIndex().filter { groupOf(it.value) == groupOf(key) }.map { it.index }
        val pos = same.indexOf(list.indexOf(key))
        if (pos < 0) return list
        val targetPos = (pos + delta).coerceIn(0, same.lastIndex)
        if (targetPos == pos) return list
        val i = same[pos]
        val j = same[targetPos]
        val item = list.removeAt(i)
        list.add(j, item)
        return normalize(list)
    }

    // ------------------------------------------------------------------ 节日 / 节气

    /** 21 世纪节气日期的计算常数（月份 + C 值，按日期顺序排列）。 */
    private val TERM_C: List<Triple<String, Int, Double>> = listOf(
        Triple("小寒", 1, 5.4055),
        Triple("大寒", 1, 20.12),
        Triple("立春", 2, 3.87),
        Triple("雨水", 2, 18.73),
        Triple("惊蛰", 3, 5.63),
        Triple("春分", 3, 20.646),
        Triple("清明", 4, 4.81),
        Triple("谷雨", 4, 20.1),
        Triple("立夏", 5, 5.52),
        Triple("小满", 5, 21.04),
        Triple("芒种", 6, 5.678),
        Triple("夏至", 6, 21.37),
        Triple("小暑", 7, 7.108),
        Triple("大暑", 7, 22.83),
        Triple("立秋", 8, 7.5),
        Triple("处暑", 8, 23.13),
        Triple("白露", 9, 7.646),
        Triple("秋分", 9, 23.042),
        Triple("寒露", 10, 8.318),
        Triple("霜降", 10, 23.438),
        Triple("立冬", 11, 7.438),
        Triple("小雪", 11, 22.36),
        Triple("大雪", 12, 7.18),
        Triple("冬至", 12, 21.94)
    )

    private val FESTIVALS: List<Pair<String, MonthDay>> = listOf(
        "元旦" to MonthDay.of(1, 1),
        "妇女节" to MonthDay.of(3, 8),
        "植树节" to MonthDay.of(3, 12),
        "劳动节" to MonthDay.of(5, 1),
        "青年节" to MonthDay.of(5, 4),
        "儿童节" to MonthDay.of(6, 1),
        "建党节" to MonthDay.of(7, 1),
        "建军节" to MonthDay.of(8, 1),
        "教师节" to MonthDay.of(9, 10),
        "国庆节" to MonthDay.of(10, 1)
    )

    /** 某年的 24 节气（21 世纪公式：floor(Y×0.2422+C) − floor((Y−1)/4)）。 */
    fun solarTerms(year: Int): List<FestivalTerm> {
        val yy = year % 100
        val leap = floor((yy - 1) / 4.0).toInt()
        return TERM_C.map { (name, month, c) ->
            val day = floor(yy * 0.2422 + c).toInt() - leap
            FestivalTerm(name, LocalDate.of(year, month, day.coerceIn(1, 31)), "节气")
        }
    }

    fun allTermsAndFestivals(year: Int): List<FestivalTerm> {
        val festivals = FESTIVALS.map { (name, md) ->
            FestivalTerm(name, md.atYear(year), "节日")
        }
        return (festivals + solarTerms(year)).sortedBy { it.date }
    }

    /** 从今天起最近的一个节日或节气（当天也算）。 */
    fun nextFestivalOrTerm(today: LocalDate): FestivalTerm? {
        val all = allTermsAndFestivals(today.year) + allTermsAndFestivals(today.year + 1)
        return all.filter { !it.date.isBefore(today) }.minByOrNull { it.date }
    }

    fun festivalLine(today: LocalDate): String? {
        val f = nextFestivalOrTerm(today) ?: return null
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, f.date)
        val week = when (f.date.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            else -> "周日"
        }
        val whenText = if (days == 0L) "就是今天" else "还有 $days 天"
        return f.date.format(DateTimeFormatter.ofPattern("MM-dd", Locale.CHINA)) + " $week · $whenText"
    }

    // ------------------------------------------------------------------ BMI

    private val BMI_RAW = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*[/／]\\s*([0-9]+(?:\\.[0-9]+)?)")

    /** 体测原文形如 `165.3/85.4`（厘米/千克），返回厘米与千克。 */
    fun heightWeight(raw: String): Pair<Double, Double>? {
        val m = BMI_RAW.find(raw) ?: return null
        val cm = m.groupValues[1].toDoubleOrNull() ?: return null
        val kg = m.groupValues[2].toDoubleOrNull() ?: return null
        if (cm !in 100.0..250.0 || kg !in 25.0..300.0) return null
        return cm to kg
    }

    fun bmiOf(raw: String): Double? {
        val (cm, kg) = heightWeight(raw) ?: return null
        val m = cm / 100.0
        return kg / (m * m)
    }

    fun bmiText(bmi: Double): String = String.format(Locale.US, "%.1f", bmi)

    fun bmiGrade(bmi: Double): String = when {
        bmi < 18.5 -> "偏瘦"
        bmi < 24.0 -> "正常"
        bmi < 28.0 -> "超重"
        else -> "肥胖"
    }
}
