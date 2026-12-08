package com.haut.assistant.ui

import com.haut.assistant.data.model.InfoPage
import kotlin.math.roundToInt

/**
 * 「我的信息」这一页的取值规则。
 *
 * ## 为什么单独抽一层纯逻辑
 * 教务回的个人信息页形态很不整齐：同一件事有时是一张两列的表、有时是四列并排的表
 * （一行里塞两组「标签 值」），有时干脆是一句「姓名：张三」的段落；标签本身还会写成
 * 拼音（`xm` / `xh` / `bjmc`）或带上后缀（「学院名称」）。这些判据要是写在
 * Composable 里，就只能靠在模拟器上肉眼看，改一个字都得重新装一遍包。
 * 抽到这里之后，全部规则都能用纯 JVM 单测钉住（见 `ProfileDetailTextTest`）。
 *
 * ## 三条不肯让步的规矩
 * 1. **认不出来就回空串**，绝不回一个像样的默认值 —— 界面上「教务没给」和
 *    「教务给了但读不出来」都要靠空串来表达，凭空补一个「暂无」会把两件事混成一件。
 * 2. **同一个标签只认第一次出现的值**：教务页面上「姓名」可能出现在好几处，
 *    后出现的多半是表头或经办人，覆盖成后面的会让界面出现两个不一致的值。
 * 3. **中文姓名与英文名是两件事**（2026-10-13 真账号实测：同一个人同时有
 *    `XM=王晗宁` 与 `YWXM=Wang Hanning`）。「姓名」这一栏**只放中文姓名**，
 *    拼音/英文一律单独占「英文名」那一行 —— 拿拼音当姓名显示，用户会以为
 *    自己名字被写错了。
 *
 * 本文件**零 android 依赖**（只用到数据模型与同包的 [profileSyncText]）。
 */
object ProfileDetailText {

    // ---------------------------------------------------------------- 字段提取

    /**
     * 把一页教务信息里能成对的东西拉成「标签 → 值」，顺序即页面上出现的顺序。
     *
     * 认三种形态：
     *   · `rows` 里**恰好 2 列**的行：`[0]` 是标签、`[1]` 是值；
     *   · `rows` 里**恰好 4 列**的行：拆成 `[0] to [1]` 与 `[2] to [3]` 两组；
     *   · `paragraphs` 里形如「标签：值」的行（半角冒号与全角「：」都认）。
     *
     * 其余列数的行**一律不动**（1 列是纯文本、3 列以上分不清哪一列才是值，
     * 硬猜会把说明文字当成字段名）。标签与值都做 trim，任一为空就丢掉这一项。
     */
    fun fields(page: InfoPage): List<Pair<String, String>> {
        val out = LinkedHashMap<String, String>()

        for (row in page.rows) {
            when (row.size) {
                2 -> putPair(out, row[0], row[1])
                4 -> {
                    putPair(out, row[0], row[1])
                    putPair(out, row[2], row[3])
                }
            }
        }

        for (line in page.paragraphs) {
            val kv = splitPair(line) ?: continue
            putPair(out, kv.first, kv.second)
        }

        return out.entries.map { it.key to it.value }
    }

    /**
     * 页面上那些**不成对**的文字（不会当字段显示，但要能在「其他」里如实给出来）。
     *
     * 两种来源：只有 1 列的表格行（多半是页面上的说明句），以及不像「标签：值」的段落。
     * 同一句话只留第一次；空的一律丢。**认不出的东西不许悄悄扔掉** ——
     * 教务在这一页写了什么，用户就该看到什么。
     */
    fun looseTexts(page: InfoPage): List<String> {
        val out = ArrayList<String>()
        for (row in page.rows) {
            if (row.size != 1) continue
            val t = row[0].trim()
            if (t.isNotEmpty() && t !in out) out.add(t)
        }
        for (line in page.paragraphs) {
            val t = line.trim()
            if (t.isEmpty()) continue
            if (splitPair(t) != null) continue
            if (t !in out) out.add(t)
        }
        return out
    }

    /** 写进字典。空标签、空值丢掉；同一标签只留第一次。 */
    private fun putPair(out: LinkedHashMap<String, String>, label: String, value: String) {
        val k = label.trim()
        val v = value.trim()
        if (k.isEmpty() || v.isEmpty()) return
        val old = out[k]
        if (old == null) {
            out[k] = v
            return
        }
        // 这个标签已经占着了。只有一种情况允许换掉它：**旧的那份是「标签词当值」的垃圾**、
        // 而新的这份是正经值。教务页面上的表格里就有 `姓名 | 拼音` 这种打印表头
        // （2026-12 的真账号数据），它会把后面那份真正的「姓名：王晗宁」顶掉
        // —— 所以要让它让位；但也不能直接把它丢掉，旧版式（值都在散段里、不写标签）
        // 全靠这一行才知道有「姓名」这个栏目（见 [grouped]）。
        if (isNameLabel(old) && !isNameLabel(v)) out[k] = v
    }

    /**
     * 把一句「标签：值」拆开；不是这种句子就回 null。
     *
     * 冒号两种都认（教务的页面上半角与全角混着用）。**冒号在最前面也算认不出**
     * （`idx <= 0`）：那种句子是正文里的列表项，不是字段。
     */
    private fun splitPair(line: String): Pair<String, String>? {
        val full = line.indexOf('：')
        val half = line.indexOf(':')
        val idx = when {
            full < 0 -> half
            half < 0 -> full
            else -> if (full < half) full else half
        }
        if (idx <= 0) return null
        val k = line.substring(0, idx).trim()
        val v = line.substring(idx + 1).trim()
        if (k.isEmpty() || v.isEmpty()) return null
        return k to v
    }

    // ---------------------------------------------------------------- 取某一项

    /**
     * 按候选标签名取值，取不到回**空串**。
     *
     * 两级匹配：**先完全相等，再退一步按包含**。先是完全相等很要紧 ——
     * 页面上同时有「学院」和「学院名称」时，候选名单里写「学院」必须拿到
     * 「学院」那一行，按包含匹配会先撞上「学院名称」。
     *
     * 比较时忽略大小写与**所有空白**（教务的标签里有「学 号」这种排版空格），
     * 所以 `pick(fields, " xh ")` 与 `pick(fields, "XH")` 都能拿到同一个值。
     */
    fun pick(fields: List<Pair<String, String>>, vararg names: String): String =
        match(fields, names.toList())?.second ?: ""

    /** 取「命中的那一对」。返回它而不是只返回值，是为了让 [otherFields] 知道原标签。 */
    private fun match(
        fields: List<Pair<String, String>>,
        names: List<String>
    ): Pair<String, String>? = findRow(fields, names) { true }

    /**
     * 按候选标签名找**第一对满足 [accept] 的**标签值。两级匹配的次序与 [match] 一致。
     *
     * [accept] 是用来分开「姓名」与「姓名拼音」的：两行的标签都含「姓名」，
     * 只有看值长什么样才知道哪一行是中文姓名（见 [looksChineseName]）。
     */
    private fun findRow(
        fields: List<Pair<String, String>>,
        names: List<String>,
        accept: (String) -> Boolean
    ): Pair<String, String>? {
        val wanted = names.map { norm(it) }.filter { it.isNotEmpty() }
        if (wanted.isEmpty() || fields.isEmpty()) return null

        // 一级：完全相等。候选名的先后就是优先级
        for (n in wanted) {
            for (f in fields) {
                if (norm(f.first) == n && accept(f.second)) return f
            }
        }
        // 二级：包含。教务有些页面的标签是「学生姓名（曾用名）」这种带后缀的写法。
        // 但**别人**的姓名不算（`高中班主任姓名`、`监护人1姓名`、家长/父亲/母亲…）：
        // 那些行上的值是另一个人的名字，认成学生的就会写进账号资料。
        for (n in wanted) {
            for (f in fields) {
                if (!norm(f.first).contains(n) || isOtherPersonLabel(f.first)) continue
                if (accept(f.second)) return f
            }
        }
        return null
    }

