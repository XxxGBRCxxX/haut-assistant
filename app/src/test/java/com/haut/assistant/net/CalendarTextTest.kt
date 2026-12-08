package com.haut.assistant.net

import com.haut.assistant.net.api.CalendarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 教务校历（rcStr）解析的单元测试。
 *
 * 这一层最怕的不是「读不到」（读不到页面上就空着），
 * 而是「读错了还画出来」——一条错的日期用户不会发现，但全程都错。
 * 所以这里的重点全在边界：字段不足 4、日期乱码、结束早于开始、id 重复。
 *
 * 两个小约定：
 * 1. 属性里的半角双引号用 Q 当占位符，q() 换成真的双引号 ——
 *    工程有 check-quotes 脚本，中文旁边不许直接出现半角双引号。
 * 2. 测试方法名里不许有斜杠（JVM 反引号测试名不接受 /）。
 */
class CalendarTextTest {

    /** 把占位符 Q 换成半角双引号，避免在源码里写出中文夹半角引号 */
    private fun q(s: String): String = s.replace("Q", "\"")

    /** id 在前、半角单引号 */
    private fun htmlIdFirst(value: String): String =
        "<div class='panel'><input type='hidden' id='rcStr' value='" + value + "'></div>"

    /** value 在前、半角单引号 */
    private fun htmlValueFirst(value: String): String =
        "<div class='panel'><input value='" + value + "' id='rcStr' type='hidden'></div>"

    private val sampleOne = "5A269381765A371FE0635FFE12AC4DF5!one!考试通道周!one!2027-01-11!one!2027-01-17!two!"

    private fun ev(id: String, name: String, start: String, end: String) =
        CalendarText.Event(id, name, start, end)

    // ---- 解析：基本路径 ----

    @Test
    fun `解析真实样例`() {
        val list = CalendarText.parse(htmlIdFirst(sampleOne))
        assertEquals(1, list.size)
        val e = list[0]
        assertEquals("5A269381765A371FE0635FFE12AC4DF5", e.id)
        assertEquals("考试通道周", e.name)
        assertEquals("2027-01-11", e.start)
        assertEquals("2027-01-17", e.end)
    }

    @Test
    fun `多事件按顺序全部解析出来`() {
        val html = htmlIdFirst(
            "A1!one!第一周!one!2027-02-22!one!2027-02-28!two!" +
                "A2!one!第二周!one!2027-03-01!one!2027-03-07!two!"
        )
        val list = CalendarText.parse(html)
        assertEquals(2, list.size)
        assertEquals("第一周", list[0].name)
        assertEquals("第二周", list[1].name)
    }

    @Test
    fun `id 在前与 value 在前都认`() {
        val a = CalendarText.parse(htmlIdFirst(sampleOne))
        val b = CalendarText.parse(htmlValueFirst(sampleOne))
        assertEquals(a, b)
        assertEquals(1, a.size)
        assertEquals(1, b.size)
    }

    @Test
    fun `单引号与双引号属性都认`() {
        val single = CalendarText.parse(htmlIdFirst(sampleOne))
        val double = CalendarText.parse(q("<input id=QrcStrQ value=Q" + sampleOne + "Q>"))
        assertEquals(single, double)
        assertEquals(1, double.size)
    }

    @Test
    fun `id 与 value 之间夹别的属性也认`() {
        val html = "<input type='hidden' id='rcStr' name='jxxl' tabindex='-1' value='" + sampleOne + "'>"
        val list = CalendarText.parse(html)
        assertEquals(1, list.size)
        assertEquals("考试通道周", list[0].name)
    }

    @Test
    fun `页面里另有别的 input 时只认 rcStr`() {
        val trap = "<input id='courseName' value='这是别的字段的值'>"
        val list = CalendarText.parse(trap + htmlIdFirst(sampleOne))
        assertEquals(1, list.size)
        assertEquals("考试通道周", list[0].name)
    }

    // ---- 解析：整条丢掉的那几种 ----

    @Test
    fun `rcStr 缺失回空列表不抛异常`() {
        assertEquals(0, CalendarText.parse("<div>这一页没有校历</div>").size)
        assertEquals(0, CalendarText.parse("").size)
        assertEquals(0, CalendarText.parse("<input id='other' value='A!one!周!one!2027-01-01!one!2027-01-02!two!'>").size)
    }

