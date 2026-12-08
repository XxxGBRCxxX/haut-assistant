package com.haut.assistant.xueshi

/**
 * 第二课堂学时：数据模型与六大类（**纯逻辑**，可单测）。
 *
 * ## 材料来源（用户 2026-11-08 提供的三份）
 * - `材料学院本科生第二课堂学分认定办法.docx` —— 六大类、学时认定表、30 学时 = 1 学分；
 * - `个人汇总表.xlsx` —— 表头「学院 / 专业班 / 填表日期 / 班长（签名）」+「姓名 / 学号 / 专业 / 班级」，
 *   正表五列：类别、项目内容（项目名称）、项目完成情况（备注）、个人认定课时数、证明人（部门）；
 * - `材料2606钱姚敏29学时.zip` —— 目录结构：`<专业班级><姓名><总学时>学时/` 下按六大类分文件夹，
 *   每个活动一个 `<活动名><N>学时/` 文件夹，里面放截图。
 *
 * ## 一处必须说清的差别
 * 认定办法正文写「思想政治与道德修养类」「文化艺术与身心发展类」「技能培训与其它类」，
 * 而汇总表（真正要交的那张）写的是「素养」「文体艺术」「其他」。
 * **以汇总表为准**（交上去的是它），但识别时两种写法都认 —— 见 [XsCategory.normalize]。
 */
object XsCategory {
    const val IDEOLOGY = "思想政治与道德素养类"
    const val TECH = "科技学术与创新创业类"
    const val PRACTICE = "社会实践与志愿服务类"
    const val ART = "文体艺术与身心发展类"
    const val CLUB = "社团活动与社会工作类"
    const val SKILL = "技能培训及其他类"

    /** 判断不出类型时写这个 —— 用户明确要求「实在判断不出来就写无法确定」。 */
    const val UNKNOWN = "无法确定"

    /** 汇总表里的顺序（导出 Excel 就按这个顺序分段）。 */
    val ALL = listOf(IDEOLOGY, TECH, PRACTICE, ART, CLUB, SKILL)

    /**
     * 把各种写法归一到 [ALL] 里的一个；认不出回 [UNKNOWN]。
     *
     * 认的写法：认定办法正文那三种（修养 / 文化艺术 / 其它）、简称（思政 / 科技 / 实践 / 文体 / 社团 / 技能）。
     */
    fun normalize(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return UNKNOWN
        if (s in ALL) return s
        return when {
            s.contains("思想") || s.contains("道德") || s.contains("思政") -> IDEOLOGY
            s.contains("科技") || s.contains("学术") || s.contains("创新") || s.contains("创业") -> TECH
            s.contains("实践") || s.contains("志愿") || s.contains("服务") -> PRACTICE
            s.contains("文体") || s.contains("艺术") || s.contains("文艺") || s.contains("身心") -> ART
            s.contains("社团") || s.contains("社会工作") -> CLUB
            s.contains("技能") || s.contains("培训") || s.contains("其") -> SKILL
            else -> UNKNOWN
        }
    }

    /** 能不能直接当分类用（[UNKNOWN] 也算「可用」，因为要能存下来）。 */
    fun isKnown(c: String): Boolean = c in ALL
}

/**
 * 一条学时记录 = 汇总表里的一行。
 *
 * @param category 六大类之一（或 [XsCategory.UNKNOWN]）
 * @param title 项目内容（项目名称）—— 文件夹名就是「它 + 学时数 + 学时」
 * @param hours 个人认定课时数
 * @param done 项目完成情况（备注列）
 * @param witness 证明人（部门）
 * @param note 自己看的备注（不进 Excel，只进 app）
 * @param date 活动日期 `2026-11-06`
 * @param images 截图/证明的本地路径（可空 —— 用户说了「可不填」）
 */
data class XsEntry(
    val id: String,
    val category: String,
    val title: String,
    val hours: Double,
    val done: String = "",
    val witness: String = "",
    val note: String = "",
    val date: String = "",
    val images: List<String> = emptyList()
) {
    /** 文件夹名：`党员之家秋发展大会2学时`（与用户给的 zip 一致，学时是整数时不带小数点）。 */
    val folderName: String get() = title.trim() + XsRule.hoursText(hours) + "学时"
}

/**
 * 首次填写的那张表头信息（对应汇总表前两行）。
 *
 * @param majorClass 专业班级，导出文件夹名要用（`材料2606`）
 */
data class XsProfile(
    val name: String = "",
    val studentId: String = "",
    val college: String = "材料科学与工程学院",
    val major: String = "",
    val className: String = "",
    val leader: String = "",
    val fillDate: String = ""
) {
    /** 专业 + 班级 拼出来的那一段（`材料2606`）。 */
    val majorClass: String
        get() = (major.trim() + className.trim()).ifBlank { className.trim() }

    /**
     * **只补空缺**（2026-11-30，导入时用）。
     *
     * 导入一份别人发的汇总表时，表头里通常有姓名/学号/学院，
     * 而用户自己已经填过的那份可能只差学号 —— 这时该补的是空缺，**不是整份覆盖**。
     * 已经填过的字段一律保留（用户填的比模板里的准）。
     */
    fun mergeMissing(other: XsProfile): XsProfile = copy(
        name = name.ifBlank { other.name },
        studentId = studentId.ifBlank { other.studentId },
        college = college.ifBlank { other.college },
        major = major.ifBlank { other.major },
        className = className.ifBlank { other.className },
        leader = leader.ifBlank { other.leader },
        fillDate = fillDate.ifBlank { other.fillDate }
    )

    /**
     * 导出压缩包的根目录名：`材料2606钱姚敏29学时`。
     *
     * 缺姓名或专业班级时**不编造**，缺失的那一段留空（文件夹名会短一截），
     * 由界面提示用户先去补 —— 猜名字比名字短难看得多。
     */
    fun folderName(totalHours: Double): String =
        majorClass + name.trim() + XsRule.hoursText(totalHours) + "学时"
}

/** 整个工程的存档（一个账号一份）。 */
data class XsBook(
    val profile: XsProfile = XsProfile(),
    val entries: List<XsEntry> = emptyList()
) {
    val totalHours: Double get() = entries.sumOf { it.hours }

    /** 各分类的学时合计（固定按 [XsCategory.ALL] 的顺序，只有非零的才列出）。 */
    fun hoursByCategory(): List<Pair<String, Double>> =
        XsCategory.ALL.map { c -> c to entries.filter { XsCategory.normalize(it.category) == c }.sumOf { it.hours } }

    /** 某个分类下的条目（导出 Excel 分段用）。 */
    fun of(category: String): List<XsEntry> =
        entries.filter { XsCategory.normalize(it.category) == category }
}
