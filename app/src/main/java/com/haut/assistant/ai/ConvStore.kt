package com.haut.assistant.ai

/**
 * **对话记录的本地存储与搜索**（2026-11-30 用户要求「搜索对话」「全局搜索对话记录」）。
 *
 * ## 为什么自己存
 * Dify 那边有会话历史，但**离线看不到、搜索也搜不了**（要联网 + 逐会话拉）。
 * 所以本机留一份纯文本索引：一行一条消息，`会话id\u0001角色\u0001文本`。
 *
 * ## 两条边界
 * 1. 只存**最近 N 条**（默认 400）：再多会把偏好撑大，而且搜索也变慢；
 * 2. 存的是**给人看的文本**，不存凭据、不存工具原始参数里的敏感值。
 */
object ConvStore {

    /**
     * 一条消息。
     *
     * @param trace 执行轨迹（2026-12-01 加的第 4 段）：`KIND|文字` 用 `\u0003` 连接。
     *   老数据只有 3 段，读的时候照旧能用（trace 为空）。
     */
    data class Msg(
        val conv: String,
        val who: String,
        val text: String,
        val trace: String = "",
        /**
         * 这条消息带的附件（2026-12-03）：本机图片副本的绝对路径或文件名，`\u0002` 分隔。
         *
         * 老数据只有 3/4 段，读不到就是空串 —— 不影响历史消息显示。
         */
        val files: String = "",
        /**
         * 这一轮回答的 `message_id`（2026-12-03）：点赞/点踩与 TTS 都要它。
         * 老数据没有这一段，读出来是空串（按钮就退化成"只在本机记录"）。
         */
        val msgId: String = ""
    )

    /** 一条搜索结果。 */
    data class Hit(val conv: String, val who: String, val text: String, val at: Int)

    const val MAX = 400

    fun encode(list: List<Msg>): String =
        list.takeLast(MAX).joinToString("\n") {
            val base = escape(it.conv) + "\u0001" + escape(it.who) + "\u0001" + escape(it.text)
            // 第 4 段轨迹、第 5 段附件、第 6 段 message_id。**空段一并写出来**，按位置取不会错位。
            base + "\u0001" + escape(it.trace) + "\u0001" + escape(it.files) +
                "\u0001" + escape(it.msgId)
        }

    fun decode(raw: String): List<Msg> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Msg>()
        for (line in raw.split("\n")) {
            val f = line.split("\u0001")
            if (f.size < 3) continue
            out.add(
                Msg(
                    unescape(f[0]),
                    unescape(f[1]),
                    unescape(f[2]),
                    unescape(f.getOrElse(3) { "" }),
                    unescape(f.getOrElse(4) { "" }),
                    unescape(f.getOrElse(5) { "" })
                )
            )
        }
        return out
    }

    /**
     * **转义**（2026-12-02 修：以前只把真换行换成 `\n` 两个字，没转义反斜杠本身）。
     *
     * 后果：用户问「正则里怎么写 `\n`」这种问题，存进去再读出来就变成了一个真换行；
     * 文本里带 `\u0001` 更糟 —— 直接把一行拆成两段，`decode` 把后半段当成 trace。
     * 现在 `\` → `\\`、换行 → `\n`、`\u0001` → `\1`，三个都转。
     */
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\u0001' -> sb.append("\\1")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** 与 [escape] 配对（单遍扫描；`\\n` 这种要还原成「反斜杠 + n」而不是换行）。 */
    fun unescape(s: String): String {
        if (s.indexOf('\\') < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '1' -> { sb.append('\u0001'); i += 2 }
                    else -> { sb.append(ch); i++ }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    /** 追加一条（超过上限丢最旧）。 */
    fun add(list: List<Msg>, msg: Msg, max: Int = MAX): List<Msg> {
        val out = list + msg
        return if (out.size <= max) out else out.takeLast(max)
    }

    /**
     * 搜索：**大小写不敏感**，按会话分组返回；[conv] 空表示全局。
     *
     * @return 命中的消息（新的在前）
     */
    fun search(list: List<Msg>, query: String, conv: String = ""): List<Hit> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        for ((i, m) in list.withIndex()) {
            if (conv.isNotBlank() && m.conv != conv) continue
            if (!m.text.lowercase().contains(q)) continue
            out.add(Hit(m.conv, m.who, m.text, i))
        }
        return out.asReversed()
    }

    /** 一句结果摘要：`在 3 个会话里找到 8 条`。 */
    fun summary(hits: List<Hit>): String {
        if (hits.isEmpty()) return "没有匹配的消息"
        val convs = hits.map { it.conv }.distinct().size
        return "在 " + convs + " 个会话里找到 " + hits.size + " 条"
    }
}