    /** 这一行的标签说的是**别人**的姓名（班主任、监护人、家长……），不能当成学生自己的 */
    private fun isOtherPersonLabel(label: String): Boolean {
        val l = norm(label)
        if (l.isEmpty()) return false
        for (n in NAME_OTHER) if (l.contains(norm(n))) return true
        return false
    }

    /** 比较标签用的归一化：去掉所有空白字符、统一成小写。 */
    private fun norm(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (!c.isWhitespace()) sb.append(c.lowercaseChar())
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- 姓名与拼音

    /** 姓名一栏的两个值。**「姓名」永远是中文姓名，拼音/英文只进 [english]**。 */
    data class Names(val chinese: String, val english: String) {
        val isEmpty: Boolean get() = chinese.isEmpty() && english.isEmpty()
    }

    /** 中文姓名可能挂的标签（`xm` 就是教务 JSON 里那个「姓名」字段） */
    private val NAME_CN = listOf("姓名", "学生姓名", "姓名中文", "xm")

    /** 英文名 / 拼音可能挂的标签（教务 JSON 里 `YWXM` = 英文姓名） */
    private val NAME_EN = listOf("英文名", "英文姓名", "姓名拼音", "xmpy", "ywxm", "拼音")

    /**
     * 标签里带这些词的，写的是**别人**的姓名 —— 班主任、监护人、家长、父亲、母亲……
     *
     * 真账号的学籍页上就有「高中班主任姓名：刘君侠」与「监护人1姓名：何凤霞」两行：
     * 标签里都含「姓名」，只按包含匹配就会把班主任的名字当成学生的中文姓名写进账号资料
     * （2026-12-15 在模拟器上真看到标题变成「刘君侠」）。
     *
     * **「曾用名」不在这里**：`学生姓名（曾用名）` 写的是学生本人以前的名字，是正经的姓名栏
     * 型（单测 `pick 完全相等落空时退一步按包含` 钉着这一条）。
     */
    private val NAME_OTHER = listOf("班主任", "监护人", "家长", "父亲", "母亲", "联系人")

    /** 学年写法（`2026-2027`），用来认教务页面上那种整张下拉框的选项表 */
    private val YEAR_RE = Regex("""\d{4}-\d{4}""")

    /**
     * 这串字看起来是不是一个**中文姓名**。
     *
     * 判据：2 个以上汉字（允许姓名里的间隔号 `·`、`•` 与空格），整串不超过 12 个字符，
     * 且**不含汉字以外的字母/数字**。名字里带生僻字、复姓、少数民族姓名都在这个范围里；
     * `Wang Hanning`、`wanghanning`、`2021001` 一律不是。
     *
     * 短了不行（1 个字多半是把「姓名」这两个字本身当成了值），长了也不行
     * （教务页面上的整句话不能当名字）。
     *
     * **还有一道闸门**：值本身如果就是「姓名」「拼音」「英文名」这类**标签词**，一律不算名字。
     * 真账号的学籍页表格里就有一行是 `姓名 | 拼音`（教务那张打印表头），少这道闸门就会把
     * 「拼音」当成学生的中文姓名写进账号资料，用户看到的名字就成了「拼音」。
     */
    fun looksChineseName(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 12) return false
        if (isNameLabel(t)) return false
        var han = 0
        for (c in t) {
            when {
                c in '\u4e00'..'\u9fff' -> han++
                c == '·' || c == '•' || c.isWhitespace() -> {
                    // 姓名的间隔号与空格，不算错
                }
                else -> return false
            }
        }
        return han >= 2
    }

    /**
     * 这串字看起来是不是一个**英文名/拼音**。
     *
     * 判据：只有英文字母与 `空格 . - ' ,`，且字母至少 2 个。这样 `Wang Hanning`
     * 与 `zhang san` 都算，而纯数字的学号、`13800000000` 这种不算
     * （它们不该被摆到「英文名」那一行上）。
     */
    fun looksEnglishName(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        var letters = 0
        for (c in t) {
            when {
                c in 'a'..'z' || c in 'A'..'Z' -> letters++
                c == ' ' || c == '.' || c == '-' || c == '\'' || c == ',' -> {
                    // 英文名里常见的分隔符
                }
                else -> return false
            }
        }
        return letters >= 2
    }

    /**
     * 拆出「中文姓名」与「英文名」。
     *
     * 先按**值长什么样**分别找：中文姓名只在看起来像中文姓名的值里挑，
     * 英文名只在看起来像英文名的值里挑。这样「姓名 = 王晗宁」与
     * 「姓名拼音 = Wang Hanning」两行会各归各位，而不会因为标签里都含「姓名」
     * 就把拼音当成姓名（那正是用户报的「昵称显示成拼音」）。
     *
     * 两个值理论上一样时只留中文那一个（英文名再显示一遍是废话）。
     */
    fun namesOf(fields: List<Pair<String, String>>): Names {
        var cn = findRow(fields, NAME_CN, ::looksChineseName)?.second ?: ""
        var en = findRow(fields, NAME_EN, ::looksEnglishName)?.second ?: ""
        if (en.isEmpty()) {
            val hit = findRow(fields, NAME_CN, ::looksEnglishName)
            if (hit != null) en = hit.second
        }
        if (cn.isEmpty()) {
            val hit = findRow(fields, NAME_EN, ::looksChineseName)
            if (hit != null) cn = hit.second
        }
        cn = cn.trim()
        en = en.trim()
        if (en == cn) en = ""
        return Names(cn, en)
    }

    /**
     * 这一页里的中文姓名与英文名。
     *
     * 先按「标签 + 值的形状」在表格行里认（[namesOf]）；行里认不出，再按散段的**学号锚点**认
     * （[namesByParagraphs]）。真账号的学籍页正是后者：它的表格里只有一带而过的
     * 「姓名 | 拼音」这一行（教务那张打印表头），真正的姓名躺在散段里（`学号 → 王晗宁 → Wang Hanning`）。
     *
     * [studentNo] 是**本机账号里存着的学号**，用来当锚点；不给就只认「姓名」这个标签。
     */
    fun names(page: InfoPage, studentNo: String = ""): Names {
        val byRows = namesOf(fields(page))
        if (byRows.chinese.isNotEmpty()) return byRows
        val byParas = namesByParagraphs(page, studentNo)
        if (byParas.chinese.isEmpty()) return byRows
        return Names(byParas.chinese, byRows.english.ifEmpty { byParas.english })
    }

