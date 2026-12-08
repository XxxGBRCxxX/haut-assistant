package com.haut.assistant.run

/**
 * **真正提交成功过**的那几条记录，作为对照基准（**纯逻辑**，可单测）。
 *
 * ## 数据来源（都是真打服务端、服务器回 `status 1` 算进成绩的）
 *
 * | 记录号 | 时间 | 距离 | 时长 | 步数 | 平均配速 | 说明 |
 * |---|---|---|---|---|---|---|
 * | `26102820293757675` | 10-28 20:29 | 2005 m | 672 s | 1671 | 335 s/km | Node 探针第一次跑通（465ms 一点、1446 点） |
 * | `26102821064822889` | 10-28 21:06 | 2005 m | 672 s | 1671 | 335 s/km | 同上，第二次复现 |
 * | 10-29 21:52 那条 | 10-29 | 2005 m | 672 s | 336 点 | 335 s/km | **2 秒一个点**也照样 `status 1` —— 证明点数不是关键 |
 * | `26102919423395835` | 10-29 19:41 | 2005 m | 672 s | 1671 | 335 s/km | **自由跑**七步全过 + 拿到 inspiration 奖励 |
 *
 * ## 这份类干什么
 * 1. 把**成功的字段集与典型值**写死在这里，便于逐字段对照；
 * 2. 供 `SubmitAudit` / 提交日志做「这一步的 body 跟成功样例差在哪」的检查 ——
 *    **只提示、不阻断**（2026-10-29 被自己的自检拦过两次，别再犯）。
 */
object SuccessSample {

    // ── finishSunRun_v2 成功时的 15 个字段（顺序照真机） ──
    val FINISH_FIELDS = listOf(
        "runRecordCode", "duration", "distance", "totalStep",
        "stepInterval", "paceInterval", "alignType", "sportType",
        "status", "pauseCount", "pauseTimes", "targetPoints",
        "faceCheckRecordList", "runImgRecord", "timestamp"
    )

    // ── uploadRunRecord 里每个点的 10 个字段 ──
    val POI_FIELDS = listOf(
        "index", "lat", "lng", "accuracy", "collectTime",
        "createTime", "runTime", "satellites", "state", "offFenceDisM"
    )

    // ── stepList 每段的 7 个字段 ──
    val STEP_FIELDS = listOf("index", "startTime", "endTime", "time", "startStep", "endStep", "step")

    // ── paceList 每段的 6 个字段（成功那次就是这六个，别多加） ──
    val PACE_FIELDS = listOf("index", "startTime", "endTime", "time", "distance", "pace")

    /** 成功样例的典型值（用来判断「这次是不是跑得像那次」）。 */
    const val DISTANCE_M = 2005
    const val DURATION_S = 672
    const val TOTAL_STEP = 1671
    const val PACE_SEC_PER_KM = 335
    const val STEP_INTERVAL = 60
    const val PACE_INTERVAL = 50
    const val ALIGN_TYPE = 3

    /** 对照结果：一条人话。空 = 与成功样例对齐。 */
    data class Diff(val field: String, val detail: String)

    /** 字段集对照：缺了哪些、多了哪些。 */
    fun diffFields(name: String, expected: List<String>, actual: Collection<String>): List<Diff> {
        val out = ArrayList<Diff>()
        val a = actual.toSet()
        for (k in expected) if (k !in a) out.add(Diff(name, "缺字段 " + k))
        for (k in a) if (k !in expected) out.add(Diff(name, "多字段 " + k))
        return out
    }

    /**
     * 与成功样例的**数值**对照（宽容版：只报「差得离谱」的）。
     *
     * 判据来自三次 `status 1` 的实测：距离 2005 ±120、时长 672 ±120、步数 1671 ±300、
     * 平均配速 335 ±40（学校要求 180–480 更宽，这里只做「像不像那次」的提示）。
     */
    fun diffNumbers(
        distanceM: Double,
        durationS: Int,
        totalStep: Int,
        paceInterval: Int,
        stepInterval: Int
    ): List<Diff> {
        val out = ArrayList<Diff>()
        if (Math.abs(distanceM - DISTANCE_M) > 120) {
            out.add(Diff("distance", "这次 " + Math.round(distanceM) + " 米，成功那次是 " + DISTANCE_M + " 米"))
        }
        if (Math.abs(durationS - DURATION_S) > 120) {
            out.add(Diff("duration", "这次 " + durationS + " 秒，成功那次是 " + DURATION_S + " 秒"))
        }
        if (Math.abs(totalStep - TOTAL_STEP) > 300) {
            out.add(Diff("totalStep", "这次 " + totalStep + " 步，成功那次是 " + TOTAL_STEP + " 步"))
        }
        if (paceInterval != PACE_INTERVAL) {
            out.add(Diff("paceInterval", "这次 " + paceInterval + "，成功那次是 " + PACE_INTERVAL))
        }
        if (stepInterval != STEP_INTERVAL) {
            out.add(Diff("stepInterval", "这次 " + stepInterval + "，成功那次是 " + STEP_INTERVAL))
        }
        return out
    }

    /** 把差异拼成一句给进度栏看的话（为空则不显示）。 */
    fun describe(diffs: List<Diff>): String {
        if (diffs.isEmpty()) return ""
        val sb = StringBuilder("与成功样例的差别 " + diffs.size + " 处：")
        diffs.take(4).forEach { sb.append("\n· ").append(it.field).append("：").append(it.detail) }
        if (diffs.size > 4) sb.append("\n· …还有 ").append(diffs.size - 4).append(" 处")
        return sb.toString()
    }
}
