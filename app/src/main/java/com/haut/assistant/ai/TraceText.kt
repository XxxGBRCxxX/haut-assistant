package com.haut.assistant.ai

/**
 * **思考/对话的文案**（2026-12-01 用户要求：照 DSH 那种样式）。
 *
 * 用户给的参考长相是这样：
 * ```
 * ✻ 正在分析请求
 *   ↳ 深度求索中，用时 1 分 27 秒…
 * ✻ 已完成分析
 *   ▶ 本轮费用
 * ✻ 工具调用 · ops_bash · 看 Shell 里球的渲染条件
 *   ⤷ 读取任务输出 · bash-0d1e… · 已完成
 * ```
 *
 * 这里只做**纯字符串**：状态标题、每一步的一行、用时、花费摘要。
 * 零 android 依赖，单测能钉住（时钟也要能注入，否则时间相关断言会飘）。
 */
object TraceText {

    /** 运行时的主状态（页面上那行 `✻ …`）。 */
    fun runningTitle(current: String = ""): String =
        if (current.isBlank()) "✻ 正在分析请求" else "✻ 正在调用工具"

    /** 运行时子行：`↳ 深度求索中，用时 1 分 27 秒…` */
    fun runningSub(current: String, elapsedMs: Long): String {
        val head = if (current.isBlank()) "深度求索中" else current
        return "↳ " + head + "，用时 " + duration(elapsedMs) + "…"
    }

    /** 收尾后的标题：`✻ 已完成分析` */
    const val DONE_TITLE = "✻ 已完成分析"

    /** 折叠按钮：`▶ 本轮花费` / `▼ 本轮花费` */
    fun costToggle(open: Boolean): String = (if (open) "▼ " else "▶ ") + "本轮花费"

    /**
     * 花费摘要（我们拿不到 token 计费，就报**实际花了多少时间、调了多少次工具**）。
     * 这一点必须说清楚，不能假装是钱。
     */
    /** 真正算"步"的类型（NODE 只是进度，不算步）。 */
    fun countsAsStep(kind: AgentTrace.Kind): Boolean = kind != AgentTrace.Kind.NODE

    fun costSummary(steps: Int, tools: Int, elapsedMs: Long): String {
        val sb = StringBuilder()
        sb.append("共 ").append(steps).append(" 步")
        if (tools > 0) sb.append("，调了 ").append(tools).append(" 次工具")
        if (elapsedMs > 0) sb.append("，用时 ").append(duration(elapsedMs))
        sb.append("。学校这套接口不返回 token 用量，这里只能报这些。")
        return sb.toString()
    }

    /**
     * 一步的显示：`✻ 工具调用 · ops_bash · 看 Shell 里球的渲染条件`
     *
     * | kind | 前缀 | 举例 |
     * |---|---|---|
     * | THINK | `✻ 思考` | `✻ 思考 · 先看看会话列表那条为什么删不掉` |
     * | TOOL | `✻ 工具调用` | `✻ 工具调用 · file.list · 列工作区` |
     * | RESULT | `⤷ 结果` | `⤷ 结果 · 已完成` |
     * | ANSWER | `✻ 回答` | `✻ 回答 · 明天第一节是…` |
     * | ERROR | `✗ 失败` | `✗ 失败 · 网关拦了这次请求` |
     */
    fun stepLine(step: AgentTrace.Step): String {
        val body = AgentTrace.cleanText(step.text)
        val tool = AgentTrace.toolOf(step)
        return when (step.kind) {
            AgentTrace.Kind.THINK -> "✻ 思考 · " + body
            AgentTrace.Kind.TOOL ->
                if (tool.isBlank()) "✻ 工具调用 · " + body
                else {
                    val rest = body.removePrefix(tool).trim().trimStart('·', ' ', '：', ':')
                    "✻ 工具调用 · " + tool + (if (rest.isBlank()) "" else " · " + rest)
                }
            AgentTrace.Kind.RESULT -> "⤷ 结果 · " + body
            AgentTrace.Kind.ANSWER -> "✻ 回答 · " + body
            AgentTrace.Kind.ERROR -> "✗ 失败 · " + body
            AgentTrace.Kind.NODE -> "◦ " + body
        }
    }

