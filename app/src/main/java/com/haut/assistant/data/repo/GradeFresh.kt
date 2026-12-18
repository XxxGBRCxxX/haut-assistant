package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade

/**
 * 「这一次刷成绩，比上一次多出了什么」—— **纯逻辑、零 Android 依赖**。
 *
 * ## 为什么把判据单独拿出来
 * 后台每天去教务刷一次成绩（见 `GradeCheck`），刷完必须回答一个问题：
 * 哪些是**新的**、哪些只是**数字变了**。这件事有三种情况混在一起，
 * 在界面/通知里用同一句话糊过去，都会让人对自己的成绩产生错误印象：
 *
 * 1. 新出一门课（key 上次不存在）；
 * 2. 同一门课分数被教务改了（老师改卷、补考成绩覆盖初修）—— key 在、但 `cj`/`jd` 变了；
 * 3. 什么都没变（绝大多数日子）。
 *
 * 第 2 种最容易做错：只比「行数/课程数」的话它会被判成「没有更新」，
 * 而学生恰恰最需要知道「那门 59 变成 60 了」。
 *
 * ## key 里为什么带学年学期
 * 重修 / 补考在教务里是**同一门课、不同学期**的两条记录（[GradeMerge] 才把它们合成一条算绩点）。
 * 提醒这一层要的是「又有新东西出来了」，所以两条各自算一条 ——
 * 若只按课程代码做 key，第二学期的重修会被误判成「老记录分数变了」，
 * 通知里就会出现「高数（55 → 78）」这种把两件事说成一件的句子。
 */
object GradeFresh {

    /** 指纹串里的行分隔符（存进 SharedPreferences 的那份文本用它分行）。 */
    const val SEP = "\n"

    /** 一条记录内部的字段分隔符。课程代码 / 名称 / 学年学期里都不会出现它。 */
    private const val FS = "|"

    /** 通知正文最多列几门，多出来的折成「等 N 条」—— 一屏塞十个课程名没人读得下去。 */
    const val MAX_LINES = 4

    /** 一条记录「分数变了」：旧值原样留着，好让文案写成 `80 → 85`。 */
    data class Changed(val oldCj: String, val oldJd: String, val grade: Grade)

    /**
     * 比对结果。[added] 是新出的课，[changed] 是分数/绩点变了的课。
     *
     * 两者都为空 = 这次真的没有更新 —— 界面与通知都必须**什么都不说**，
     * 而不是发一句「检查完成，暂无更新」去打扰人。
     */
    data class Fresh(val added: List<Grade>, val changed: List<Changed>) {
        val count: Int get() = added.size + changed.size

        val empty: Boolean get() = added.isEmpty() && changed.isEmpty()
    }

    /**
     * 一条成绩记录的识别符：**课程代码 + 课程名 + 学年 + 学期**。
     *
     * - 课程代码为空时退回课程名（有的学校某些课没填代码，退到名称也比合并成一条强）；
     * - 代码和名称都空时退回 `xf + cj`，保证「认不出来」的记录不会互相踩成同一条。
     */
    fun keyOf(g: Grade): String {
        val code = g.kch.trim()
        val name = g.kcmc.trim()
        val head = when {
            code.isNotEmpty() -> code
            name.isNotEmpty() -> name
            else -> "?" + g.xf.trim() + "/" + g.cj.trim()
        }
        return head + FS + g.xnm.trim() + FS + g.xqm.trim()
    }

    /** 一门课的「当前状态」：分数 + 绩点。指纹只认这两样，别的字段改了不算更新。 */
    private fun stateOf(g: Grade): String = g.cj.trim() + FS + g.jd.trim()

    /**
     * 把一份成绩表压成可以存进偏好的文本：一行一条 `key|cj|jd`，按行排序。
     *
     * 排序是为了让指纹**稳定**：教务两次返回的顺序不一定一样，
     * 不排序的话「顺序变了」会被当成「内容变了」。
     */
    fun fingerprint(list: List<Grade>): String =
        list.map { keyOf(it) + FS + stateOf(it) }.sorted().joinToString(SEP)

