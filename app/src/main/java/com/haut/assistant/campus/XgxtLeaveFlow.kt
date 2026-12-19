package com.haut.assistant.campus

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 请假 / 节假日离校的**纯算法层**。
 *
 * 学校现有的请假与节假日离校接口都只读；这里不保存 Cookie、不拼请求、
 * 不发起任何提交/撤回/销假写操作。界面上看到的“提交”“审批通过”“销假”
 * 都是本机演示，用来试算天数、展示缩短后的流程与检查一条记录能不能销假。
 */
object XgxtLeaveFlow {

    private const val MILLIS_PER_DAY = 24.0 * 60.0 * 60.0 * 1000.0

    /** 精简后的请假流程：只保留填写、提交、审批三步。 */
    val SHORT_LEAVE_STEPS: List<String> = listOf(
        "1. 填写类型、起止时间与事由",
        "2. 模拟提交（只在本机计算，不发送给学校）",
        "3. 模拟审批通过（只在本机计算，不发送给学校）"
    )

    /** 精简后的节假日离校流程。 */
    val SHORT_HOLIDAY_STEPS: List<String> = listOf(
        "1. 选择节假日与离校 / 返校日期",
        "2. 模拟登记（只在本机计算，不发送给学校）",
        "3. 模拟审核通过（只在本机计算，不发送给学校）"
    )

    data class Calculation(
        val valid: Boolean,
        val days: Double,
        val daysText: String,
        val note: String
    )

    data class CancelCheck(val allowed: Boolean, val why: String)

    data class Simulation(
        val success: Boolean,
        val message: String,
        /** 仅本机演示字段；其中销假状态会写成“已销假（仅模拟）”。 */
        val simulatedFields: List<Pair<String, String>> = emptyList()
    )

    private val patterns = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy/MM/dd HH:mm",
        "yyyy年MM月dd日 HH:mm",
        "yyyy-MM-dd",
        "yyyy/MM/dd"
    )

    /** 解析常见的中文 / 数字日期写法；解析不了返回 null，不把坏字符串猜成今天。 */
    fun parseDate(text: String): Long? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        for (p in patterns) {
            val fmt = SimpleDateFormat(p, Locale.US).apply { isLenient = false }
            val pos = ParsePosition(0)
            val date = fmt.parse(raw, pos) ?: continue
            if (pos.index == raw.length) return date.time
        }
        return null
    }

    /** 与学校页面一致：结束时间减开始时间，按天保留两位小数。 */
    fun calculate(startText: String, endText: String): Calculation {
        val start = parseDate(startText)
        val end = parseDate(endText)
        if (start == null) return Calculation(false, 0.0, "0.00", "开始时间格式不对，请用 2026-11-13 17:00 这样的写法")
        if (end == null) return Calculation(false, 0.0, "0.00", "结束时间格式不对，请用 2026-11-15 19:00 这样的写法")
        if (end <= start) return Calculation(false, 0.0, "0.00", "结束时间要晚于开始时间")
        val days = (end - start) / MILLIS_PER_DAY
        val text = BigDecimal(days).setScale(2, RoundingMode.HALF_UP).toPlainString()
        return Calculation(true, days, text, "共 " + text + " 天（按结束时间减开始时间计算）")
    }

    /** 缩短后的流程步骤；节假日离校走单独的三步。 */
    fun steps(holiday: Boolean = false): List<String> =
        if (holiday) SHORT_HOLIDAY_STEPS else SHORT_LEAVE_STEPS

    fun field(row: XgxtLeave.Row, label: String): String =
        row.fields.firstOrNull { it.first == label }?.second?.trim().orEmpty()

    fun field(row: XgxtHoliday.Row, label: String): String =
        row.fields.firstOrNull { it.first == label }?.second?.trim().orEmpty()

    private fun isApproved(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // “未通过 / 不通过 / 待审批 / 审核中”都不是可销假的已通过状态。
        if (t.contains("未通过") || t.contains("不通过") || t.contains("待") ||
            t.contains("驳回") || t.contains("退回") || t.contains("审核中")
        ) return false
        return t.contains("通过") || t.contains("批准") || t.contains("同意")
    }

    /** 判断一条请假记录能否在本机模拟销假。 */
    fun cancelCheck(row: XgxtLeave.Row): CancelCheck {
        val cancelStatus = field(row, "销假状态")
        val approval = field(row, "审批状态")
        if (cancelStatus.contains("已销假") || cancelStatus.contains("已销")) {
            return CancelCheck(false, "这条记录已经销假")
        }
        if (approval.isBlank()) return CancelCheck(false, "学校没有给审批状态，无法确认可以销假")
        if (!isApproved(approval)) return CancelCheck(false, "审批状态不是已通过（当前：" + approval + "），暂不能销假")
        return CancelCheck(true, "审批已通过，可在本机模拟销假")
    }

    /** 只生成演示结果，不修改任何网络数据。 */
    fun simulateCancel(row: XgxtLeave.Row, check: CancelCheck = cancelCheck(row)): Simulation {
        if (!check.allowed) return Simulation(false, check.why)
        val rest = row.fields.filterNot { it.first == "销假状态" }
        val fields = rest + ("销假状态" to "已销假（仅模拟）") +
            ("流程" to "精简三步（算法层演练）")
        return Simulation(
            true,
            "已在本机模拟销假：学校里的记录不会变化",
            fields
        )
    }

    /** 判断一条节假日离校登记能否模拟销假。 */
    fun holidayCancelCheck(row: XgxtHoliday.Row): CancelCheck {
        val status = field(row, "审核状态")
        val cancel = field(row, "销假状态")
        if (cancel.contains("已销假") || cancel.contains("已销")) {
            return CancelCheck(false, "这条登记已经销假")
        }
        if (status.isBlank()) return CancelCheck(false, "学校没有给审核状态，无法确认可以销假")
        if (!isApproved(status)) return CancelCheck(false, "审核状态不是已通过（当前：" + status + "），暂不能销假")
        return CancelCheck(true, "审核已通过，可在本机模拟销假")
    }

    fun simulateHolidayCancel(row: XgxtHoliday.Row, check: CancelCheck = holidayCancelCheck(row)): Simulation {
        if (!check.allowed) return Simulation(false, check.why)
        val rest = row.fields.filterNot { it.first == "销假状态" }
        val fields = rest + ("销假状态" to "已销假（仅模拟）") +
            ("流程" to "精简三步（算法层演练）")
        return Simulation(true, "已在本机模拟节假日销假：学校里的登记不会变化", fields)
    }
}
