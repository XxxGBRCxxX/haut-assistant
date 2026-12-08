package com.haut.assistant.net.api

/**
 * 把 [ProfileGuess] 猜出来的姓名 / 学院补进信息页的表格行里。
 *
 * ## 为什么要有这一层
 * 个人信息页在教务那边至少有两种形态：一种是规整的键值表（`姓名 | 张三`），
 * 另一种被揉成一整段 HTML（姓名只出现在「欢迎张三同学」这种句子里）。
 * [HtmlPage] 走的是表格与键值对，后者读出来是空的 —— 用户看到的就是一片空白。
 * 这一层负责把两种来源合到一张表里，判据都是纯字符串比较，能单测钉住。
 *
 * ## 三条规矩
 * 1. **只有真读到了才补**。猜空就原样返回，绝不写「未知 / 暂无」占位 ——
 *    那种字会让用户以为教务就是这么写的。
 * 2. **已有的不动**。[HtmlPage] 从表格里解析出来的行优先，猜出来的只补空缺，
 *    不覆盖、不去重、不排序（顺序是教务页面的顺序，用户按那个顺序找东西）。
 * 3. **认列名不认位置**。判「有没有姓名」看的是第一列文字去掉尾冒号后等于「姓名」，
 *    判「有没有学院」看的是第一列是否**包含**「学院」（教务有时写「学院名称」「所在学院」）。
 */
object ProfileRows {

    /** 表格里已经有「姓名」这一行 */
    fun hasName(rows: List<List<String>>): Boolean =
        rows.any { it.size >= 2 && it[0].trim().trimEnd('：', ':') == "姓名" }

    /** 表格里已经有「学院 / 学院名称 / 所在学院」这一行 */
    fun hasCollege(rows: List<List<String>>): Boolean =
        rows.any { it.size >= 2 && it[0].contains("学院") }

    /**
     * 猜出来的姓名 / 学院补在**最前面**（这两行是用户最想看的），后面接原来的行。
     * 猜空或本来就有，就原样返回同一个列表。
     */
    fun merge(rows: List<List<String>>, found: ProfileGuess.Found): List<List<String>> {
        if (found.isEmpty) return rows
        val add = ArrayList<List<String>>(2)
        if (found.name.isNotBlank() && !hasName(rows)) add.add(listOf("姓名", found.name))
        if (found.college.isNotBlank() && !hasCollege(rows)) add.add(listOf("学院", found.college))
        if (add.isEmpty()) return rows
        return add + rows
    }
}