    /**
     * 从散段里认姓名。学籍卡有两种排版，都按教务自己的写法认，**不做任何猜测**：
     *  · 一段里就带着值（`姓名：王晗宁`、`姓名拼音：Wang Hanning`，半角/全角冒号都认）——
     *    2026-12 的真账号页面是这种；
     *  · 标签自己单独成段（某一段正好是「姓名」），或某一段与本机账号存着的学号**逐字相同**，
     *    它**紧后面**那一段就是姓名。
     *
     * 锚点必须是**这个账号自己的学号**，不能是「任何一串数字」——后者会把手机号、
     * 家长电话后面的学校名当成姓名（教务那一页里手机号、中学名都排在学号后面）。
     * 标签说的是**别人**的一律不当（`高中班主任姓名：刘君侠`、`监护人1姓名：何凤霞`，
     * 判据见 [NAME_OTHER]：真账号上就是这么把班主任的名字错写成过学生姓名）。
     * 英文名分两处找：先看「英文名/姓名拼音」这类标签那一行（同一段或紧后面那一段），
     * 再退回看紧跟在中文姓名后面的那一段。
     * 认不出就回空串：宁可让标题退回学号，也绝不把「拼音」这种标签本身当名字
     * （真账号上就是这么写进去过一次，见 [looksChineseName] 里那道闸门）。
     */
    fun namesByParagraphs(page: InfoPage, studentNo: String = ""): Names {
        val lines = page.paragraphs.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Names("", "")
        val no = norm(studentNo)

        var chinese = ""
        var chineseAt = -1
        for ((i, line) in lines.withIndex()) {
            // 同一段里就写着标签与值的那种（`姓名：王晗宁`）—— 教务 2026-12 的页面正是这样，
            // 而散段里那份「姓名」标签反而不单独成段（见文件尾注的两种排版）。
            val inline = splitPair(line)
            if (inline != null && !isOtherPersonLabel(inline.first) &&
                norm(inline.first) == norm("姓名") && looksChineseName(inline.second)
            ) {
                chinese = inline.second.trim()
                chineseAt = i
                break
            }
            val isNameLabelLine = norm(line) == "姓名"
            val isStudentNoLine = no.isNotEmpty() && norm(line) == no
            if (!isNameLabelLine && !isStudentNoLine) continue
            val j = i + 1
            if (j >= lines.size || !looksChineseName(lines[j])) continue
            chinese = lines[j]
            chineseAt = j
            break
        }
        if (chinese.isEmpty()) return Names("", "")

        // 「英文名」这类标签后面挂着的那一段（标签本身绝不当值）
        for ((i, line) in lines.withIndex()) {
            val inline = splitPair(line)
            if (inline != null && !isOtherPersonLabel(inline.first) &&
                isNameLabel(inline.first) && looksEnglishName(inline.second)
            ) {
                return Names(chinese, inline.second.trim())
            }
            if (!isNameLabel(line)) continue
            val j = i + 1
            if (j < lines.size && looksEnglishName(lines[j])) return Names(chinese, lines[j])
        }
        // 其次：紧跟在中文姓名后面的那一段纯英文（学籍卡上常见的写法）
        val after = chineseAt + 1
        if (after < lines.size && looksEnglishName(lines[after])) return Names(chinese, lines[after])
        return Names(chinese, "")
    }

    /**
     * 界面上该显示的名字：**永远优先中文姓名**。
     *
     * 本机账号里存的那份（`AccountEntity.displayName`/`realName`）可能是教务回过来的
     * 英文名或姓名拼音（真账号上是 `Wang Hanning`），把它当标题显示出来，用户会以为
     * 名字被写成了拼音 —— 所以这一页里有中文姓名时就用中文姓名把它盖掉。
     *
     * 反过来，认不出中文姓名时**宁可显示拼音，也不凭空造一个名字** —— 但存着的那份要是
     * 本身就是一句标签（「拼音」），那就当没存（回空串，调用方退回学号），绝不摆到标题上。
     */
    fun displayNameOf(stored: String, chinese: String): String {
        val s = stored.trim()
        val c = chinese.trim()
        if (looksChineseName(s)) return s
        if (c.isNotEmpty()) return c
        if (isNameLabel(s)) return ""
        return s
    }

    /**
     * 界面上该显示的那一段值。
     *
     * 只有一处会改写：教务页面上的**学年下拉框**。它的值是一长串 `2026-2027 2025-2026 …`
     * （真账号 2026-12 那页上正好 16 个），那是页面的筛选条件、不是学生的资料，
     * 一排放出来要占四行。这里只说清它是个下拉框、有几个选项 ——
     * **不挑一个当「当前学年」**：select 的选项表与当前选中项从这串字里分不出来，硬认就是编。
     *
     * 其余的值一律原样返回（教务写了什么就显示什么）。
     */
    fun displayValue(value: String): String {
        val n = yearOptions(value)
        if (n < 3) return value
        return "教务这一栏是个下拉框，" + n + " 个学年可选"
    }

    /** 值里有几段 `2026-2027` 这种学年写法；≥3 段才算「下拉框的整张选项表」 */
    fun yearOptions(value: String): Int = YEAR_RE.findAll(value).count()

    /** 这一行的标签是不是「姓名」那一类（中文姓名与拼音都算） */
    private fun isNameLabel(label: String): Boolean {
        val l = norm(label)
        if (l.isEmpty()) return false
        for (n in NAME_CN) {
            val x = norm(n)
            if (l == x || l.contains(x)) return true
        }
        for (n in NAME_EN) {
            val x = norm(n)
            if (l == x || l.contains(x)) return true
        }
        return false
    }

    // ---------------------------------------------------------------- 十项基本信息

    /**
     * 基本信息要按这个顺序展示，每项后面是它的候选标签。
     *
     * 顺序是固定的（姓名、学号、班级、学院、专业、年级、入学日期、学制、培养层次、校区），
     * **不是页面上出现的顺序**：教务页面的排版各年级不一样，跟着页面走会让同一个人在
     * 不同学期看到的信息顺序不同。
     *
     * 学号那一项的候选里**故意没有「考生号」**：高考考生号与学号是两串不同的数字，
     * 拿考生号冒充学号会让用户把这个号报给老师或填进别的系统。
     */
    private val BASIC: List<Pair<String, List<String>>> = listOf(
        "姓名" to listOf("姓名", "xm", "学生姓名"),
        "学号" to listOf("学号", "xh"),
        "班级" to listOf("班级", "bjmc", "行政班"),
        "学院" to listOf("学院", "系所", "院系", "学院名称"),
        "专业" to listOf("专业", "zymc"),
        "年级" to listOf("年级", "入学年份", "年级名称"),
        "入学日期" to listOf("入学日期", "rxrq", "入学时间"),
        "学制" to listOf("学制"),
        "培养层次" to listOf("培养层次", "学历层次"),
        "校区" to listOf("校区")
    )

    /**
     * 挑出基本信息的十项，**挑不到的就不返回**（不是返回空值），并在上面 [BASIC]
     * 规定的顺序上排列。界面直接按返回的列表画行，不用再做判断。
     *
     * 「姓名」那一项走 [names]（先看表格行、再看散段的学号锚点）：**只有中文姓名才摆在这一栏**。
     * 教务只给了拼音（`Wang Hanning`）时这一项**干脆不出现** ——
     * 宁可少一行，也不能把拼音当成用户的名字。
     */
    fun basicFields(page: InfoPage, studentNo: String = ""): List<Pair<String, String>> {
        val all = fields(page)
        val ns = names(page, studentNo)
        val out = ArrayList<Pair<String, String>>(BASIC.size)
        for ((label, names) in BASIC) {
            if (label == "姓名") {
                if (ns.chinese.isNotEmpty()) out.add(label to ns.chinese)
                continue
            }
            val hit = match(all, names) ?: continue
            out.add(label to hit.second)
        }
        return out
    }

