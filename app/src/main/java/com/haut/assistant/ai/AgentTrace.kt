package com.haut.assistant.ai

/**
 * **执行轨迹**（2026-11-30 用户要求「显示思考过程、调用工具过程、操作过程，和 DSH 一样」）。
 *
 * 一条轨迹就是按时间排的若干步，每步标明**它是哪一类**：
 * - [Kind.THINK]：模型给出的计划/思路（还没动手）
 * - [Kind.TOOL]：正在调某个工具
 * - [Kind.RESULT]：工具返回了什么（成功或失败）
 * - [Kind.ANSWER]：最终回答
 *
 * ## 为什么要分类而不是一行一行文本
 * 只用「第 1 步 · 正在查成绩」这种纯文本，用户看不出**哪一行是模型在说、哪一行是真跑过**。
 * 分类之后界面能上色、能折叠，也能让「模型说要查」与「真的查了」区分开 ——
 * 那是它有没有动手的唯一证据。
 */
object AgentTrace {

    /** 一步的类型。 */
    enum class Kind(val label: String) {
        THINK("思考"),
        TOOL("调用"),
        RESULT("结果"),
        ANSWER("回答"),
        ERROR("失败"),

        /**
         * **工作流节点**（2026-12-01）：`node_started/node_finished` 这种进度事件。
         *
         * 只用来显示"跑到哪个节点了"，**不计入"共 N 步"** ——
         * 否则一次简单问答会被算成 40 步（用户看到的「40 步/51 步」就是这么来的）。
         */
        NODE("节点")
    }

    /**
     * 一步。
     *
     * @param text 一行摘要（界面上那一行，超长会被 [cleanText] 截到 160 字）
     * @param atMs 发生时刻
     * @param detail **点开才看的全文**（2026-12-04 用户要求「点击后展开显示详情」）：
     *   思考是模型原文、工具调用是入参 JSON、结果是工具返回的正文。
     *   和 `text` 分开存，是为了列表里只占一行、点开才铺开 —— 一次 `file.read`
     *   的返回可能有几千字，全塞进摘要那一行会把整个过程列表撑爆。
     */
    data class Step(
        val kind: Kind,
        val text: String,
        val atMs: Long = System.currentTimeMillis(),
        val detail: String = ""
    )

    /**
     * 追加一步（顺手把连续重复的同类同文合掉，避免刷屏）。
     *
     * **摘要被截断时自动留全文**（2026-12-04）：`stepLine` 只显示 160 字，
     * 但「点开看详情」需要原文。调用点大多只给一段 `text`，所以这里统一判断一次：
     * 洗过的短句比原文短，就说明被截了 —— 把原文塞进 `detail`，列表仍然只占一行。
     * 已经有 detail 的（工具入参、工具返回）不动。
     */
    fun add(list: List<Step>, step: Step): List<Step> {
        val s = withDetail(step)
        val last = list.lastOrNull()
        if (last != null && last.kind == s.kind && last.text == s.text && last.detail == s.detail) return list
        return list + s
    }

    /** 详情最多留这么多字（偏好里存整段几千字会把 xml 撑大，界面也只铺 24 行）。 */
    const val DETAIL_MAX = 3_000

    /** 给一步补上 detail（已经有了就不动；短句不补）。 */
    fun withDetail(step: Step, max: Int = DETAIL_MAX): Step {
        if (step.detail.isNotBlank()) return step
        val full = step.text.trim()
        if (full.isEmpty()) return step
        if (cleanText(full).length >= full.length) return step
        return step.copy(detail = if (full.length <= max) full else full.take(max) + "…")
    }

    /**
     * **节点事件的合并**（2026-12-02 用户截图：一屏 16 行「开始 / 开始·完成 / 代码执行 / 代码执行·完成…」）。
     *
     * Dify 的工作流每过一个节点发两条（started / finished），以前两条都各自追加一行，
     * 一次普通问答就能刷出十几行噪音，还让「多少步」这个数字失真。
     *
     * 现在的规则：
     * - 「完成」事件把同名的上一条**就地改成**「…· 完成」，**不新增行**；
     * - 模型名（`DeepSeekv4.1-flash-1017` 这种）与「开始/结束」不算步骤，直接丢；
     * - 连续重复的同名节点只留一条。
     */
    fun node(list: List<Step>, text: String): List<Step> {
        val raw = text.trim()
        if (raw.isEmpty() || isNoise(raw)) return list
        val done = raw.endsWith(" · 完成") || raw.endsWith("·完成")
        val key = nodeKey(raw)
        if (done) {
            val idx = list.indexOfLast { it.kind == Kind.NODE && nodeKey(it.text) == key }
            if (idx >= 0) {
                val old = list[idx]
                if (nodeKey(old.text) == key && !old.text.endsWith(" · 完成")) {
                    val fixed = list.toMutableList()
                    fixed[idx] = old.copy(text = key + " · 完成")
                    return fixed
                }
                return list
            }
            // 没见过来「完成」的（started 被过滤了）也不补一行
            return list
        }
        val lastNode = list.lastOrNull { it.kind == Kind.NODE }
        if (lastNode != null && nodeKey(lastNode.text) == key) return list
        return list + Step(Kind.NODE, key)
    }

