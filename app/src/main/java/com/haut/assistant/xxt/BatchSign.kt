package com.haut.assistant.xxt

/**
 * 批量签到的结果（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 扫到后自动帮全部账号签到 签到时显示具体帮哪些账号签到了（没有该课的账号过滤）
 *
 * ## 过滤规则（用户选的方案 A）
 * 每个账号**先拉自己的课程列表**，看有没有这条签到所属的那门课：
 * - **有** → 签，记「成功」或服务器的拒绝原因；
 * - **没有** → 记「没有这门课」，**不发签到请求**。
 *
 * 为什么不用「直接试签、失败就算没课」（方案 B）：那样会在服务端留下一条失败记录。
 * 学习通对失败次数有没有限制我不知道，**多账号批量试错的风险不值得冒**。
 *
 * ## 三种结局，必须分开说
 * 1. `SKIPPED_NO_COURSE`：没有这门课（干净跳过，不是错误）
 * 2. `OK`：签上了
 * 3. `FAILED`：有这门课但签失败（服务器原话照抄）
 *
 * 把「跳过」和「失败」混在一起说，用户就分不清「这个人本来就不用签」和「签的时候出问题了」。
 */
object BatchSign {

    /** 一个账号的结局。 */
    enum class Kind(val label: String) {
        OK("成功"),
        SKIPPED_NO_COURSE("没有这门课"),
        FAILED("失败")
    }

    /** 一行结果。 */
    data class Row(
        /** 显示名（姓名，空则用打码手机号）。 */
        val name: String,
        /** 结局。 */
        val kind: Kind,
        /** 附加说明：失败时是服务器原话，跳过的空着。 */
        val note: String = ""
    ) {
        val ok: Boolean get() = kind == Kind.OK
    }

    /**
     * 这一行给界面看的一句话：`张三 成功` / `李四 没有这门课` / `王五 失败：活动已结束`。
     */
    fun line(r: Row): String = buildString {
        append(r.name.ifBlank { "未命名" })
        append(" ")
        append(r.kind.label)
        if (r.note.isNotBlank()) {
            append("：")
            append(r.note.take(60))
        }
    }

    /**
     * 汇总那一句：`5 个账号：成功 3 个，跳过 1 个（没有这门课），失败 1 个`。
     *
     * **跳过不写成失败** —— 那是「这人本来就不用签」，不是出了问题。
     */
    fun summary(rows: List<Row>): String {
        if (rows.isEmpty()) return "没有账号，先去账号页添加并登录"
        val ok = rows.count { it.kind == Kind.OK }
        val skip = rows.count { it.kind == Kind.SKIPPED_NO_COURSE }
        val fail = rows.count { it.kind == Kind.FAILED }
        val sb = StringBuilder()
        sb.append(rows.size).append(" 个账号：成功 ").append(ok).append(" 个")
        if (skip > 0) sb.append("，跳过 ").append(skip).append(" 个（没有这门课）")
        if (fail > 0) sb.append("，失败 ").append(fail).append(" 个")
        return sb.toString()
    }

    /**
     * 这批账号里，**该不该去签**（用于决定要不要发请求）。
     *
     * @param myCourseIds 这个账号自己的课程 id 集合
     * @param targetCourseId 这条签到所属的课程 id（从主账号的活动列表反查出来）
     */
    fun shouldSign(myCourseIds: Set<String>, targetCourseId: String): Boolean =
        targetCourseId.isNotBlank() && myCourseIds.contains(targetCourseId)
}