    @Test
    fun `value 为空回空列表`() {
        assertEquals(0, CalendarText.parse(htmlIdFirst("")).size)
        assertEquals(0, CalendarText.parse(htmlValueFirst("")).size)
        // 只有一连串分隔符，没有一个完整事件
        assertEquals(0, CalendarText.parse(htmlIdFirst("!two!")).size)
    }

    @Test
    fun `字段数不足 4 的整条丢掉`() {
        assertEquals(0, CalendarText.parse(htmlIdFirst("A1!one!只有三个字段!one!2027-01-11")).size)
        assertEquals(0, CalendarText.parse(htmlIdFirst("A1!one!只有两个字段")).size)
        assertEquals(0, CalendarText.parse(htmlIdFirst("只有一个字段")).size)
    }

    @Test
    fun `日期不补零也能解析成标准格式`() {
        val list = CalendarText.parse(htmlIdFirst("A1!one!补零周!one!2027-1-5!one!2027-1-9!two!"))
        assertEquals(1, list.size)
        assertEquals("2027-01-05", list[0].start)
        assertEquals("2027-01-09", list[0].end)
    }

    @Test
    fun `日期乱码的整条丢掉`() {
        val html = htmlIdFirst(
            "A1!one!乱码!one!2027-13-45!one!2027-99-99!two!" +
                "A2!one!汉字日期!one!二〇二七年一月!one!2027-01-17!two!" +
                "A3!one!斜杠日期!one!2027/01/11!one!2027/01/17!two!" +
                "A4!one!空日期!one!!one!2027-01-17!two!"
        )
        assertEquals(0, CalendarText.parse(html).size)
    }

    @Test
    fun `结束早于开始的整条丢掉`() {
        val html = htmlIdFirst("A1!one!反过来的区间!one!2027-01-17!one!2027-01-11!two!")
        assertEquals(0, CalendarText.parse(html).size)
    }

    @Test
    fun `id 重复保留第一次出现的那条`() {
        val html = htmlIdFirst(
            "A1!one!第一条!one!2027-01-11!one!2027-01-17!two!" +
                "A1!one!第二条!one!2027-03-01!one!2027-03-07!two!"
        )
        val list = CalendarText.parse(html)
        assertEquals(1, list.size)
        assertEquals("第一条", list[0].name)
        assertEquals("2027-01-11", list[0].start)
    }

    @Test
    fun `结果按开始日期结束日期名称排序`() {
        val html = htmlIdFirst(
            "A3!one!丙!one!2027-03-01!one!2027-03-07!two!" +
                "A2!one!乙!one!2027-01-11!one!2027-01-20!two!" +
                "A1!one!甲!one!2027-01-11!one!2027-01-17!two!" +
                "A4!one!丁!one!2027-01-11!one!2027-01-17!two!"
        )
        val names = CalendarText.parse(html).map { it.name }
        // 先开始日期 → 再结束日期 → 最后名称
        assertEquals(listOf("丁", "甲", "乙", "丙"), names)
    }

    @Test
    fun `解析结果里没有凭空造出来的日期`() {
        val raw = "A1!one!真事件!one!2027-1-5!one!2027-1-9!two!" +
            "A2!one!坏事件!one!2027-13-45!one!2027-13-50!two!"
        val list = CalendarText.parse(htmlIdFirst(raw))
        assertEquals(1, list.size)
        // 只有一个事件，它的两个日期只能是原始值规范化后的那两个
        assertEquals("2027-01-05", list[0].start)
        assertEquals("2027-01-09", list[0].end)
        // 乱码日期不许变成任何别的日期
        assertNotEquals("2027-01-11", list[0].start)
        assertNotEquals("2027-01-11", list[0].end)
    }

    // ---- onDate ----

    @Test
    fun `onDate 首尾两天都算命中`() {
        val list = listOf(ev("A1", "考试通道周", "2027-01-11", "2027-01-17"))
        assertEquals(1, CalendarText.onDate(list, "2027-01-11").size)
        assertEquals(1, CalendarText.onDate(list, "2027-01-14").size)
        assertEquals(1, CalendarText.onDate(list, "2027-01-17").size)
        assertEquals(0, CalendarText.onDate(list, "2027-01-10").size)
        assertEquals(0, CalendarText.onDate(list, "2027-01-18").size)
        // 入参日期不补零也认
        assertEquals(1, CalendarText.onDate(list, "2027-1-11").size)
        // 日期非法回空，不许回「全部命中」
        assertEquals(0, CalendarText.onDate(list, "不是日期").size)
    }