    /** 去掉「· 完成」后缀，用来判断是不是同一个节点。 */
    fun nodeKey(text: String): String = text.trim()
        .removeSuffix(" · 完成").removeSuffix("·完成").removeSuffix(" 完成").trim()

    /**
     * 这条节点事件是不是噪音（模型名 / 开始 / 结束）。
     *
     * 判据保守：只有「像模型名」（含 deepseek/gpt/claude/flash 且带数字）或整串就是
     * 开始/结束这类词才丢；别的节点（代码执行、知识检索…）留着 —— 那是真进度。
     */
    fun isNoise(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return true
        if (t == "开始" || t == "结束" || t == "start" || t == "end") return true
        if (t == "开始 · 完成" || t == "结束 · 完成") return true
        val looksModel = (t.contains("deepseek") || t.contains("gpt") || t.contains("claude") ||
            t.contains("flash") || t.contains("qwen")) && t.any { it.isDigit() }
        return looksModel
    }

    /** 真正的「步数」：只数工具调用（节点是进度，不算步）。 */
    fun answerSteps(list: List<Step>): Int = list.count { it.kind == Kind.TOOL }

    /** 节点条数（给「展开步骤」那行说明用）。 */
    fun nodeCount(list: List<Step>): Int = list.count { it.kind == Kind.NODE }

    /**
     * 收尾时的**压缩**：同一个节点的多条并成一条，连续重复文本去掉。
     *
     * 用在「这一轮结束、要落盘/显示」时：宁可少几行，也不要让用户滚动十几屏看噪音。
     */
    fun compact(list: List<Step>): List<Step> {
        val out = ArrayList<Step>(list.size)
        for (s in list) {
            if (s.kind == Kind.NODE && isNoise(s.text)) continue
            val last = out.lastOrNull()
            if (last != null && last.kind == s.kind && nodeKey(last.text) == nodeKey(s.text) &&
                s.kind == Kind.NODE
            ) {
                if (s.text.endsWith(" · 完成")) out[out.size - 1] = last.copy(text = nodeKey(s.text) + " · 完成")
                continue
            }
            if (last != null && last.kind == s.kind && last.text == s.text) continue
            out.add(s)
        }
        return out
    }

    /** 只留最后 [max] 步（界面上不需要无限长）。 */
    fun trim(list: List<Step>, max: Int = 40): List<Step> =
        if (list.size <= max) list else list.takeLast(max)

    /** 一行显示：`思考 · 先查成绩，再算绩点目标`。 */
    fun line(step: Step): String = step.kind.label + " · " + cleanText(step.text)

    /**
     * **洗掉轨迹里的 Markdown 记号**（2026-12-01 用户反馈：思考区里显示成「思考 · ## 结论」，
     * 还带着 `**` 与反引号）。轨迹是"过程记录"，不该出现排版记号。
     */
    fun cleanText(raw: String): String {
        // 网页源码/整段 CSS 先洗掉（2026-12-03 用户图 13：思考区里整段 `<div style=…`）
        var t = runCatching { HtmlClean.clean(raw) }.getOrDefault(raw)
        t = t.replace(Regex("(?m)^#{1,6}\\s*"), "")
        t = t.replace("**", "").replace("`", "").replace("~~", "")
        t = t.replace(Regex("\\s+"), " ").trim()
        return if (t.length <= 160) t else t.take(160) + "…"
    }

    /** 这一步调的是哪个工具（TOOL 步骤的文字里第一个词就是工具名）；不是工具步骤回空串。 */
    fun toolOf(step: Step): String =
        if (step.kind != Kind.TOOL) "" else step.text.trim().split(" ").firstOrNull().orEmpty()

    /**
     * 从模型的回答里抠出「计划」那几句（第一个工具调用块之前的文字）。
     *
     * 模型不一定照格式写，所以**抠不到就回空串**，不硬凑。
     */
    fun planTextOf(answer: String, maxLen: Int = 200): String {
        val cut = answer.indexOf("```")
        val head = if (cut >= 0) answer.substring(0, cut) else answer
        val t = head.trim()
        if (t.isEmpty()) return ""
        return if (t.length <= maxLen) t else t.take(maxLen) + "…"
    }
}
