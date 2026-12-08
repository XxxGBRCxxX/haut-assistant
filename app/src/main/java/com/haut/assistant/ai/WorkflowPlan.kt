package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **工作流编排**（2026-12-02，C1/C6/C7）。
 *
 * 一次给模型一串步骤：`[{id,tool,args,after:[…]}]`，按依赖排序后**依次**执行；
 * 每步失败按 [RetryPlan] 重试，重试完仍失败就停在那步、把已完成的结果一起报出来。
 *
 * 为什么不是「并行扇出」：本 app 的写操作与屏幕操作都必须串行（点屏幕不能并发），
 * 真正安全的并行只有「只读工具」，而它们的收益远小于读文件/网络本身的耗时；
 * 所以这一版**只做有依赖的串行**，把「并行」留给子代理（`agent.spawn`）。
 *
 * 纯逻辑（解析 / 拓扑排序 / 环检测 / 结果汇总），执行在 `WorkflowRunner`。
 */
object WorkflowPlan {

    data class Step(
        val id: String,
        val tool: String,
        val args: String,
        val after: List<String> = emptyList()
    )

    data class Parsed(val steps: List<Step>, val error: String = "") {
        val ok: Boolean get() = error.isEmpty() && steps.isNotEmpty()
    }

    const val MAX_STEPS = 20

    /** 解析 `{steps:[…]}` 或直接一个数组。 */
    fun parse(raw: String): Parsed {
        val arr = runCatching {
            val t = raw.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("steps")
        }.getOrNull() ?: return Parsed(emptyList(), "步骤要是 JSON：{\"steps\":[…]} 或 […]")

        val steps = ArrayList<Step>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tool = o.optString("tool").trim()
            if (tool.isEmpty()) return Parsed(emptyList(), "第 " + (i + 1) + " 步没写 tool")
            val id = o.optString("id").ifBlank { "s" + (i + 1) }.trim()
            val after = ArrayList<String>()
            o.optJSONArray("after")?.let { a -> for (j in 0 until a.length()) a.optString(j).takeIf { it.isNotBlank() }?.let { after.add(it) } }
            val args = when {
                o.has("args") -> o.opt("args").toString()
                else -> "{}"
            }
            steps.add(Step(id, tool, args, after))
            if (steps.size > MAX_STEPS) return Parsed(emptyList(), "一次最多 " + MAX_STEPS + " 步")
        }
        if (steps.isEmpty()) return Parsed(emptyList(), "没有步骤")
        // id 不能重
        if (steps.map { it.id }.distinct().size != steps.size) return Parsed(emptyList(), "步骤 id 有重复")
        val ids = steps.map { it.id }.toSet()
        for (s in steps) for (a in s.after) if (a !in ids) return Parsed(emptyList(), "「" + s.id + "」依赖的「" + a + "」不存在")
        val order = topo(steps) ?: return Parsed(emptyList(), "步骤之间绕成环了（after 互相依赖）")
        return Parsed(order)
    }

    /** 拓扑排序（稳定：同层按原始顺序）；有环回 null。 */
    fun topo(steps: List<Step>): List<Step>? {
        val byId = steps.associateBy { it.id }
        val done = HashSet<String>()
        val out = ArrayList<Step>()
        var guard = 0
        while (out.size < steps.size && guard++ < steps.size * steps.size + 1) {
            var moved = false
            for (s in steps) {
                if (s.id in done) continue
                if (s.after.all { it in done }) {
                    out.add(s)
                    done.add(s.id)
                    moved = true
                }
            }
            if (!moved) break
        }
        return if (out.size == steps.size) out else null
    }

    /** 一句话：`3 步：file.read → file.patch → file.write`。 */
    fun summary(p: Parsed): String = p.steps.size.toString() + " 步：" + p.steps.joinToString(" → ") { it.tool }

    /** 某一步的结果行：`✅ file.read → 读到 120 字`。 */
    fun resultLine(step: Step, ok: Boolean, text: String): String =
        (if (ok) "✅ " else "❌ ") + step.id + " · " + step.tool + " → " + text.replace("\n", " ").take(100)
}

/**
 * **重试策略**（C7）：网络/限流/超时分开处理；纯计算，调用方自己 sleep。
 */
object RetryPlan {

    /** 网络抖一下：3 次，200/600/1400ms。 */
    fun delayMs(attempt: Int): Long {
        val base = 200L
        val d = base * (1L shl (attempt.coerceIn(0, 5)))
        return d.coerceAtMost(4000L)
    }

    fun attempts(): Int = 3

    /** 这个失败值不值得重试（超时/连接/5xx 值得，4xx 与参数错不值得）。 */
    fun worthRetry(message: String, code: Int = 0): Boolean {
        if (code in 500..599) return true
        if (code in 400..499 && code != 408 && code != 429) return false
        val m = message.lowercase()
        return listOf("timeout", "超时", "connect", "连接", "eof", "reset", "temporar", "限流", "too many")
            .any { m.contains(it) }
    }
}
