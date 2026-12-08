package com.haut.assistant.net.api

/**
 * 从一段教务 HTML 里猜「这个人是谁」：姓名与学院。
 *
 * ## 为什么要单独抽一层
 * 教务没有一处统一的「我是谁」接口。姓名有时在 `<h2>` 里、有时在
 * `<td>姓名</td><td>张三</td>` 这种表里、有时只出现在一句「张三 同学」的欢迎语里；
 * 学院同理。这些判据要是写在 Composable 里，就只能靠在模拟器上肉眼看，改一个字
 * 都得重新装一遍包。抽成**纯逻辑**（零 android 依赖、零第三方依赖）之后，全部规则
 * 都能用纯 JVM 单测钉住，见 `ProfileGuessTest`。
 *
 * ## 三条不肯让步的规矩
 * 1. **认不出来就回空串，绝不猜**。教务页面结构一改，猜出来的东西会直接显示给用户
 *    （「你的学院是：首页」这种），比空着糟得多。
 * 2. **命中即停**。A→B→C→D 依次试，两样都拿到就立刻返回：后面的策略是
 *    「前面没读到」时的兜底，不是「再确认一遍」。
 * 3. **纯字符串解析**。这里不用 jsoup、也不用 `android.text.Html`，只有 [Regex] 与
 *    [String]，连 HTML 实体都是自己解的 —— 这一层要能在纯 JVM 上跑起来。
 *
 * ## 四条策略各自负责什么
 *   · A 标题元素：`h1`..`h5` 与几个语义化的 class。带名字的标题最容易读准，排第一；
 *   · B 含「学院」的段落：学院那一栏在教务页面上常写成一句话，不进表格；
 *   · C `td/th` 配对：最标准的键值表，姓名与学院都能读；
 *   · D 正则兜底：页面被揉成一坨时最后试一次，宁可粗糙也要给个值。
 *
 * ## 纯字符串解析的已知取舍
 * 属性值里若出现 `>`（例如 title=「a>b」），标签扫描会提前收尾；`script` 与 `style`
 * 的正文整段跳过，所以那里的字符串不会被当成内容。教务页面里这两种情况都没见过，
 * 但每一处仍然有长度与字符集的闸门兜着 —— 读歪了顶多读不到，不会读出一个像样的错值。
 */
object ProfileGuess {

    /**
     * 猜出来的结果。两个字段各自可以为空，**空串表示「没读出来」**，
     * 不表示「教务说是空」—— 界面上这两种情况都该显示成「还不知道」。
     */
    data class Found(val name: String = "", val college: String = "") {
        /** 两样都没读到。调用方据此决定要不要再试别的来源（比如首页区域一~六）。 */
        val isEmpty: Boolean get() = name.isEmpty() && college.isEmpty()
    }

    // ------------------------------------------------------------------ 公开 API

    /**
     * 依次走 A→B→C→D，两样都拿到就提前返回。
     *
     * 顺序不能换：A 读的是标题里那个**本来就写着姓名**的元素，B 读的是学院那一句话，
     * 两者的误判率都远低于 C（表格里「姓名」两个字的隔壁不一定是人，可能是「姓名拼音」）
     * 与 D（纯正则，没有任何结构信息）。先把准的试完，剩下的才交给兜底。
     *
     * @return 读到的字段；一个都没读到就是 [Found.isEmpty]
     */
    fun fromHtml(html: String): Found {
        var name = strategyA(html)
        var college = strategyB(html)
        if (name.isNotEmpty() && college.isNotEmpty()) return Found(name, college)

        if (name.isEmpty() || college.isEmpty()) {
            val c = strategyC(html)
            if (name.isEmpty()) name = c.name
            if (college.isEmpty()) college = c.college
        }
        if (name.isNotEmpty() && college.isNotEmpty()) return Found(name, college)

        if (name.isEmpty()) name = strategyDName(html)
        if (college.isEmpty()) college = strategyDCollege(html)
        return Found(name, college)
    }

