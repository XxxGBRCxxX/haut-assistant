package com.haut.assistant.ai

/**
 * **子代理**（2026-12-02 用户要求「允许工大 AI 调用子代理（可设置），并允许限制数量（默认 8）」）。
 *
 * ## 这里的「子代理」是什么
 * 不是另开一个进程，也不是再点一遍屏幕：它是**同一个模型的多条并行提问**。
 * 主模型把一件大活拆成几个互不依赖的小问题（「分别查这五门课的重点」），
 * 本机把这些小问题**并发**发给同一个上游，拿到各自的回答后拼给主模型。
 *
 * 好处：一件事不用等 5 个来回；坏处：每一条都要算钱/算额度，所以：
 * - **默认上限 8**，可设置（[clampLimit]），关掉就完全不出现这个工具；
 * - 子代理**不许再调工具**（提示词里明写），避免「子代理又开子代理」的递归爆炸；
 * - 一个子问题失败不影响别人，失败的那条**原样说失败**，不拿空串凑数。
 *
 * 纯逻辑：并发与网络在 `ExtraTools3`。
 */
object SubAgentPlan {

    /** 默认上限。 */
    const val DEFAULT_LIMIT = 8

    /** 硬上限（设置里填多大都不超过它）。 */
    const val HARD_LIMIT = 8

    /** 单个子问题的字数上限。 */
    const val MAX_TASK_CHARS = 600

    /** 一轮里所有子问题加起来的字数上限（防把额度一次烧光）。 */
    const val MAX_TOTAL_CHARS = 4000

    /** 设置里填的值 → 真实上限。0 或负数 = 关掉。 */
    fun clampLimit(v: Int): Int = when {
        v <= 0 -> 0
        v > HARD_LIMIT -> HARD_LIMIT
        else -> v
    }

    /** 设置项：开着才有，关了回 0。 */
    fun limitOf(on: Boolean, pref: Int): Int = if (!on) 0 else clampLimit(if (pref <= 0) DEFAULT_LIMIT else pref)

    /** 拆分的子问题要校验；没问题回 null。 */
    fun validate(tasks: List<String>, limit: Int): String? {
        val clean = tasks.map { it.trim() }.filter { it.isNotEmpty() }
        if (limit <= 0) return "子代理在设置里是关着的（打开以后才用得上）。"
        if (clean.isEmpty()) return "要给我几个子问题（tasks 数组），每个一句。"
        if (clean.size > limit) return "这次给了 " + clean.size + " 个子问题，上限是 " + limit + " 个。"
        val tooLong = clean.firstOrNull { it.length > MAX_TASK_CHARS }
        if (tooLong != null) return "有一个子问题太长了（" + tooLong.length + " 字，上限 " + MAX_TASK_CHARS + " 字）。"
        if (clean.sumOf { it.length } > MAX_TOTAL_CHARS) return "子问题加起来太长（上限 " + MAX_TOTAL_CHARS + " 字）。"
        return null
    }

    /** 清洗成真正的子任务列表（去空、去重、截断到上限）。 */
    fun clean(tasks: List<String>, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        for (t in tasks) {
            val s = t.trim()
            if (s.isEmpty()) continue
            out.add(if (s.length <= MAX_TASK_CHARS) s else s.take(MAX_TASK_CHARS))
            if (out.size >= clampLimit(limit)) break
        }
        return out.toList()
    }

    /** 一个子问题最多几轮工具（每轮只做一个只读工具）。 */
    const val MAX_ROUNDS = 3

    /**
     * **子代理不许碰的工具**（2026-12-02 用户要求：子代理可以调用「不会出现抢操作」的工具）。
     *
     * 判据是「会不会跟主代理/用户抢同一块东西」，不是「是不是写操作」：
     * - `phone.*`：会动屏幕，主代理正在「看一步走一步」，两个一起点就是抢操作；
     * - `app.open` / `flow.run`：一个跳页面、一个改流程的「上次跑过」，都会动界面或状态；
     * - `cookie.get`：取凭据，子代理没必要看到；
     * - `device.clipboard`：读剪贴板，隐私边界；
     * - `file.zipopen` / `media.probe`：都会往缓存目录写同名文件，两个子代理同时跑会互相删；
     * - `ask.user` / `agent.spawn`：一个要弹卡等人、一个会递归开子代理。
     *
     * 其余**只读**工具（查课表成绩、读文件、搜文档、抓网页文字…）都放开。
     */
    private val BANNED = setOf(
        "ask.user", "agent.spawn", "cookie.get", "device.clipboard",
        "file.zipopen", "media.probe", "flow.run", "app.open", "sys.file"
    )

