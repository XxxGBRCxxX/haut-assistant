package com.haut.assistant.ui

import com.haut.assistant.export.ExtraImages
import com.haut.assistant.net.api.MenuIndex

/**
 * 「教务里的页面」那一页的**纯逻辑**：把 [MenuIndex.Item] 变成界面上可读的行。
 *
 * ## 为什么不在页面里直接拼字符串
 *
 * 这一段是这一页唯一会算错的东西（菜单为空、路径只有一段、标签是空的），
 * 放在这里就能在 JVM 单测里钉住，不用真机、不用登录。
 *
 * ## 分组为什么不写死
 *
 * 菜单是教务发的，项数与名字都会变（换年级、换学期都可能不一样），所以分组**只能**
 * 从路径推。每条菜单的路径形如 `/xsxxxggl/xsgrxxwh_cxXsGrxx.html`，
 * 第一段（`xsxxxggl`）就是教务自己的模块名 —— 用它做小标题，比编一套
 * 「学籍类 / 成绩类」的假分类诚实：教务加了模块，这一页跟着自己就对了。
 */
object JwMenuText {

    /** 界面上的一个菜单项：[extra] 里装着原样的 [MenuIndex.Item]（点行时要用它拼请求）。 */
    data class Item(val extra: MenuIndex.Item) {
        /** 标签为空时说清是教务没给名字，不写一个空标题（空标题既点不懂也读不出）。 */
        val label: String get() = extra.label.trim().ifEmpty { "教务没给这一项名字" }

        /** 那行小字：`教务标识 N2151 · 路径 /kbcx/…`。 */
        val detail: String
            get() {
                val code = extra.gnmkdm.trim()
                val path = extra.path.trim()
                val head = if (code.isEmpty()) "教务没给标识" else "教务标识 $code"
                return if (path.isEmpty()) head else "$head · 路径 $path"
            }

        /** 分组用的键：路径第一段（教务自己的模块名）。 */
        val group: String
            get() {
                val seg = extra.path.trim().trimStart('/').substringBefore('/').substringBefore('?')
                return seg.ifBlank { OTHER }
            }
    }

    /** 界面上的一个分组。 */
    data class Group(val heading: String, val items: List<Item>)

    /**
     * 按 [Item.group] 分组，顺序**按菜单出现的先后**（教务自己的顺序对用户最有意义）。
     *
     * 路径只有一段（或为空）时归到「其它页面」—— 那是唯一一个不来自教务的标题，
     * 出现就说明这一项的路径形状与平常不一样，用户点开照样能用。
     */
    fun groups(items: List<MenuIndex.Item>): List<Group> {
        if (items.isEmpty()) return emptyList()
        val order = ArrayList<String>()
        val byKey = LinkedHashMap<String, MutableList<Item>>()
        for (raw in items) {
            val it = Item(raw)
            if (!byKey.containsKey(it.group)) {
                byKey[it.group] = ArrayList()
                order.add(it.group)
            }
            byKey.getValue(it.group).add(it)
        }
        return order.map { Group(it, byKey.getValue(it).toList()) }
    }

    /** 给图片导出用的那一份（与界面上看到的分组逐字一致）。 */
    fun exportGroups(items: List<MenuIndex.Item>): List<ExtraImages.MenuGroup> =
        groups(items).map { g ->
            ExtraImages.MenuGroup(g.heading, g.items.map { ExtraImages.MenuRow(it.label, it.detail) })
        }

    /** 菜单第一行说明：拿到几项。 */
    fun summary(items: List<MenuIndex.Item>): String {
        if (items.isEmpty()) return "教务的菜单上一个可用入口都没有"
        return "从教务首页菜单上读到 ${items.size} 项，点进去就是教务那一页"
    }

    /** 菜单为空时最要紧的一句话：**把「没拿到」与「确实没有」分开说**。 */
    fun emptyNote(): String =
        "这次没拿到菜单，可能是没登录、网络不通，或者教务首页的菜单换了样子。"

    /** 解析出 0 项时的说明：这次是真的读到了页面，只是菜单是空的。 */
    fun emptyMenuNote(): String =
        "教务首页这次回了页面，但上面一个 clickMenu 入口都没有 —— 可能这个账号这学期没有可查的菜单。"

    /** 拉取失败时的说明：原话照说，**不拿「暂无数据」冒充**。 */
    fun failureNote(reason: String): String {
        val r = reason.trim()
        return if (r.isEmpty()) "拉菜单失败了，教务那边没说原因。" else "拉菜单失败了：$r"
    }

    /**
     * 页首那一句「这是什么、从哪儿来的」。
     *
     * 这一页的清单**不是代码里写死的**，是当场从教务首页那份菜单上读出来的，
     * 所以先说清来源，用户才不会以为少了某几项是应用漏了。
     */
    fun pageNote(): String =
        "下面这一列是教务首页那份菜单上真实存在的入口：教务给你哪些就列哪些，点进去就是那一页。" +
            "菜单来自教务系统（正方），本机只缓存一份。"

    /** 还没登录时的说明：菜单是跟着账号走的，**不能拿别人的清单冒充**。 */
    fun emptyLoginNote(): String = "菜单是跟着账号来的，登录之后才能列出教务给你的入口。"

    /** 正在拉菜单。 */
    fun loadingNote(): String = "正在从教务首页读菜单…"

    /** 请求已经发出、还没回话。与 [emptyNote] 不同：这是**还在等**，不是没拿到。 */
    fun waitingNote(): String = "已经发出请求，正在等教务回话。"

    /**
     * 「这份菜单是什么时候拉的」。
     *
     * 没拉过（`at <= 0`）回空串 —— 界面上那一行干脆不出现，
     * **不许写「刚刚拉的」**：没拉过和刚拉过对用户是两件事。
     */
    fun fetchedNote(at: Long, now: Long): String {
        if (at <= 0L) return ""
        return "这份菜单是" + fetchedAgo(at, now) + "从教务拉的。"
    }

    /** 唯一一个不是从教务路径推出来的小标题（见 [groups] 的说明）。 */
    const val OTHER = "其它页面"
}
