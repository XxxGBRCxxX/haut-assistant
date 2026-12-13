package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {

    private fun doc(
        u: String,
        t: String,
        d: String = "",
        ch: String = "",
        sys: String = "",
        k: String = "",
        need: Boolean = false,
        note: String = "",
        w: Int = 0
    ) = SearchIndex.Doc(u = u, t = t, d = d, ch = ch, sys = sys, k = k, needLogin = need, note = note, w = w)

    @Test
    fun parseReadsFieldsAndSkipsEmptyUrl() {
        val json = """
            [
              {"u":"https://a/x","t":"成绩查询","d":"查本学期成绩","ch":"教务处","sys":"教务系统",
               "k":"成绩 分数","needLogin":true,"note":"要登录","w":9},
              {"u":"","t":"没有地址"},
              {"t":"也没有地址"}
            ]
        """.trimIndent()
        val list = SearchIndex.parse(json)
        assertEquals(1, list.size)
        val d = list[0]
        assertEquals("https://a/x", d.u)
        assertEquals("成绩查询", d.t)
        assertEquals("教务处", d.ch)
        assertTrue(d.needLogin)
        assertEquals(9, d.w)
    }

    @Test
    fun parseBrokenJsonGivesEmptyList() {
        assertEquals(0, SearchIndex.parse("{ not json").size)
    }

    @Test
    fun blankQueryReturnsByWeightDesc() {
        val docs = listOf(
            doc("u1", "一", w = 1),
            doc("u2", "二", w = 5),
            doc("u3", "三", w = 3)
        )
        val got = SearchIndex.search(docs, "  ")
        assertEquals(listOf("u2", "u3", "u1"), got.map { it.u })
    }

    @Test
    fun titleHitBeatsDescriptionHit() {
        val docs = listOf(
            doc("desc", "办事大厅", d = "图书馆 借书"),
            doc("title", "图书馆借阅")
        )
        val got = SearchIndex.search(docs, "图书馆")
        assertEquals("title", got.first().u)
    }

    @Test
    fun multipleTokensAreAnd() {
        val docs = listOf(
            doc("both", "图书馆 开放时间"),
            doc("one", "图书馆介绍")
        )
        val got = SearchIndex.search(docs, "图书馆 开放")
        assertEquals(1, got.size)
        assertEquals("both", got[0].u)
    }

    @Test
    fun onlyFreeFiltersNeedLogin() {
        val docs = listOf(
            doc("free", "公告", need = false),
            doc("locked", "成绩", need = true)
        )
        val got = SearchIndex.search(docs, "", onlyFree = true)
        assertEquals(listOf("free"), got.map { it.u })
    }

    @Test
    fun channelFilterIsExactMatch() {
        val docs = listOf(
            doc("a", "一", ch = "教务处"),
            doc("b", "二", ch = "教务处附属"),
            doc("c", "三", ch = "图书馆")
        )
        val got = SearchIndex.search(docs, "", channel = "教务处")
        assertEquals(listOf("a"), got.map { it.u })
    }

    @Test
    fun limitIsRespected() {
        val docs = (1..50).map { doc("u$it", "标题$it", w = it) }
        val got = SearchIndex.search(docs, "", limit = 10)
        assertEquals(10, got.size)
        assertEquals("u50", got.first().u)
    }

    @Test
    fun noMatchGivesEmptyList() {
        val docs = listOf(doc("a", "图书馆"))
        assertTrue(SearchIndex.search(docs, "食堂").isEmpty())
    }

    @Test
    fun sourceLineJoinsOnlyPresentParts() {
        assertEquals("教务处 · 教务系统 · jw.haut.edu.cn", SearchIndex.sourceLine(
            doc("a", "t", ch = "教务处", sys = "教务系统", d = "x")
                .copy(s = "jw.haut.edu.cn")
        ))
        assertEquals("", SearchIndex.sourceLine(doc("a", "t")))
    }

    @Test
    fun channelsSortedByCountAndSkipBlank() {
        val docs = listOf(
            doc("a", "1", ch = "甲"),
            doc("b", "2", ch = "甲"),
            doc("c", "3", ch = "乙"),
            doc("d", "4", ch = "")
        )
        assertEquals(listOf("甲" to 2, "乙" to 1), SearchIndex.channels(docs))
    }

    @Test
    fun totalReadsMeta() {
        assertEquals(5725, SearchIndex.total("""{"total":5725,"sites":70}"""))
        assertEquals(0, SearchIndex.total("bad"))
    }

    @Test
    fun emptyQueryShowsNewestFirst() {
        // 索引按站点列表从旧到新堆；空查询要倒过来，否则一进来全是 2017 年的通知
        val list = listOf(
            doc("https://a/1", "2017 年的通知", w = 0),
            doc("https://a/2", "2019 年的通知", w = 0),
            doc("https://a/3", "2024 年的通知", w = 0)
        )
        val got = SearchIndex.search(list, "  ")
        assertEquals(listOf("2024 年的通知", "2019 年的通知", "2017 年的通知"), got.map { it.t })
    }

    @Test
    fun emptyQueryStillHonoursWeight() {
        val list = listOf(
            doc("https://a/1", "旧的", w = 0),
            doc("https://a/2", "很相关", w = 50),
            doc("https://a/3", "新的", w = 0)
        )
        val got = SearchIndex.search(list, "")
        assertEquals("很相关", got[0].t)
        assertEquals(listOf("新的", "旧的"), got.drop(1).map { it.t })
    }
}