    @Test
    fun `onDate 顺序与入参一致`() {
        val list = listOf(
            ev("A1", "乙", "2027-01-01", "2027-01-31"),
            ev("A2", "甲", "2027-01-10", "2027-01-20")
        )
        val hit = CalendarText.onDate(list, "2027-01-15")
        assertEquals(listOf("乙", "甲"), hit.map { it.name })
    }

    // ---- labelOf ----

    @Test
    fun `labelOf 单个两个与超过两个`() {
        val one = listOf(ev("A1", "考试通道周", "2027-01-11", "2027-01-17"))
        assertEquals("考试通道周", CalendarText.labelOf(one, "2027-01-11"))
        assertEquals("", CalendarText.labelOf(one, "2027-01-18"))

        val two = listOf(
            ev("A1", "考试通道周", "2027-01-11", "2027-01-17"),
            ev("A2", "运动会", "2027-01-11", "2027-01-17")
        )
        assertEquals("考试通道周、运动会", CalendarText.labelOf(two, "2027-01-12"))

        val three = two + listOf(ev("A3", "放假", "2027-01-11", "2027-01-17"))
        // 最多 2 个名字，后面接总数
        assertEquals("考试通道周、运动会等3项", CalendarText.labelOf(three, "2027-01-12"))
    }

    // ---- spanText / daysOf ----

    @Test
    fun `spanText 单日与跨日`() {
        assertEquals("2027-01-11", CalendarText.spanText(ev("A1", "单日", "2027-01-11", "2027-01-11")))
        assertEquals("2027-01-11 至 2027-01-17", CalendarText.spanText(ev("A2", "跨日", "2027-01-11", "2027-01-17")))
    }

    @Test
    fun `daysOf 单日跨日与非法`() {
        assertEquals(1, CalendarText.daysOf(ev("A1", "单日", "2027-01-11", "2027-01-11")))
        assertEquals(7, CalendarText.daysOf(ev("A2", "跨日", "2027-01-11", "2027-01-17")))
        assertEquals(2, CalendarText.daysOf(ev("A3", "两天", "2027-01-11", "2027-01-12")))
        assertEquals(0, CalendarText.daysOf(ev("A4", "空", "", "")))
        assertEquals(0, CalendarText.daysOf(ev("A5", "乱码", "2027-13-45", "2027-01-17")))
        assertEquals(0, CalendarText.daysOf(ev("A6", "反过来", "2027-01-17", "2027-01-11")))
    }

    // ---- inRange ----

    @Test
    fun `inRange 有交集与无交集`() {
        val list = listOf(
            ev("A1", "早", "2027-01-01", "2027-01-05"),
            ev("A2", "中", "2027-01-10", "2027-01-20"),
            ev("A3", "晚", "2027-02-01", "2027-02-05")
        )
        // 只要与区间有交集就算，不是要求整个落在里面
        assertEquals(listOf("早", "中"), CalendarText.inRange(list, "2027-01-05", "2027-01-12").map { it.name })
        assertEquals(listOf("中"), CalendarText.inRange(list, "2027-01-15", "2027-01-16").map { it.name })
        assertEquals(0, CalendarText.inRange(list, "2027-01-06", "2027-01-09").size)
        assertEquals(3, CalendarText.inRange(list, "2027-01-01", "2027-12-31").size)
        // 边界接触也算交集
        assertEquals(1, CalendarText.inRange(list, "2027-01-05", "2027-01-05").size)
    }

    @Test
    fun `inRange 参数非法回空列表`() {
        val list = listOf(ev("A1", "中", "2027-01-10", "2027-01-20"))
        assertEquals(0, CalendarText.inRange(list, "不是日期", "2027-01-31").size)
        assertEquals(0, CalendarText.inRange(list, "", "2027-01-31").size)
        assertEquals(0, CalendarText.inRange(list, "2027-01-01", "乱码").size)
        // from 晚于 to 也回空，不许当成「整个区间」
        assertEquals(0, CalendarText.inRange(list, "2027-02-01", "2027-01-01").size)
    }

    // ---- distinctNames ----

