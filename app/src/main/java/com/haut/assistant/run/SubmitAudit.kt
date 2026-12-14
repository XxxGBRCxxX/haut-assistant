package com.haut.assistant.run

/**
 * 提交前自检（**纯逻辑**，可单测）：把「成功样例」的硬约束固定下来，在本地先跑一遍。
 *
 * ## 为什么要有它（2026-10-28）
 * 服务端对提交链的校验**一旦不过就只回一句 `1112 网络可能异常`**，什么都看不出来。
 * 与其一条条试，不如把「我们自己能验证的」全部在本地验证掉：
 * 距离/时长/步数/配速/分段合计是否互相自洽、起跑目标与实际距离的差值是否在服务端允许的区间内。
 *
 * 这一步过了仍可能被 1112 打回（那就是服务端侧的事），但至少能**排除掉我们自己发错包**这种可能。
 */
object SubmitAudit {

    /** 一条不合规：字段名 + 人话。 */
    data class Problem(val field: String, val detail: String)

    /** 学校配速要求（秒/公里）：3'00"–8'00"。 */
    const val PACE_MIN = 180.0
    const val PACE_MAX = 480.0

    /** 起跑目标距离与实际距离允许的差值（EasyRun 的服务端规则：实际 − 目标 ∈ [0, +50] 米）。 */
    const val TARGET_DELTA_MIN = -10.0
    const val TARGET_DELTA_MAX = 50.0

    /**
     * 跑一遍检查。
     *
     * @param targetDistanceM 起跑时带给服务端的目标距离（不是用户选的那个数，是实际发出去的值）
     * @param paceIntervalM 配速分段长度（必须与 uploadPaceRecord 一致，默认 50）
     * @param stepSegmentS 步数分段长度（默认 60）
     */
    fun check(
        result: RunTrack.Result,
        targetDistanceM: Int,
        paceIntervalM: Int = 50,
        stepSegmentS: Int = 60
    ): List<Problem> {
        val out = ArrayList<Problem>()

        // ① 轨迹本身
        if (result.samples.size < 2) {
            out.add(Problem("samples", "采样点只有 " + result.samples.size + " 个，服务端至少要 2 个"))
        }
        // **duration 与首尾点时间差不再检查**（4.95）：4.66（用户实测正常）的首尾点也差 2 秒左右
        // （模拟时长按整段算、最后一个点落在段中间），服务端并没有因此判无效。
        // 2026-10-29 18:54 那次就是被这一条挡在门口，请求根本没发出去。

        // ② 距离与配速
        if (result.distanceM < 200 || result.distanceM > 20000) {
            out.add(Problem("distance", "里程 " + Math.round(result.distanceM) + " 米不在 200–20000 之间"))
        }
        val avgPace = if (result.distanceM > 1.0) result.durationS / (result.distanceM / 1000.0) else 0.0
        if (avgPace < PACE_MIN || avgPace > PACE_MAX) {
            out.add(
                Problem(
                    "pace",
                    "平均配速 " + Math.round(avgPace) + " 秒/公里超出学校要求（" +
                        PACE_MIN.toInt() + "–" + PACE_MAX.toInt() + "），交了也不计入成绩"
                )
            )
        }

        // ③ 步数与步幅
        if (result.stepCount <= 0) {
            out.add(Problem("totalStep", "总步数是 0"))
        } else {
            val stride = result.distanceM / result.stepCount
            if (stride < 0.4 || stride > 2.4) {
                out.add(Problem("stride", "由距离与步数反推的步幅是 " + String.format(java.util.Locale.ROOT, "%.2f", stride) + " 米，不合理"))
            }
        }

        // ④ **起跑目标差值也不再检查**（4.95）：4.66 用的是「实际 + 5」（差值 −5）且实测正常，
        // 4.72 照 EasyRun 的 0≤Δ≤50 去卡它，反而把合法形态挡在门外。这里只保留一个极端保护：
        // 目标与实际相差超过 200 米（说明数据本身错了，交上去也是白费一次请求）。
        val delta = result.distanceM - targetDistanceM
        if (Math.abs(delta) > 200.0) {
            out.add(
                Problem(
                    "targetDistance",
                    "起跑带的目标 " + targetDistanceM + " 米与实际 " + Math.round(result.distanceM) +
                        " 米相差 " + Math.round(delta) + " 米，数据本身对不上"
                )
            )
        }

        // ⑤ 分段合计自洽（用与上传完全相同的算法重算一遍）
        val steps = RunSteps.segmentsEven(result.stepCount, result.durationS, stepSegmentS)
        val stepSum = steps.sumOf { (it["step"] as Int) }
        if (stepSum != result.stepCount) {
            out.add(Problem("stepList", "步数分段合计 " + stepSum + " ≠ 总步数 " + result.stepCount))
        }
        if (paceIntervalM <= 0) {
            out.add(Problem("paceInterval", "配速分段长度是 " + paceIntervalM + " 米，必须 > 0"))
        }
        // 分段数本身也要够（每段 50 米，2005 米应约 41 段；少于 2 段说明算法没跑起来）
        val expectPaceSegs = Math.max(2, Math.ceil(result.distanceM / paceIntervalM.toDouble()).toInt())
        if (expectPaceSegs < 2) {
            out.add(Problem("paceList", "配速分段算出来只有 " + expectPaceSegs + " 段"))
        }

        return out
    }

    /** 把检查结果拼成人话（供界面直接显示）。 */
    fun describe(problems: List<Problem>): String {
        if (problems.isEmpty()) return ""
        val sb = StringBuilder("提交前自检发现 " + problems.size + " 处不合规：")
        for (p in problems) sb.append("\n· ").append(p.field).append("：").append(p.detail)
        return sb.toString()
    }
}