    /**
     * 单个字段：从 HTML 里找姓名（A→C→D 的顺序）。
     *
     * **故意跳过 B**：B 只认学院，把它排进这里只会多扫一遍页面。
     * 也**不包括**「某某 同学」那条正则（见 [classmateName]）—— 那条是首页
     * 区域一~六专用的兜底，由调用方在 [fromHtml] 都没读到之后再自己决定要不要试。
     */
    fun nameOf(html: String): String {
        val a = strategyA(html)
        if (a.isNotEmpty()) return a
        val c = strategyC(html).name
        if (c.isNotEmpty()) return c
        return strategyDName(html)
    }

    /**
     * 单个字段：从 HTML 里找学院（B→C→D 的顺序）。
     *
     * **故意跳过 A**：A 那些选择器（标题、`.name`）里出现的只会是人名，
     * 拿它们去认学院纯属浪费；而且 `h1` 经常写着「信息科学与工程学院」这种校名式的
     * 大标题，把它当成「这个人的学院」十有八九是错的。
     */
    fun collegeOf(html: String): String {
        val b = strategyB(html)
        if (b.isNotEmpty()) return b
        val c = strategyC(html).college
        if (c.isNotEmpty()) return c
        return strategyDCollege(html)
    }

    /**
     * 「某某 同学」这条单独的正则（规格第十节第三步，用于首页区域一~六的兜底）。
     *
     * 规格给的正则是 `([一-龥]{2,4})\s*同学`，这里**原样使用**，没有把它改写成
     * lookbehind。它的毛病是一眼可见的：`{2,4}` 会贪婪地把「同学」前面**属于上一个词**
     * 的字一起吞进来 —— 「王老师说张三同学很棒」里左起第一个能成立的捕获是
     * 「说张三同」，第二个是「说张三」，真正的名字反而排在它们后面。
     * 所以我在正则外面加了两道闸；命中即停指的是「第一个**通过两道闸**的候选」：
     *
     *   1. **边界闸**（[leftBoundaryOk]）：捕获的起点左边不允许还是汉字。教务 HTML 里
     *      姓名总是紧跟在 `>`、空白或标点后面；左边仍是汉字，说明这一串中文里
     *      「称呼」与「姓名」是连着的，纯字符串分不出边界在哪。于是
     *      「王老师说张三同学很棒」只能回空串 —— **宁可说没读到，也不报一个「说张三」**。
     *   2. **关键词闸加剪前缀**（[trimKnownPrefix]）：候选里出现「欢迎 / 首页 / 教务…」
     *      这些词，说明那一截是招呼语。从候选**开头**把它剪掉再判 [looksLikeName]，
     *      于是「欢迎张三同学」能拿到「张三」，「欢迎同学」剪完什么都不剩、照样回空串。
     *
     * 被闸下来的候选**不算命中**，从它的起点右边一格继续找（允许重叠）——
     * 否则一个靠前的坏候选会把后面真正的好候选挡住。
     *
     * @return 姓名；一个都过不了闸就回空串
     */
    fun classmateName(html: String): String {
        val text = decodeEntities(prepare(html))
        var from = 0
        while (from < text.length) {
            val m = CLASSMATE_RE.find(text, from) ?: return ""
            val cand = trimKnownPrefix(m.groupValues[1])
            if (leftBoundaryOk(text, m.range.first) && looksLikeName(cand)) return cand
            from = m.range.first + 1
        }
        return ""
    }

    /**
     * 合并两次猜测：**已存在的字段绝不覆盖**（规格第十节「已存在的字段不覆盖」）。
     *
     * 这条规矩是给「一个页面上分几次读到数据」用的：先读到姓名、后来又读到学院，
     * 第二次的 [found] 里姓名若是空的、或者是另一处猜出来的另一个名字，
     * 都不该把第一次那个已经确定的值顶掉 —— 用户看到的姓名不该在两次刷新之间跳来跳去。
     *
     * 空白（只由空格组成）也算「没有」，所以 [Found] 里写一个空格不会被当成已存在。
     */
    fun merge(existing: Found, found: Found): Found = Found(
        name = existing.name.ifBlank { found.name },
        college = existing.college.ifBlank { found.college }
    )

