package com.haut.assistant.notify

/**
 * 消息中心的数据模型与纯逻辑（2026-12-08 用户要求「软件主页右上角消息中心」）。
 *
 * ## 为什么要一个「消息中心」而不是只发系统通知
 * 用户原话：「显示软件通知（给一些需要挂后台的功能增加通知）……宿舍电费欠费通知、
 * 胖乖设备空闲通知、校园跑跑完通知、下载器通知等」。
 *
 * 系统通知是一条一条弹出、划掉就没了；而**电费欠费、设备空闲、作业将截止**这类消息
 * 用户往往过几小时才想起来看。所以这里是一份**可回看的收件箱**：
 * 每条落盘、带类型与时间、未读数挂在主页铃铛上；点开能回到对应页面。
 *
 * ## 为什么是纯逻辑
 * 解析/合并/去重/未读/分组的规则全在这里，不碰 Android（可直接单测）。
 * 落盘与系统通知在 [MessageStore]。
 *
 * ## 存储格式（一行一条，`\t` 分隔，字段内的 `\t`/`\n` 转义）
 * `id \t kind \t at \t read \t target \t title \t body`
 *
 * 用文本而不是 JSON：这套东西要在「写坏一条」时能**只丢那一条**，
 * 而不是整份 JSON 解析失败、消息全没了。
 */
object MessageFeed {

    /** 消息类型。`label` 直接给界面与筛选用。 */
    enum class Kind(val label: String, val key: String) {
        RUN("校园跑", "run"),
        XXT("学习通", "xxt"),
        UTILITY("宿舍电费", "utility"),
        PANG("胖乖设备", "pang"),
        DOWNLOAD("下载器", "download"),
        EXPRESS("快递物流", "express"),
        TAKEOUT("外卖", "takeout"),
        SYSTEM("系统", "system");

        companion object {
            fun of(key: String?): Kind =
                entries.firstOrNull { it.key == key } ?: SYSTEM
        }
    }

    /** 一条消息。 */
    data class Item(
        val id: Long,
        val kind: Kind,
        val at: Long,
        val title: String,
        val body: String = "",
        val read: Boolean = false,
        /** 点开要去哪儿：路由名（如 `Run`/`Xxt`/`Utility`/`Downloader`），空则只读。 */
        val target: String = ""
    ) {
        /** 列表里的一行标题：标题空时退回正文首句，再不行用类型名。 */
        val headline: String
            get() = title.ifBlank {
                body.lineSequence().firstOrNull()?.take(40).orEmpty().ifBlank { kind.label }
            }
    }

    /** 最多留多少条（再多就滚出最旧的）。 */
    const val MAX = 120

    /** 同一个 `target + title` 在这么近的时间里重复，只更新不新增（防轮询刷屏）。 */
    const val DEDUP_MS = 10 * 60 * 1000L

    // ── 增删改 ────────────────────────────────────────────────────────────

    /**
     * 追加一条（新的在前）。
     *
     * 去重规则：`kind + title + target` 相同、且距上一条不到 [DEDUP_MS]，
     * 就把那条的正文与时间刷新，**不新增**。轮询类功能（电费、设备空闲）
     * 否则会每 5 分钟堆一条一模一样的。
     */
    fun add(list: List<Item>, item: Item, now: Long = item.at): List<Item> {
        val dup = list.indexOfFirst {
            it.kind == item.kind && it.title == item.title && it.target == item.target &&
                Math.abs(now - it.at) < DEDUP_MS
        }
        val next = ArrayList<Item>(list.size + 1)
        if (dup >= 0) {
            val old = list[dup]
            next.add(item.copy(id = old.id, read = old.read))
            next.addAll(list.filterIndexed { i, _ -> i != dup })
        } else {
            next.add(item)
            next.addAll(list)
        }
        return next.take(MAX)
    }

    fun markRead(list: List<Item>, id: Long): List<Item> =
        list.map { if (it.id == id) it.copy(read = true) else it }

    fun markAllRead(list: List<Item>): List<Item> = list.map { it.copy(read = true) }

    fun remove(list: List<Item>, id: Long): List<Item> = list.filterNot { it.id == id }

