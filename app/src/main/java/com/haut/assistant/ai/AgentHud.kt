package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.service.AgentHudService

/**
 * **步骤浮窗的状态中枢**（2026-12-01）。
 *
 * 为什么要有这一层：浮窗是**另一个进程里的窗口**（系统悬浮窗），而「走到第几步」这件事
 * 发生在 AI 页的协程里。中间隔一层单例，好处是：
 * - 界面只管 `AgentHud.tool(...)` 这种一句话调用，不用碰 WindowManager；
 * - 窗口自己 `observe`，被系统回收后重启还能拿到最新状态；
 * - 没有悬浮窗权限时不画窗口，但状态照样更新（页面里的轨迹照常显示）——
 *   **绝不因为画不出来就让 AI 停下来**。
 *
 * 三条纪律：
 * 1. **只记事实**：思考那行来自模型自己写的话；拿不到就留空，不编；
 * 2. **一句话一条**：每步只留一条，最多 6 条，防刷屏；
 * 3. **随时可停**：用户点浮窗上的「×」= 收起浮窗，不影响正在跑的这一步。
 */
object AgentHud {

    @Volatile
    private var current = AgentHudText.State()

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(AgentHudText.State) -> Unit>()

    /** 用户点浮窗上的「×」= 取消这次任务（不是只收起窗口）。 */
    @Volatile
    private var cancelled = false

    /** 最近一份状态（窗口重建时读它）。 */
    fun state(): AgentHudText.State = current

    /** 新一轮任务开始时清掉上一次的「取消」标记。 */
    fun beginRun() {
        cancelled = false
    }

    /** 用户点了停止吗（工具循环每一步都问一次）。 */
    fun isCancelled(): Boolean = cancelled

    /**
     * 用户在浮窗上点了「×」：**取消这次任务**（2026-12-01 用户要求）。
     *
     * 这里只置标记 + 让循环自己收尾 —— 不硬杀线程（网络请求正在飞，硬杀会把界面留在
     * 「正在发」的状态）。循环在下一步开头看到标记就 break，并如实说「你点了停止」。
     */
    fun cancel(ctx: Context) {
        // 2026-12-02：**连正在读的那条流一起停**。以前只置循环标记，模型那边还在往前吐字，
        // 用户点了「停止」却要再等十几秒才安静 —— 现在顺带让 SSE 读循环收尾。
        runCatching { AiChat.requestStop() }
        markCancelled()
        AgentHudService.stop(ctx)
    }

    /**
     * 置「取消」标记并把浮窗切到停下状态 —— **不碰 Context**，这样能单测。
     *
     * 窗口那边看到这个状态就收起来；工具循环在下一步开头读到标记就 break。
     */
    fun markCancelled() {
        cancelled = true
        push(current.copy(phase = AgentHudText.Phase.FAILED, action = "", note = "你点了停止，这一步就停在这儿"))
    }

    fun observe(l: (AgentHudText.State) -> Unit) {
        listeners.addIfAbsent(l)
        runCatching { l(current) }
    }

    fun unobserve(l: (AgentHudText.State) -> Unit) {
        listeners.remove(l)
    }

    private fun push(s: AgentHudText.State) {
        current = s
        for (l in listeners) runCatching { l(s) }
    }

    /** AI 开始干活：记下任务，拉起浮窗（没权限就只更新状态）。 */
    fun start(ctx: Context, task: String) {
        startState(task)
        if (Prefs.agentHudOn(ctx)) AgentHudService.start(ctx)
    }

    /** 只更新状态、不碰窗口（给单测用，也让「窗口坏了」不影响进度）。 */
    fun startState(task: String) {
        push(
            AgentHudText.State(
                task = task,
                phase = AgentHudText.Phase.RUNNING,
                // 从 0 开始：第一次 `tool()` 才是「第 1 步」。
                // 以前这里写 1，续跑（用户点「允许」之后）又会重新 start 一次，
                // 于是浮窗永远停在「第 1 步」—— 用户看到的「每次都是 1/12 步」就是这个。
                round = 0,
                maxRound = AgentLoop.MAX_ROUNDS,
                startedAt = System.currentTimeMillis()
            )
        )
    }

    /** 窗口每 500ms 叫一次，把「用时」刷进状态（标题里那句「用时 12 秒」靠它）。 */
    fun tick() {
        val s = current
        if (s.startedAt <= 0L) return
        if (s.phase != AgentHudText.Phase.RUNNING && s.phase != AgentHudText.Phase.WAITING) return
        push(s.copy(elapsedMs = System.currentTimeMillis() - s.startedAt))
    }

    /** 模型这一步的思考（它自己写的计划）；空串就当没有。 */
    fun think(ctx: Context, text: String) {
        if (text.isBlank()) return
        push(current.copy(thought = text.trim()))
    }

    /** 正准备调某个工具。 */
    fun tool(ctx: Context, round: Int, progressText: String) {
        push(
            current.copy(
                phase = AgentHudText.Phase.RUNNING,
                round = round.coerceAtLeast(1),
                action = progressText,
                lines = remember(progressText),
                // 继续跑了就不再是「等你确认」
                needsUser = false
            )
        )
    }

    /** 工具回来了（成功/失败都是一条）。 */
    fun result(ctx: Context, text: String, ok: Boolean) {
        val one = (if (ok) "" else "失败：") + text.trim().replace(Regex("\\s+"), " ")
        push(current.copy(lines = remember(one)))
    }

    /** 卡在「等用户点允许」。 */
    fun waitConfirm(ctx: Context, progressText: String, conv: String = "") {
        push(
            current.copy(
                phase = AgentHudText.Phase.WAITING,
                action = progressText,
                needsUser = true,
                conv = conv
            )
        )
    }

    /** 收工：成功给结论摘要，失败给原因。 */
    fun done(ctx: Context, note: String, ok: Boolean) {
        val spent = if (current.startedAt > 0L) System.currentTimeMillis() - current.startedAt else 0L
        push(
            current.copy(
                phase = if (ok) AgentHudText.Phase.DONE else AgentHudText.Phase.FAILED,
                action = "",
                note = note.trim(),
                elapsedMs = if (spent > current.elapsedMs) spent else current.elapsedMs
            )
        )
    }

    /** 用户自己关掉浮窗：状态留在原地（下次开还会看到最后一步）。 */
    fun hide(ctx: Context) {
        AgentHudService.stop(ctx)
    }

    /** 只留最后 6 条，且同一条不重复记（模型偶尔会连调两次一模一样的）。 */
    private fun remember(one: String): List<String> {
        val t = one.trim()
        if (t.isEmpty()) return current.lines
        if (current.lines.lastOrNull() == t) return current.lines
        return (current.lines + t).takeLast(6)
    }
}
