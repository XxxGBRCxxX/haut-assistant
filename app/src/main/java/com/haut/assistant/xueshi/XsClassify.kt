package com.haut.assistant.xueshi

/**
 * 把一段「活动通知」原文判成六大类之一（**纯逻辑**，可单测）。
 *
 * ## 为什么要它
 * 用户的原话：「增加直接粘贴活动通知文本来判断学时类型（实在判断不出来就写无法确定）」。
 * 老师发的通知往往是几百字的长文，人自己分类也常拿不准；这里按关键词打分，判不准就照实写
 * [XsCategory.UNKNOWN] —— **绝不硬塞一个看起来像的分类**。
 *
 * ## 打分规则
 * 每一类有一组关键词，每个关键词按权重计分（越专属的分越高）：
 * - 命中计入该类总分；
 * - 同一类的同一个关键词只算一次（长文里「志愿」出现十遍也不该压过别的类）；
 * - 取最高分；**最高分 < [MIN_SCORE] 或者与第二名的差 < 2** 时判为「无法确定」。
 *
 * ## 顺手抽出来的东西
 * 除了类型，还能从正文里捞出「活动名称」与候选学时（`X学时`、`每人限报X学时` 这类），
 * 但**只作为界面的预填建议** —— 学时最终以人填的为准（认定表里同一活动不同奖项学时不同）。
 */
object XsClassify {

    /** 低于这个分数不判（宁可说「无法确定」）。 */
    const val MIN_SCORE = 3

    /** 最高分与第二名的最小差距，小于它就判「无法确定」。 */
    const val MIN_MARGIN = 2

    /** 一类关键词：词 → 权重。 */
    private val KEYWORDS: Map<String, List<Pair<String, Int>>> = mapOf(

        XsCategory.IDEOLOGY to listOf(
            "思想政治" to 5, "道德" to 3, "思政" to 5, "团日" to 4, "团员" to 2,
            "党员" to 4, "入党" to 4, "党课" to 4, "理论学习" to 4, "宣讲" to 3,
            "爱国主义" to 4, "爱国" to 3, "主题教育" to 3, "形势与政策" to 4,
            "青年大学习" to 4, "道德讲堂" to 4, "志愿服务精神" to 2, "诚信" to 2,
            "法治" to 2, "宪法" to 3, "红色" to 2, "革命" to 2, "升旗" to 3,
            "班会" to 2, "主题班团会" to 4
        ),

        XsCategory.TECH to listOf(
            "科技" to 4, "学术" to 4, "创新" to 3, "创业" to 4, "科研" to 4,
            "竞赛" to 3, "大赛" to 3, "挑战杯" to 5, "互联网+" to 5, "数学建模" to 5,
            "论文" to 3, "专利" to 4, "发明" to 3, "课题" to 3, "立项" to 3,
            "实验室" to 2, "专业技能" to 3, "学科竞赛" to 5, "创新创业" to 5,
            "科技成果" to 4, "讲座" to 1, "学术报告" to 4, "笔记" to 3, "学习笔记" to 4
        ),

        XsCategory.PRACTICE to listOf(
            "社会实践" to 5, "志愿" to 5, "志愿者" to 5, "义工" to 4, "公益" to 4,
            "支教" to 4, "三下乡" to 5, "调研" to 3, "实习" to 2, "劳动" to 3,
            "服务" to 2, "献血" to 4, "助残" to 3, "敬老" to 3, "环保" to 3,
            "社区服务" to 5, "疫情防控" to 3, "勤工助学" to 3, "暑期实践" to 5
        ),

        XsCategory.ART to listOf(
            "文体" to 5, "文艺" to 5, "艺术" to 4, "体育" to 4, "运动会" to 5,
            "歌唱" to 3, "合唱" to 4, "舞蹈" to 4, "演出" to 4, "晚会" to 4,
            "书画" to 4, "书法" to 4, "摄影" to 4, "演讲" to 3, "朗诵" to 3,
            "征文" to 3, "音乐会" to 4, "社团文化节" to 3, "健身" to 3, "球" to 1,
            "越野" to 3, "长跑" to 4, "健步走" to 4, "绘画" to 3, "design" to 0,
            "设计大赛" to 3, "短视频" to 2, "才艺" to 4, "心理健康" to 2
        ),

        XsCategory.CLUB to listOf(
            "社团" to 5, "学生会" to 5, "学生干部" to 5, "协会" to 4, "团委" to 3,
            "组织" to 1, "干事" to 3, "部长" to 3, "主席团" to 5, "班委" to 4,
            "社会工作" to 5, "学生组织" to 4, "换届" to 2, "招新" to 2,
            "例会" to 2, "值班" to 2, "布置会场" to 3
        ),

        XsCategory.SKILL to listOf(
            "技能" to 4, "培训" to 4, "证书" to 4, "资格" to 3, "等级考试" to 5,
            "计算机等级" to 5, "英语四级" to 5, "英语六级" to 5, "CET" to 5,
            "普通话" to 4, "驾驶证" to 4, "职业技能" to 5, "考前培训" to 4,
            "考证" to 4, "进修" to 3, "实训" to 4, "工作坊" to 3, "技能竞赛" to 4
        )
    )