    /**
     * 剩下的字段，供「全部字段」折叠区用。顺序仍是 [fields] 的顺序。
     *
     * 遮蔽范围有两层：调用方给的 [shown] 里的标签，**加上** [BASIC] 那十项实际
     * 命中的原标签。第二层是必须的 —— 教务把姓名写成 `xm` 时，[shown] 里是中文
     * 「姓名」，只按 [shown] 过滤会让同一个值在折叠区里再出现一次，用户会以为
     * 教务给了两个姓名。
     */
    fun otherFields(page: InfoPage, shown: List<Pair<String, String>>): List<Pair<String, String>> {
        val all = fields(page)
        val hidden = HashSet<String>()
        for (p in shown) hidden.add(norm(p.first))
        for ((_, names) in BASIC) {
            val hit = match(all, names) ?: continue
            hidden.add(norm(hit.first))
        }
        for (row in all) {
            if (isNameLabel(row.first)) hidden.add(norm(row.first))
        }
        return all.filter { norm(it.first) !in hidden }
    }

    // ---------------------------------------------------------------- 按栏目分组

    /**
     * 详细页上的栏目分组。**顺序就是展示顺序**，也决定了认不出归属的字段落到哪一组。
     *
     * 「其他」必须存在且排在最后：教务的字段名各年级都不一样，认不出的**一律进这里**，
     * 不许悄悄丢掉（用户看详细页就是为了看全）。
     */
    enum class Cat(val title: String) {
        BASIC("基本信息"),
        SCHOOL("学籍信息"),
        CONTACT("联系方式"),
        FAMILY("家庭成员"),
        OTHER("其他")
    }

    /**
     * 联系方式的关键词。**排在家庭成员前面**是有意的：「家庭住址」「家庭电话」
     * 属于联系方式，而「家庭成员」才是人 —— 按「家庭」两个字一锅端会把两者混在一起。
     */
    private val CAT_CONTACT = listOf(
        "电话", "手机", "邮箱", "邮件", "地址", "住址", "邮编", "微信", "qq", "QQ",
        "联系人", "紧急", "通讯", "联系方式", "mail", "tel", "phone", "mobile"
    )

    /** 家庭成员的关键词 */
    private val CAT_FAMILY = listOf(
        "家庭", "父亲", "母亲", "监护人", "亲属", "成员", "父母", "兄弟", "姐妹",
        "子女", "配偶", "爷爷", "奶奶", "外公", "外婆", "family", "father", "mother"
    )

    /** 学籍信息的关键词 */
    private val CAT_SCHOOL = listOf(
        "学籍", "学制", "培养层次", "学历", "培养方式", "学习形式", "入学", "毕业",
        "学院", "院系", "系所", "院", "专业", "班级", "年级", "校区", "辅导员",
        "班主任", "教学班", "学位", "主修", "辅修", "bjmc", "zymc", "yxmc", "rxrq"
    )

    /** 基本信息的关键词 */
    private val CAT_BASIC = listOf(
        "姓名", "英文名", "拼音", "性别", "出生", "生日", "年龄", "民族", "政治面貌",
        "籍贯", "身份证", "证件", "考生号", "准考证", "考生", "学号", "照片", "头像",
        "曾用名", "身高", "体重", "血型", "健康状况", "婚姻", "xm", "xh", "xb",
        "csrq", "mz", "zzmm", "sfzh", "ywxm", "xmpy"
    )

    /**
     * 一个栏目名属于哪一组（**纯查表**，不联网、不看页面）。
     *
     * 判定顺序：联系方式 → 家庭成员 → 学籍信息 → 基本信息 → 其他。
     * 先查前两个是为了让「家庭地址」与「家庭成员」各归各位；
     * 兜底是 [Cat.OTHER]，**没有「认不出就丢掉」这个选项**。
     */
    fun categoryOf(label: String): Cat {
        val l = norm(label)
        if (l.isEmpty()) return Cat.OTHER
        if (hit(l, CAT_CONTACT)) return Cat.CONTACT
        if (hit(l, CAT_FAMILY)) return Cat.FAMILY
        if (hit(l, CAT_SCHOOL)) return Cat.SCHOOL
        if (hit(l, CAT_BASIC)) return Cat.BASIC
        return Cat.OTHER
    }

    private fun hit(label: String, keys: List<String>): Boolean {
        for (k in keys) {
            val x = norm(k)
            if (x.isNotEmpty() && label.contains(x)) return true
        }
        return false
    }

    /**
     * 一组栏目。[rows] 是「标签 → 值」，[texts] 是组里那些不成对的整句话
     * （只有 [Cat.OTHER] 会拿到它们）。
     */
    data class Group(
        val cat: Cat,
        val rows: List<Pair<String, String>>,
        val texts: List<String>
    ) {
        val isEmpty: Boolean get() = rows.isEmpty() && texts.isEmpty()
    }

    /**
     * 把一整页按栏目切好，**认不出的进 [Cat.OTHER] 而不是被丢掉**，
     * 空组不出现在结果里（界面上也就不画一个空标题）。
     *
     * 姓名那一栏在这里被重新排过：页面上「姓名」与「姓名拼音」两行会被合成
     * 「姓名 = 中文姓名」「英文名 = 拼音」两行，**顺序仍按第一行姓名出现的位置**。
     */
    fun grouped(page: InfoPage, studentNo: String = ""): List<Group> {
        val raw = fields(page)
        val ns = names(page, studentNo)

        val display = ArrayList<Pair<String, String>>(raw.size + 2)
        var nameDone = false
        for (row in raw) {
            if (isNameLabel(row.first)) {
                if (!nameDone) {
                    nameDone = true
                    if (ns.chinese.isNotEmpty()) display.add("姓名" to ns.chinese)
                    if (ns.english.isNotEmpty()) display.add("英文名" to ns.english)
                    // 中文姓名与英文名**一样都没认出来**时原样留下这一行：
                    // 名字类栏目也是教务写的内容，认不出就丢会让人以为教务没给。
                    if (ns.chinese.isEmpty() && ns.english.isEmpty()) display.add(row)
                }
                continue
            }
            display.add(row)
        }

        val buckets = HashMap<Cat, MutableList<Pair<String, String>>>()
        for (row in display) {
            buckets.getOrPut(categoryOf(row.first)) { ArrayList() }.add(row)
        }

        val loose = looseTexts(page)
        val out = ArrayList<Group>(Cat.values().size)
        for (cat in Cat.values()) {
            val rows: List<Pair<String, String>> = buckets[cat] ?: emptyList()
            val texts = if (cat == Cat.OTHER) loose else emptyList<String>()
            if (rows.isEmpty() && texts.isEmpty()) continue
            out.add(Group(cat, rows, texts))
        }
        return out
    }

    // ---------------------------------------------------------------- 散段的形状判据

    /**
     * 散段里认出来的**一项**：归哪一组、贴什么标签、值是什么。
     *
     * [cat] 是**显式给定**的，不再过 [categoryOf]：这里的标签有一半是这一层自己起的名
     * （「注册情况」「考生类别」这类教务栏位名），拿它们去查关键词表会落到「其他」，
     * 反而把已经确认下来的项降级。
     */
    data class Mark(val cat: Cat, val label: String, val value: String)

