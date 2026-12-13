package com.haut.assistant.campus

import org.json.JSONArray
import org.json.JSONObject

/**
 * 刷题宝典的**题库模型与判分**（2026-12-13，用户要求做成应用内的页，不再跳网页）。
 *
 * 题库文件就是站点 `tiku/app/assets/builtin/` 目录下的 JSON 那一份，字段与协议文档第 9 篇
 * （`tiku.bank/1`）一致；这里只做「读进来、判对错」两件事，**不改题库格式**。
 *
 * ## 五种题型与判分
 *
 * | type | 答案形态 | 判分 |
 * | --- | --- | --- |
 * | `single` | `"A"` | 选中集合与答案完全相等 |
 * | `multiple` | `"ABD"` | 完全相等 = 对；真子集 = 半对；其余 = 错 |
 * | `judge` | `"T"` / `"F"` | 相等 |
 * | `blank` | `blanks: [["3"],["e"]]`（每个空可有多个可接受写法） | 逐空比，全对 / 半对 / 全错 |
 * | `short` | `answer: ["…"]` | **不自动判**，交回「自己对照」——见 [Verdict.REVIEW] |
 *
 * `short` 不算分的理由：简答题的参考答案常常是「步骤 + 结论」的整段文字，
 * 用字符串相等去判会把对的判成错的，比不判更糟。界面上把参考答案摊开让人自己比。
 *
 * ## 填空题的归一化
 * 全角转半角、去掉所有空白、英文小写、去掉中文句号与英文句点结尾。
 * 只做这些 —— 再往深做（单位换算、等价式）就会开始「猜」，猜错比不判更伤人。
 */
object TikuBank {

    data class Opt(val key: String, val text: String)

    data class Q(
        val id: String,
        val type: String,
        val stem: String,
        val options: List<Opt> = emptyList(),
        val answer: List<String> = emptyList(),
        val blanks: List<List<String>> = emptyList(),
        val analysis: String = "",
        val score: Int = 0,
        val chapter: String = "",
        val tags: List<String> = emptyList()
    )

    /** 题库清单里的一条（`manifest.json`）。 */
    data class Bank(val id: String, val name: String, val subject: String, val n: Int, val file: String)

    data class Loaded(val name: String, val subject: String, val questions: List<Q>)

    enum class Verdict { CORRECT, PARTIAL, WRONG, REVIEW, UNANSWERED }

    /** 题库短名：去掉括号里的版本、去掉「期末复习题库」这类尾巴，标题栏放得下。 */
    fun shortName(name: String): String {
        val cut = name
            .replace(Regex("（[^）]*）"), "")
            .replace("期末复习题库", "")
            .replace("十讲作业题库", "")
            .replace("复习题库", "")
            .replace("题库", "")
            .removeSuffix("期末")
            .trim()
        return cut.ifBlank { name }
    }

    /** 类型显示名，界面与统计共用一份。 */
    fun typeLabel(type: String): String = when (type) {
        "single" -> "单选"
        "multiple" -> "多选"
        "judge" -> "判断"
        "blank" -> "填空"
        "short" -> "简答"
        else -> type
    }

    fun banks(manifestJson: String): List<Bank> {
        val arr = runCatching { JSONArray(manifestJson) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Bank>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val file = o.optString("file")
            if (id.isBlank() || file.isBlank()) continue
            out += Bank(
                id = id,
                name = o.optString("name").ifBlank { id },
                subject = o.optString("subject"),
                n = o.optInt("n", 0),
                file = file
            )
        }
        return out
    }

    fun load(bankJson: String): Loaded? {
        val o = runCatching { JSONObject(bankJson) }.getOrNull() ?: return null
        val arr = o.optJSONArray("questions") ?: return null
        val qs = ArrayList<Q>(arr.length())
        for (i in 0 until arr.length()) {
            val q = arr.optJSONObject(i) ?: continue
            qs += question(q, i)
        }
        return Loaded(
            name = o.optString("name").ifBlank { "题库" },
            subject = o.optString("subject"),
            questions = qs
        )
    }

