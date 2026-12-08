package com.haut.assistant.run

/**
 * 自由跑页那几行参数 → [RunTrack.Config]（**纯逻辑**，可单测）。
 *
 * 用户 2026-10-28 的要求是「自由跑支持和阳光跑一样的设置」。阳光跑那边这些输入框早就有
 * （配速 / 步频 / 步幅 / 中途暂停），但解析逻辑埋在 2000 行的 `RunScreen.kt` 里，搬不过来也测不了；
 * 这份文件把它们抽出来，两边共用同一套规则与话术。
 *
 * 规则（与阳光跑逐条一致）：
 * - 区间写法 `335` 或 `335-349`；空串 = 用默认；
 * - 配速单位秒/公里、步频步/分、步幅米；
 * - 配速越界（180–900 秒/公里）直接报错；步频（100–220）同理，明显填错的不猜；
 * - 暂停上限 120 秒（服务端 `suspendTime = 120000` 毫秒），超了夹住而不是报错；
 * - 暂停点必须小于目标距离，否则忽略（提示一句，不让它悄悄不生效）。
 */
object FreeRunForm {

    const val PACE_MIN = 180
    const val PACE_MAX = 900
    const val CAD_MIN = 100
    const val CAD_MAX = 220

    /** 解析结果：要么有 cfg，要么有 note（人话），两者不会同时为空。 */
    data class Parsed(
        val cfg: RunTrack.Config? = null,
        /** 错误：有它就不能提交。 */
        val note: String? = null,
        /** 提醒：能提交，但要说一句（例如「按时长覆盖了配速」）。 */
        val warn: String? = null
    )

    /** `335` / `335-349` → (335, 349)；空串回 null；写错回 null。 */
    fun parseIntRange(text: String): Pair<Int, Int>? {
        val s = text.trim().replace('－', '-').replace('—', '-')
        if (s.isEmpty()) return null
        val parts = s.split('-', '~', '至').map { it.trim() }.filter { it.isNotEmpty() }
        val nums = parts.map { it.toIntOrNull() ?: return null }
        return when (nums.size) {
            1 -> nums[0] to nums[0]
            2 -> nums[0] to nums[1]
            else -> null
        }
    }

    /** 同 [parseIntRange]，但给小数（步幅用）。 */
    fun parseDoubleRange(text: String): Pair<Double, Double>? {
        val s = text.trim().replace('－', '-').replace('—', '-')
        if (s.isEmpty()) return null
        val parts = s.split('-', '~', '至').map { it.trim() }.filter { it.isNotEmpty() }
        val nums = parts.map { it.toDoubleOrNull() ?: return null }
        return when (nums.size) {
            1 -> nums[0] to nums[0]
            2 -> nums[0] to nums[1]
            else -> null
        }
    }