    /** 这个工具名允不允许子代理用（纯判定；`phone.` 前缀一律不行）。 */
    fun toolAllowed(name: String, write: Boolean = false): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        if (n.startsWith("phone.")) return false
        if (n in BANNED) return false
        // 写权限（2026-12-02 C5）：只有显式 write=true 时才放出这四个改文件的工具；
        // 仍然禁 phone.* / app.open / flow.run —— 子代理没人看着，不能抢屏幕。
        if (n in WRITE_ALLOW) return write
        return true
    }

    /** 子代理允许写的工具（只限工作区文件）。 */
    val WRITE_ALLOW = setOf("file.write", "file.writeEnc", "file.patch", "file.multi")

    /** 从主代理的工具表里挑出子代理能用的（只读 + 不抢操作）。 */
    fun toolNames(all: List<AgentSpec.Tool>, write: Boolean = false): List<String> =
        all.filter {
            (it.effect == AgentSpec.Effect.READ || (write && it.name in WRITE_ALLOW)) &&
                toolAllowed(it.name, write)
        }.map { it.name }

    /**
     * 参数级挡板：同样是只读工具，某些参数会「动手」。
     *
     * 目前只有一条：`web.browse` 带 `open=true` 会拉起浏览器 —— 那是抢操作。
     *
     * @return null = 可以执行；否则是给子代理看的一句原因
     */
    fun argsAllowed(tool: String, argsJson: String): String? {
        if (tool == "web.browse") {
            val open = runCatching {
                org.json.JSONObject(argsJson).optBoolean("open", false)
            }.getOrDefault(false)
            if (open) return "子代理只读：web.browse 不许 open=true（那会拉起浏览器抢你的屏幕），改成只抓文字。"
        }
        return null
    }

    /**
     * 交给子代理的提示词。
     *
     * **明确禁止再开子代理、禁止点屏幕**：子代理没人看着，它一动屏幕就跟主代理抢。
     * 允许它调只读工具，是为了「查课表/读文件/搜文档」这类问题不用主代理代跑一遍。
     *
     * @param tools 允许调用的工具名（空 = 纯问答，一个字都不提工具）
     */
    fun promptOf(
        task: String,
        context: String = "",
        index: Int = 1,
        total: Int = 1,
        tools: List<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.append("你是「河南HAUT」的一个子任务执行者")
        if (total > 1) sb.append("（这是 ").append(index).append("/").append(total).append(" 个子任务）")
        sb.append("。\n")
        sb.append("只回答下面这一个问题，不要反问、不要给后续建议、不要提「子任务」这件事。\n")
        sb.append("答不上来就直说答不上来，别编。\n")
        if (tools.isNotEmpty()) {
            sb.append("\n你可以调用下面这些**只读**工具（一次只调一个，最多 ").append(MAX_ROUNDS).append(" 轮）：\n")
            for (t in tools) sb.append("- ").append(t).append("\n")
            sb.append(
                "写法（单独一段围栏）：\n```tool\n{\"tool\":\"app.timetable\",\"args\":{}}\n```\n" +
                    "调用后你会拿到结果，再据此回答；**不要编造工具没返回的数据**。\n" +
                    "**不许**点屏幕、不许改/删文件、不许开子代理、不许拉起浏览器 —— 那些会跟主代理抢操作。\n"
            )
        }
        if (context.isNotBlank()) {
            sb.append("\n[共用背景]\n").append(context.take(1200)).append("\n")
        }
        sb.append("\n[要回答的问题]\n").append(task.trim())
        return sb.toString()
    }

    /** 一条子结果。 */
    data class Child(
        val index: Int,
        val task: String,
        val answer: String,
        val ok: Boolean,
        /** 这个子代理实际调过哪些工具（给人看「它到底查了什么」）。 */
        val tools: List<String> = emptyList(),
        /** 走了几轮（1 = 没调工具，直接回答）。 */
        val rounds: Int = 1
    )

    /**
     * 拼给主模型看的结果。
     *
     * 失败的那条写成「没答上来」并带原因，**不静默丢掉** —— 主模型要据此决定要不要自己补。
     */
    fun merge(children: List<Child>): String {
        if (children.isEmpty()) return "子代理一个都没跑起来。"
        val okCount = children.count { it.ok }
        val sb = StringBuilder("子代理跑完 ").append(children.size).append(" 个，成功 ").append(okCount).append(" 个：\n")
        for (c in children.sortedBy { it.index }) {
            sb.append("\n【").append(c.index).append("】").append(c.task.trim().take(60))
            if (c.tools.isNotEmpty()) sb.append("（查过：").append(c.tools.distinct().joinToString("、")).append("）")
            sb.append("\n")
            sb.append(if (c.ok) c.answer.trim() else "没答上来：" + c.answer.trim())
            sb.append("\n")
        }
        return sb.toString().trim()
    }
}