    /** 判断结果。 */
    data class Verdict(
        /** 六大类之一或 [XsCategory.UNKNOWN] */
        val category: String,
        /** 各类得分（降序，仅用于界面解释「为什么判成这类」） */
        val scores: List<Pair<String, Int>>,
        /** 从正文里捞到的活动名称（空串 = 没捞到） */
        val title: String,
        /** 从正文里捞到的候选学时（null = 没写到） */
        val hintHours: Double?
    ) {
        val decided: Boolean get() = category != XsCategory.UNKNOWN
    }

    /**
     * 判一段通知原文。
     *
     * @param text 老师发的通知（几百字也行）
     */
    fun classify(text: String): Verdict {
        val s = text.trim()
        if (s.isEmpty()) return Verdict(XsCategory.UNKNOWN, emptyList(), "", null)

        val scores = ArrayList<Pair<String, Int>>()
        for ((category, words) in KEYWORDS) {
            var sum = 0
            for ((w, weight) in words) {
                if (w.isBlank() || weight <= 0) continue
                if (s.contains(w, ignoreCase = true)) sum += weight
            }
            if (sum > 0) scores.add(category to sum)
        }
        val sorted = scores.sortedByDescending { it.second }
        val top = sorted.firstOrNull()
        val second = sorted.getOrNull(1)

        val category = when {
            top == null -> XsCategory.UNKNOWN
            top.second < MIN_SCORE -> XsCategory.UNKNOWN
            second != null && top.second - second.second < MIN_MARGIN -> XsCategory.UNKNOWN
            else -> top.first
        }
        return Verdict(category, sorted.take(4), titleOf(s), hoursOf(s))
    }

    /**
     * 从正文里捞活动名称。
     *
     * 认这几种（都在用户给的示例通知里出现过）：
     * - `关于举办"XXX"…的通知` / `关于举办“XXX”`（中英文引号都认）；
     * - `关于开展XXX活动的通知`；
     * - 冒号后面的那一段（`主办:…` 之前）。
     *
     * 捞不到就回空串 —— 界面上让人自己填，不编。
     */
    fun titleOf(text: String): String {
        val s = text.trim()
        if (s.isEmpty()) return ""
        // 「关于举办“笔尖生花，学海拾贝 ”河南工业大学最美笔记大赛作品征集活动的通知」
        Regex("""关于(?:举办|开展|组织|举行)\s*[“"']([^”"']{2,60})[”"']""")
            .find(s)?.let { return it.groupValues[1].trim() }
        // 没有引号：取「关于举办」到「的通知」之间
        Regex("""关于(?:举办|开展|组织|举行)([^\n。；]{4,60}?)(?:活动)?的通知""")
            .find(s)?.let { return it.groupValues[1].trim() }
        // 「XX大赛」「XX活动」这种独立短语
        Regex("""([\u4e00-\u9fa5A-Za-z0-9]{2,20}(?:大赛|竞赛|比赛|活动|讲座|培训|演出|音乐会|运动会))""")
            .find(s)?.let { return it.groupValues[1].trim() }
        return ""
    }

    /**
     * 从正文里捞候选学时。
     *
     * 只认「数字 + 学时」这种明确写法（`2学时`、`1.5 学时`），并且取**第一个**出现的 ——
     * 通知里常写「每人限 3 学时」，取第一个比取最大/最小更接近人眼读到的那个。
     * 捞不到回 null。
     */
    fun hoursOf(text: String): Double? {
        if (text.isBlank()) return null
        val m = Regex("""(\d+(?:\.\d)?)\s*(?:个)?学时""").find(text) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return if (v in 0.5..20.0) v else null
    }

    /** 界面上那句解释（空判定时说明为什么）。 */
    fun explain(v: Verdict): String = when {
        v.decided -> "判成「" + v.category + "」" +
            v.scores.take(2).joinToString("") { (c, s) -> "；" + shortName(c) + " " + s + " 分" }
        v.scores.isEmpty() -> "这一段里没有能对上六大类的词，写「" + XsCategory.UNKNOWN + "」。你可以手动选。"
        else -> "各类分数太接近（" + v.scores.take(2).joinToString("、") { (c, s) -> shortName(c) + " " + s } +
            "），不敢硬判，写「" + XsCategory.UNKNOWN + "」。你可以手动选。"
    }

    private fun shortName(category: String): String = when (category) {
        XsCategory.IDEOLOGY -> "思政"
        XsCategory.TECH -> "科技"
        XsCategory.PRACTICE -> "实践"
        XsCategory.ART -> "文体"
        XsCategory.CLUB -> "社团"
        XsCategory.SKILL -> "技能"
        else -> "无法确定"
    }
}
