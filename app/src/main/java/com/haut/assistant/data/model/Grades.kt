package com.haut.assistant.data.model

/**
 * 成绩。字段名按正方教务 cjcx 接口的返回命名（kcmc/xf/cj 这些），
 * 换拼音缩写是为了让后面「接接口」的人一眼能对上，不需要再翻一层映射表。
 */
data class Grade(
    /** 课程代码 */
    val kch: String = "",
    /** 课程名称 */
    val kcmc: String = "",
    /** 学分 */
    val xf: String = "",
    /** 成绩 */
    val cj: String = "",
    /** 绩点 */
    val jd: String = "",
    /** 学分绩点 */
    val xfjd: String = "",
    /** 课程性质（必修/选修/公选） */
    val kcxz: String = "",
    /** 课程类别 */
    val kclb: String = "",
    /** 学年 */
    val xnm: String = "",
    /** 学期 */
    val xqm: String = "",
    /** 考试性质（初修/重修） */
    val kslx: String = "",
    /** 总评/卷面等明细成绩，键是表头名 */
    val details: Map<String, String> = emptyMap()
) {
    /** 数字成绩；"优秀" 这种五级制回 null */
    val score: Double? get() = cj.trim().toDoubleOrNull()

    /** 挂科：数字成绩 < 60，或等级制里明确写了「不及格」 */
    val failed: Boolean
        get() = score?.let { it < 60.0 } ?: cj.contains("不及格")

    /**
     * 缓考 / 免修：学分照算进总量，但**一律不参与绩点**。
     *
     * 判据同时看三列，因为教务把这件事记在哪一列不固定：
     *   · `cj`（成绩）—— 直接写「缓考」「免修」；
     *   · `kslx`（考试性质）—— 成绩列写着数字，性质列写「缓考」；
     *   · `kcxz`（课程性质）—— 「免修」记在这里，成绩列是 90 分。
     *
     * **只看 `cj` 是不够的**：免修课常常带着一个好看的分数（例如 90），
     * 只看成绩列会把它当普通课程算进绩点，把平均绩点抬上去。
     */
    val exemptFromGpa: Boolean
        get() = cj.contains("缓") || cj.contains("免") ||
            kslx.contains("缓") || kslx.contains("免") ||
            kcxz.contains("缓") || kcxz.contains("免")

    /**
     * 这门课算不算进绩点。**口径必须与 [com.haut.assistant.data.repo.GpaStat.compute]
     * 逐条一致**，否则会出现「行上标着『不计入绩点』、汇总卡却把它算进去了」这种
     * 自相矛盾的界面（成绩页会同时显示这两处，用户一眼就能看见）。
     *
     * `GpaStat.compute` 的判据顺序是：缓考 / 免修先排除（[exemptFromGpa]）→ 挂科排除 →
     * 然后**三种来源任一可用就算**（教务给的 `jd` → 按分数换算 → `xfjd` 反推）。
     * 所以这里不能只看 [score]：等级制课程（`cj = 优秀`，`score` 为 null）
     * 只要教务给了 `jd`，它是**要**参与绩点的。
     *
     * 把 [score] 先接进局部变量再判断，是因为它是**自定义 getter 的属性**：
     * 直接写 `score != null && score >= 60.0` 编译不过
     * （`Smart cast to 'Double' is impossible`），而且多读一次属性也没坏处。
     */
    val countsInGpa: Boolean
        get() {
            if (exemptFromGpa) return false
            val s = score
            val isFail = if (s != null) s < 60.0 else cj.contains("不及格")
            if (isFail) return false
            if (jd.trim().toDoubleOrNull() != null) return true
            if (s != null && s >= 60.0) return true
            return xfjd.trim().toDoubleOrNull() != null
        }
}

/** 教务信息里的一个「页面」——学生信息、学业预警、旷课预警、公选课学分都是它 */
data class InfoPage(
    val key: String,
    val title: String,
    /** 教务侧的 URL（带 gnmkdm），点进去原样渲染 */
    val path: String,
    /** 表头 + 行；表头可能是空的（比如纯文字段落） */
    val headers: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    /** 不是表格的页面（个人照片、纯文本说明） */
    val paragraphs: List<String> = emptyList(),
    val fetchedAt: Long = 0L
)

/** 学业预警等级 */
enum class WarnLevel(val label: String) {
    NONE("无预警"),
    YELLOW("黄色预警"),
    ORANGE("橙色预警"),
    RED("红色预警"),
    UNKNOWN("未识别");

    companion object {
        /**
         * 从教务返回的文字里判等级。认不出回 UNKNOWN，
         * **不默认成 NONE** —— 「没识别出来」和「确实没预警」对用户是两件事。
         */
        fun of(text: String): WarnLevel {
            val t = text.trim()
            if (t.isEmpty()) return UNKNOWN
            if (t.contains("红")) return RED
            if (t.contains("橙")) return ORANGE
            if (t.contains("黄")) return YELLOW
            if (t.contains("无") || t.contains("正常") || t.contains("未达")) return NONE
            return UNKNOWN
        }
    }
}
