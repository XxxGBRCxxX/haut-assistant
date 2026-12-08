package com.haut.assistant.ui

/**
 * **版本名的格式与推进规则**（2026-12-03 用户要求：不再用 `x.xx.x`，按希腊字母顺序）。
 *
 * 新格式：`Alpha 8.99` / `Beta 1.00` / `Theta 3.04` —— 希腊字母阶段 + 主版本.次版本（两位）。
 *
 * 推进规则：
 * - 次版本 0–98 → +1（`Alpha 8.98` → `Alpha 8.99`）；
 * - 次版本 99 且主版本 < 10 → 主版本 +1、次版本归零（`Alpha 9.99` → `Alpha 10.00`）；
 * - **主版本 10.99 → 换下一个希腊字母、回到 1.00**（`Alpha 10.99` → `Beta 1.00`）；
 * - 希腊字母走到 `Omega` 就停在那儿继续加（`Omega 10.99` → `Omega 11.00`，没有第 25 个字母）。
 *
 * 为什么把规则写成代码：版本名每批都要动，手写最容易出现
 * `Alpha 8.9` / `alpha 9.00` / `Alpha 10.100` 这种一眼看不出的错，以及字母跳序。
 * 纯逻辑，单测钉着边界（换字母、只进主版本、Omega 到头）。
 */
object VersionName {

    /** 希腊字母顺序（24 个，从 Alpha 到 Omega）。 */
    val STAGES: List<String> = listOf(
        "Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta", "Eta", "Theta",
        "Iota", "Kappa", "Lambda", "Mu", "Nu", "Xi", "Omicron", "Pi",
        "Rho", "Sigma", "Tau", "Upsilon", "Phi", "Chi", "Psi", "Omega"
    )

    const val ALPHA = "Alpha"
    const val BETA = "Beta"

    /** 解析成 `(阶段, 主版本, 次版本)`；认不出回 null（不猜）。 */
    fun parse(raw: String): Triple<String, Int, Int>? {
        val m = Regex(
            "^\\s*([A-Za-z]+)\\s+(\\d{1,3})\\.(\\d{1,2})\\s*$"
        ).find(raw) ?: return null
        val stage = STAGES.firstOrNull { it.equals(m.groupValues[1], true) } ?: return null
        val major = m.groupValues[2].toIntOrNull() ?: return null
        val minor = m.groupValues[3].toIntOrNull() ?: return null
        if (minor > 99) return null
        return Triple(stage, major, minor)
    }

    /** `Alpha 9.3` → `Alpha 9.03`（统一两位小数）。 */
    fun label(stage: String, major: Int, minor: Int): String =
        stage + " " + major + "." + minor.toString().padStart(2, '0')

    /** 下一个希腊字母；已经是 Omega（或认不出）就回 null。 */
    fun nextStage(stage: String): String? {
        val i = STAGES.indexOfFirst { it.equals(stage, true) }
        if (i < 0 || i >= STAGES.size - 1) return null
        return STAGES[i + 1]
    }

    /** 下一次的版本名；认不出就回 null。 */
    fun next(raw: String): String? {
        val (stage, major, minor) = parse(raw) ?: return null
        if (minor < 99) return label(stage, major, minor + 1)
        if (major < 10) return label(stage, major + 1, 0)
        // 10.99 → 下一个字母；Omega 已经到头，继续在 Omega 上加主版本
        val ns = nextStage(stage) ?: return label(stage, major + 1, 0)
        return label(ns, 1, 0)
    }

    /** 现在是不是 Beta 阶段（关于页/更多页可以据此显示不同文案）。 */
    fun isBeta(raw: String): Boolean = parse(raw)?.first == BETA
}