class MathTextTest {

    @Test
    fun limWithArrowKeepsParensInsteadOfFakeSubscript() {
        assertEquals("lim(x→0)(sin 3x)/(2x)", MathText.pretty("lim_(x→0)(sin 3x)/(2x)"))
    }

    @Test
    fun mappableScriptsBecomeUnicode() {
        assertEquals("x²", MathText.pretty("x^{2}"))
        assertEquals("a₁", MathText.pretty("a_{1}"))
        assertEquals("xⁿ", MathText.pretty("x^{n}"))
    }

    @Test
    fun unmappableScriptLosesBracesButKeepsText() {
        assertEquals("x(ab)", MathText.pretty("x^{ab}"))
    }

    @Test
    fun fracAndSqrt() {
        assertEquals("1/2", MathText.pretty("\\frac{1}{2}"))
        assertEquals("√(x+1)", MathText.pretty("\\sqrt{x+1}"))
        assertEquals("(sin 3x)/(2x)", MathText.pretty("\\frac{sin 3x}{2x}"))
        assertEquals("(a+b)/(c-d)", MathText.pretty("\\frac{a+b}{c-d}"))
        assertEquals("π r²", MathText.pretty("\\pi r^{2}"))
    }

    @Test
    fun commandsBecomeSymbols() {
        assertEquals("价格 ≤ 10 元", MathText.pretty("价格 \\le 10 元"))
        assertEquals("3 × 4", MathText.pretty("3 \\times 4"))
    }

    @Test
    fun plainTextIsUntouched() {
        assertEquals("汽车行驶时受到的摩擦力", MathText.pretty("汽车行驶时受到的摩擦力"))
        assertEquals("", MathText.pretty(""))
    }
}

class TikuShortNameTest {

    @Test
    fun stripsVersionAndTail() {
        assertEquals("高等数学B", TikuBank.shortName("高等数学B（同济八版）期末复习题库"))
        assertEquals("高等数学B", TikuBank.shortName("高等数学B（同济八版）期末"))
        assertEquals("大学化学", TikuBank.shortName("大学化学（无机及分析化学）期末复习题库"))
        assertEquals("人工智能与大数据", TikuBank.shortName("人工智能与大数据 十讲作业题库"))
    }

    @Test
    fun keepsNameWhenNothingToStrip() {
        assertEquals("高数", TikuBank.shortName("高数"))
        assertEquals("（只有括号）", TikuBank.shortName("（只有括号）"))
    }
}

class TikuBankTest {

    private val manifest = """
        [
          {"id":"math","name":"高等数学","subject":"数学","n":164,"file":"math.json"},
          {"id":"","name":"坏条目","file":"x.json"}
        ]
    """.trimIndent()