    fun unread(list: List<Item>): Int = list.count { !it.read }

    /** 某类的未读数（筛选条上显示）。 */
    fun unreadOf(list: List<Item>, kind: Kind?): Int =
        list.count { !it.read && (kind == null || it.kind == kind) }

    fun filter(list: List<Item>, kind: Kind?): List<Item> =
        if (kind == null) list else list.filter { it.kind == kind }

    /** 分类 + 关键词 + 时间排序；关键词匹配标题、正文与类型名。 */
    fun search(list: List<Item>, kind: Kind?, q: String, newestFirst: Boolean = true): List<Item> {
        val key = q.trim()
        val base = filter(list, kind).filter { i ->
            key.isEmpty() || i.title.contains(key, true) || i.body.contains(key, true) ||
                i.kind.label.contains(key, true) || i.target.contains(key, true)
        }
        return if (newestFirst) base.sortedByDescending { it.at } else base.sortedBy { it.at }
    }

    /** 列表分组用的日期键，例如 2026-12-19。 */
    fun dayKey(at: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(at))

    /** 铃铛角标的文字：0 不显示，>99 显示 `99+`。 */
    fun badge(n: Int): String = when {
        n <= 0 -> ""
        n > 99 -> "99+"
        else -> n.toString()
    }

    /** 一条消息给系统通知用的短句（标题 + 正文首行，60 字以内）。 */
    fun pushLine(item: Item): String {
        val head = item.headline
        val tail = item.body.lineSequence().firstOrNull()?.trim().orEmpty()
        val s = if (tail.isBlank() || tail == head) head else "$head：$tail"
        return if (s.length <= 60) s else s.take(59) + "…"
    }

    /** 空列表时的提示语（按筛选给不同的话，别一律「暂无消息」）。 */
    fun emptyText(kind: Kind?): String = when (kind) {
        null -> "还没有消息。校园跑跑完、下载完成、电费不足、快递到了时会出现在这里。"
        Kind.RUN -> "还没有校园跑消息。跑完一次、或者后台跑结束时会有记录。"
        Kind.XXT -> "还没有学习通消息。签到、作业、考试通知会在这里。"
        Kind.UTILITY -> "电费还够用。低于阈值时这里会提醒。"
        Kind.PANG -> "还没有设备消息。盯着的设备空出来后这里会提醒。"
        Kind.DOWNLOAD -> "还没有下载消息。下载完成或被中断时会记一条。"
        Kind.EXPRESS -> "还没有快递消息。查过的快递有轨迹变化或收到取件码短信时会记在这里。"
        Kind.TAKEOUT -> "还没有外卖消息。收到美团、饿了么、京东外卖的配送短信时会记在这里。"
        Kind.SYSTEM -> "没有系统消息。"
    }

    // ── 序列化 ────────────────────────────────────────────────────────────

    fun encode(list: List<Item>): String = list.joinToString("\n") { i ->
        listOf(
            i.id.toString(), i.kind.key, i.at.toString(),
            if (i.read) "1" else "0", esc(i.target), esc(i.title), esc(i.body)
        ).joinToString("\t")
    }

    /**
     * 解析。**坏行只丢那一行**，其余照收 —— 这是选文本格式的理由。
     */
    fun decode(text: String): List<Item> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Item>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 7) continue
            val id = f[0].toLongOrNull() ?: continue
            val at = f[2].toLongOrNull() ?: continue
            out.add(
                Item(
                    id = id,
                    kind = Kind.of(f[1]),
                    at = at,
                    title = unesc(f[5]),
                    body = unesc(f[6]),
                    read = f[3] == "1",
                    target = unesc(f[4])
                )
            )
        }
        return out.take(MAX)
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> { sb.append('\t'); i += 2; continue }
                    'n' -> { sb.append('\n'); i += 2; continue }
                    '\\' -> { sb.append('\\'); i += 2; continue }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** 新消息的 id：毫秒时间戳足够（同一毫秒重复时 +1 避碰）。 */
    fun nextId(list: List<Item>, now: Long): Long {
        var id = now
        while (list.any { it.id == id }) id++
        return id
    }
}