    /**
     * 「一条一类」的标签：这一页里出现一次就够了（姓名、学院、身份证号…）。
     *
     * 带标签的行里已经有同名栏目时，散段里那一条**不再挂同一个标签**，免得页面上出现
     * 两行都叫「学院」；但它的值不许丢 —— 值跟前一行不一样的，原样进「其他」的文字里。
     * 会重复出现的（「人名」「电话」）不在这里，它们各自编号。
     */
    private val SINGLE_LABELS = setOf(
        "姓名", "英文名", "学号", "身份证号", "出生日期", "性别", "国籍", "民族",
        "政治面貌", "学籍状态", "培养层次", "学院", "专业", "班级", "毕业中学",
        "培养方式", "学生类别", "注册情况", "考试类型", "考生类别"
    )

    /** 常见姓氏的头一个字：只用来判断「两三个汉字的一段像不像人名」 */
    private const val SURNAMES =
        "王李张刘陈杨黄赵周吴徐孙胡朱高林何郭马罗梁宋郑谢韩唐冯于董程曹袁邓许傅沈曾" +
            "彭吕苏卢蒋蔡贾丁魏薛叶阎余潘杜戴夏钟汪田任姜范方石姚谭廖邹熊金陆郝孔白崔" +
            "康毛邱秦江史顾侯邵孟龙万段雷钱汤黎温樊葛"

    /** 学历层次：**整串相等**才算（「本科」是，「普通本科生」不是） */
    private val DEGREES = listOf("本科", "专科", "高职", "硕士", "博士", "研究生")

    /** 身份证校验位：前 17 位加权和模 11 的余数，对上这一个字符（GB 11643） */
    private const val ID_CODE = "10X98765432"

    /** 身份证前 17 位的加权因子（GB 11643） */
    private val ID_WEIGHT = intArrayOf(7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2)

    /**
     * 这串字是不是一个**校验位算得过**的 18 位身份证号。
     *
     * 判据有两条，缺一不可：17 位数字 + 1 位数字或 X；**加权和模 11 的校验位对得上**。
     * 只数位数是不够的 —— 学籍页上还有 12 位的学号、14 位的考生号，光看长短很容易把
     * 考生号当成身份证号贴出去，而这两串号码的用途完全不同。校验位算得过，才敢标「身份证号」。
     */
    fun looksIdCard(text: String): Boolean = idCardDay(text).isNotEmpty()

    /**
     * 身份证里嵌着的那一天（`yyyy-MM-dd`）。
     *
     * 不是 18 位、校验位算不过、或者嵌进去的「年月日」根本不像日期（月份 13、年份 0000），
     * 一律回空串 —— 这一层**不修也不猜**，宁可当它不是一个身份证号。
     */
    fun idCardDay(text: String): String {
        val t = text.trim()
        if (t.length != 18) return ""
        for (i in 0 until 17) if (t[i] !in '0'..'9') return ""
        val last = t[17]
        if (last !in '0'..'9' && last != 'X' && last != 'x') return ""
        var sum = 0
        for (i in 0 until 17) sum += (t[i] - '0') * ID_WEIGHT[i]
        if (ID_CODE[sum % 11] != last.uppercaseChar()) return ""
        return dayOf(t.substring(6, 14))
    }

    /**
     * 把 `2008-03-06` / `20080306` / `2008年3月6日` / `2008/3/6` 都读成 `yyyy-MM-dd`。
     *
     * 认法：先把数字切成 1 段或 3 段（`20080306` 是一段 8 位，其余是「年 月 日」三段），
     * 再检查年份落在 1900..2100、月份 1..12、日 1..31。**不做日历级校验**（不查 2 月有没有
     * 29 天）：那属于「较真」而不属于「确认」，教务真写了 2 月 30 日，我们也只该照抄。
     * 认不出回空串。
     */
    fun dayOf(text: String): String {
        val groups = numGroups(text)
        val y: Int
        val m: Int
        val d: Int
        if (groups.size == 1 && groups[0].length == 8) {
            val g = groups[0]
            y = g.substring(0, 4).toIntOrNull() ?: return ""
            m = g.substring(4, 6).toIntOrNull() ?: return ""
            d = g.substring(6, 8).toIntOrNull() ?: return ""
        } else if (groups.size == 3) {
            if (groups[0].length != 4) return ""
            y = groups[0].toIntOrNull() ?: return ""
            m = groups[1].toIntOrNull() ?: return ""
            d = groups[2].toIntOrNull() ?: return ""
        } else {
            return ""
        }
        if (y < 1900 || y > 2100) return ""
        if (m !in 1..12) return ""
        if (d !in 1..31) return ""
        return y.toString() + "-" + twoOf(m) + "-" + twoOf(d)
    }

