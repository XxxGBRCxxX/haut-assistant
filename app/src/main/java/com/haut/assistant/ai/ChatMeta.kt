package com.haut.assistant.ai

/**
 * **会话的附加状态：置顶 / 归档 / 导出**（2026-12-01 用户要求「会话管理」）。
 *
 * 为什么单独一份、不塞进 `Conversations`：那份是"服务端会话列表的本地镜像"
 * （id + 标题 + 时间），由同步逻辑覆盖；置顶/归档是**用户的态度**，不能被同步抹掉。
 * 所以用 `convId → flags` 的独立表存在偏好里。
 *
 * 纯逻辑，零 android 依赖，单测能钉。
 */
object ChatMeta {

    /** 一条会话的态度。 */
    data class Flags(val pinned: Boolean = false, val archived: Boolean = false)

    /** 存储格式：`id|p`、`id|a`、`id|pa`，一行一条。 */
    fun encode(map: Map<String, Flags>): String =
        map.filter { it.value.pinned || it.value.archived }
            .entries.joinToString("\n") { e ->
                e.key.replace("|", "_") + "|" +
                    (if (e.value.pinned) "p" else "") + (if (e.value.archived) "a" else "")
            }

    fun decode(raw: String): Map<String, Flags> {
        if (raw.isBlank()) return emptyMap()
        val out = HashMap<String, Flags>()
        for (line in raw.split("\n")) {
            val i = line.lastIndexOf('|')
            if (i <= 0) continue
            val id = line.substring(0, i)
            val f = line.substring(i + 1)
            out[id] = Flags(pinned = f.contains("p"), archived = f.contains("a"))
        }
        return out
    }

    fun togglePin(map: Map<String, Flags>, id: String): Map<String, Flags> {
        val cur = map[id] ?: Flags()
        return map + (id to cur.copy(pinned = !cur.pinned))
    }

    fun toggleArchive(map: Map<String, Flags>, id: String): Map<String, Flags> {
        val cur = map[id] ?: Flags()
        return map + (id to cur.copy(archived = !cur.archived))
    }

    /** 排序：置顶在前 → 未归档在前 → 保持原顺序。 */
    fun <T> order(items: List<T>, idOf: (T) -> String, map: Map<String, Flags>): List<T> =
        items.sortedWith(
            compareByDescending<T> { map[idOf(it)]?.pinned == true }
                .thenBy { map[idOf(it)]?.archived == true }
        )

    /** 导出成 Markdown（一问一答成段）。 */
    fun toMarkdown(title: String, msgs: List<ConvStore.Msg>): String {
        val sb = StringBuilder()
        sb.append("# ").append(title.ifBlank { "对话记录" }).append("\n\n")
        for (m in msgs) {
            // 文本在 ConvStore.decode 时已经还原成真换行；这里**不能再**把 `\n` 两个字当换行
            // （2026-12-02：那会把用户正文里的反斜杠-n 也吃掉）
            if (m.who == "你") sb.append("**我**：").append(m.text).append("\n\n")
            else sb.append("**AI**：").append(m.text).append("\n\n")
        }
        return sb.toString().trim() + "\n"
    }
}
