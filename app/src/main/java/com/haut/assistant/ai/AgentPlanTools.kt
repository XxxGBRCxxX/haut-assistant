package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * **目标 / 待办 / 技能 / 工作流 / 后台作业**的工具入口（2026-12-02，C1–C8）。
 *
 * 原则和前面几批一致：
 * - 目标与待办**落在偏好里**，跨会话/跨天还在；
 * - 技能只是「带参数的提示词 + 建议工具」，不假装能动态加载代码；
 * - 工作流**串行**执行（屏幕与写操作不能并发），每步失败按 RetryPlan 重试；
 * - 后台作业只允许**只读工具**与下载，写操作必须前台确认（避免无人看着就改了文件）。
 */
object AgentPlanTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = when (tool) {
        "goal.set" -> goalSet(ctx, args)
        "goal.status" -> goalStatus(ctx)
        "goal.step" -> goalStep(ctx, args)
        "goal.clear" -> goalClear(ctx)
        "todo.add" -> todoAdd(ctx, args)
        "todo.list" -> todoList(ctx)
        "todo.done" -> todoDone(ctx, args)
        "todo.clear" -> todoClear(ctx)
        "skill.save" -> skillSave(ctx, args)
        "skill.list" -> skillList(ctx)
        "skill.show" -> skillShow(ctx, args)
        "skill.run" -> skillRun(ctx, args)
        "skill.delete" -> skillDelete(ctx, args)
        "workflow.run" -> workflowRun(ctx, args)
        "job.start" -> jobStart(ctx, args)
        "job.list" -> jobList()
        "job.output" -> jobOutput(args)
        "job.kill" -> jobKill(args)
        "ai.health" -> aiHealth()
        "cal.add" -> calAdd(ctx, args)
        "prompt.save" -> presetSave(ctx, args)
        "prompt.list" -> presetList(ctx)
        "prompt.use" -> presetUse(ctx, args)
        else -> null
    }

    // ────────────────────────── 目标 ──────────────────────────

    private fun goalSet(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "目标要一句话，给 text")
        val steps = ArrayList<String>()
        args.optJSONArray("steps")?.let { a ->
            for (i in 0 until a.length()) a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { steps.add(it) }
        }
        val g = PlanStore.Goal(text.take(200), steps.take(12), emptySet(), System.currentTimeMillis())
        Prefs.setGoalText(ctx, PlanStore.encodeGoal(g))
        return AgentTools.Result(
            true,
            "记下了：" + PlanStore.goalLine(g) +
                "\n以后每轮我都会看到它；完成一步就说 goal.step{index}（从 1 开始）。"
        )
    }

    private fun currentGoal(ctx: Context): PlanStore.Goal? = PlanStore.decodeGoal(Prefs.goalText(ctx))

    private fun goalStatus(ctx: Context): AgentTools.Result {
        val g = currentGoal(ctx) ?: return AgentTools.Result(true, "现在没有目标。要定就用 goal.set{text,steps}。")
        val sb = StringBuilder(PlanStore.goalLine(g)).append("\n")
        for ((i, s) in g.steps.withIndex()) {
            sb.append(if (i in g.done) "✅ " else "⬜ ").append(i + 1).append(". ").append(s).append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    private fun goalStep(ctx: Context, args: JSONObject): AgentTools.Result {
        val g = currentGoal(ctx) ?: return AgentTools.Result(false, "现在没有目标")
        if (g.steps.isEmpty()) return AgentTools.Result(false, "这个目标没有拆步骤，直接 goal.clear 或重新 goal.set")
        val idx = args.optInt("index", 0) - 1
        if (idx !in g.steps.indices) {
            return AgentTools.Result(false, "步骤号要在 1.." + g.steps.size + " 之间")
        }
        val done = args.optBoolean("done", true)
        val next = if (done) g.done + idx else g.done - idx
        val g2 = g.copy(done = next)
        Prefs.setGoalText(ctx, PlanStore.encodeGoal(g2))
        return AgentTools.Result(true, PlanStore.goalLine(g2))
    }

    private fun goalClear(ctx: Context): AgentTools.Result {
        Prefs.setGoalText(ctx, "")
        return AgentTools.Result(true, "目标已清空。")
    }

    // ────────────────────────── 待办 ──────────────────────────

    private fun todoAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "待办要一句话，给 text")
        val list = PlanStore.decodeTodos(Prefs.todos(ctx)).toMutableList()
        val t = PlanStore.Todo(PlanStore.nextTodoId(list), text.take(160))
        list.add(t)
        Prefs.setTodos(ctx, PlanStore.encodeTodos(list.takeLast(50)))
        return AgentTools.Result(true, "加了一条：" + PlanStore.todoLine(t) + "（现在 " + list.size + " 条）")
    }

    private fun todoList(ctx: Context): AgentTools.Result {
        val list = PlanStore.decodeTodos(Prefs.todos(ctx))
        if (list.isEmpty()) return AgentTools.Result(true, "待办是空的。")
        val left = list.count { !it.done }
        return AgentTools.Result(
            true,
            "待办 " + list.size + " 条（没做完 " + left + "）：\n" + list.joinToString("\n") { "· " + PlanStore.todoLine(it) }
        )
    }

    private fun todoDone(ctx: Context, args: JSONObject): AgentTools.Result {
        val id = args.optInt("id", 0)
        if (id <= 0) return AgentTools.Result(false, "要给 id（todo.list 里括号中的数字）")
        val list = PlanStore.decodeTodos(Prefs.todos(ctx))
        val hit = list.firstOrNull { it.id == id } ?: return AgentTools.Result(false, "没有 #" + id + " 这条待办")
        val next = list.map { if (it.id == id) it.copy(done = true) else it }
        Prefs.setTodos(ctx, PlanStore.encodeTodos(next))
        return AgentTools.Result(true, "做完了：" + hit.text)
    }

    private fun todoClear(ctx: Context): AgentTools.Result {
        val list = PlanStore.decodeTodos(Prefs.todos(ctx))
        val next = list.filter { !it.done }
        Prefs.setTodos(ctx, PlanStore.encodeTodos(next))
        return AgentTools.Result(true, "已清掉 " + (list.size - next.size) + " 条做完的，剩 " + next.size + " 条。")
    }

    // ────────────────────────── 技能 ──────────────────────────

    private fun skillSave(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        val template = args.optString("template").trim()
        if (name.isEmpty() || template.isEmpty()) return AgentTools.Result(false, "要给 name 与 template")
        val tools = ArrayList<String>()
        args.optJSONArray("tools")?.let { a ->
            for (i in 0 until a.length()) a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { tools.add(it) }
        }
        val s = SkillPlan.Skill(name.take(40), args.optString("desc").trim(), template, tools)
        val list = SkillPlan.upsert(SkillPlan.decode(Prefs.skills(ctx)), s)
        Prefs.setSkills(ctx, SkillPlan.encode(list))
        return AgentTools.Result(true, "技能已存：" + SkillPlan.line(s) + "（现在 " + list.size + " 个）")
    }

    private fun skillList(ctx: Context): AgentTools.Result {
        val list = SkillPlan.decode(Prefs.skills(ctx))
        if (list.isEmpty()) return AgentTools.Result(true, "技能库是空的。教我一个：skill.save{name,desc,template,tools}")
        return AgentTools.Result(true, "技能 " + list.size + " 个：\n" + list.joinToString("\n") { "· " + SkillPlan.line(it) })
    }

    private fun skillShow(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        val s = SkillPlan.find(SkillPlan.decode(Prefs.skills(ctx)), name)
            ?: return AgentTools.Result(false, "没有这个技能：" + name)
        return AgentTools.Result(
            true,
            s.name + "\n" + s.desc + "\n\n模板：\n" + s.template +
                (if (s.tools.isEmpty()) "" else "\n\n建议工具：" + s.tools.joinToString("、"))
        )
    }

    private fun skillRun(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        val s = SkillPlan.find(SkillPlan.decode(Prefs.skills(ctx)), name)
            ?: return AgentTools.Result(false, "没有这个技能：" + name)
        val map = HashMap<String, String>()
        args.optJSONObject("args")?.let { o -> for (k in o.keys()) map[k] = o.optString(k) }
        val text = SkillPlan.render(s, map)
        // 没填上的占位符长这样：`{{参数名}}`。两个花括号都要转义 ——
        // Android 的 java.util.regex 底下是 ICU，只转义开头的 `\\{` 会抛
        // PatternSyntaxException（2026-12-03 第三次踩到，IcuRegexGuardTest 钉住）。
        val missing = Regex("\\{\\{[^}]+\\}\\}").findAll(text).map { it.value }.toList()
        return AgentTools.Result(
            true,
            "按技能「" + s.name + "」执行：\n" + text +
                (if (missing.isEmpty()) "" else "\n（还缺参数：" + missing.joinToString("、") + " —— 先问用户）") +
                (if (s.tools.isEmpty()) "" else "\n（建议按顺序用：" + s.tools.joinToString(" → ") + "）")
        )
    }

    private fun skillDelete(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        val list = SkillPlan.decode(Prefs.skills(ctx))
        val next = list.filterNot { it.name.equals(name, true) }
        if (next.size == list.size) return AgentTools.Result(false, "没有这个技能：" + name)
        Prefs.setSkills(ctx, SkillPlan.encode(next))
        return AgentTools.Result(true, "删掉了「" + name + "」，剩 " + next.size + " 个。")
    }

    // ────────────────────────── 工作流 ──────────────────────────

    private suspend fun workflowRun(ctx: Context, args: JSONObject): AgentTools.Result {
        val raw = if (args.has("steps")) args.opt("steps").toString() else args.optString("json")
        val parsed = WorkflowPlan.parse(raw)
        if (!parsed.ok) return AgentTools.Result(false, "工作流没解析成：" + parsed.error)
        // 只做只读的是「预览」，写操作要用户确认后再跑
        if (args.optBoolean("dryRun", false)) {
            return AgentTools.Result(
                true,
                "预览（没执行）：" + WorkflowPlan.summary(parsed) + "\n" +
                    parsed.steps.joinToString("\n") { "· " + it.id + "  " + it.tool + "  " + it.args.take(80) }
            )
        }
        val out = StringBuilder("工作流 " + parsed.steps.size + " 步：\n")
        var failed = false
        for (step in parsed.steps) {
            if (failed) {
                out.append("⏭ ").append(step.id).append(" 跳过（前面失败了）\n")
                continue
            }
            var res: AgentTools.Result? = null
            var attempt = 0
            while (attempt < RetryPlan.attempts()) {
                res = runCatching { AgentTools.run(ctx, step.tool, step.args) }
                    .getOrElse { AgentTools.Result(false, "调用出错：" + (it.message ?: it.javaClass.simpleName)) }
                val r = res
                if (r.ok) break
                val code = Regex("HTTP\\s*(\\d{3})").find(r.text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                if (attempt >= RetryPlan.attempts() - 1 || !RetryPlan.worthRetry(r.text, code)) break
                Thread.sleep(RetryPlan.delayMs(attempt))
                attempt++
            }
            val r = res
            out.append(WorkflowPlan.resultLine(step, r?.ok == true, r?.text.orEmpty())).append("\n")
            if (r == null || !r.ok) failed = true
        }
        return AgentTools.Result(!failed, out.toString().trim())
    }

    /**
     * `cal.add`（2026-12-02 D9）：打开系统日历并**预填**事件，由用户点保存。
     *
     * 走 `ACTION_INSERT` 而不是直接写 CalendarProvider：不需要 `WRITE_CALENDAR` 权限，
     * 也不会在用户没看见的情况下往他的日历里塞东西 —— 这比"能写"更重要。
     */
    private fun calAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val title = args.optString("title").trim()
        if (title.isEmpty()) return AgentTools.Result(false, "要给 title")
        val begin = parseTime(args.optString("begin").ifBlank { args.optString("start") })
            ?: return AgentTools.Result(false, "要给 begin（毫秒时间戳，或 2026-12-03 08:00）")
        val end = parseTime(args.optString("end"))
            ?: (begin + 3600_000L)
        val intent = android.content.Intent(android.content.Intent.ACTION_INSERT)
            .setData(android.provider.CalendarContract.Events.CONTENT_URI)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
            .putExtra(android.provider.CalendarContract.Events.TITLE, title)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val loc = args.optString("location").trim()
        if (loc.isNotEmpty()) intent.putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, loc)
        val desc = args.optString("desc").trim()
        if (desc.isNotEmpty()) intent.putExtra(android.provider.CalendarContract.Events.DESCRIPTION, desc)
        return runCatching {
            ctx.startActivity(intent)
            AgentTools.Result(true, "已打开系统日历并填好「" + title + "」，你点保存才会真的加进去。")
        }.getOrElse {
            AgentTools.Result(false, "打不开日历应用：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    /** 解析时间：纯数字当毫秒；否则试几种常见格式（本地时区）。 */
    private fun parseTime(raw: String): Long? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { return if (it > 100_000_000_000L) it else it * 1000 }
        val patterns = listOf("yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy/MM/dd HH:mm", "MM-dd HH:mm")
        for (p in patterns) {
            runCatching {
                val f = java.text.SimpleDateFormat(p, java.util.Locale.CHINA)
                f.isLenient = false
                val d = f.parse(s) ?: return@runCatching null
                // 只写了月日时补今年
                if (p == "MM-dd HH:mm") {
                    val cal = java.util.Calendar.getInstance()
                    val m = java.util.Calendar.getInstance().apply { time = d }
                    cal.set(java.util.Calendar.MONTH, m.get(java.util.Calendar.MONTH))
                    cal.set(java.util.Calendar.DAY_OF_MONTH, m.get(java.util.Calendar.DAY_OF_MONTH))
                    cal.set(java.util.Calendar.HOUR_OF_DAY, m.get(java.util.Calendar.HOUR_OF_DAY))
                    cal.set(java.util.Calendar.MINUTE, m.get(java.util.Calendar.MINUTE))
                    return cal.timeInMillis
                }
                return d.time
            }
        }
        return null
    }

    // ────────────────────────── 提示词预设（E7 轻量）──────────────────────────

    private fun presetSave(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        val text = args.optString("text").trim()
        if (name.isEmpty() || text.isEmpty()) return AgentTools.Result(false, "要给 name 与 text")
        val list = PromptPresetPlan.upsert(
            PromptPresetPlan.decode(Prefs.promptPresets(ctx)),
            PromptPresetPlan.Preset(name.take(30), text.take(1000))
        )
        Prefs.setPromptPresets(ctx, PromptPresetPlan.encode(list))
        return AgentTools.Result(true, "预设已存：" + PromptPresetPlan.line(list.last(), false))
    }

    private fun presetList(ctx: Context): AgentTools.Result {
        val list = PromptPresetPlan.decode(Prefs.promptPresets(ctx))
        if (list.isEmpty()) return AgentTools.Result(true, "还没有预设。prompt.save{name,text} 存一条。")
        val active = Prefs.activePreset(ctx)
        return AgentTools.Result(
            true,
            "预设 " + list.size + " 条：\n" + list.joinToString("\n") { "· " + PromptPresetPlan.line(it, it.name == active) }
        )
    }

    private fun presetUse(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        if (name.isEmpty()) {
            Prefs.setActivePreset(ctx, "")
            return AgentTools.Result(true, "已取消预设，回到默认规则。")
        }
        val p = PromptPresetPlan.find(PromptPresetPlan.decode(Prefs.promptPresets(ctx)), name)
            ?: return AgentTools.Result(false, "没有这个预设：" + name)
        Prefs.setActivePreset(ctx, p.name)
        return AgentTools.Result(true, "已启用预设「" + p.name + "」（下一轮生效）：\n" + p.text)
    }

    private suspend fun aiHealth(): AgentTools.Result {
        val r = Health.check(com.haut.assistant.ai.AiText.AI_HOST)
        return AgentTools.Result(r.ok, r.text)
    }

    // ────────────────────────── 后台作业 ──────────────────────────

    /** 后台作业只允许这些前缀（只读/下载），写操作必须前台确认。 */
    private val JOB_ALLOW = Regex("^(file\\.(list|read|find|grep|stat|hash|du|zipread|ziplist)|net\\.(read|fetch|download|news)|app\\.|device\\.info|project\\.check|media\\.(list|probe))")

    fun jobStart(ctx: Context, args: JSONObject): AgentTools.Result {
        val tool = args.optString("tool").trim()
        if (tool.isEmpty()) return AgentTools.Result(false, "要给 tool")
        if (!JOB_ALLOW.containsMatchIn(tool)) {
            return AgentTools.Result(
                false,
                "「" + tool + "」不能放后台（可能改文件/点屏幕）。后台只收只读与下载；" +
                    "写操作请在前台做，我会先问你。"
            )
        }
        val a = args.optJSONObject("args") ?: JSONObject()
        val id = Jobs.start(ctx, tool, a.toString())
        return AgentTools.Result(true, "已放到后台：" + id + "（" + tool + "）。用 job.output{id} 看结果，job.kill{id} 停掉。")
    }

    private fun jobList(): AgentTools.Result {
        val list = Jobs.list()
        if (list.isEmpty()) return AgentTools.Result(true, "没有后台作业。")
        return AgentTools.Result(true, "后台作业 " + list.size + " 个：\n" + list.joinToString("\n") { "· " + Jobs.line(it) })
    }

    private fun jobOutput(args: JSONObject): AgentTools.Result {
        val id = args.optString("id").trim()
        val j = Jobs.get(id) ?: return AgentTools.Result(false, "没有这个作业：" + id)
        return AgentTools.Result(true, Jobs.line(j) + "\n" + j.text.takeLast(2000))
    }

    private fun jobKill(args: JSONObject): AgentTools.Result {
        val id = args.optString("id").trim()
        return if (Jobs.kill(id)) AgentTools.Result(true, "已请求停止 " + id)
        else AgentTools.Result(false, "没有这个作业：" + id)
    }
}