    /** 把这串字里的数字按「连续的数字」切成几段（`2008-03-06` → 2008 / 03 / 06） */
    private fun numGroups(text: String): List<String> {
        val out = ArrayList<String>(3)
        val sb = StringBuilder(8)
        for (c in text) {
            if (c in '0'..'9') {
                sb.append(c)
            } else if (sb.isNotEmpty()) {
                out.add(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun twoOf(n: Int): String = if (n < 10) "0" + n else n.toString()

    /**
     * 11 位手机号：全数字、以 1 开头、第二位在 3..9。
     *
     * 判据里**不含「是不是本人那个号」** —— 教务那一页上有本人手机号、也有家长电话，
     * 长得分不出来，所以这一层只敢标「电话」，不敢标「本人电话」（见 [marks] 的 KDoc）。
     */
    fun looksPhone(text: String): Boolean {
        val t = text.trim()
        if (t.length != 11) return false
        if (t[0] != '1') return false
        if (t[1] !in '3'..'9') return false
        for (c in t) if (c !in '0'..'9') return false
        return true
    }

    /** 二级学院名：以「学院」或「学部」结尾。**「中学」不算**（毕业中学也这么结尾，别混） */
    fun looksCollege(text: String): Boolean {
        val t = text.trim()
        if (t.length < 4 || t.length > 24) return false
        return t.endsWith("学院") || t.endsWith("学部")
    }

    /**
     * 专业名：一串名字后面挂着一对括号，括号里是**至少 4 位数字**的代码，
     * 例如 `材料科学与工程(0107010)`。括号必须在整串最后，括号前必须有名字。
     * 半角 `()` 与全角 `（）` 都认。
     */
    fun looksMajor(text: String): Boolean {
        val t = text.trim()
        if (t.length < 6 || t.length > 40) return false
        var open = -1
        var close = -1
        for (i in t.indices) {
            val c = t[i]
            if ((c == '(' || c == '（') && open < 0) open = i
            if (c == ')' || c == '）') close = i
        }
        if (open <= 0 || close != t.length - 1) return false
        val code = t.substring(open + 1, close)
        if (code.length < 4) return false
        for (c in code) if (c !in '0'..'9') return false
        return true
    }

    /**
     * 班级名：2~8 个汉字后面**直接**跟 4~6 位数字并且就此结束，例如 `材料2606`。
     * 纯数字（`2026`、`2601`）不是班级名 —— 教务那一页上单蹦的数字太多了，
     * 认不出是什么意思就让它留在「其他」里。
     */
    fun looksClassName(text: String): Boolean {
        val t = text.trim()
        if (t.length < 6 || t.length > 14) return false
        var i = 0
        while (i < t.length && t[i] in '\u4e00'..'\u9fff') i++
        if (i < 2 || i > 8) return false
        val tail = t.substring(i)
        if (tail.length !in 4..6) return false
        for (c in tail) if (c !in '0'..'9') return false
        return true
    }

    /** 毕业中学 / 某某学校：以「中学」或「学校」结尾的整段 */
    fun looksMiddleSchool(text: String): Boolean {
        val t = text.trim()
        if (t.length < 4 || t.length > 30) return false
        return t.endsWith("中学") || t.endsWith("学校")
    }

    /** 民族：2~6 个汉字且以「族」结尾（`汉族`、`维吾尔族`）。标签词「民族」本身不算 */
    fun looksEthnic(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 2..6) return false
        if (t == "民族") return false
        if (!t.endsWith("族")) return false
        for (c in t) if (c !in '\u4e00'..'\u9fff') return false
        return true
    }

    /** 政治面貌：教务这一栏的写法里都带「团员」「党员」「群众」这三个词之一 */
    fun looksPolitical(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 20) return false
        return t.contains("团员") || t.contains("党员") || t.contains("群众")
    }

    /**
     * 两三个汉字、并且**头一个字是常见姓氏**的一段，才当成一个「人名」。
     *
     * 为什么非要姓氏这一道闸门：学籍页上「正常生」也是三个汉字，「陕西」是两个字，
     * 只按字数判断会把学籍状态写成一个人名。姓氏表判据不完美，但**判错的方向是安全的**：
     * 认不出来就不标，那一段照样原样出现在「其他」里。
     *
     * 这一层**只说「这是一个人的名字」，不说「这是谁」** —— 教务那一页里那几个名字
     * （家长、联系人）都没有称谓，所以它们归「其他」，**不冒充「家庭成员」**。
     */
    fun looksPersonName(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 2..3) return false
        if (isNameLabel(t)) return false
        if (t[0] !in SURNAMES) return false
        for (c in t) if (c !in '\u4e00'..'\u9fff') return false
        return true
    }

    /** 学籍状态：教务这一栏就这几种写法 */
    private fun looksStudyState(t: String): Boolean =
        t.contains("在读") || t.contains("休学") || t.contains("退学") ||
            t.contains("保留学籍") || t.contains("毕业")

    /**
     * 教务这一页里**没写栏目名**的散段中，能确认下来的那几项。
     *
     * ## 认的判据（每一条都能在单测里单独看到正反例）
     *   · **姓名 / 英文名 / 学号**：靠教务自己的排版 —— 学号锚点（那一段与本机账号里的学号
     *     逐字相同）紧后面那一段是姓名，姓名紧后面那段纯英文是英文名（见 [namesByParagraphs]）；
     *   · **身份证号**：18 位 + 校验位算得过（[looksIdCard]）；
     *   · **出生日期**：与身份证里嵌的那一天**逐字一致**的那一段（[idCardDay]）——
     *     教务那一页上还有别的日期（入学日期），它们长得和生日一模一样，只按形状分不出谁是谁，
     *     所以**只有能被身份证交叉验证的那一个**才敢标「出生日期」；
     *   · **电话**：11 位手机号的形状（[looksPhone]）。教务没写这是谁的号，所以按页面顺序
     *     编号（一个号就写「电话」，多个号写「电话 1」「电话 2」）；
     *   · **性别 / 国籍 / 民族 / 政治面貌**：整串就是「男」「女」「中华人民共和国」，
     *     或以「族」结尾、或以「团员/党员/群众」为词（[looksEthnic] / [looksPolitical]）；
     *   · **学院 / 专业 / 班级 / 毕业中学**：各自的形状判据（[looksCollege] / [looksMajor] /
     *     [looksClassName] / [looksMiddleSchool]）；
     *   · **培养层次 / 培养方式 / 学生类别 / 注册情况 / 学籍状态 / 考试类型 / 考生类别**：
     *     教务这一栏的固定说法（本科 / 非定向 / 普通本科生 / 已报到已注册 / 在读 / 普通高考 / 城市应届）；
     *   · **人名**：两三个汉字且头一个字是姓氏（[looksPersonName]）——只进「其他」。
     *
     * ## 认不出来的一律不碰
     * 返回的列表里**只有确认下来的项**，其余散段由 [looseTexts] 原样带进「其他」。
     * 形状含糊的（单蹦的数字、日期、`居民身份证`、`正常生`）一个标签都不贴 ——
     * 贴错比不贴更糟：用户会把错的当成教务给的。
     */
    fun marks(page: InfoPage, studentNo: String = ""): List<Mark> {
        val lines = page.paragraphs.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val ns = namesByParagraphs(page, studentNo)
        val no = norm(studentNo)
        val born = birthdayFromId(lines)
        val phones = ArrayList<String>(2)
        for (l in lines) if (looksPhone(l) && l !in phones) phones.add(l)
        val out = ArrayList<Mark>(lines.size)
        for (l in lines) {
            val m = markOf(l, ns, no, born, phones)
            if (m != null) out.add(m)
        }
        return out
    }

    /** 这一页里第一张**校验位算得过**的身份证中嵌着的那一天；一张都没有就回空串 */
    private fun birthdayFromId(lines: List<String>): String {
        for (l in lines) {
            val d = idCardDay(l)
            if (d.isNotEmpty()) return d
        }
        return ""
    }

    private fun markOf(
        line: String,
        ns: Names,
        no: String,
        born: String,
        phones: List<String>
    ): Mark? {
        // 1) 姓名 / 英文名 / 学号：全靠教务自己的排版（学号锚点）
        if (ns.chinese.isNotEmpty() && line == ns.chinese) return Mark(Cat.BASIC, "姓名", line)
        if (ns.english.isNotEmpty() && line == ns.english) return Mark(Cat.BASIC, "英文名", line)
        if (no.isNotEmpty() && norm(line) == no) return Mark(Cat.BASIC, "学号", line)
        // 2) 号码与日期：形状 + 校验能确认的
        if (idCardDay(line).isNotEmpty()) return Mark(Cat.BASIC, "身份证号", line)
        if (born.isNotEmpty() && line == born) return Mark(Cat.BASIC, "出生日期", line)
        if (looksPhone(line)) {
            val at = phones.indexOf(line)
            val label = if (phones.size <= 1) "电话" else "电话 " + (at + 1)
            return Mark(Cat.CONTACT, label, line)
        }
        // 3) 名称类：先排掉会被「人名」误抢的那些固定说法，再按形状判
        if (line == "男" || line == "女") return Mark(Cat.BASIC, "性别", line)
        if (line == "中华人民共和国" || line == "中国") return Mark(Cat.BASIC, "国籍", line)
        if (looksEthnic(line)) return Mark(Cat.BASIC, "民族", line)
        if (looksPolitical(line)) return Mark(Cat.BASIC, "政治面貌", line)
        if (looksStudyState(line)) return Mark(Cat.SCHOOL, "学籍状态", line)
        if (line in DEGREES) return Mark(Cat.SCHOOL, "培养层次", line)
        if (looksCollege(line)) return Mark(Cat.SCHOOL, "学院", line)
        if (looksMajor(line)) return Mark(Cat.SCHOOL, "专业", line)
        if (looksClassName(line)) return Mark(Cat.SCHOOL, "班级", line)
        if (looksMiddleSchool(line)) return Mark(Cat.SCHOOL, "毕业中学", line)
        if (line.contains("定向")) return Mark(Cat.SCHOOL, "培养方式", line)
        if (line.contains("本科生") || line.contains("专科生")) {
            return Mark(Cat.SCHOOL, "学生类别", line)
        }
        if (line.contains("注册") || line.contains("报到")) return Mark(Cat.SCHOOL, "注册情况", line)
        if (line.contains("高考") || line.contains("单招") || line.contains("对口")) {
            return Mark(Cat.SCHOOL, "考试类型", line)
        }
        if (line.endsWith("应届") || line.endsWith("往届")) return Mark(Cat.SCHOOL, "考生类别", line)
        if (looksPersonName(line)) return Mark(Cat.OTHER, "人名", line)
        return null
    }

    /**
     * 生日：**先看教务自己写了标签的那一行**（「出生日期」「出生年月」「生日」），
     * 再看身份证里嵌的那八个数字。两处都认不出就回空串 —— 界面上那一行干脆不出现，
     * 不拿「—」冒充。
     */
    fun birthday(page: InfoPage): String {
        val all = fields(page)
        val hit = findRow(all, listOf("出生日期", "出生年月", "生日", "出生", "csrq")) {
            dayOf(it).isNotEmpty()
        }
        if (hit != null) return dayOf(hit.second)
        for (row in all) {
            val d = idCardDay(row.second)
            if (d.isNotEmpty()) return d
        }
        return birthdayFromId(page.paragraphs.map { it.trim() })
    }

    /**
     * 学号：只认**这一页自己写着**的 —— 带「学号」标签的一行，或者与本机账号里那个学号
     * 逐字相同的散段。都认不出就回空串：账号里存着的学号不能冒充「这一页给的学号」。
     */
    fun studentNumberOf(page: InfoPage, studentNo: String = ""): String {
        val hit = findRow(fields(page), listOf("学号", "xh")) { it.trim().isNotEmpty() }
        val v = hit?.second?.trim() ?: ""
        if (v.isNotEmpty()) return v
        val no = norm(studentNo)
        if (no.isEmpty()) return ""
        for (l in page.paragraphs) if (norm(l) == no) return studentNo.trim()
        return ""
    }

    /**
     * 页首那一块要显眼的四项：**姓名 / 英文名 / 出生日期 / 学号**，按这个顺序。
     *
     * 次序是固定的（不跟页面走），而且**认不出来的那一项根本不在返回的列表里** ——
     * 界面上也就不会画一个只有标签的空行。
     */
    fun headline(page: InfoPage, studentNo: String = ""): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(4)
        val ns = names(page, studentNo)
        if (ns.chinese.isNotEmpty()) out.add("姓名" to ns.chinese)
        if (ns.english.isNotEmpty()) out.add("英文名" to ns.english)
        val day = birthday(page)
        if (day.isNotEmpty()) out.add("出生日期" to day)
        val no = studentNumberOf(page, studentNo)
        if (no.isNotEmpty()) out.add("学号" to no)
        return out
    }