    private val bankJson = """
        {
          "name":"高等数学 期末",
          "subject":"数学",
          "questions":[
            {"id":"q1","type":"single","stem":"1+1=?","options":[{"key":"A","text":"2"},{"key":"B","text":"3"}],
             "answer":"A","analysis":"显然","score":2,"chapter":"第一章"},
            {"id":"q2","type":"multiple","stem":"选出偶数","options":[{"key":"A","text":"2"},{"key":"B","text":"3"}],
             "answer":"AB"},
            {"id":"q3","type":"judge","stem":"地球是圆的","answer":"T"},
            {"id":"q4","type":"blank","stem":"1+1=（）","blanks":[["2"],["2.0"]]},
            {"id":"q5","type":"short","stem":"证明","answer":["因为所以"]}
          ]
        }
    """.trimIndent()

    @Test
    fun banksParsesManifest() {
        val b = TikuBank.banks(manifest)
        assertEquals(1, b.size)
        assertEquals("math", b[0].id)
        assertEquals(164, b[0].n)
        assertEquals("数学", b[0].subject)
    }

    @Test
    fun loadReadsQuestions() {
        val l = TikuBank.load(bankJson)
        assertTrue(l != null)
        assertEquals("高等数学 期末", l!!.name)
        assertEquals(5, l.questions.size)
        assertEquals("第一章", l.questions[0].chapter)
        assertEquals(2, l.questions[0].options.size)
        assertEquals(listOf("2"), l.questions[3].blanks[0])
    }

    @Test
    fun loadBrokenJsonIsNull() {
        assertNull(TikuBank.load("nope"))
    }

    @Test
    fun singleCorrectWrongUnanswered() {
        val q = TikuBank.load(bankJson)!!.questions[0]
        assertEquals(TikuBank.Verdict.CORRECT, TikuBank.judge(q, setOf("A")))
        assertEquals(TikuBank.Verdict.WRONG, TikuBank.judge(q, setOf("B")))
        assertEquals(TikuBank.Verdict.UNANSWERED, TikuBank.judge(q, emptySet()))
    }

    @Test
    fun multipleExactPartialExtra() {
        val q = TikuBank.load(bankJson)!!.questions[1]
        assertEquals(TikuBank.Verdict.CORRECT, TikuBank.judge(q, setOf("A", "B")))
        assertEquals(TikuBank.Verdict.PARTIAL, TikuBank.judge(q, setOf("A")))
        assertEquals(TikuBank.Verdict.WRONG, TikuBank.judge(q, setOf("A", "C")))
    }

    @Test
    fun judgeTrueFalse() {
        val q = TikuBank.load(bankJson)!!.questions[2]
        assertEquals(TikuBank.Verdict.CORRECT, TikuBank.judge(q, setOf("T")))
        assertEquals(TikuBank.Verdict.WRONG, TikuBank.judge(q, setOf("F")))
    }

    @Test
    fun blankAllPartialNone() {
        val q = TikuBank.load(bankJson)!!.questions[3]
        assertEquals(TikuBank.Verdict.CORRECT, TikuBank.judge(q, emptySet(), listOf("2", "2.0")))
        assertEquals(TikuBank.Verdict.PARTIAL, TikuBank.judge(q, emptySet(), listOf("2", "3")))
        assertEquals(TikuBank.Verdict.WRONG, TikuBank.judge(q, emptySet(), listOf("9", "8")))
        assertEquals(TikuBank.Verdict.UNANSWERED, TikuBank.judge(q, emptySet(), listOf("", "")))
    }

    @Test
    fun shortIsAlwaysReview() {
        val q = TikuBank.load(bankJson)!!.questions[4]
        assertEquals(TikuBank.Verdict.REVIEW, TikuBank.judge(q, setOf("A")))
        assertEquals("因为所以", TikuBank.answerText(q))
    }

    @Test
    fun normHandlesFullWidthAndCase() {
        assertEquals("abc2", TikuBank.norm(" ＡＢＣ２ "))
        assertEquals("1.5", TikuBank.norm("1.5。"))
        assertEquals("e", TikuBank.norm("E"))
    }

    @Test
    fun answerTextForBlankListsEachBlank() {
        val q = TikuBank.load(bankJson)!!.questions[3]
        assertEquals("第1空：2；第2空：2.0", TikuBank.answerText(q))
    }

    @Test
    fun typeLabelsAreChinese() {
        assertEquals("多选", TikuBank.typeLabel("multiple"))
        assertEquals("未知", TikuBank.typeLabel("未知"))
    }
}
