package com.haut.assistant.ai

/**
 * **先出计划、再一步步做**（2026-12-01 用户要求）。
 *
 * 用户原话：「我说帮我打开 bilibili 并且给当前视频点个赞，AI 侧先列出计划：
 * 打开 bilibili → 截图判断页面 → 点赞 → 判断是否点赞，我点确认后才开始执行。」
 *
 * 所以这里只做两件纯逻辑的事：
 * 1. [parse]：从回答里抠出**步骤列表**（```plan 围栏优先，其次 `1. …` 这种编号行）；
 * 2. [looksLikePhoneTask]：这句话是不是「操作手机」类请求（决定要不要先问计划）。
 *
 * 模型不按格式写也**不硬凑**：抠不出来就回空表，界面照旧走「直接干活」。
 */
object AgentPlan {

    /** 最多认几步（太多了用户看着累，也容易中途跑偏）。 */
    const val MAX_STEPS = 8

    /** 回答里有没有 **```plan 围栏**（= 模型自己声明"这是一份要确认的操作计划"）。 */
    fun explicit(answer: String): Boolean =
        Regex("```plan\\s*\\n").containsMatchIn(answer)

    /**
     * **模型是不是真的在要一次「写操作」的确认**（2026-12-03 用户要求）。
     *
     * 判据两条缺一不可：
     * 1. 有 ```plan 围栏（模型显式声明，不是我们从编号行猜的）；
     * 2. 步骤里提到一个**写操作**工具名（`phone.tap`、`file.write`…）。
     *
     * 只查、不写（`app.dayplan`、`xxt.signList`）的步骤不算 —— 那种直接答就行。
     */
    fun isOperationPlan(answer: String, allowed: List<AgentSpec.Tool>): Boolean {
        if (!explicit(answer)) return false
        val steps = parse(answer)
        if (steps.isEmpty()) return false
        return steps.any { s ->
            allowed.any { t -> t.effect == AgentSpec.Effect.WRITE && s.contains(t.name) }
        }
    }

    /**
     * 从一段回答里抠步骤。
     *
     * 优先认 ```plan 围栏里的行；没有围栏就认用编号/箭头写出来的行。
     */
    fun parse(answer: String): List<String> {
        if (answer.isBlank()) return emptyList()
        // ① ```plan 围栏
        val fence = Regex("```plan\\s*\\n([\\s\\S]*?)```").find(answer)
        if (fence != null) {
            val steps = fence.groupValues[1].lines()
                .map { it.trim().trimStart('-', '*', '·', '>').trim() }
                .map { it.replace(Regex("^\\d+[.、)]\\s*"), "") }
                .filter { it.isNotBlank() }
            return steps.take(MAX_STEPS)
        }
        // ② 编号行（`1. 打开…` / `1、打开…` / `① 打开…`）
        val numbered = answer.lines()
            .map { it.trim() }
            .filter { Regex("^(\\d{1,2})[.、)]\\s*\\S").containsMatchIn(it) }
            .map { it.replace(Regex("^\\d{1,2}[.、)]\\s*"), "").trim() }
            .filter { it.isNotBlank() && it.length <= 60 }
        // 少于 2 步不算"计划"（一句话里带个编号也匹配得上）
        return if (numbered.size >= 2) numbered.take(MAX_STEPS) else emptyList()
    }

    /**
     * 这句话是不是「操作手机」类请求（打开/点/滑/发/赞/扫码…）。
     *
     * **2026-12-03 收紧**：以前只要句子里有「签到」就算操作任务，于是
     * 「学习通有几个签到没完成」也被当成要执行，弹一张「执行计划」卡；
     * 用户点「开始执行」→ 重新问一遍模型 → 又是同一张卡，死循环。
     * 现在先排除**询问类**（几个/多少/有哪些/有没有/查/统计/是什么/吗），
     * 再要求句子里真的有一个动作词。
     */
    fun looksLikePhoneTask(q: String): Boolean {
        if (q.isBlank()) return false
        val askWords = listOf(
            "几个", "多少", "有几", "有哪些", "有没有", "是什么", "什么课", "查一下", "查查",
            "统计", "哪些", "吗", "呢", "怎么", "如何"
        )
        if (askWords.any { q.contains(it) }) return false
        val words = listOf(
            "打开", "点开", "启动", "进入", "点赞", "点个赞", "赞一下", "关注", "评论", "发送", "转发", "扫一扫",
            "扫码", "点一下", "点击", "滑动", "往下翻", "搜索", "输入", "签到", "打卡", "截图", "看一下页面"
        )
        return words.any { q.contains(it) }
    }

    /** 给模型看的计划全文（确认后作为 carry 回灌）。 */
    fun format(steps: List<String>): String =
        steps.withIndex().joinToString("\n") { (i, s) -> (i + 1).toString() + ". " + s }

    /** 界面上那张卡的标题：`执行计划（4 步）`。 */
    fun title(steps: List<String>): String = "执行计划（" + steps.size + " 步）"
}
