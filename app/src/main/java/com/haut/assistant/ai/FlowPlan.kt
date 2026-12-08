package com.haut.assistant.ai

/**
 * **跨应用流程编排**（2026-12-02 用户要求「增加跨应用流程编排」）。
 *
 * ## 要解决的事
 * 「先看微信有没有人找我，再打开学习通签到，回来告诉我」这种活跨了**两个应用**，
 * 而模型的上下文只活在一轮对话里 —— 用户下次说「再跑一遍那个流程」，它什么都不记得。
 * 所以把「步骤序列」存成本机数据（[encode] / [decode]），并给它一个名字。
 *
 * ## 三条边界
 * 1. **只记步骤，不偷跑**：这一层只负责存与列；真要执行仍由 AI 一步一个 `phone.*` 走完
 *    （[stepPrompt] 只是把步骤说给模型听），**没有后台自动点屏幕这回事**。
 * 2. **上限 12 步**：与 [AgentLoop.MAX_ROUNDS] 对齐 —— 存 30 步也走不完，只会让模型半路停下。
 * 3. **认不出的存档一律丢**：宁可少一条流程，也不让坏数据把整张表读废。
 */
object FlowPlan {

    /** 一步：在哪个应用、做什么、做完看什么。 */
    data class Step(
        /** 应用名（微信 / 学习通 / 设置…），留空表示「当前应用」。 */
        val app: String,
        /** 动词开头的一句话。 */
        val action: String,
        /** 这一步做完怎么才算成（可空）。 */
        val expect: String = ""
    )

    /** 一条流程。 */
    data class Flow(
        val id: Int,
        val name: String,
        val steps: List<Step>,
        val createdAt: Long = 0L,
        val lastRunAt: Long = 0L
    )

    /** 一条流程最多几步（与工具循环的上限一致）。 */
    const val MAX_STEPS = 12

    /** 最多存多少条流程。 */
    const val MAX_FLOWS = 30

    /** 名字最长多少字（列表要看得下）。 */
    const val MAX_NAME = 20

    fun cleanName(raw: String): String {
        val t = raw.trim().replace("\n", " ")
        return if (t.length <= MAX_NAME) t else t.take(MAX_NAME) + "…"
    }

    /** 校验一组步骤；没问题回 null，有问题回**一句能直接说给用户听**的原因。 */
    fun validate(steps: List<Step>): String? {
        if (steps.isEmpty()) return "一条流程至少要有一件事要做。"
        if (steps.size > MAX_STEPS) return "最多 " + MAX_STEPS + " 步，这条有 " + steps.size + " 步，先砍到 " + MAX_STEPS + " 步以内。"
        for ((i, s) in steps.withIndex()) {
            if (s.action.isBlank()) return "第 " + (i + 1) + " 步没写做什么。"
        }
        return null
    }

    fun nextId(list: List<Flow>): Int = (list.maxOfOrNull { it.id } ?: 0) + 1

    /** 同名视为**覆盖**（用户说「重新记一遍那个流程」时不该冒出两条一模一样的）。 */
    fun add(list: List<Flow>, flow: Flow): List<Flow> {
        val without = list.filter { it.name != flow.name && it.id != flow.id }
        return (without + flow).sortedByDescending { it.createdAt }.take(MAX_FLOWS)
    }

    fun remove(list: List<Flow>, id: Int): List<Flow> = list.filter { it.id != id }

    fun byName(list: List<Flow>, name: String): Flow? {
        val n = name.trim()
        if (n.isEmpty()) return null
        return list.firstOrNull { it.name == n } ?: list.firstOrNull { it.name.contains(n) }
    }

    fun byId(list: List<Flow>, id: Int): Flow? = list.firstOrNull { it.id == id }

    /** 标记跑过一次（列表里显示「上次跑」）。 */
    fun touched(list: List<Flow>, id: Int, atMs: Long): List<Flow> =
        list.map { if (it.id == id) it.copy(lastRunAt = atMs) else it }

    /** 编码：一条流程一行，字段用 `\u0001` 隔；步骤用 `\u0002` 隔，步骤内三字段用 `\u0003` 隔。 */
    fun encode(list: List<Flow>): String = list.joinToString("\n") { f ->
        val steps = f.steps.joinToString("\u0002") {
            it.app.replace("\u0003", " ") + "\u0003" + it.action.replace("\u0003", " ") +
                "\u0003" + it.expect.replace("\u0003", " ")
        }
        f.id.toString() + "\u0001" + f.name.replace("\u0001", " ") + "\u0001" +
            f.createdAt + "\u0001" + f.lastRunAt + "\u0001" + steps
    }

    fun decode(raw: String): List<Flow> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Flow>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\u0001")
            if (f.size < 5) continue
            val id = f[0].toIntOrNull() ?: continue
            val steps = ArrayList<Step>()
            for (one in f[4].split("\u0002")) {
                if (one.isBlank()) continue
                val p = one.split("\u0003")
                if (p.size < 2) continue
                val action = p[1].trim()
                if (action.isEmpty()) continue
                steps.add(Step(p[0].trim(), action, p.getOrElse(2) { "" }.trim()))
            }
            if (steps.isEmpty()) continue
            val name = f[1].trim().ifBlank { "流程 " + id }
            out.add(Flow(id, name, steps.take(MAX_STEPS), f[2].toLongOrNull() ?: 0L, f[3].toLongOrNull() ?: 0L))
        }
        return out.sortedByDescending { it.createdAt }.take(MAX_FLOWS)
    }

    /** 列表里的一行。 */
    fun describe(f: Flow): String = "#" + f.id + " " + f.name + "（" + f.steps.size + " 步）" +
        f.steps.joinToString(" → ") { (if (it.app.isBlank()) "" else it.app + "：") + it.action }

    /**
     * 交给模型的一段话：**把步骤念给它听**，让它照着一步一步做。
     *
     * 故意不写成「下面这些我已经做完了」—— 一个字都没做，别让模型以为做过。
     */
    fun stepPrompt(f: Flow, round: Int = 0): String {
        val sb = StringBuilder("要跑的用户流程「").append(f.name).append("」，共 ").append(f.steps.size).append(" 步：\n")
        for ((i, s) in f.steps.withIndex()) {
            sb.append(i + 1).append(". ")
            if (s.app.isNotBlank()) sb.append("[").append(s.app).append("] ")
            sb.append(s.action)
            if (s.expect.isNotBlank()) sb.append("（做完看：").append(s.expect).append("）")
            if (i == round) sb.append("   ← 现在做这一步")
            sb.append("\n")
        }
        sb.append("一次只做一个动作，做完看屏幕再决定下一步；某一步做不成就停下说实话，别跳过去。")
        return sb.toString()
    }

    /** 进度一句话（浮窗/轨迹用）。 */
    fun progressText(f: Flow, done: Int): String {
        val total = f.steps.size.coerceAtLeast(1)
        val d = done.coerceIn(0, total)
        val cur = f.steps.getOrNull(d) ?: f.steps.last()
        return "「" + f.name + "」第 " + (if (d >= total) total else d + 1) + "/" + total + " 步：" + cur.action
    }
}
