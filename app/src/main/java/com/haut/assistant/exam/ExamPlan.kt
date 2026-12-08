package com.haut.assistant.exam

/**
 * 「考试安排」这件事的纯逻辑：把教务那一页表格变成一组稳定的指纹、算清哪几条是
 * **新出现的**、写出人能读的一句话。
 *
 * **不 import 任何 Android 类** —— 这一层是 JVM 单测能直接钉死的部分；
 * 拿会话、发通知、写偏好在 [ExamCheck] 里。
 *
 * ## 为什么存「指纹」而不是把考试解析成对象
 * 各学校考试页的栏目名、栏数、有没有座位号都不一样，教务每学期还可能改版。
 * 硬解析成 `Exam(科目, 时间, 地点)` 一旦对不上就会**悄悄少报**（少的那一栏正好是考场），
 * 而用户真正要的只是「有没有新的」。
 * 所以这一层只做两件不会误伤的事：把每一行**原样压平**当身份，再比集合 ——
 * 认不出的行照样进指纹（它是不是考试由教务的页面决定，不由我们的正则决定）。
 */
object ExamPlan {

    /** 指纹里字段之间的分隔符：用不可见字符，避免与正文里那串「·」混起来 */
    private const val FIELD = "\u0001"

    /** 通知正文里最多逐条列出几条考试，多出来的只报个数 */
    const val MAX_LISTED = 3

    /** 一条考试：`key` 是身份（写进偏好），`text` 是给人看的那句话 */
    data class Item(val key: String, val text: String)

    /** 连续空白（含换行与制表符）收成一个空格时用的正则 */
    private val SPACES = Regex("\\s+")

    /** 压平一格：换行与连续空白都收成一个空格，首尾不留 */
    fun flat(s: String): String = s.replace(SPACES, " ").trim()

    /** 一行的指纹：把非空的格子按顺序连起来（空串表示这一行什么都没有） */
    fun rowKey(cells: List<String>): String =
        cells.map { flat(it) }.filter { it.isNotEmpty() }.joinToString(FIELD)

    /** 一行的正文：格子用「·」连起来，给人看 */
    fun rowText(cells: List<String>): String =
        cells.map { flat(it) }.filter { it.isNotEmpty() }.joinToString(" · ")

    /**
     * 一整页 → 考试条目，按教务给的顺序，**不排序**（通知里照教务的读法讲最自然）。
     *
     * - 表头（栏目名）如果原样出现在 `rows` 里，**不算一条考试**：那是每页都有的栏名
     * - 空行不算
     * - 同一行重复出现只留一条（一门课有时挂在两张表里）
     * - `rows` 一条都没有就是**真的没有考试**。函数签名里那个 `paragraphs` 只用来给界面
     *   写说明（「这一学期的考试还没排出来」那种），**绝不折算成考试**：
     *   2026-10-15 真账号上验过，教务那一页直接 GET 回来的是查询表单，
     *   表单里 21 个学年、3 个学期的 option 会变成 4 条「段落」，把它们当考试上报
     *   等于凭空告诉用户「教务出了 4 条新考试安排」，而一条考试都没有。
     */
    fun items(headers: List<String>, rows: List<List<String>>, paragraphs: List<String>): List<Item> {
        val head = rowKey(headers)
        val out = LinkedHashMap<String, Item>()
        for (r in rows) {
            val key = rowKey(r)
            if (key.isEmpty()) continue
            if (head.isNotEmpty() && key == head) continue
            if (out.containsKey(key)) continue
            out[key] = Item(key, rowText(r))
        }
        return out.values.toList()
    }

    /** 写偏好用：一行一个指纹 */
    fun encode(items: List<Item>): String = items.joinToString("\n") { it.key }

    /**
     * 读偏好：**空串 = 从没检查过**（回 null），不是「检查过、一条都没有」。
     * 这个区别正是第一次检查要不要通知的分界（见 [check]）。
     */
    fun decode(text: String): Set<String>? {
        if (text.isBlank()) return null
        return text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /**
     * 上一次的指纹 + 上一次检查的时刻 → 这一轮比对的参照集合。
     *
     * - 时刻是 0（这台机器从没查过）⇒ 回 `null` = 第一次，只记指纹、不通知
     * - 时刻有值但指纹是空串 ⇒ 回**空集合** = 「上次查了，教务里一条考试都没有」
     *
     * 为什么不能只看指纹串：一条考试都没有时存下来的指纹**就是空串**
     * （[com.haut.assistant.data.prefs.Prefs.setExamSeen] 干脆把那条记录删掉，
     * [decode] 于是回 null），而空串同时又是「从没查过」的写法。只看指纹串的话，
     * 「装完之后教务才排出第一条考试」会被当成第一次检查 —— 只记下来、不通知，
     * 而用户永远收不到那一条，正是这个功能存在的意义。所以「查没查过」必须看时刻。
     */
    fun seenBefore(encoded: String, checkedAt: Long): Set<String>? =
        if (checkedAt <= 0L) null else decode(encoded) ?: emptySet()

    /**
     * 一次比对的结果。
     *
     * @param first 这一轮是不是**第一次**检查（偏好里还没有指纹）
     * @param fresh 比上次多出来的那些，保持现在这一份的顺序
     * @param total 现在教务里一共有多少条
     */
    data class Check(val first: Boolean, val fresh: List<Item>, val total: Int)

    /**
     * 比一次。
     *
     * 第一次（[first]）**不报「新的」**：装完应用第一次检查时，教务里已有的十几条
     * 全都是「没见过」的，按指纹比会把它们统统当成新考试推一条通知 —— 那是骚扰，
     * 而且用户会说「我早就知道要考这些」。第一次只把指纹记下来。
     */
    fun check(seen: Set<String>?, now: List<Item>): Check {
        val fresh = if (seen == null) emptyList() else now.filter { it.key !in seen }
        return Check(first = seen == null, fresh = fresh, total = now.size)
    }

    /** 通知标题 */
    fun titleText(count: Int): String =
        if (count == 1) "教务出了 1 条新的考试安排" else "教务出了 $count 条新的考试安排"

    /**
     * 通知正文：逐条列最多 [MAX_LISTED] 条，多的报个数，末尾写清去哪儿看。
     * 一条正文都不许出现半角双引号（工程约定），所以引号一律用「」。
     */
    fun bodyText(fresh: List<Item>, total: Int): String {
        if (fresh.isEmpty()) return ""
        val head = fresh.take(MAX_LISTED).joinToString("；") { it.text }
        val more = if (fresh.size > MAX_LISTED) "；另有 ${fresh.size - MAX_LISTED} 条" else ""
        return head + more + "。这一页现在一共 $total 条，在「个人主页 → 考试安排」里能看全。"
    }

    /** 界面上一行说明：这一轮检查到了什么（没检查到也要说清为什么） */
    fun noteText(checked: Boolean, fresh: Int, total: Int, why: String): String {
        if (!checked) return why
        if (total == 0) return "这次查了教务的考试安排：教务说这一学期还没排考（0 条）"
        if (fresh == 0) return "这次检查教务的考试安排里有 $total 条，没有新的"
        return "这次检查到 $fresh 条新的考试安排（一共 $total 条）"
    }
}
