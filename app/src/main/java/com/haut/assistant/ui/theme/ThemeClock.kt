package com.haut.assistant.ui.theme

/**
 * **按时间自动切深浅色**（2026-11-30 用户要求「白天明亮配色，晚上深色配色」）。
 *
 * ## 规则
 * 19:00 起进深色，07:00 起回浅色 —— 与工作区 `06-qqbot` 里那套「自动」口径一致
 * （那边是所有图片的配色 19:00–07:00 走夜间）。取整点判断、不按日出日落算：
 * 日出日落要经纬度 + 季节，而那套在郑州的误差能到一个小时，反而更不像用户的作息。
 *
 * ## 为什么单独一层
 * `21:00 → 深色`、`06:59 → 深色`、`07:00 → 浅色`、`18:59 → 浅色` 这几条边界
 * 一眼看不出来对不对，抽成纯函数用固定输入钉住。
 */
object ThemeClock {

    /** 几点开始算晚上（含）。 */
    const val DARK_FROM_HOUR = 19

    /** 几点开始算白天（含）。 */
    const val LIGHT_FROM_HOUR = 7

    /**
     * 这个钟点该不该用深色。
     *
     * @param hour 0..23；越界按取模算（调用方偶尔会传 24，不该崩）
     */
    fun darkAt(hour: Int): Boolean {
        val h = ((hour % 24) + 24) % 24
        return h >= DARK_FROM_HOUR || h < LIGHT_FROM_HOUR
    }

    /** 给人看的一句：`现在 21 点，按「自动」走深色（19:00–07:00 算夜里）`。 */
    fun lineOf(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        val dark = darkAt(h)
        return "现在 " + h + " 点，按「自动」走" + (if (dark) "深色" else "浅色") +
            "（" + DARK_FROM_HOUR + ":00–" + (if (LIGHT_FROM_HOUR < 10) "0" else "") + LIGHT_FROM_HOUR + ":00 算夜里）"
    }
}
