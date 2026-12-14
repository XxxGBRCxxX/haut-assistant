package com.haut.assistant.campus

/**
 * U校园（外研社）课程列表的**纯解析**（2026-12-14）。
 *
 * ## 端点与口径
 *
 * `POST https://ucontent.unipus.cn/api/tla/courseStudy/courseList`，请求体 `{}` 取全部，
 * 回包 `value[]` 每项关键字段（口径抄自 `projects/07-unipus-helper/protocol/U校园-全平台协议.md`
 * 的 §5.1，标注 **[实测]**）：
 *
 * ```
 * {"courseId":353892, "courseInstanceId":"course-v2:<hash>+<book>+<date>",
 *  "courseResourceId":20001217658, "resourceId":"course-v2:...",
 *  "courseName":"…", "learnState":1, "coursePcImage":"https://ucontent.cdn.unipus.cn/…png"}
 * ```
 *
 * - `courseInstanceId` 是**路径参数**，后面所有 course/api 路径都用它，所以没它的条目直接丢；
 * - `courseResourceId` 是数字串，老接口用。
 *
 * ## 为什么自己扫 JSON 而不用 org.json
 *
 * 本工程的单测开了 `returnDefaultValues = true`，`org.json` 在 JVM 里全是默认值 ——
 * 拿它解析就等于「解析逻辑一行都测不到」。这里只认**四个字符串键 + 一个整数键**，
 * 手写一个懂字符串转义的对象切分器就够，而且能在单测里跑真数据。
 *
 * ## `learnState` 只认我们知道的
 *
 * `0` = 还没开始（这个码在抓包里稳定出现）。其它值一律**不解释**：平台没公开含义，
 * 我们编一个「已完成 / 进行中」出来，用户会拿它当进度看。认不出就不印（[stateText] 回空串）。
 */
data class UnipusCourse(
    /** 数字课程号，空回 0。 */
    val courseId: Long,
    /** `course-v2:...`，路径参数；空串表示这条用不了。 */
    val instance: String,
    val name: String,
    /** 平台原始状态码；-1 = 回包里没有这个键。 */
    val learnState: Int,
    /** 封面图地址；空串表示没有。 */
    val image: String
) {
    /** 一门课一行：`大学英语（一） · 还没开始`。 */
    val line: String
        get() {
            val t = UnipusParse.stateText(learnState)
            return if (t.isBlank()) name else "$name · $t"
        }
}

object UnipusParse {

    /** 解析课程列表；回包里没有 `value` 数组就回空表（不猜、不报错）。 */
    fun courses(json: String): List<UnipusCourse> {
        if (json.isBlank()) return emptyList()
        val out = ArrayList<UnipusCourse>()
        objects(json).forEach { obj ->
            val inst = str(obj, "courseInstanceId")
            if (inst.isBlank()) return@forEach
            out.add(
                UnipusCourse(
                    courseId = num(obj, "courseId"),
                    instance = inst,
                    name = str(obj, "courseName").ifBlank { "(没有课程名)" },
                    learnState = intOr(obj, "learnState", -1),
                    image = str(obj, "coursePcImage")
                )
            )
        }
        return out
    }

    /** `learnState` → 人话。只认 0，别的回空串（见 KDoc）。 */
    fun stateText(learnState: Int): String = when (learnState) {
        0 -> "还没开始"
        else -> ""
    }

    /** 课程列表为空时说的话。[hasCookie] 用来区分「没登录」与「真没课」。 */
    fun emptyNote(hasCookie: Boolean): String = when {
        !hasCookie -> "还没登录 U校园：先到「校内网页 → 学习平台 → U校园课程」里登一次。"
        else -> "这个账号下没有课程。平台回的是空列表，不是我们没查到。"
    }

    /**
     * 把最外层那个数组里的对象一个个切出来。
     *
     * 只做到「按括号配对、跳过字符串里的括号与转义」，够用而且不会误吞。
     */
    internal fun objects(json: String): List<String> {
        val from = arrayStart(json)
        if (from < 0) return emptyList()
        val out = ArrayList<String>()
        var depth = 0
        var start = -1
        var inStr = false
        var esc = false
        var i = from
        while (i < json.length) {
            val ch = json[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    ch == '\\' -> esc = true
                    ch == '"' -> inStr = false
                }
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> {
                        if (depth == 0) start = i
                        depth += 1
                    }
                    '}' -> {
                        depth -= 1
                        if (depth == 0 && start >= 0) {
                            out.add(json.substring(start, i + 1))
                            start = -1
                        }
                        if (depth < 0) depth = 0
                    }
                }
            }
            i += 1
        }
        return out
    }

    /**
     * `"value"` 后面那个数组的 `[` 在哪。
     *
     * 为什么要先找它：整份回包本身也是一个 JSON 对象（`{"code":0,"value":[…]}`），
     * 直接从头扫括号会把**整个回包**当成一个「课程对象」，于是第一门课会把后面的
     * `courseInstanceId` 抢走 —— 曾经就是这么错的：两门课只解析出一门，名字还错位。
     */
    internal fun arrayStart(json: String): Int {
        val at = json.indexOf("\"value\"")
        if (at < 0) return -1
        var i = at + 7
        while (i < json.length) {
            val ch = json[i]
            if (ch == '[') return i
            if (ch == '}' || ch == ']') return -1
            i += 1
        }
        return -1
    }

    /** 取一个字符串值；没有、不是字符串、空串都回空串。 */
    internal fun str(obj: String, key: String): String {
        val at = obj.indexOf("\"" + key + "\"")
        if (at < 0) return ""
        var i = at + key.length + 2
        while (i < obj.length && obj[i] != ':') i += 1
        i += 1
        while (i < obj.length && obj[i].isWhitespace()) i += 1
        if (i >= obj.length || obj[i] != '"') return ""
        i += 1
        val sb = StringBuilder()
        var esc = false
        while (i < obj.length) {
            val ch = obj[i]
            if (esc) {
                sb.append(ch)
                esc = false
            } else if (ch == '\\') {
                esc = true
            } else if (ch == '"') {
                return sb.toString()
            } else {
                sb.append(ch)
            }
            i += 1
        }
        return sb.toString()
    }

    /** 取一个数字值；没有回 0。 */
    internal fun num(obj: String, key: String): Long = numberText(obj, key)?.toLongOrNull() ?: 0L

    /** 取一个整数；没有或不是数字回 [fallback]。 */
    internal fun intOr(obj: String, key: String, fallback: Int): Int =
        numberText(obj, key)?.toIntOrNull() ?: fallback

    private fun numberText(obj: String, key: String): String? {
        val at = obj.indexOf("\"" + key + "\"")
        if (at < 0) return null
        var i = at + key.length + 2
        while (i < obj.length && obj[i] != ':') i += 1
        i += 1
        while (i < obj.length && obj[i].isWhitespace()) i += 1
        val sb = StringBuilder()
        while (i < obj.length) {
            val ch = obj[i]
            if (ch.isDigit() || ch == '-' || ch == '+') {
                sb.append(ch)
                i += 1
            } else {
                break
            }
        }
        return if (sb.isEmpty()) null else sb.toString()
    }
}
