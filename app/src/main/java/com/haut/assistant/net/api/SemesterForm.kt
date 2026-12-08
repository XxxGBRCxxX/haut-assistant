package com.haut.assistant.net.api

import com.haut.assistant.data.model.Semester

/**
 * 从「课表查询」那张表单页上读**教务自己认的当前学年学期**。
 *
 * ## 为什么必须从页面上读
 * 教务的 `xnm` / `xqm` 只能是它自己那套编码（`2026` / `3`），本地猜有两个坑：
 * 1. 猜的时候容易拿**给用户看的写法**（`2026-2027`）去查接口 —— 2026-10-13 用真账号实测：
 *    `xnm=2026&xqm=3` 回 33316 字节、21 门课；`xnm=2026-2027&xqm=3` 只回 **4 字节 `null`**，
 *    界面上就成了「这个学期没有课」（把「查错了」说成「没有课」，是最气人的那种错）；
 * 2. 年份边界（暑假、小学期）本地算不准，而教务在页面上直接写着它认为的当前学期。
 *
 * 那张页面的表单是这样的（真页面片段）：
 * ```html
 * <select name="xnm" id="xnm" …><option value="2026" selected="selected">2026-2027</option>…</select>
 * <select name="xqm" id="xqm" …><option value="3" selected="selected">1</option>…</select>
 * ```
 * 所以读 `selected` 的那个 `<option value=…>` 就拿到了教务认的值，`<option>` 的文字还能顺手当人话标签。
 */
object SemesterForm {

    /** 教务页面上一个学年/学期选项：值是接口要的编码，标签是页面上的人话 */
    data class Option(val value: String, val label: String)

    /**
     * 取某个下拉框的内容。
     *
     * 属性写法放宽到「带引号、不带引号、单引号」三种 —— 正方的页面大多是
     * `name="xnm"`，但 `name=xnm` 这种省引号的写法真的见过（属性值里没有空格才合法），
     * 只认一种写法会让整张表单读不出来，而这里的失败表现是「界面上没有课」。
     */
    private fun selectBlock(html: String, name: String): String? {
        // 名字后面用**零宽断言**收口（`(?=["'\s>])`），不能把那个字符吃掉 ——
        // 写成 `["'\s>]` 时，`name=xnm>` 里的 `>` 会被它消费掉，后面那个
        // `[^>]*>` 就再也找不到开标签的结尾，整张表单读不出来。
        val m = Regex(
            """<select\b[^>]*?\bname\s*=\s*["']?""" + Regex.escape(name) + """(?=["'\s>])[^>]*>(.*?)</select>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        ).find(html) ?: return null
        return m.groupValues[1]
    }

    private val OPTION = Regex("""<option\b([^>]*)>(.*?)</option>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val VALUE = Regex("""value\s*=\s*["']?([^"'\s>]+)["']?""", RegexOption.IGNORE_CASE)

    /** 某个下拉框里的全部选项（顺序照页面） */
    fun options(html: String, name: String): List<Option> {
        val block = selectBlock(html, name) ?: return emptyList()
        val out = ArrayList<Option>()
        for (m in OPTION.findAll(block)) {
            val attrs = m.groupValues[1]
            val value = VALUE.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            val label = m.groupValues[2].replace("&nbsp;", " ").replace(Regex("""<[^>]+>"""), " ").trim()
            if (value.isBlank() && label.isBlank()) continue
            out.add(Option(value, label))
        }
        return out
    }

    /** 页面里被 `selected` 选中的那一项；没写 `selected` 时返回第一项（浏览器就是这么提交的） */
    fun selected(html: String, name: String): Option? {
        val block = selectBlock(html, name) ?: return null
        for (m in OPTION.findAll(block)) {
            if (Regex("""\bselected\b""", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[1])) {
                val value = VALUE.find(m.groupValues[1])?.groupValues?.get(1)?.trim().orEmpty()
                val label = m.groupValues[2].replace("&nbsp;", " ").trim()
                if (value.isNotBlank()) return Option(value, label)
            }
        }
        return options(html, name).firstOrNull { it.value.isNotBlank() }
    }

    /**
     * 把页面上的当前学年学期读成 [Semester]。
     *
     * 两个值都要**原样**（`2026` / `3`），[fallback] 的 `startDate` 保留 ——
     * 开学第一周周一只有用户自己知道，这里不去猜。
     * 读不到任何一个值就回 null（调用方继续用它的兜底），**绝不拼一个半截的学期**。
     */
    fun selectedSemester(html: String, fallback: Semester): Semester? {
        val y = selected(html, "xnm")?.value?.trim().orEmpty()
        val t = selected(html, "xqm")?.value?.trim().orEmpty()
        if (y.isBlank() || t.isBlank()) return null
        return Semester(y, t, fallback.startDate)
    }

    /** 页面上给出的学年下拉（真账号上是 2011…2031），给「手动选学期」当候选 */
    fun years(html: String): List<Option> = options(html, "xnm").filter { it.value.isNotBlank() }

    /** 页面上给出的学期下拉（3=第一学期，12=第二学期，16=第三学期） */
    fun terms(html: String): List<Option> = options(html, "xqm").filter { it.value.isNotBlank() }
}