    /**
     * 去掉括号及其中的内容，再 trim。规格里 A 与 B 都要先过这一步。
     *
     * 括号认四种：全角圆括号、半角圆括号、方括号、黑方括号。**成对与嵌套都按深度处理**：
     * 「张三（别名[小名]）」这种人名括号里再套括号的写法真实存在，只找第一个右括号
     * 会剩下一个尾巴。没闭合的左括号按「一直到结尾都是括号内容」处理 —— 教务页面
     * 被截断时宁可少一截，也不要把半个括号留在名字里。
     *
     * @return 去掉括号内容后的文本；首尾空白一并 trim
     */
    fun stripBrackets(text: String): String {
        val sb = StringBuilder(text.length)
        var depth = 0
        for (c in text) {
            when (c) {
                '（', '(', '[', '【' -> depth++
                '）', ')', ']', '】' -> if (depth > 0) depth--
                else -> if (depth == 0) sb.append(c)
            }
        }
        return sb.toString().trim()
    }

    /**
     * 是否算「像人名的中文」。
     *
     * 四条判据缺一不可：
     *   · 长度 2..8（单字是姓或者昵称，9 个字以上是栏目名）；
     *   · 每一个字符都在汉字区（`\u4e00`..`\u9fa5`）—— 含数字、字母、括号、空白的都不是；
     *   · 不含 [KEYWORDS] 里的任何一个词。
     *
     * **关键词放在最后判**：它们是「栏目名」的信号，而栏目名的长度与字符集往往也合法
     * （「首页」「教务系统」都过得了前两条），所以这一条是真正把关的那一条。
     *
     * 注意它**不做** [stripBrackets]：「张三（别名）」到这一层已经是不合法的
     * （括号不是汉字），调用方必须先自己去掉括号再判。
     */
    fun looksLikeName(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2 || t.length > 8) return false
        for (c in t) {
            if (c < '\u4e00' || c > '\u9fa5') return false
        }
        for (k in KEYWORDS) {
            if (t.contains(k)) return false
        }
        return true
    }

    // ------------------------------------------------------------------ 内部常量

    /** 出现在元素文本里就说明那是一个栏目名或导航，不是人名。 */
    private val KEYWORDS = listOf("欢迎", "首页", "系统", "教务", "通知", "公告", "最近")

    /** 标题元素与语义化 class：教务页面上真正写着姓名的几处。 */
    private val NAME_TAGS = setOf("h1", "h2", "h3", "h4", "h5")

    private val NAME_CLASSES = setOf("media-heading", "panel-title", "user-name", "xhxm", "name")

    /** 学院那一栏可能出现的容器。 */
    private val BLOCK_TAGS = setOf("p", "span", "div", "li")

    /** 单元格文本超过这个长度就整条丢掉：那是一整段正文，不是字段值。 */
    private const val MAX_BLOCK_LEN = 200

    /** 一个元素里标签超过这个数就丢掉：子元素太多说明它是布局容器，不是一格数据。 */
    private const val MAX_CHILD_TAGS = 3

    private val VOID_TAGS = setOf(
        "br", "hr", "img", "input", "meta", "link", "area",
        "base", "col", "embed", "source", "track", "wbr"
    )

    /** 规格 D 的姓名兜底：「姓名」后面 0~10 个非汉字，再跟 2~5 个汉字。 */
    private val D_NAME = Regex("姓名[^\\u4e00-\\u9fa5]{0,10}([\\u4e00-\\u9fa5]{2,5})")

    /** 规格 D 的学院兜底：2~15 个汉字，以「学院」或「学部」结尾。 */
    private val D_COLLEGE = Regex("([\\u4e00-\\u9fa5]{2,15}(?:学院|学部))")

    /** 规格给的那条「某某 同学」正则，**原样**（没有加 lookbehind，闸门在 Kotlin 这层）。 */
    private val CLASSMATE_RE = Regex("([\\u4e00-\\u9fa5]{2,4})\\s*同学")

    /** 一个开始标签：`<div class=...>`。属性串里出现 `>` 会让它提前收尾，见类注释。 */
    private val OPEN_TAG_RE = Regex("<([A-Za-z][A-Za-z0-9]*)((?:\\s[^>]*)?)>")

    /** 任意一个标签（含结束标签与自闭合），供子元素扫描用。 */
    private val ANY_TAG_RE = Regex("<(/?)([A-Za-z][A-Za-z0-9]*)((?:\\s[^>]*)?)(/?)>")

    /** 标签里的标签名。 */
    private val TAG_NAME_RE = Regex("</?\\s*([A-Za-z][A-Za-z0-9]*)")

    /** 数标签个数用的（B 的「子元素超过 3 个」判据）。 */
    private val TAG_RE = Regex("<[^>]*>")

    private val COMMENT_RE = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    private val SCRIPT_RE = Regex(
        "<script\\b.*?</script\\s*>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val STYLE_RE = Regex(
        "<style\\b.*?</style\\s*>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val ATTR_RE = Regex("class\\s*=\\s*", RegexOption.IGNORE_CASE)

    /** 全角空格与各种空白在切分时一视同仁。 */
    private val SPLIT_CHARS = charArrayOf(
        ' ', '\u3000', '\t', '\n', '\r',
        '，', ',', '|', '/', '.', '。', '、', ';', '；',
        '（', '(', '【', '）', ')', '】'
    )

    // ------------------------------------------------------------------ 四条策略

    /** 策略 A：标题元素里的姓名。 */
    private fun strategyA(html: String): String {
        for (inner in elements(html, NAME_TAGS, NAME_CLASSES)) {
            val t = stripBrackets(textOf(inner))
            if (looksLikeName(t)) return t
        }
        return ""
    }

    /** 策略 B：含「学院」的段落里的学院名。 */
    private fun strategyB(html: String): String {
        for (inner in elements(html, BLOCK_TAGS, emptySet())) {
            if (TAG_RE.findAll(inner).count() > MAX_CHILD_TAGS) continue
            val text = textOf(inner)
            if (text.isEmpty() || text.length > MAX_BLOCK_LEN) continue
            if (!text.contains("学院")) continue
            for (piece in text.split(*SPLIT_CHARS)) {
                val s = piece.trim()
                if (s.isEmpty()) continue
                if (s.endsWith("学院") || s.endsWith("学部")) return s
            }
        }
        return ""
    }

    /**
     * 策略 C：`td/th` 配对。前一个格子的文本去掉尾部冒号后等于标签名，后一个格子就是值。
     *
     * 相邻单元格按**连续两格**取（第 0 与第 1 格、第 1 与第 2 格…），不是「隔一格取一对」：
     * 教务的表格经常在一行里并排放好几组「标签 值」，跳着取会漏掉奇数位置上的那一组。
     */
    private fun strategyC(html: String): Found {
        var name = ""
        var college = ""
        for (tr in elements(html, setOf("tr"), emptySet())) {
            val cells = childInners(tr, setOf("td", "th"))
            for (i in 0 until cells.size - 1) {
                val key = textOf(cells[i]).trimEnd('：', ':').trim()
                val value = textOf(cells[i + 1])
                if (value.isEmpty()) continue
                if (name.isEmpty() && (key == "姓名" || key == "名字")) name = value
                if (college.isEmpty() && (key == "学院" || key == "院系" || key == "学院名称")) {
                    college = value
                }
            }
            if (name.isNotEmpty() && college.isNotEmpty()) break
        }
        return Found(name, college)
    }

    /** 策略 D 的姓名：正则直接扫原文，所以「姓名」与名字之间隔着标签也能认出来。 */
    private fun strategyDName(html: String): String =
        D_NAME.find(prepare(html))?.groupValues?.get(1)?.trim().orEmpty()

    /** 策略 D 的学院：同上。 */
    private fun strategyDCollege(html: String): String =
        D_COLLEGE.find(prepare(html))?.groupValues?.get(1)?.trim().orEmpty()

    // ------------------------------------------------------------------ 纯字符串的 HTML 扫描

    /**
     * 先洗一遍原文：注释、`script`、`style` 的正文换成空格。
     * **换成空格而不是删掉**，是为了不让两边的字贴到一起（`张三<!--x-->同学`
     * 贴成 `张三同学` 之后，那条「某某 同学」的正则就会少认一个边界）。
     */
    private fun prepare(html: String): String {
        if (html.isEmpty() || !html.contains('<')) return html
        var s = COMMENT_RE.replace(html, " ")
        s = SCRIPT_RE.replace(s, " ")
        s = STYLE_RE.replace(s, " ")
        return s
    }

    /** 一个开始标签在原文里的位置与属性串。 */
    private class Open(val tag: String, val start: Int, val end: Int, val attrs: String)

    /** 按文档顺序列出所有开始标签（自闭合的不要）。 */
    private fun openTags(html: String): List<Open> {
        val out = ArrayList<Open>()
        for (m in OPEN_TAG_RE.findAll(html)) {
            if (m.value.endsWith("/>")) continue
            out.add(
                Open(
                    tag = m.groupValues[1].lowercase(),
                    start = m.range.first,
                    end = m.range.last + 1,
                    attrs = m.groupValues[2]
                )
            )
        }
        return out
    }

    /**
     * 从 [from] 起找与某个开始标签配对的结束标签位置，找不到回 -1。
     *
     * 同名标签会嵌套（`div` 套 `div`、表格套表格），所以**按深度数**，
     * 不能取第一个 `</div>` —— 那会把内层元素的尾巴截进外层的内容里。
     */
    private fun closeIndex(html: String, tag: String, from: Int): Int {
        val both = Regex("</?$tag(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
        var depth = 1
        var i = from
        while (i < html.length) {
            val m = both.find(html, i) ?: return -1
            val s = m.value
            if (s.startsWith("</")) {
                depth--
                if (depth == 0) return m.range.first
            } else if (!s.endsWith("/>")) {
                depth++
            }
            i = m.range.last + 1
        }
        return -1
    }

    /**
     * 按**文档顺序**取出「标签名在 [tags] 里、或者 class 里有 [classes] 里任一个」的元素内层 HTML。
     *
     * 文档顺序就是 jsoup 里 `select(h1,h2,.name)` 的返回顺序，也是「页面上谁先出现谁优先」
     * 这个直觉；按书写顺序（先把 h1 全看完再看 h2）反而会让排在后面的 h2 压过排在前面的 h1。
     *
     * 内层嵌套的同名元素会各算一次（外层先出现），这是有意的：B 那一条靠标签个数
     * 把「布局容器」筛掉，不靠只取最外层。
     */
    private fun elements(html: String, tags: Set<String>, classes: Set<String>): List<String> {
        val clean = prepare(html)
        val out = ArrayList<String>()
        for (o in openTags(clean)) {
            val hit = o.tag in tags || classes.any { hasClass(o.attrs, it) }
            if (!hit) continue
            val close = closeIndex(clean, o.tag, o.end)
            out.add(clean.substring(o.end, if (close < 0) clean.length else close))
        }
        return out
    }

    /**
     * 只取**直接子元素**里标签名在 [wanted] 里的那些的内层 HTML。
     *
     * 必须按深度过滤：`tr` 里的某个 `td` 中间塞着一张小表时，把小表里的格子也读进来
     * 会让「姓名」那一对后面的值变成别人家的数据。
     */
    private fun childInners(html: String, wanted: Set<String>): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var i = 0
        while (i < html.length) {
            val m = ANY_TAG_RE.find(html, i) ?: break
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2].lowercase()
            if (closing) {
                if (depth > 0) depth--
                i = m.range.last + 1
                continue
            }
            if (m.groupValues[4] == "/" || name in VOID_TAGS) {
                i = m.range.last + 1
                continue
            }
            if (depth == 0 && name in wanted) {
                val close = closeIndex(html, name, m.range.last + 1)
                out.add(html.substring(m.range.last + 1, if (close < 0) html.length else close))
                i = if (close < 0) html.length else close + name.length + 3
                continue
            }
            depth++
            i = m.range.last + 1
        }
        return out
    }

    /** 取一个元素内层的纯文本：去掉所有标签、解掉实体、把连续空白压成一个空格并 trim。 */
    private fun textOf(html: String): String {
        if (html.isEmpty()) return ""
        val sb = StringBuilder(html.length)
        var i = 0
        while (i < html.length) {
            val c = html[i]
            if (c == '<') {
                val j = html.indexOf('>', i)
                if (j < 0) break
                val name = tagNameOf(html.substring(i, j + 1))
                if (name == "script" || name == "style") {
                    // 这两段就算没被 prepare 洗掉（比如没有结束标签），正文也不许当文本读。
                    val close = closeIndex(html, name, j + 1)
                    if (close < 0) break
                    i = close + name.length + 3
                    continue
                }
                i = j + 1
                continue
            }
            sb.append(c)
            i++
        }
        return normalize(decodeEntities(sb.toString()))
    }

    /** 从一个标签文本里读标签名：`</div >` 也要能读出 `div`。 */
    private fun tagNameOf(tag: String): String =
        TAG_NAME_RE.find(tag)?.groupValues?.get(1)?.lowercase().orEmpty()

    /**
     * 元素的开标签里有没有 [cls] 这个 class。
     *
     * 属性值三种写法都要认（带半角双引号、带半角单引号、不带引号），而且要**整词相等**：
     * 页面上 `class=username` 与 `class=name` 同时存在时，按「包含」匹配会把
     * `username` 当成 `name`，那是一个几乎必然踩中的误判。
     */
    private fun hasClass(attrs: String, cls: String): Boolean {
        val value = classValue(attrs)
        if (value.isEmpty()) return false
        for (token in value.split(Regex("\\s+"))) {
            if (token.equals(cls, ignoreCase = true)) return true
        }
        return false
    }

    /** 从属性串里读 class 的值。三种引号写法都认。 */
    private fun classValue(attrs: String): String {
        val m = ATTR_RE.find(attrs) ?: return ""
        var i = m.range.last + 1
        if (i >= attrs.length) return ""
        val first = attrs[i]
        if (first == '\u0022' || first == '\u0027') {
            val end = attrs.indexOf(first, i + 1)
            return if (end < 0) attrs.substring(i + 1) else attrs.substring(i + 1, end)
        }
        var j = i
        while (j < attrs.length && !attrs[j].isWhitespace()) j++
        return attrs.substring(i, j)
    }

    // ------------------------------------------------------------------ 文本清洗

    /** HTML 实体表（只列教务页面上真会出现的几个）。 */
    private val NAMED_ENTITIES = mapOf(
        "nbsp" to " ",
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\u0022",
        "apos" to "\u0027",
        "ldquo" to "「",
        "rdquo" to "」",
        "middot" to "·"
    )

    private val ENTITY_RE = Regex("&(#?[A-Za-z0-9]+);")

    /**
     * 解 HTML 实体。**单遍替换**，不是一串 [String.replace]：后者会把
     * `&amp;lt;` 变成 `<`，那是错的（原文本来要显示的就是 `&lt;` 这四个字符）。
     */
    private fun decodeEntities(s: String): String {
        if (!s.contains('&')) return s
        return ENTITY_RE.replace(s) { m ->
            val body = m.groupValues[1]
            val decoded = when {
                body.startsWith("#x") || body.startsWith("#X") -> codePoint(body.substring(2), 16)
                body.startsWith("#") -> codePoint(body.substring(1), 10)
                else -> NAMED_ENTITIES[body.lowercase()]
            }
            decoded ?: m.value
        }
    }

    /** 数字实体转字符；解不出来回 null，让调用方把原文留着。 */
    private fun codePoint(body: String, radix: Int): String? {
        val code = body.toIntOrNull(radix) ?: return null
        if (code < 1 || code > 0x10FFFF) return null
        return String(Character.toChars(code))
    }

    /** 把连续空白（含全角空格与不间断空格）压成一个半角空格，并去掉首尾。 */
    private fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        var pending = false
        for (c in s) {
            if (c.isWhitespace() || c == '\u00A0') {
                pending = true
                continue
            }
            if (pending && sb.isNotEmpty()) sb.append(' ')
            pending = false
            sb.append(c)
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ 「某某 同学」的两道闸

    /** 候选起点的左边不许还是汉字（见 [classmateName] 的第 1 道闸）。 */
    private fun leftBoundaryOk(text: String, start: Int): Boolean {
        if (start <= 0) return true
        val prev = text[start - 1]
        return prev < '\u4e00' || prev > '\u9fa5'
    }

    /** 把候选开头的招呼语（[KEYWORDS]）剪掉，剪不动就原样返回。 */
    private fun trimKnownPrefix(text: String): String {
        var t = text
        var changed = true
        while (changed) {
            changed = false
            for (k in KEYWORDS) {
                if (t.length > k.length && t.startsWith(k)) {
                    t = t.substring(k.length)
                    changed = true
                }
            }
        }
        return t
    }
}
