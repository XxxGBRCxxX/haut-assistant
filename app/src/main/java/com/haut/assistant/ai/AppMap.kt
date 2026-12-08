package com.haut.assistant.ai

/**
 * **app.map：软件自己的导航图**（2026-12-02 用户要求「增加 app.map 导航工具」）。
 *
 * 模型原来要「打开 XX 页面」只能靠 [AppPages] 那张词条表去猜，猜不中就说没有；
 * 它也**不知道软件自己能干什么**（`AgentCapabilities.text()` 是一大段自然语言）。
 * 这一层把「页面」与「工具」编成同一张可检索的地图：
 *
 * - 页面来自 [AppPages.ALL]（key 是 `app.open` 认的那个）；
 * - 工具来自 [AgentSpec.TOOLS]（名字就是 `tool` 块里要写的那个）；
 * - 查询按**包含**匹配名字/标题/说明，多个命中保持原顺序（页面在前、工具在后）。
 *
 * 纯逻辑、零 android 依赖，能被单测钉住。
 */
object AppMap {

    /** 地图上的一个节点。 */
    data class Node(
        /** 页面是 `app.open` 的 key；工具是工具名（如 `file.list`）。 */
        val id: String,
        val title: String,
        /** `页面` / `工具`。 */
        val kind: String,
        /** 给人（也给模型）看的一句说明。 */
        val detail: String
    )

    const val KIND_PAGE = "页面"
    const val KIND_TOOL = "工具"

    fun pages(): List<Node> = AppPages.ALL.map { p ->
        Node(p.key, p.label, KIND_PAGE, "能说：" + p.words.take(4).joinToString(" / "))
    }

    fun tools(): List<Node> = AgentSpec.TOOLS.map { t ->
        Node(
            t.name, t.title, KIND_TOOL,
            (if (t.effect == AgentSpec.Effect.WRITE) "会改动" else "只读") +
                (if (t.needs.isBlank()) "" else "；" + t.needs)
        )
    }

    /** 全部节点（页面在前）。 */
    fun nodes(): List<Node> = pages() + tools()

    /**
     * 按关键词找。
     *
     * 空查询回全部（给「软件里都有什么」这种问法）；否则按 id / 标题 / 说明里**包含**来筛，
     * 最多 [limit] 条 —— 一口气回 140 条会把提示词撑爆。
     */
    fun find(query: String, limit: Int = 20): List<Node> {
        val q = query.trim().lowercase()
        val all = nodes()
        val hit = if (q.isEmpty()) all else all.filter {
            it.id.lowercase().contains(q) || it.title.lowercase().contains(q) ||
                it.detail.lowercase().contains(q)
        }
        return hit.take(limit.coerceIn(1, 400))
    }

    /** 一行一个（给模型看）。 */
    fun line(n: Node): String = "· [" + n.kind + "] " + n.id + "：" + n.title + "（" + n.detail + "）"

    /**
     * 整个地图（或搜索结果）的文本。
     *
     * @param query 空串 = 全图
     */
    fun text(query: String = "", limit: Int = 60): String {
        val list = find(query, limit)
        if (list.isEmpty()) {
            return "地图里没有「" + query + "」这一项。可以不带关键词看全图（`app.map` 留空参数）。"
        }
        val sb = StringBuilder()
        sb.append(if (query.isBlank()) "软件里一共 " + list.size + " 项（页面 " + pages().size +
            " / 工具 " + tools().size + "）：\n" else "找到 " + list.size + " 项：\n")
        for (n in list) sb.append(line(n)).append("\n")
        sb.append("\n打开页面的写法：```tool\n{\"tool\":\"app.open\",\"args\":{\"page\":\"页面 key\"}}\n```")
        return sb.toString().trim()
    }

    /**
     * 模型说「打开某个页面」时，把它的说法收敛到页面 key。
     *
     * 先走 [AppPages.resolve]（那套词条更全）；找不到再在地图里按包含匹配**页面**节点。
     * 认不出回 null —— 不猜。
     */
    fun pageKeyOf(word: String): String? {
        val w = word.trim()
        if (w.isEmpty()) return null
        AppPages.resolve(w)?.let { return it.key }
        val q = w.lowercase()
        return pages().firstOrNull {
            it.id.equals(q, true) || it.title.lowercase().contains(q) || q.contains(it.title.lowercase())
        }?.id
    }
}
