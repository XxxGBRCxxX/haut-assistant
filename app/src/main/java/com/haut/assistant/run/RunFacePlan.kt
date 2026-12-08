package com.haut.assistant.run

import org.json.JSONObject

/**
 * 人脸校验的「前置计划」—— 服务端要不要验、验几次、什么时候验。
 *
 * 数据来自 `run/checkSunRunConfig`（EasyRun 的 `CheckRunConfig`）：
 * ```
 * faceEnabled     1 = 这次跑步要人脸校验
 * faceTime        允许人脸校验的窗口（秒）
 * similarityValue 相似度阈值（EasyRun 里默认 55）
 * bodyEnable      是否要体态校验
 * bodyRate        体态抽检比例
 * faceModelType   人脸模型类型
 * faceCheckIndex  第几次检查
 * ```
 *
 * **本对象只做解析与判断，不上传照片**：真正要传的时候调用方把照片准备好，
 * 走人脸接口，再把结果塞进完赛包的 `faceCheckRecordList`。
 * 之所以先把它单独写出来，是因为「要不要验、验几次、在哪一米验」这些判断
 * 可以完全不依赖相机与网络，先钉死逻辑，接界面时才不会互相牵制。
 */
data class RunFacePlan(
    /** 这次跑步是否需要人脸校验 */
    val enabled: Boolean = false,
    /** 相似度阈值（0–100） */
    val similarityThreshold: Int = 55,
    /** 允许校验的时间窗口（秒） */
    val windowSec: Int = 0,
    /** 是否需要体态校验 */
    val bodyEnabled: Boolean = false,
    /** 体态抽检比例（0–100） */
    val bodyRate: Int = 0,
    /** 需要校验几次 */
    val checkTimes: Int = 0,
    /** 触发校验的里程点（米），升序 */
    val triggerDistancesM: List<Double> = emptyList()
) {
    /**
     * 跑到 [movedM] 米时该不该触发一次人脸校验。
     *
     * @param alreadyChecked 已经验过几次
     */
    fun shouldTrigger(movedM: Double, alreadyChecked: Int): Boolean {
        if (!enabled) return false
        if (alreadyChecked >= checkTimes) return false
        val due = triggerDistancesM.getOrNull(alreadyChecked) ?: return false
        return movedM + 0.5 >= due
    }

    /** 给界面看的一句话。 */
    fun summary(): String = when {
        !enabled -> "这次跑步不需要人脸校验"
        else -> buildString {
            append("需要人脸校验 ").append(checkTimes).append(" 次")
            if (similarityThreshold > 0) append("，相似度 ≥").append(similarityThreshold)
            if (windowSec > 0) append("，窗口 ").append(windowSec).append(" 秒")
            if (bodyEnabled) append("，含体态抽检 ").append(bodyRate).append("%")
        }
    }

    companion object {
        /**
         * 从 `checkSunRunConfig` 的回包里解析。
         *
         * @param totalDistanceM 本次目标里程（用来把「验几次」摊到里程上）
         */
        fun parse(root: JSONObject?, totalDistanceM: Double = 2000.0): RunFacePlan {
            if (root == null) return RunFacePlan()
            val o = root.optJSONObject("data") ?: root
            val enabled = o.optInt("faceEnabled", 0) == 1 ||
                o.optBoolean("faceEnabled", false)
            val times = o.optInt("checkTimes", 0).let { if (it > 0) it else 1 }
            val windowSec = o.optInt("faceTime", 0)
            val threshold = o.optInt("similarityValue", 55)
            val bodyOn = o.optBoolean("bodyEnable", false)
            val bodyRate = o.optInt("bodyRate", 0)
            // 触发点：把校验次数均匀摊在里程上（第 1 次在 1/(n+1) 处，避免刚起跑就弹）
            val dists = if (enabled && totalDistanceM > 0) {
                (1..times).map { k -> totalDistanceM * k / (times + 1.0) }
            } else emptyList()
            return RunFacePlan(
                enabled = enabled,
                similarityThreshold = threshold,
                windowSec = windowSec,
                bodyEnabled = bodyOn,
                bodyRate = bodyRate,
                checkTimes = if (enabled) times else 0,
                triggerDistancesM = dists
            )
        }
    }
}
