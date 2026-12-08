package com.haut.assistant.ai

/**
 * **技能（Skill）**（2026-11-30）。
 *
 * 与 DeepSeek Harness 那套 skill 的思路对齐：**一个技能 = 一段触发条件 + 一个动作 + 一句说明**。
 * 好处是常见的几件事不必绕一圈大模型：
 * 「我成绩多少」直接查本机成绩并朗读，路径短、不联网、不会因为 AI 限流而答不上来。
 *
 * 匹配用关键词，**按顺序取第一个命中的**；都不中才交给大模型。
 */
object Skills {

    /** 一个技能。 */
    data class Skill(
        val key: String,
        /** 显示名（气泡标题用）。 */
        val title: String,
        /** 触发词（任一命中就算）。 */
        val keywords: List<String>,
        /** 命中的工具名（对应 [AgentSpec.TOOLS]）。 */
        val tool: String,
        /** 工具参数（JSON 字面量）。 */
        val args: String = "{}"
    ) {
        /** 「直接跑」的技能不需要再问模型。 */
        val direct: Boolean get() = tool.isNotBlank()
    }

    /** 内置技能：顺序即优先级（越具体的放越前）。 */
    val ALL: List<Skill> = listOf(
        // 「今天/明天有什么课」比笼统的「课表」更具体，必须排在它前面（2026-12-03 快答）
        Skill(
            "dayplan_today", "今天的课",
            listOf("今天有啥课", "今天有什么课", "今天几节课", "今天上什么课", "今天的课", "今天有课"),
            "app.dayplan", "{\"when\":\"today\"}"
        ),
        Skill(
            "dayplan_tomorrow", "明天的课",
            listOf("明天有啥课", "明天有什么课", "明天几节课", "明天上什么课", "明天的课", "明天有课"),
            "app.dayplan", "{\"when\":\"tomorrow\"}"
        ),
        Skill("freeroom", "空教室", listOf("空教室", "哪有空", "自习", "哪个教室空"), "app.freeroom"),
        Skill("homework", "作业待办", listOf("作业", "没交", "ddl", "截止"), "app.homework"),
        Skill("exam", "考试倒计时", listOf("考试", "还有几天考", "几号考"), "app.exams"),
        Skill("grades", "成绩", listOf("成绩", "绩点", "考了多少", "分数", "挂科"), "app.grades"),
        Skill("nextclass", "下一节", listOf("下节课", "下一节课", "明天第一节", "明天第一节课", "第一节课", "明天有什么课"), "app.nextclass"),
        Skill("timetable", "课表", listOf("课表", "下节课", "什么课", "几点上", "今天有课"), "app.timetable"),
        Skill("power", "宿舍电费", listOf("电费", "电量", "还剩多少电"), "app.power"),
        Skill("campusnet", "校园网", listOf("校园网", "流量", "网费"), "app.campusnet"),
        Skill("weather", "天气", listOf("天气", "下雨", "带伞", "多少度"), "app.weather")
    )

    /** 按问题挑技能；挑不到回 null（交给大模型）。 */
    fun match(question: String): Skill? {
        val q = question.trim().lowercase()
        if (q.isEmpty()) return null
        return ALL.firstOrNull { s -> s.keywords.any { q.contains(it.lowercase()) } }
    }

    /** 一句话说明这个技能会做什么（气泡里先显示这句，避免空白等待）。 */
    fun runningText(s: Skill): String = "正在查" + s.title + "…"

    /**
     * 悬浮球能用的技能（受白名单限制）。
     *
     * 与 [AgentSpec.availableTools] 同一条规矩：白名单里没有的工具，技能也不给跑。
     */
    fun usable(allowed: List<AgentSpec.Tool>): List<Skill> {
        val names = allowed.map { it.name }.toSet()
        return ALL.filter { it.direct && names.contains(it.tool) }
    }

    /** 在给定白名单下按问题挑技能。 */
    fun match(question: String, allowed: List<AgentSpec.Tool>): Skill? {
        val s = match(question) ?: return null
        return if (usable(allowed).any { it.key == s.key }) s else null
    }
}