    @Test
    fun `distinctNames 去重保持顺序`() {
        val list = listOf(
            ev("A1", "甲", "2027-01-01", "2027-01-02"),
            ev("A2", "乙", "2027-01-03", "2027-01-04"),
            ev("A3", "甲", "2027-01-05", "2027-01-06"),
            ev("A4", "丙", "2027-01-07", "2027-01-08"),
            ev("A5", "乙", "2027-01-09", "2027-01-10")
        )
        assertEquals(listOf("甲", "乙", "丙"), CalendarText.distinctNames(list))
        assertTrue(CalendarText.distinctNames(emptyList()).isEmpty())
    }

    // ---- termRange（校历页上那句学期范围）----

    @Test
    fun `termRange 认得出学期与起止日期`() {
        val html = "<div class=title>2025-2026学年第一学期(2025-09-01至2026-01-11)</div>"
        val t = CalendarText.termRange(html)!!
        assertEquals("2025-2026", t.xnm)
        assertEquals("2025-09-01", t.start)
        assertEquals("2026-01-11", t.end)
        assertEquals("2025-2026学年第一学期(2025-09-01至2026-01-11)", t.label)
    }

    @Test
    fun `termRange 认全角括号与阿拉伯数字学期`() {
        val html = "<p>2024-2025学年2学期（2025-02-24至2025-07-06）</p>"
        val t = CalendarText.termRange(html)!!
        assertEquals("2024-2025", t.xnm)
        assertEquals("2025-02-24", t.start)
        assertEquals("2025-07-06", t.end)
    }

    @Test
    fun `termRange 日期不补零也规范化`() {
        val t = CalendarText.termRange("2025-2026学年第一学期(2025-9-1至2026-1-11)")!!
        assertEquals("2025-09-01", t.start)
        assertEquals("2026-01-11", t.end)
    }

    @Test
    fun `termRange 没有那句话或日期说不清都回空`() {
        assertNull(CalendarText.termRange("<div>这页没有学期范围</div>"))
        assertNull(CalendarText.termRange(""))
        // 日期说不清（月份 13、日 45）时整条丢掉，绝不用一个错的开头去当第一周周一
        assertNull(CalendarText.termRange("2025-2026学年第一学期(2025-13-01至2026-01-11)"))
        assertNull(CalendarText.termRange("2025-2026学年第一学期(2025-09-01至2026-01-45)"))
    }

    @Test
    fun `termRange 与事件解析互不干扰`() {
        val html = "<input id='rcStr' value='E1!one!考试周!one!2026-01-05!one!2026-01-09!two!'>" +
            "2025-2026学年第一学期(2025-09-01至2026-01-11)"
        assertEquals(1, CalendarText.parse(html).size)
        assertEquals("2025-09-01", CalendarText.termRange(html)!!.start)
    }

    // ---- 第 5、6 段：地点与备注（河工大这一版没有，有就收）----

    @Test
    fun `只有四段时地点与备注是空串`() {
        val e = CalendarText.parse(htmlIdFirst(sampleOne))[0]
        assertEquals("", e.place)
        assertEquals("", e.note)
    }

    @Test
    fun `有五六段时地点与备注照收`() {
        val html = htmlIdFirst("A1!one!答辩!one!2026-06-01!one!2026-06-01!one!三号楼302!one!带学生证!two!")
        val e = CalendarText.parse(html)[0]
        assertEquals("答辩", e.name)
        assertEquals("三号楼302", e.place)
        assertEquals("带学生证", e.note)
    }

    @Test
    fun `只有五段时只收地点备注留空`() {
        val html = htmlIdFirst("A1!one!答辩!one!2026-06-01!one!2026-06-01!one!三号楼302!two!")
        val e = CalendarText.parse(html)[0]
        assertEquals("三号楼302", e.place)
        assertEquals("", e.note)
    }

    @Test
    fun `地点与备注两段都是空白时当成没给`() {
        val html = htmlIdFirst("A1!one!答辩!one!2026-06-01!one!2026-06-01!one!   !one!  !two!")
        val e = CalendarText.parse(html)[0]
        assertEquals("", e.place)
        assertEquals("", e.note)
    }

    // ---- monthKey / monthGroups / undated / spansMonth ----

    @Test
    fun `monthKey 认年月跨年也分得开`() {
        assertEquals("2026-01", CalendarText.monthKey(ev("A1", "一", "2026-01-05", "2026-01-09")))
        assertEquals("2027-01", CalendarText.monthKey(ev("A2", "二", "2027-1-5", "2027-1-9")))
        assertEquals("", CalendarText.monthKey(ev("A3", "三", "", "")))
        assertEquals("", CalendarText.monthKey(ev("A4", "四", "二〇二六年一月", "2027-01-09")))
    }