    /**
     * 详细页真正用的分组：**带标签的行 + 散段里认出来的标注**合成的整页栏目。
     *
     * 与 [grouped] 的区别只有一处：那一版只看「成对的行 / 段落」，这一版还把 [marks]
     * 在散段里认出来的项补进它们该在的组里（教务的学籍卡正是这样：表格里只有一张
     * 打印表头，真内容全是没标签的散段）。
     *
     * 三条不肯让步的规矩：
     * 1. **行优先**：同一个标签行里已经有了，散段那一条就不再加（不会出现两个「学院」）；
     * 2. **一项都不丢**：散段里没认出来的，原样进 [Cat.OTHER] 的 [Group.texts]；
     *    已经被当成某个字段显示过的**不再重复显示**一遍；
     * 3. **空组不画**：结果里只保留真有内容的组，顺序与 [Cat.values] 一致。
     */
    fun profileGroups(page: InfoPage, studentNo: String = ""): List<Group> {
        val raw = fields(page)
        val ns = names(page, studentNo)

        val display = ArrayList<Pair<String, String>>(raw.size + 4)
        var nameDone = false
        for (row in raw) {
            if (isNameLabel(row.first)) {
                if (!nameDone) {
                    nameDone = true
                    if (ns.chinese.isNotEmpty()) display.add("姓名" to ns.chinese)
                    if (ns.english.isNotEmpty()) display.add("英文名" to ns.english)
                    if (ns.chinese.isEmpty() && ns.english.isEmpty()) display.add(row)
                }
                continue
            }
            display.add(row)
        }

        val seenLabels = HashSet<String>()
        val seenValues = HashSet<String>()
        for (p in display) {
            seenLabels.add(norm(p.first))
            seenValues.add(norm(p.second))
        }

        val buckets = LinkedHashMap<Cat, MutableList<Pair<String, String>>>()
        for (cat in Cat.values()) buckets[cat] = ArrayList()
        for (p in display) buckets.getValue(categoryOf(p.first)).add(p)

        // 标签被占用的那些值**不能就地丢掉**：值不一样时当原样文字留着，最后并进「其他」
        val leftover = ArrayList<String>()
        for (m in marks(page, studentNo)) {
            val key = norm(m.label)
            val v = norm(m.value)
            if (v.isNotEmpty() && seenValues.contains(v)) continue
            if (SINGLE_LABELS.contains(key) && seenLabels.contains(key)) {
                // 行里已经有同名的栏目：这一条不再挂同一个标签，值原样留着（不丢）
                if (v.isNotEmpty()) leftover.add(m.value)
                seenValues.add(v)
                continue
            }
            // 会重复出现的标签（「人名」「电话」）自己编号，免得几行长得一模一样
            var label = m.label
            var n = 1
            while (seenLabels.contains(norm(label))) {
                n++
                label = m.label + " " + n
            }
            seenLabels.add(norm(label))
            seenValues.add(v)
            buckets.getValue(m.cat).add(label to m.value)
        }

        val texts = ArrayList<String>()
        for (t in looseTexts(page)) {
            if (seenValues.contains(norm(t))) continue
            texts.add(t)
        }
        texts.addAll(leftover)

        val out = ArrayList<Group>(Cat.values().size)
        for (cat in Cat.values()) {
            val rows: List<Pair<String, String>> = buckets.getValue(cat)
            val groupTexts = if (cat == Cat.OTHER) texts else emptyList<String>()
            if (rows.isEmpty() && groupTexts.isEmpty()) continue
            out.add(Group(cat, rows, groupTexts))
        }
        return out
    }

    /**
     * 「教务没写栏目名」那句说明。
     *
     * 一项都没认出来就回空串（界面上不画那一行）；有认出来的才说清**这些标签是我们按形状认的**，
     * 不是教务写的 —— 用户看到「身份证号」这种标签时会以为教务就是这么写的。
     */
    fun marksNote(marks: List<Mark>): String {
        if (marks.isEmpty()) return ""
        return "教务这一页有 " + marks.size +
            " 项没写栏目名，是按号码和名称的形状认出来的；认不出的原样放在「其他」里。"
    }

    /** 同 [marksNote]，自己从页面上取一遍标注 —— 界面那一层只传页面与学号。 */
    fun marksNote(page: InfoPage, studentNo: String = ""): String =
        marksNote(marks(page, studentNo))

    /**
     * 「三种没内容」要分开说（不许都说成「暂无数据」）：
     *   · 没登录教务；
     *   · 登录了，但教务那一页回来就是空的；
     *   · 登录了、页面也回来了，却一条字段都没读出来（多半是页面结构变了）。
     */
    fun emptyReason(loggedIn: Boolean, page: InfoPage?): String = when {
        !loggedIn -> "还没有登录教务系统，登录之后才能从教务拉这一页。"
        page == null ->
            "教务那边这一页是空的：返回来的 HTML 里什么都没有。点右上角的刷新可以再试一次。"
        else ->
            "教务这一页回来了，但一条字段都没读出来（页面结构可能变了）。点右上角的刷新可以再试一次。"
    }