/**
 * **进程内后台作业**（C8）：给 `job.*` 用。
 *
 * 只活在这个 app 进程里：进程被杀就没了（如实写在工具回话里）。
 * 最多同时 [MAX]，完成 10 分钟后从表里清掉。
 */
object Jobs {

    data class Job(
        val id: String,
        val tool: String,
        val startedAt: Long,
        @Volatile var status: String = "运行中",
        @Volatile var text: String = ""
    )

    const val MAX = 8

    private val seq = AtomicInteger(0)
    private val map = ConcurrentHashMap<String, Job>()
    private val handles = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(ctx: Context, tool: String, argsJson: String): String {
        prune()
        val id = "j" + seq.incrementAndGet()
        val job = Job(id, tool, System.currentTimeMillis())
        map[id] = job
        val handle = scope.launch {
            val res = withTimeoutOrNull(10 * 60 * 1000L) {
                runCatching { AgentTools.run(ctx, tool, argsJson) }
                    .getOrElse { AgentTools.Result(false, "出错：" + (it.message ?: it.javaClass.simpleName)) }
            }
            if (res == null) {
                job.status = "超时"
                job.text = "超过 10 分钟还没结束，已放弃。"
            } else {
                job.status = if (res.ok) "完成" else "失败"
                job.text = res.text
            }
        }
        handles[id] = handle
        scope.launch { handle.invokeOnCompletion { handles.remove(id) } }
        return id
    }

    fun get(id: String): Job? = map[id]

    fun list(): List<Job> = map.values.sortedByDescending { it.startedAt }

    fun kill(id: String): Boolean {
        val h = handles.remove(id) ?: return map.containsKey(id).also { if (it) map[id]?.status = "已停止" }
        h.cancel()
        map[id]?.status = "已停止"
        return true
    }

    fun line(j: Job): String =
        "#" + j.id + " " + j.tool + " · " + j.status + " · " +
            ((System.currentTimeMillis() - j.startedAt) / 1000) + " 秒"

    private fun prune() {
        val finished = map.values.filter { it.status != "运行中" }
        if (map.size < MAX) return
        for (j in finished.sortedBy { it.startedAt }.take(map.size - MAX + 1)) map.remove(j.id)
    }
}