    /**
     * [fingerprint] 的逆运算：`key → 状态串（cj|jd）`。
     *
     * 一行拆成若干段，**最后两段固定是 cj 与 jd**，前面全部拼回 key ——
     * 这样 key 里将来多几个字段（比如加个考试性质）也不会把解析弄坏。
     * 段数少于 5 的坏行一律丢掉，不猜（正常一行是 `课程代码|学年|学期|分数|绩点` 五段，
     * 少了任何一段都说明这条记录不完整 —— 拿它去比对只会误报）。
     */
    fun parse(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (line in text.split(SEP)) {
            if (line.isBlank()) continue
            val parts = line.split(FS)
            if (parts.size < 5) continue
            val state = parts[parts.size - 2] + FS + parts[parts.size - 1]
            val key = parts.subList(0, parts.size - 2).joinToString(FS)
            out[key] = state
        }
        return out
    }

    /** 比对一份存好的指纹（[saved] 为 [fingerprint] 的结果）与刚拉到的一份成绩。 */
    fun diff(saved: String, list: List<Grade>): Fresh {
        val known = parse(saved)
        val added = ArrayList<Grade>()
        val changed = ArrayList<Changed>()
        for (g in list) {
            val key = keyOf(g)
            val now = stateOf(g)
            val old = known[key]
            if (old == null) {
                added.add(g)
            } else if (old != now) {
                val split = old.split(FS)
                changed.add(
                    Changed(
                        oldCj = split.getOrElse(0) { "" },
                        oldJd = split.getOrElse(1) { "" },
                        grade = g
                    )
                )
            }
        }
        return Fresh(added, changed)
    }

    /** 通知标题：有新增就说新增，只有分数变动就说变动。 */
    fun titleText(f: Fresh): String = when {
        !f.empty && f.added.isNotEmpty() -> "出了 " + f.added.size + " 门新成绩"
        !f.empty -> "有成绩被改了"
        else -> "成绩"
    }

    /**
     * 通知正文：先列新出的课，再列变动的课。
     *
     * 每门写成 `课程名（分数）`；变动写成 `课程名（旧 → 新）`。
     * 课程名为空时用「某门课」顶上 —— 宁可含糊也不能发一行空白。
     */
    fun bodyText(f: Fresh): String {
        val lines = ArrayList<String>()
        for (g in f.added.take(MAX_LINES)) lines.add(nameOf(g) + "（" + valueOf(g) + "）")
        if (f.added.size > MAX_LINES) lines.add("等 " + f.added.size + " 门新课")
        for (c in f.changed.take(MAX_LINES)) {
            val from = c.oldCj.ifBlank { c.oldJd }
            val to = c.grade.cj.trim().ifBlank { c.grade.jd.trim() }
            lines.add(nameOf(c.grade) + "（" + from.ifBlank { "?" } + " → " + to.ifBlank { "?" } + "）")
        }
        if (f.changed.size > MAX_LINES) lines.add("等 " + f.changed.size + " 门成绩有变动")
        return if (lines.isEmpty()) "" else lines.joinToString(SEP)
    }

    /**
     * 设置页那一行说明。`checked=false` 时 [why] 一定有话要说（没登录 / 会话不可用 / 拉取失败），
     * 直接把它显示出来，**不许**用「暂无更新」盖掉失败 ——
     * 用户分不清「没新成绩」和「根本没查成」，这是本工程反复强调的那条规矩。
     */
    fun noteText(checked: Boolean, fresh: Int, total: Int, why: String): String = when {
        !checked -> why.ifBlank { "这次没查成" }
        why.isNotBlank() -> why
        fresh > 0 -> "这次新增 / 变动 " + fresh + " 条，一共 " + total + " 条成绩。"
        else -> "查过了，没有新成绩（一共 " + total + " 条）。"
    }

    /** 课程名，空则兜底。 */
    private fun nameOf(g: Grade): String = g.kcmc.trim().ifBlank { "某门课" }

    /** 成绩显示值：优先分数，没有分数就用绩点（五级制多半是这样）。 */
    private fun valueOf(g: Grade): String =
        g.cj.trim().ifBlank { g.jd.trim() }.ifBlank { "成绩未出" }
}