    /**
     * 「这一页是什么、从哪儿来的」一行。
     *
     * 教务没给页面标题时**如实说没给**，不拿路径或「学生信息」编一个标题出来。
     * 拉到的时间由 [freshnessText] 单独说，这一行不重复。
     */
    fun sourceLine(page: InfoPage): String {
        val t = page.title.trim()
        return if (t.isEmpty()) {
            "来源：教务系统里的学籍信息页（教务没给页面标题），本机只缓存一份、不上传。"
        } else {
            "来源：教务系统里的「" + t + "」，本机只缓存一份、不上传。"
        }
    }

    // ---------------------------------------------------------------- 文案

    /**
     * 「这份数据是什么时候拉的」。
     *
     * [fetchedAt] 不大于 0 表示本机压根没拉过这一页，如实说「还没有拉取过」；
     * 其余情况**直接复用个人主页那套相对时间口径**（[profileSyncText]）——
     * 两处各写一套的话，同一时刻在一个页面上会显示「刚刚」、在另一个页面上显示
     * 「1 分钟前」，用户会以为是两个不同的数据。
     */
    fun freshnessText(fetchedAt: Long, now: Long): String =
        if (fetchedAt <= 0L) "还没有拉取过" else profileSyncText(fetchedAt, now)

    /**
     * 照片那一行说明。
     *
     * [hasPhoto] 指这台手机上到底有没有拿到教务的照片文件；[saved] 指用户有没有
     * 把它存成本机头像。**没有照片时不论 [saved] 是什么都说没有照片** ——
     * 照片文件被清掉之后还说「已经存成本机头像」是句错话。
     */
    fun photoHint(hasPhoto: Boolean, saved: Boolean): String = when {
        !hasPhoto -> "教务没有给照片"
        saved -> "已经存成本机头像"
        else -> "这张照片是教务里的入学照片"
    }
}

/**
 * 头像裁剪的**纯数学**：把「正方形框 + 缩放 + 拖动」换算成「原图上的哪一块」。
 *
 * ## 为什么单独放一层
 * 裁剪那一步只要算错一个像素，用户就会得到一张错位的头像；而手势本身在模拟器上
 * 很难一点点试。所以这一层只做加减乘除、**不碰 Bitmap 也不碰 Compose**，
 * 由 `PhotoCropTest` 钉住（边界、四角、缩放后的取值都要能被验到）。
 *
 * ## 坐标约定
 * `box` 是屏幕上的正方形框边长（像素）；`scale` 是图片显示出来的缩放倍数
 * （[minScale] 是刚好铺满框的那个倍数，再小就会露出白边）；`dx`/`dy` 是图片
 * **相对居中位置**的平移量（像素，向右/向下为正）。
 */
object PhotoCrop {

    /** 最多放大到「刚好铺满」的多少倍（再大都是在放大马赛克，没有意义） */
    const val MAX_ZOOM_FACTOR: Float = 6f

    /** 把「原图上的哪一块」拿去裁成正方形 */
    data class Src(val left: Int, val top: Int, val size: Int)

    /** 刚好铺满正方形框所需的缩放（长边贴住框，短边溢出） */
    fun minScale(imgW: Int, imgH: Int, box: Int): Float {
        if (imgW <= 0 || imgH <= 0 || box <= 0) return 1f
        val fx = box.toFloat() / imgW.toFloat()
        val fy = box.toFloat() / imgH.toFloat()
        return if (fx > fy) fx else fy
    }

    /** 用户捏出来的倍率夹到「至少铺满、最多 [MAX_ZOOM_FACTOR] 倍铺满」之间 */
    fun clampScale(scale: Float, minScale: Float): Float {
        if (minScale <= 0f) return 1f
        val hi = minScale * MAX_ZOOM_FACTOR
        return when {
            scale.isNaN() -> minScale
            scale < minScale -> minScale
            scale > hi -> hi
            else -> scale
        }
    }

    /**
     * 一个方向上的平移量不能被拖出图外：图片在该方向的显示长度是 [drawSize]，
     * 允许的偏移就是 `±(drawSize - box) / 2`；图比框还小（不该发生）时只能是 0。
     */
    fun clampOffset(offset: Float, drawSize: Float, box: Float): Float {
        val room = (drawSize - box) / 2f
        if (room <= 0f) return 0f
        return when {
            offset.isNaN() -> 0f
            offset < -room -> -room
            offset > room -> room
            else -> offset
        }
    }

    /**
     * 正方形框里现在是原图上的哪一块。
     *
     * 换算方式：先由 `dx`/`dy` 反推框中心落在原图的哪个像素上，再按缩放算出框
     * 对应的原图边长，最后把左上角夹进图内（夹住之后不会越界，也不会凭空缩小）。
     */
    fun cropSource(imgW: Int, imgH: Int, box: Int, scale: Float, dx: Float, dy: Float): Src {
        if (imgW <= 0 || imgH <= 0 || box <= 0) return Src(0, 0, 0)
        val s = if (scale <= 0f || scale.isNaN()) minScale(imgW, imgH, box) else scale
        val side = box / s
        val cx = imgW / 2f - dx / s
        val cy = imgH / 2f - dy / s
        var left = cx - side / 2f
        var top = cy - side / 2f
        val maxLeft = imgW - side
        val maxTop = imgH - side
        if (left < 0f) left = 0f
        if (top < 0f) top = 0f
        if (left > maxLeft) left = if (maxLeft < 0f) 0f else maxLeft
        if (top > maxTop) top = if (maxTop < 0f) 0f else maxTop
        // 取整要四舍五入，不能直接截断：框比原图大时的倍数常带浮点误差
        // （240 / 2.4f = 99.99999604），截断会把「整张图」裁成 99 像素、
        // 右边和下边各丢一条像素的细边。四舍五入后 ±1 像素以内，与框对得上。
        var size = side.roundToInt()
        if (size < 1) size = 1
        if (size > imgW) size = imgW
        if (size > imgH) size = imgH
        var l = left.toInt()
        var t = top.toInt()
        if (l + size > imgW) l = imgW - size
        if (t + size > imgH) t = imgH - size
        if (l < 0) l = 0
        if (t < 0) t = 0
        return Src(l, t, size)
    }

    /** 存起来的那张正方形头像的边长：不放大、最长边不超过 [maxSide] */
    fun outSize(size: Int, maxSide: Int): Int {
        if (size <= 0) return 0
        if (maxSide <= 0) return size
        return if (size > maxSide) maxSide else size
    }

    /**
     * 解码原图时该用几倍降采样（1 表示不降）。
     *
     * 头像是要落盘的小图，把一张 4000×3000 的原图整张解进内存没有必要，
     * 也容易在低端机上 OOM。取 2 的幂次、让长边**不超过 [maxSide] 的两倍**
     * （两倍是为了裁剪时还有余量，最后一次缩放交给 [outSize]）。
     */
    fun sampleSize(imgW: Int, imgH: Int, maxSide: Int): Int {
        if (imgW <= 0 || imgH <= 0 || maxSide <= 0) return 1
        val long = if (imgW > imgH) imgW else imgH
        var sample = 1
        while (long / (sample * 2) >= maxSide) sample *= 2
        return sample
    }
}