    @Test
    fun `monthGroups 按年月键升序`() {
        val list = listOf(
            ev("c", "丙", "2026-11-02", "2026-11-04"),
            ev("a", "甲", "2025-09-15", "2025-09-19"),
            ev("b", "乙", "2026-10-13", "2026-10-13")
        )
        val g = CalendarText.monthGroups(list)
        assertEquals(listOf("2025-09", "2026-10", "2026-11"), g.map { it.key })
        assertEquals(listOf(2025), listOf(g[0].year))
        assertEquals(listOf(9), listOf(g[0].month))
        assertEquals(listOf("甲"), g[0].events.map { it.name })
        assertEquals(listOf("乙"), g[1].events.map { it.name })
        assertEquals(listOf("丙"), g[2].events.map { it.name })
    }

    @Test
    fun `同一个月份数字落在两个年份时分两块`() {
        val list = listOf(
            ev("a", "今年一月", "2026-01-05", "2026-01-09"),
            ev("b", "明年一月", "2027-01-05", "2027-01-09")
        )
        val g = CalendarText.monthGroups(list)
        assertEquals(2, g.size)
        assertEquals(listOf("2026-01", "2027-01"), g.map { it.key })
        assertEquals(listOf("今年一月"), g[0].events.map { it.name })
        assertEquals(listOf("明年一月"), g[1].events.map { it.name })
    }

    @Test
    fun `月内按开始日期结束日期名称排序`() {
        val list = listOf(
            ev("d", "丁", "2026-10-20", "2026-10-21"),
            ev("b", "乙", "2026-10-01", "2026-10-09"),
            ev("a", "甲", "2026-10-01", "2026-10-05"),
            ev("c", "丙", "2026-10-01", "2026-10-05")
        )
        val g = CalendarText.monthGroups(list)
        assertEquals(1, g.size)
        assertEquals(listOf("丙", "甲", "乙", "丁"), g[0].events.map { it.name })
    }

    @Test
    fun `每天一条时也各是一条`() {
        val list = listOf(
            ev("a", "甲", "2026-10-01", "2026-10-01"),
            ev("b", "乙", "2026-10-02", "2026-10-02")
        )
        assertEquals(2, CalendarText.monthGroups(list)[0].events.size)
    }

    @Test
    fun `跨月事件只归到开始那个月`() {
        val list = listOf(ev("a", "期末考试周", "2027-01-28", "2027-02-03"))
        val g = CalendarText.monthGroups(list)
        // 只按开始日期归组：一个事件只会出现在一块里
        assertEquals(listOf("2027-01"), g.map { it.key })
        assertTrue(CalendarText.spansMonth(list[0]))
    }

    @Test
    fun `日期认不出来的事件不进任何月分组`() {
        val list = listOf(
            ev("a", "正常", "2026-10-01", "2026-10-01"),
            ev("b", "没日期", "", ""),
            ev("c", "乱码日期", "2026-13-45", "2026-13-50")
        )
        assertEquals(listOf("2026-10"), CalendarText.monthGroups(list).map { it.key })
        assertEquals(listOf("没日期", "乱码日期"), CalendarText.undated(list).map { it.name })
        assertTrue(CalendarText.undated(listOf(ev("a", "正常", "2026-10-01", "2026-10-01"))).isEmpty())
    }

    @Test
    fun `spansMonth 只有真的跨月才算`() {
        assertFalse(CalendarText.spansMonth(ev("a", "单日", "2026-01-11", "2026-01-11")))
        assertFalse(CalendarText.spansMonth(ev("b", "同月", "2026-01-11", "2026-01-31")))
        assertTrue(CalendarText.spansMonth(ev("c", "跨月", "2026-01-28", "2026-02-03")))
        assertTrue(CalendarText.spansMonth(ev("d", "跨年", "2026-12-28", "2027-01-03")))
        // 日期认不出来不算跨月：算不出来的事不许说成真的
        assertFalse(CalendarText.spansMonth(ev("e", "没日期", "", "")))
        assertFalse(CalendarText.spansMonth(ev("f", "乱码", "2026-13-45", "2027-01-03")))
    }

    @Test
    fun `四参构造的事件地点与备注也是空串`() {
        val e = ev("A1", "四参", "2026-10-01", "2026-10-01")
        assertEquals("", e.place)
        assertEquals("", e.note)
    }
}
