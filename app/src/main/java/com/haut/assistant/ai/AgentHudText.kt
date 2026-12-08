package com.haut.assistant.ai

/**
 * **步骤浮窗要显示什么**（2026-12-01 用户要求）。
 *
 * 用户原话：「增加一个悬浮窗（显示 AI 当前的步骤/操作/进度/思考等）」。
 *
 * 这个文件只做**纯文本排版**：给定一份 [State]，算出四行字（标题 / 当前动作 / 思考 / 最近几步）
 * 和一条进度。真正的窗口在 `service/AgentHudService`（系统级悬浮窗，要在别的应用上面也看得见），
 * 状态由 [AgentHud] 汇总。这样拆开的好处：排版能单测，窗口坏了也不影响「AI 到底走到第几步」。
 *
 * ## 三段话的分工（别混）
 * - **标题**：现在是什么状态、第几步 —— 「AI 操作中 · 第 3/12 步」
 * - **动作**：这一步正在干什么 —— 「正在点「扫一扫」」
 * - **思考**：模型这一步给出的理由（**它说的，不是我们猜的**；没有就留空，不拿动作冒充思考）
 */
object AgentHudText {

    /** 阶段。 */
    enum class Phase(val key: String) {
        /** 还没开始。 */
        IDLE("idle"),

        /** 正在跑（调工具 / 等模型）。 */
        RUNNING("running"),

        /** 卡在「要用户点允许」那一步。 */
        WAITING("waiting"),

        /** 正常结束。 */
        DONE("done"),

        /** 出错停下。 */
        FAILED("failed")
    }

    /** 浮窗上的一切（都是已经算好的字，窗口只管摆）。 */
    data class State(
        /** 用户这次让它干什么（截断过的一句话）。 */
        val task: String = "",
        /** 走到第几步（工具步数，从 1 开始）。 */
        val round: Int = 0,
        /** 一次提问最多几步。 */
        val maxRound: Int = AgentLoop.MAX_ROUNDS,
        /** 正在做什么（带「正在…」这句）。 */
        val action: String = "",
        /** 模型这一步的思考/计划（可能为空）。 */
        val thought: String = "",
        /** 最近几步的一句话（新的在后）。 */
        val lines: List<String> = emptyList(),
        val phase: Phase = Phase.IDLE,
        /** 收尾那句：成功给结论摘要，失败给原因。 */
        val note: String = "",
        /** 这一轮开始的时间戳（算「用时」）。 */
        val startedAt: Long = 0L,
        /** 已经用了多少毫秒（窗口每 500ms 刷新一次，不用它自己算时间差）。 */
        val elapsedMs: Long = 0L,
        /**
         * **这一步在等用户做选择/确认**（2026-12-02）。
         *
         * 这种卡片**不能**浮在别的应用上：选项要点、确认按钮在应用内，浮窗上只有一个标题，
         * 用户看着「等你确认」却点不到。所以应用在后台时，这一状态**不画浮窗**，
         * 只在常驻通知里写一句「回应用里选」。
         */
        val needsUser: Boolean = false,
        /** 这条等待属于哪条会话（通知点进去要定位到它，2026-12-02）。 */
        val conv: String = ""
    )

    /**
     * 标题。
     *
     * **不再写「第 1/12 步」**（2026-12-01 用户提的「每次都是 1/12 步」）：
     * 12 是「一次提问最多几步」的上限，不是这次任务的计划步数 ——
     * 只做一步就答完的任务，写「第 1/12 步」看起来像卡住了。
     * 现在只报**真的走了几步**，收工时补上用了多久。
     */
    fun title(s: State): String = when (s.phase) {
        Phase.IDLE -> "AI 待命"
        // 还没调工具（round=0）= 正在思考，别写「第 1 步」（2026-12-02）
        Phase.RUNNING -> if (s.round <= 0) "AI 正在思考…"
        else "AI 操作中 · 第 " + s.round + " 步"
        Phase.WAITING -> if (s.round <= 0) "AI 等你确认"
        else "AI 等你确认 · 第 " + s.round + " 步"
        Phase.DONE -> "AI 做完了 · 共 " + s.round.coerceAtLeast(1) + " 步" + elapsed(s)
        Phase.FAILED -> "AI 停下了 · 第 " + s.round.coerceAtLeast(1) + " 步" + elapsed(s)
    }

    /** 「 · 用时 12.3 秒」；没开始计时就不写。 */
    fun elapsed(s: State): String =
        if (s.elapsedMs <= 0) "" else " · 用时 " + secondsText(s.elapsedMs)

    /** 毫秒 → `12 秒` / `1 分 05 秒`（给「思考用时 / 回答用时」复用）。 */
    fun secondsText(ms: Long): String {
        if (ms <= 0) return "0 秒"
        val total = ms / 1000
        return if (total < 60) {
            // 一分钟以内保留一位小数（「12.3 秒」这种读起来才有信息量）
            total.toString() + "." + ((ms % 1000) / 100) + " 秒"
        } else {
            val m = total / 60
            val sec = total % 60
            m.toString() + " 分 " + (if (sec < 10) "0" else "") + sec + " 秒"
        }
    }

    /** 当前动作：没给就明说在等，不拿上一步的动作冒充这一步。 */
    fun action(s: State): String = when {
        s.action.isNotBlank() -> s.action
        s.phase == Phase.WAITING -> "等你点「允许」"
        s.phase == Phase.DONE -> "已给出结论"
        s.phase == Phase.FAILED -> "停在这一步了"
        s.phase == Phase.IDLE -> "还没有开始"
        s.round <= 0 -> "正在分析你的问题（还没动手）"
        else -> "正在想下一步…"
    }

    /** 思考：**没有就留空**（窗口据此把这一行藏起来，不显示「无」）。 */
    fun thought(s: State): String = s.thought.trim().let { t ->
        if (t.isEmpty()) "" else if (t.length <= 60) t else t.take(60) + "…"
    }

    /** 用户那句任务（截断到 24 字，浮窗窄）。 */
    fun taskLine(s: State): String {
        val t = s.task.trim()
        if (t.isEmpty()) return ""
        return if (t.length <= 24) t else t.take(24) + "…"
    }

    /** 最近几步（最多 [max] 条，每条 24 字）。 */
    fun tail(s: State, max: Int = 3): List<String> =
        s.lines.takeLast(max.coerceAtLeast(1)).map { if (it.length <= 24) it else it.take(24) + "…" }

    /** 进度 0f..1f（给进度条用；步数越界时夹住，不画到框外）。 */
    fun progress(s: State): Float {
        val max = s.maxRound.coerceAtLeast(1)
        val r = s.round.coerceAtLeast(0)
        return (r.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    /** 收尾那句（成功/失败原因），没给就空。 */
    fun note(s: State): String = s.note.trim().let { t ->
        if (t.isEmpty()) "" else if (t.length <= 80) t else t.take(80) + "…"
    }

    /** 该不该把浮窗画出来：只有真在跑、或在等确认时才画（结束之后由窗口自己延时收）。 */
    fun shouldShow(s: State): Boolean =
        s.phase == Phase.RUNNING || s.phase == Phase.WAITING || s.phase == Phase.DONE || s.phase == Phase.FAILED
}