    /**
     * **「动过文件」的工具名**（2026-12-03）：`file.*` / `doc.*` / `zip.*` 都算。
     *
     * 只用来在过程标题里数个数（读和写不细分 —— 标题写「文件 3」比「读了 2 个、写了 1 个」
     * 更短），真正的动作看下面逐行的 `✻ 工具调用 · file.write · …`。
     */
    fun isFileTool(tool: String): Boolean =
        tool.startsWith("file.") || tool.startsWith("doc.") || tool.startsWith("zip.")

    /**
     * 过程标题（2026-12-03 用户要求「显示调用工具/思考/修改文件等过程」）：
     * `过程 · 思考 3 · 工具 2 · 文件 1`。哪一类是 0 就不写那一节。
     *
     * 输入是已经过滤好「算不算一步」的列表（`NODE` 是进度条，调用方要先滤掉）。
     */
    fun digest(steps: List<AgentTrace.Step>): String {
        var think = 0
        var tool = 0
        var file = 0
        for (s in steps) {
            when (s.kind) {
                AgentTrace.Kind.THINK -> think++
                AgentTrace.Kind.TOOL -> {
                    tool++
                    if (isFileTool(AgentTrace.toolOf(s))) file++
                }
                else -> Unit
            }
        }
        val sb = StringBuilder("过程")
        if (think > 0) sb.append(" · 思考 ").append(think)
        if (tool > 0) sb.append(" · 工具 ").append(tool)
        if (file > 0) sb.append(" · 文件 ").append(file)
        return sb.toString()
    }

    /**
     * **点开之后展开的详情行**（2026-12-04 用户要求，照图 2 那种能点开的样子）。
     *
     * 三种来源，按顺序取，取到就用：
     * ① `step.detail`（新版本落盘的那份：思考原文 / 入参 / 工具返回正文）；
     * ② 没有 detail 时，工具步骤至少把工具名单独一行、结果步骤把摘要补全到 200 字；
     * ③ 都没有就回空表 —— **界面据此决定这一行能不能点**（点了没东西的按钮最气人）。
     *
     * 行数上限 [MAX_DETAIL_LINES]，每行上限 [MAX_DETAIL_CHARS]：一次 `file.read`
     * 的返回可能有几千字，全铺开要把整个会话顶飞；想看全文有「复制」按钮。
     */
    fun detailLines(step: AgentTrace.Step, maxLines: Int = MAX_DETAIL_LINES): List<String> {
        val raw = step.detail.trim()
        if (raw.isEmpty()) {
            val tool = AgentTrace.toolOf(step)
            return when {
                tool.isNotBlank() -> listOf("工具：" + tool)
                else -> emptyList()
            }
        }
        val out = ArrayList<String>()
        for (line in raw.split("\n")) {
            val t = line.trimEnd()
            if (t.isBlank()) continue
            out.add(if (t.length <= MAX_DETAIL_CHARS) t else t.take(MAX_DETAIL_CHARS) + "…")
            if (out.size >= maxLines) {
                out.add("…后面还有（点「复制」看全文）")
                break
            }
        }
        return out
    }

    /** 这一行点开有没有东西可看。 */
    fun expandable(step: AgentTrace.Step): Boolean = detailLines(step).isNotEmpty()

    /** 详情最多铺几行（超出的那句用「…后面还有」收尾）。 */
    const val MAX_DETAIL_LINES = 24

    /** 详情每行最多几个字（工具返回是整段正文，一行上千字读不了）。 */
    const val MAX_DETAIL_CHARS = 300

    /** 给「工具输出」那一行用的短摘要（太长就截断，别把一行撑满）。 */
    fun short(text: String, max: Int = 40): String {
        val t = AgentTrace.cleanText(text)
        return if (t.length <= max) t else t.take(max) + "…"
    }

    /**
     * 时长：`27 秒` / `1 分 27 秒` / `2 分 05 秒` / `1 小时 03 分`。
     *
     * 与 `AgentHudText.secondsText` 口径一致，但这里独立实现（那边是浮层用的，别互相绑死）。
     */
    fun duration(ms: Long): String {
        if (ms <= 0) return "0 秒"
        val totalSec = (ms + 500) / 1000      // 四舍五入到秒
        return when {
            totalSec < 60 -> totalSec.toString() + " 秒"
            totalSec < 3600 -> {
                val m = totalSec / 60
                val s = totalSec % 60
                m.toString() + " 分 " + (if (s < 10) "0" else "") + s + " 秒"
            }
            else -> {
                val h = totalSec / 3600
                val m = (totalSec % 3600) / 60
                h.toString() + " 小时 " + (if (m < 10) "0" else "") + m + " 分"
            }
        }
    }
}
