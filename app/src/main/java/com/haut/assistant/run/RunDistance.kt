package com.haut.assistant.run

/**
 * 距离输入（`2005` 或 `2000-2100`）的解析与取值（**纯逻辑**）。
 *
 * 用户 2026-10-28：阳光跑「修改跑步距离失效」，并且要求距离也能填区间。
 *
 * 失效的根因不是解析 —— 是 `RunScreen.doGenerate()` 构造 [RunTrack.Config] 时**漏传了
 * `targetDistanceM`**，于是永远用默认的 2005 米：输入框改什么都白改。
 * 这个文件把「解析 + 取一个具体目标」收拢到一处，界面只负责显示结果，避免再漏。
 *
 * 区间怎么写都认：`2000-2100`、`2000 ~ 2100`、`2000至2100`、`2000`。
 */
object RunDistance {

    const val MIN_M = 200.0
    const val MAX_M = 20000.0

    /** 解析结果：要么有区间，要么有人话。 */
    data class Range(val lo: Double, val hi: Double) {
        val isFixed: Boolean get() = Math.abs(hi - lo) < 1e-9
        /** 显示用：`2005 米` 或 `2000–2100 米`。 */
        fun text(): String = if (isFixed) Math.round(lo).toString() + " 米"
        else Math.round(lo).toString() + "–" + Math.round(hi) + " 米"
    }

    data class Parsed(val range: Range? = null, val note: String? = null)

    /**
     * 解析距离文本。
     *
     * @return 成功时 `range` 非空；失败时 `note` 是人话（含该怎么填）
     */
    fun parse(text: String): Parsed {
        val s = text.trim().replace('－', '-').replace('—', '-').replace(',', '.')
        if (s.isEmpty()) return Parsed(note = "距离填 " + MIN_M.toInt() + "–" + MAX_M.toInt() + " 米，或一个区间如 2000-2100。")
        val parts = s.split('-', '~', '至').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 2) {
            return Parsed(note = "距离只认一个数或一个区间（如 2005 或 2000-2100）。")
        }
        val nums = parts.map { it.toDoubleOrNull() ?: return Parsed(note = "距离里有不是数字的东西：" + it) }
        var lo = nums.min()
        var hi = nums.max()
        // 区间写反了自动摆正（2000-1900 → 1900-2000），不报错：意思很清楚
        if (lo < MIN_M) {
            return Parsed(note = "距离太小（" + Math.round(lo) + " 米）：至少 " + MIN_M.toInt() + " 米，太少会被判无效。")
        }
        if (hi > MAX_M) {
            return Parsed(note = "距离太大（" + Math.round(hi) + " 米）：最多 " + MAX_M.toInt() + " 米。")
        }
        if (hi - lo > 5000) {
            return Parsed(note = "区间太宽（" + Math.round(hi - lo) + " 米）：差值控制在 5000 米内，否则每次跑出来的差别太离谱。")
        }
        return Parsed(range = Range(lo, hi))
    }

    /**
     * 在区间里按 [seed] 取一个具体目标（米，取 5 的整数倍）。
     *
     * 为什么要取整数倍：真实 App 的目标距离是整数米，且「2000/2005」这类数看起来才像人手填的。
     * 同一个 seed 一定得到同一个值（可复现），seed 不同则每次略有差别（区间才有意义）。
     */
    fun pick(range: Range, seed: Long): Double {
        if (range.isFixed) return Math.round(range.lo).toDouble()
        val lo = Math.round(range.lo).toDouble()
        val hi = Math.round(range.hi).toDouble()
        if (hi <= lo) return lo.toDouble()
        // 用 seed 驱动的确定性伪随机（同一个 seed 一定得到同一个值，便于复现问题）
        val frac = java.util.Random(seed).nextDouble()
        val steps = ((hi - lo) / 5.0).toInt().coerceAtLeast(0)
        val step = if (steps <= 0) 0 else (frac * (steps + 1)).toInt().coerceIn(0, steps)
        return (lo + step * 5.0).coerceIn(lo, hi)
    }
}
