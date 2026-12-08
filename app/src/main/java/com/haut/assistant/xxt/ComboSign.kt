package com.haut.assistant.xxt

/**
 * 「组合签到」的编排（**纯逻辑**，可单测）——2026-12-08 用户要求：
 *
 * > 完善学习通多人签到/签到算法 允许上传自拍(可保存记录账号 可修改)
 * > 实现可以组合签到(如人脸+滑块+位置)
 *
 * ## 一次签到可能同时要好几种东西
 * 学习通的签到活动按老师设置，可能是「位置签到」「手势/滑块签到」「人脸签到」，
 * 也可能一次要两三种。客户端不能假设「有位置就够了」。
 *
 * ## 顺序为什么是「位置 → 滑块 → 人脸」
 * - **位置**最先：服务器先校验你在不在范围内，不在范围后面都白做；
 * - **滑块**其次：它是一次性的挑战值，**有时效**（几分钟），放最后容易过期；
 * - **人脸**最后：要调相机、要摆姿势，最慢，放在确定性步骤之后，
 *   失败了至少知道前两步是好的。
 *
 * ## 「缺什么」要分开说
 * 用户可能没给相机权限、没填位置、滑块算不出来。[missing] 回的就是
 * 「还差哪几步」，界面照它逐条提示，而不是笼统说「签到失败」。
 */
object ComboSign {

    /** 签到可能要求的步骤。 */
    enum class Step(val key: String, val label: String) {
        LOCATION("location", "位置"),
        SLIDER("slider", "滑块"),
        FACE("face", "人脸");

        companion object {
            /** 认中文/英文/缩写；认不出回 null（**不猜**）。 */
            fun of(raw: String?): Step? {
                val s = raw?.trim()?.lowercase() ?: return null
                return when {
                    s == "location" || s == "gps" || s == "位置" || s == "定位" -> LOCATION
                    s == "slider" || s == "slide" || s == "滑块" || s == "手势" -> SLIDER
                    s == "face" || s == "人脸" || s == "自拍" || s == "拍照" -> FACE
                    else -> null
                }
            }
        }
    }

    /** 解析 `face+slider+location` / 「人脸、滑块、位置」/ 逗号分隔；重复项只留一个。 */
    fun parse(raw: String?): List<Step> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<Step>()
        raw.split('+', ',', '，', '、', '/', '|', ' ', '；', ';')
            .mapNotNull { Step.of(it) }
            .forEach { seen.add(it) }
        return order(seen.toList())
    }

    /** 固定顺序：位置 → 滑块 → 人脸。 */
    fun order(steps: List<Step>): List<Step> =
        listOf(Step.LOCATION, Step.SLIDER, Step.FACE).filter { it in steps }

    /** 还差哪几步（保持 [order] 的顺序）。 */
    fun missing(required: List<Step>, done: List<Step>): List<Step> =
        order(required).filter { it !in done }

    /** 下一步该做什么；全做完回 null。 */
    fun next(required: List<Step>, done: List<Step>): Step? = missing(required, done).firstOrNull()

    /** 进度 0..1（required 为空时算 0，不假装完成）。 */
    fun progress(required: List<Step>, done: List<Step>): Float {
        if (required.isEmpty()) return 0f
        val d = required.count { it in done }
        return d.toFloat() / required.size
    }

    /** 给界面的一句话：`要 3 步：位置 → 滑块 → 人脸（已完成 1 步，还差滑块、人脸）`。 */
    fun describe(required: List<Step>, done: List<Step>): String {
        if (required.isEmpty()) return "这个签到不用位置、滑块或人脸，直接提交即可。"
        val req = order(required)
        val miss = missing(req, done)
        val sb = StringBuilder("要 ").append(req.size).append(" 步：")
        sb.append(req.joinToString(" → ") { it.label })
        if (miss.isEmpty()) {
            sb.append("（都完成了）")
        } else {
            sb.append("（已完成 ").append(req.size - miss.size).append(" 步，还差")
            sb.append(miss.joinToString("、") { it.label }).append("）")
        }
        return sb.toString()
    }

    /**
     * 多账号 + 组合步骤的汇总行。
     *
     * 复用 [BatchSign.Row]：每个账号一行，`note` 里写清「卡在哪一步」，
     * 例如 `人脸：相机权限没给`。这样界面一行就能看懂是谁、哪一步出的问题。
     */
    fun rowOf(name: String, kind: BatchSign.Kind, failedStep: Step? = null, why: String = ""): BatchSign.Row {
        val note = when {
            kind != BatchSign.Kind.FAILED -> why
            failedStep == null -> why
            else -> failedStep.label + "：" + why
        }
        return BatchSign.Row(name = name, kind = kind, note = note)
    }

    /** 所有账号都跑完后的一句总结（人数 + 成功/跳过/失败）。 */
    fun summary(rows: List<BatchSign.Row>): String {
        if (rows.isEmpty()) return "没有可签到的账号。"
        val ok = rows.count { it.kind == BatchSign.Kind.OK }
        val skip = rows.count { it.kind == BatchSign.Kind.SKIPPED_NO_COURSE }
        val bad = rows.count { it.kind == BatchSign.Kind.FAILED }
        val sb = StringBuilder().append(rows.size).append(" 个账号：成功 ").append(ok)
        if (skip > 0) sb.append("，跳过 ").append(skip).append("（没有这门课）")
        if (bad > 0) sb.append("，失败 ").append(bad)
        return sb.append("。").toString()
    }

    /** 自拍文件的命名（同一个账号重复签到不覆盖旧照片，便于回看）。 */
    fun selfieName(uname: String, at: Long): String {
        // 只留安全字符，另外把 ".." 压掉：文件名里带 ".." 虽然落不到别的目录，
        // 但传给别的模块（压缩、分享）时容易被人当成路径。
        val safe = uname.replace(Regex("[^A-Za-z0-9_.-]"), "_")
            .replace("..", "_")
            .trim('.')
            .ifBlank { "anon" }
        return "xxt_selfie_" + safe + "_" + at + ".jpg"
    }
}
