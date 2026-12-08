package com.haut.assistant.ai

/**
 * **目标（goal）与待办（todo）的账本**（2026-12-02，C3/C4）。
 *
 * 为什么要有：一句话任务靠「工具循环」能跑完，但「这周把实验报告写完」这种**跨天**的事，
 * 模型一关会话就忘了。这里把目标与待办落在偏好里，每轮把「当前目标 + 还差几步」塞进提示词，
 * 用户第二天打开还能接着干。
 *
 * 纯逻辑（编解码 + 进度文字），读写偏好在 `Goals`/`Todo` 薄封装里。
 */
object PlanStore {

    /** 一个目标：一句话 + 可选的步骤清单。 */
    data class Goal(
        val text: String,
        val steps: List<String> = emptyList(),
        val done: Set<Int> = emptySet(),
        val createdAt: Long = 0L
    ) {
        val percent: Int
            get() = if (steps.isEmpty()) 0 else (done.count { it in steps.indices } * 100 / steps.size)
        val finished: Boolean get() = steps.isNotEmpty() && done.count { it in steps.indices } >= steps.size
    }

    /** 一条待办。 */
    data class Todo(val id: Int, val text: String, val done: Boolean = false)

    // ────────────────────────── 编码 ──────────────────────────

    /** 目标编码：第一行是正文，之后每行 `[x] 步骤` 或 `[ ] 步骤`。 */
    fun encodeGoal(g: Goal): String {
        val sb = StringBuilder(g.text.replace("\n", " "))
        for ((i, s) in g.steps.withIndex()) {
            sb.append("\n").append(if (i in g.done) "[x] " else "[ ] ").append(s.replace("\n", " "))
        }
        return sb.toString()
    }

    fun decodeGoal(raw: String, createdAt: Long = 0L): Goal? {
        val lines = raw.split("\n").filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val text = lines.first().trim()
        if (text.isEmpty()) return null
        val steps = ArrayList<String>()
        val done = HashSet<Int>()
        for (line in lines.drop(1)) {
            val t = line.trim()
            val isDone = t.startsWith("[x]")
            val body = t.removePrefix("[x]").removePrefix("[ ]").trim()
            if (body.isEmpty()) continue
            if (isDone) done.add(steps.size)
            steps.add(body)
        }
        return Goal(text, steps, done, createdAt)
    }

    /** 待办编码：`id\u00011/0\u0001正文` 一行一条。 */
    fun encodeTodos(list: List<Todo>): String = list.joinToString("\n") { t ->
        t.id.toString() + "\u0001" + (if (t.done) "1" else "0") + "\u0001" +
            t.text.replace("\u0001", " ").replace("\n", " ")
    }

    fun decodeTodos(raw: String): List<Todo> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Todo>()
        for (line in raw.split("\n")) {
            val f = line.split("\u0001")
            if (f.size < 3) continue
            val id = f[0].toIntOrNull() ?: continue
            val text = f[2].trim()
            if (text.isEmpty()) continue
            out.add(Todo(id, text, f[1] == "1"))
        }
        return out
    }

    /** 新待办的 id：现有最大 + 1。 */
    fun nextTodoId(list: List<Todo>): Int = (list.maxOfOrNull { it.id } ?: 0) + 1

    // ────────────────────────── 给人看的一行 ──────────────────────────

    /** `目标：写完实验报告（2/5 步，40%）`。 */
    fun goalLine(g: Goal): String {
        val steps = if (g.steps.isEmpty()) "没有拆步骤" else g.done.count { it in g.steps.indices }.toString() +
            "/" + g.steps.size + " 步，" + g.percent + "%"
        return "目标：" + g.text + "（" + steps + "）" +
            (if (g.finished) " · 已完成" else "")
    }

    fun todoLine(t: Todo): String = (if (t.done) "[x] " else "[ ] ") + t.text + "（#" + t.id + "）"
}