    private fun question(o: JSONObject, index: Int): Q {
        val type = o.optString("type").ifBlank { "single" }
        val opts = ArrayList<Opt>()
        o.optJSONArray("options")?.let { arr ->
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                val key = x.optString("key")
                if (key.isBlank()) continue
                opts += Opt(key, x.optString("text"))
            }
        }
        val answer = ArrayList<String>()
        when (val a = o.opt("answer")) {
            is String -> if (a.isNotBlank()) answer += a.trim()
            is JSONArray -> for (i in 0 until a.length()) {
                val s = a.optString(i)
                if (s.isNotBlank()) answer += s
            }
        }
        val blanks = ArrayList<List<String>>()
        o.optJSONArray("blanks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val inner = arr.optJSONArray(i)
                if (inner == null) continue
                val alts = ArrayList<String>(inner.length())
                for (j in 0 until inner.length()) {
                    val s = inner.optString(j)
                    if (s.isNotBlank()) alts += s
                }
                blanks += alts
            }
        }
        val tags = ArrayList<String>()
        o.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank()) tags += s
            }
        }
        return Q(
            id = o.optString("id").ifBlank { "q$index" },
            type = type,
            stem = o.optString("stem"),
            options = opts,
            answer = answer,
            blanks = blanks,
            analysis = o.optString("analysis"),
            score = o.optInt("score", 0),
            chapter = o.optString("chapter"),
            tags = tags
        )
    }

    /**
     * 判一题。
     *
     * @param chosen 选择/判断题选中的键（判断用 `T` / `F`）
     * @param filled 填空题逐空填的内容（单选多选忽略）
     */
    fun judge(q: Q, chosen: Set<String>, filled: List<String> = emptyList()): Verdict {
        return when (q.type) {
            "single", "judge" -> {
                if (chosen.isEmpty()) Verdict.UNANSWERED
                else if (chosen.size == 1 && chosen.first() == q.answer.firstOrNull()) Verdict.CORRECT
                else Verdict.WRONG
            }
            "multiple" -> {
                var want = q.answer.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                // 多选的答案是连写的（"ABD"）：题库格式里就是一个字符串，不是数组。
                // 只在「选项键都是单字符」时才拆，避免把 "10" 这种键拆坏。
                val singleCharKeys = q.options.isNotEmpty() && q.options.all { it.key.length == 1 }
                if (singleCharKeys && want.size == 1) {
                    want = want.first().map { it.toString() }.toSet()
                }
                if (chosen.isEmpty()) Verdict.UNANSWERED
                else if (chosen == want) Verdict.CORRECT
                else if (chosen.all { it in want }) Verdict.PARTIAL
                else Verdict.WRONG
            }
            "blank" -> {
                if (q.blanks.isEmpty()) Verdict.REVIEW
                else {
                    var ok = 0
                    var answered = 0
                    for ((i, alts) in q.blanks.withIndex()) {
                        val got = filled.getOrNull(i).orEmpty()
                        if (got.isBlank()) continue
                        answered++
                        if (alts.any { norm(it) == norm(got) }) ok++
                    }
                    when {
                        answered == 0 -> Verdict.UNANSWERED
                        ok == q.blanks.size -> Verdict.CORRECT
                        ok > 0 -> Verdict.PARTIAL
                        else -> Verdict.WRONG
                    }
                }
            }
            else -> Verdict.REVIEW
        }
    }

    /** 参考答案摊成一行，界面在判完之后显示。 */
    fun answerText(q: Q): String = when (q.type) {
        "blank" -> q.blanks.mapIndexed { i, alts -> "第${i + 1}空：${alts.joinToString(" / ")}" }
            .joinToString("；")
        "short" -> q.answer.joinToString("\n")
        else -> q.answer.joinToString("")
    }

    /** 归一化后再比：全角转半角、去空白、英文小写、去掉句末标点。 */
    fun norm(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val x = when (c) {
                in '０'..'９' -> '0' + (c - '０')
                in 'Ａ'..'Ｚ' -> 'A' + (c - 'Ａ')
                in 'ａ'..'ｚ' -> 'a' + (c - 'ａ')
                '　' -> ' '
                else -> c
            }
            if (!x.isWhitespace()) sb.append(x)
        }
        return sb.toString().lowercase().trimEnd('。', '.', '；', ';')
    }

    fun verdictLabel(v: Verdict): String = when (v) {
        Verdict.CORRECT -> "对"
        Verdict.PARTIAL -> "半对"
        Verdict.WRONG -> "错"
        Verdict.REVIEW -> "自己对照"
        Verdict.UNANSWERED -> "还没答"
    }
}
