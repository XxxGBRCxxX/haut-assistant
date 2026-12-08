package com.haut.assistant.notify

/**
 * 「正在跑」的通知栏文案（**纯逻辑**，可单测）——2026-11-08 用户要求「校园跑刷跑倒计时」。
 *
 * ## 为什么单独一层
 * 跑步页本来就显示这些数，但**切出去看别的应用时就看不着了**。通知栏那一份要能独立算：
 * 已跑多少、目标多少、还剩多少米、还要几分钟、当前配速。这些都能从「已跑距离 / 已用时间 / 目标」
 * 三个数推出来，所以抽成纯函数，每一种边界都用固定输入钉住。
 *
 * ## 三条不糊弄
 * 1. **没设目标就不写「还剩」** —— 写「还剩 0 米」等于骗人；
 * 2. **配速算不出来（时间为 0）就不写 ETA** —— 不拿 0 分钟糊过去；
 * 3. **超额了就说达标**，不写负数。
 */
object RunProgress {

    /** 一次快照。 */
    data class Input(
        /** 已跑米数 */
        val doneM: Double,
        /** 目标米数（0 或负 = 没设目标） */
        val targetM: Double,
        /** 已用秒数 */
        val elapsedSec: Int
    )

    /** 算出来的三条字。 */
    data class Text(
        /** 通知标题，例如「正在跑：1.24 / 2.00 公里」 */
        val title: String,
        /** 通知正文第一行，例如「还剩 760 米 · 约 4 分 15 秒」 */
        val line1: String,
        /** 通知正文第二行，例如「配速 5'35" · 已跑 7 分 05 秒」 */
        val line2: String
    ) {
        /** 给 BigTextStyle 用的整段。 */
        val full: String get() = if (line1.isBlank()) line2 else line1 + "\n" + line2
    }

    fun of(input: Input): Text {
        val done = input.doneM.coerceAtLeast(0.0)
        val target = input.targetM
        val elapsed = input.elapsedSec.coerceAtLeast(0)

        val title = if (target > 0) {
            "正在跑：" + km(done) + " / " + km(target) + " 公里"
        } else {
            "正在跑：" + km(done) + " 公里"
        }

        val line1 = when {
            target <= 0 -> ""                                  // 没设目标就不提「还剩」
            done >= target -> "已达标（目标 " + km(target) + " 公里）"
            else -> {
                val left = target - done
                val pace = paceOf(done, elapsed)
                if (pace <= 0) "还剩 " + meters(left)
                else "还剩 " + meters(left) + " · 约 " + durationText((left / 1000.0 * pace).toInt())
            }
        }

        val pace = paceOf(done, elapsed)
        val line2 = buildString {
            if (pace > 0) {
                append("配速 ")
                append(paceText(pace))
            }
            if (elapsed > 0) {
                if (isNotEmpty()) append(" · ")
                append("已跑 ")
                append(durationText(elapsed))
            }
            if (isEmpty()) append("刚开始")
        }

        return Text(title = title, line1 = line1, line2 = line2)
    }

    /** 当前配速（秒/公里）；距离或时间为 0 时回 0（= 算不出来）。 */
    fun paceOf(doneM: Double, elapsedSec: Int): Int {
        if (doneM < 30.0 || elapsedSec <= 0) return 0     // 前 30 米噪声太大，不给配速
        val secPerKm = elapsedSec / (doneM / 1000.0)
        return secPerKm.toInt().coerceIn(120, 1800)
    }

    /** 配速写成人话：`5'35"`。 */
    fun paceText(secPerKm: Int): String {
        val m = secPerKm / 60
        val s = secPerKm % 60
        return m.toString() + "'" + (if (s < 10) "0$s" else s.toString()) + "\""
    }

    /** 公里数保留两位（`1.24`）。 */
    fun km(meters: Double): String =
        String.format(java.util.Locale.ROOT, "%.2f", meters / 1000.0)

    /** 米数取整（`760 米`）。 */
    fun meters(m: Double): String = Math.round(m).toString() + " 米"

    /** 秒 → `7 分 05 秒` / `1 小时 02 分`。 */
    fun durationText(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        if (s < 60) return s.toString() + " 秒"
        val h = s / 3600
        val m = (s % 3600) / 60
        val ss = s % 60
        return if (h > 0) {
            h.toString() + " 小时 " + (if (m < 10) "0$m" else m.toString()) + " 分"
        } else {
            m.toString() + " 分 " + (if (ss < 10) "0$ss" else ss.toString()) + " 秒"
        }
    }
}