    /**
     * 把界面上的文本拼成 Config。
     *
     * @param distM 目标距离（米）；越界（200–20000）直接报错
     * @param pauseAt 暂停点（米），空 = 不暂停
     * @param pauseSec 暂停秒数，空 = 不暂停
     */
    fun build(
        distM: Double,
        paceText: String,
        cadenceText: String,
        strideText: String,
        pauseAt: String,
        pauseSec: String,
        /** 总时长：670（秒）或 11:10（分:秒）；空 = 由距离与配速算。 */
        durationText: String = "",
        /** 热量（千卡）；空 = 按体重估算。 */
        kcalText: String = "",
        cadenceJitter: Double = 1.8,
        seed: Long = 0L
    ): Parsed {
        if (!distM.isFinite() || distM < 200 || distM > 20000) {
            return Parsed(note = "距离填 200–20000 米之间（再多也可能被学校判异常）。")
        }
        val pace = parseIntRange(paceText) ?: if (paceText.isBlank())
            (335 to 349) else return Parsed(note = "配速填 `335` 或 `335-349`（秒/公里）。")
        // 区间写反了（349-335）**自动纠正**而不是报错：用户想说的很清楚，只是两头写颠倒了
        val paceLo = Math.min(pace.first, pace.second)
        val paceHi = Math.max(pace.first, pace.second)
        if (paceLo < PACE_MIN || paceHi > PACE_MAX) {
            return Parsed(
                note = "配速要在 " + PACE_MIN + "–" + PACE_MAX + " 秒/公里之间（" +
                    (PACE_MIN / 60) + "'" + (PACE_MIN % 60).toString().padStart(2, '0') + "\" ~ " +
                    (PACE_MAX / 60) + "'" + (PACE_MAX % 60).toString().padStart(2, '0') + "\"）。"
            )
        }
        val cad = parseIntRange(cadenceText) ?: if (cadenceText.isBlank())
            (140 to 152) else return Parsed(note = "步频填 `146` 或 `140-152`（步/分）。")
        val cadLo = Math.min(cad.first, cad.second)
        val cadHi = Math.max(cad.first, cad.second)
        if (cadLo < CAD_MIN || cadHi > CAD_MAX) {
            return Parsed(note = "步频要在 " + CAD_MIN + "–" + CAD_MAX + " 步/分之间。")
        }
        // 步幅：允许留空（由速度与步频自动推）
        var strideLo = 0.0
        var strideHi = 0.0
        if (strideText.isNotBlank()) {
            val st = parseDoubleRange(strideText)
                ?: return Parsed(note = "步幅填 `1.2` 或 `1.18-1.28`（米）；不填就按速度和步频自动推。")
            strideLo = Math.min(st.first, st.second)
            strideHi = Math.max(st.first, st.second)
            if (strideLo < 0.4 || strideHi > 2.4) {
                return Parsed(note = "步幅要在 0.4–2.4 米之间（填的是单步距离，不是身高）。")
            }
        }
        // 暂停
        var pauseM = 0.0
        var pauseS = 0
        if (pauseAt.isNotBlank() || pauseSec.isNotBlank()) {
            val m = pauseAt.trim().toDoubleOrNull()
                ?: return Parsed(note = "暂停点要填数字（米），例如 800；不想停就两个框都留空。")
            val s = pauseSec.trim().toIntOrNull()
                ?: return Parsed(note = "暂停秒数要填整数，例如 60；不想停就两个框都留空。")
            if (m <= 0 || m >= distM) {
                return Parsed(note = "暂停点要在 0 到 " + Math.round(distM) + " 米之间（不然这一趟永远跑不到那个点）。")
            }
            if (s <= 0) {
                return Parsed(note = "暂停秒数要大于 0；不想停就两个框都留空。")
            }
            pauseM = m
            pauseS = Math.min(s, RunTrack.MAX_PAUSE_SEC)
        }
        // 时长（2026-11-19 加）：670 或 11:10
        var durationSec: Int? = null
        if (durationText.isNotBlank()) {
            val raw = durationText.trim()
            val sec = if (raw.contains(":")) {
                val mm = raw.substringBefore(":").trim().toIntOrNull()
                val ss = raw.substringAfter(":").trim().toIntOrNull()
                if (mm == null || ss == null || ss !in 0..59) null else mm * 60 + ss
            } else raw.toIntOrNull()
            if (sec == null || sec < 60 || sec > 24 * 3600) {
                return Parsed(note = "时长填 670（秒）或 11:10（分:秒），范围 1 分钟到 24 小时。")
            }
            durationSec = sec
        }

        // 热量（2026-11-19 加）
        var kcal: Int? = null
        if (kcalText.isNotBlank()) {
            val k = kcalText.trim().toIntOrNull()
            if (k == null || k < 10 || k > 5000) {
                return Parsed(note = "热量填 10–5000 之间的整数（千卡）；不填就按体重估。")
            }
            kcal = k
        }

        // 时长与配速冲突：以时长为最高优先
        var paceLoX = paceLo
        var paceHiX = paceHi
        var conflict: String? = null
        if (durationSec != null) {
            val implied = Math.round(durationSec * 1000.0 / distM).toInt()
            if (implied < PACE_MIN || implied > PACE_MAX) {
                return Parsed(
                    note = "这个时长（" + durationSec + " 秒）折成配速是 " + implied +
                        " 秒/公里，超出 " + PACE_MIN + "–" + PACE_MAX + " —— 距离或时长有一个填错了。"
                )
            }
            if (paceText.isNotBlank() && Math.abs(implied - paceLo) > 5) {
                conflict = "配速框里的 " + paceLo + " 与时长算出来的 " + implied +
                    " 不一致，这次按时长走（" + implied + " 秒/公里）。"
            }
            paceLoX = implied
            paceHiX = implied
        }
        return Parsed(
            cfg = RunTrack.Config(
                targetDistanceM = distM,
                paceMinSec = paceLoX,
                paceMaxSec = paceHiX,
                cadenceMin = cadLo,
                cadenceMax = cadHi,
                strideMinM = strideLo,
                strideMaxM = strideHi,
                pauseAtM = pauseM,
                pauseSec = pauseS,
                cadenceJitter = cadenceJitter,
                seed = seed,
                kcalOverride = kcal,
                durationSecOverride = durationSec
            ),
            warn = conflict
        )
    }
}
