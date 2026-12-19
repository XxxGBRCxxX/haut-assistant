package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习通作业/考试/成绩解析（2026-11-30，规则取自 `LIXIYAN01/chaoxing-api`）。
 *
 * 这些 HTML 结构是**第三方实测记录**里的形状，我没有真账号在这台机器上跑过 ——
 * 所以测试钉的是「按记录的结构能解析对」，不是「线上一定能用」。
 * 认不出的情况必须回空，不许编一个「已完成」出来。
 */
class XxtWorkTextTest {

    // 与那份文档一致：课程主页里的三个隐藏域 + 两个 data-url
    private val courseHome = """
        <html><body>
        <input type="hidden" name="courseid" value="240123456"/>
        <input type="hidden" name="clazzid" value="987654"/>
        <input type="hidden" name="cpi" value="1234567"/>
        <input type="hidden" name="workEnc" value="ABCDEF123456"/>
        <input type="hidden" name="examEnc" value="ZZZ999"/>
        <li title="作业" data-url="https://mooc1.chaoxing.com/mooc2/work/list"></li>
        <li title="考试" data-url="https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list"></li>
        </body></html>
    """.trimIndent()

    @Test
    fun `课程主页抠出五个参数与两个入口`() {
        val p = XxtWorkText.parseCourseParams(courseHome)
        assertEquals("240123456", p.courseId)
        assertEquals("987654", p.classId)
        assertEquals("1234567", p.cpi)
        assertEquals("ABCDEF123456", p.workEnc)
        assertEquals("ZZZ999", p.examEnc)
        assertTrue(p.workUrl.contains("work/list"))
        assertTrue(p.examUrl.contains("exam-list"))
        assertTrue(p.usable)
    }

    @Test
    fun `作业列表地址按文档拼`() {
        val url = XxtWorkText.workListUrl(XxtWorkText.parseCourseParams(courseHome))
        assertEquals(
            "https://mooc1.chaoxing.com/mooc2/work/list?courseId=240123456&classId=987654&enc=ABCDEF123456",
            url
        )
    }

    @Test
    fun `缺 workEnc 就不拼地址`() {
        val html = """<input type="hidden" name="courseid" value="1"/>
                     <input type="hidden" name="clazzid" value="2"/>"""
        val p = XxtWorkText.parseCourseParams(html)
        assertEquals("", XxtWorkText.workListUrl(p))
    }

    @Test
    fun `空页面回空参数`() {
        val p = XxtWorkText.parseCourseParams("")
        assertEquals("", p.courseId)
        assertTrue(!p.usable)
    }

    // 与文档一致：<li data="…workId=…&answerId=…" aria-label="名称 ; 状态">
    private val workList = """
        <ul>
          <li data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?courseId=1&classId=2&cpi=3&workId=111&answerId=222&enc=E"
              aria-label="第一次作业 ; 未交"></li>
          <li data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?courseId=1&classId=2&cpi=3&workId=333&answerId=444&enc=E"
              aria-label="第二次作业 ; 已完成"></li>
          <li data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?courseId=1&classId=2&workId=555&enc=E"
              aria-label="第三次作业&nbsp;; 待批阅"></li>
        </ul>
    """.trimIndent()

    @Test
    fun `作业列表抠出名称状态与 id`() {
        val list = XxtWorkText.parseList(workList)
        assertEquals(3, list.size)
        assertEquals("第一次作业", list[0].name)
        assertEquals("未交", list[0].status)
        assertEquals("111", list[0].workId)
        assertEquals("222", list[0].answerId)
        assertTrue(list[0].todo)
        assertEquals("第二次作业", list[1].name)
        assertEquals("已完成", list[1].status)
        assertTrue(!list[1].todo)
        // &nbsp; 要被还原成空格，不能把名字弄成「第三次作业&#160;」
        assertTrue(list[2].name.startsWith("第三次作业"))
        assertEquals("待批阅", list[2].status)
    }

    @Test
    fun `没有 aria-label 的 li 不算任务`() {
        val html = """<li data="x"><span>什么也没有</span></li>"""
        assertTrue(XxtWorkText.parseList(html).isEmpty())
    }

    @Test
    fun `按状态分组时未交在前已完成在后`() {
        val groups = XxtWorkText.groupByStatus(XxtWorkText.parseList(workList))
        assertEquals("未交", groups[0].first)
        assertEquals("待批阅", groups[1].first)
        assertEquals("已完成", groups[2].first)
    }

    @Test
    fun `出现新状态也不丢`() {
        val tasks = listOf(
            XxtWorkText.Task(name = "x", status = "退回了"),
            XxtWorkText.Task(name = "y", status = "未交")
        )
        val groups = XxtWorkText.groupByStatus(tasks)
        assertEquals(2, groups.size)
        assertTrue(groups.any { it.first == "退回了" })
    }

    @Test
    fun `汇总那句数清没交的有几项`() {
        val tasks = XxtWorkText.parseList(workList)
        val s = XxtWorkText.summary(tasks)
        assertTrue(s, s.contains("共 3 项"))
        assertTrue(s, s.contains("1 项还没交"))
    }

    @Test
    fun `全交了就说都交了`() {
        val tasks = listOf(XxtWorkText.Task(name = "x", status = "已完成"))
        assertTrue(XxtWorkText.summary(tasks).contains("都交了"))
    }

    @Test
    fun `空列表不编造`() {
        assertTrue(XxtWorkText.parseList("").isEmpty())
        assertTrue(XxtWorkText.summary(emptyList()).contains("没有"))
    }

    @Test
    fun `综合成绩抠那个数`() {
        val html = """<div class="overall">综合成绩<span class="num">87.5</span></div>"""
        assertEquals("87.5", XxtWorkText.parseOverallScore(html))
    }

    @Test
    fun `成绩页抠不到就回空而不是 0`() {
        assertEquals("", XxtWorkText.parseOverallScore("<html><body>无</body></html>"))
    }

    @Test
    fun `实体还原`() {
        assertEquals("a b", XxtWorkText.unescape("a&nbsp;b"))
        assertEquals("A & B", XxtWorkText.unescape("A &amp; B"))
    }

    @Test
    fun `章节 id 去重并保持出现顺序`() {
        val html = """<a href="x?chapterId=111&a=1">一</a><a href="y?knowledgeid=222">二</a>
            <a href="z?chapterId=111">重复</a>"""
        assertEquals(listOf("111", "222"), XxtWorkText.parseChapterIds(html))
    }

    @Test
    fun `任务点递归解析并保留未知状态`() {
        val json = """
            {"cards":[{"name":"第一章","attachments":[
              {"name":"视频 1","type":"4","isPassed":true},
              {"name":"文档 1","type":3,"isPassed":false},
              {"name":"测验 1","typeName":"测验"}
            ]}]}
        """.trimIndent()
        val pts = XxtWorkText.parsePointCards(json, "第 1 章")
        assertEquals(3, pts.size)
        assertEquals("第一章", pts[0].chapter)
        assertEquals("视频", pts[0].kind)
        assertEquals(true, pts[0].passed)
        assertEquals("文档", pts[1].kind)
        assertEquals(false, pts[1].passed)
        assertEquals("测验", pts[2].kind)
        assertEquals(null, pts[2].passed)
    }

    @Test
    fun `任务点空回包不编造`() {
        assertTrue(XxtWorkText.parsePointCards("", "第 1 章").isEmpty())
        assertTrue(XxtWorkText.parsePointCards("{}", "第 1 章").isEmpty())
    }

    @Test
    fun `课程页内嵌 stu 链接也能补出 cpi enc t 与 openc`() {
        val html = """
            <html><body>
            <input type="hidden" id="openc" value="OPEN-1"/>
            <a href="https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu?courseid=265868153&amp;clazzid=156089906&amp;cpi=568085234&amp;enc=4691e3212104e35d09224f5daaba7a03&amp;t=1797652300779">进入课程</a>
            </body></html>
        """.trimIndent()
        val p = XxtWorkText.parseCourseParams(html)
        assertEquals("265868153", p.courseId)
        assertEquals("156089906", p.classId)
        assertEquals("568085234", p.cpi)
        assertEquals("4691e3212104e35d09224f5daaba7a03", p.enc)
        assertEquals("1797652300779", p.t)
        assertEquals("OPEN-1", p.openc)
    }

    @Test
    fun `作业列表地址带上 MCP 实测的 workEnc openc 与页面 enc`() {
        val p = XxtWorkText.CourseParams(
            courseId = "265868153", classId = "156089906", cpi = "568085234",
            workEnc = "WORK-ENC", enc = "PAGE-ENC", openc = "OPEN-ENC", t = "1797652300779"
        )
        val urls = XxtWorkText.workListUrls(p, nowMs = 123L)
        val full = urls.firstOrNull { it.contains("isdisplaytable=2") }.orEmpty()
        assertTrue(full, full.contains("enc=WORK-ENC"))
        assertTrue(full, full.contains("stuenc=PAGE-ENC"))
        assertTrue(full, full.contains("openc=OPEN-ENC"))
        assertTrue(full, full.contains("cpi=568085234"))
        assertTrue(full, full.contains("t=123"))
        // 不能把页面 enc 当成作业 enc
        assertTrue(
            urls.none {
                it.contains("isdisplaytable=2") && Regex("[?&]enc=PAGE-ENC").containsMatchIn(it)
            }
        )
    }

    @Test
    fun `考试列表没有 examEnc 也能走小写标准入口`() {
        val p = XxtWorkText.CourseParams(
            courseId = "265868153", classId = "156089906", cpi = "568085234"
        )
        val urls = XxtWorkText.examListUrls(p, nowMs = 123L)
        assertEquals(
            "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?courseid=265868153&clazzid=156089906&cpi=568085234&ut=s",
            urls.first()
        )
        assertTrue(urls.none { it.contains("enc=") })
    }

    @Test
    fun `新版作业页按 overHidden2 与 status 解析`() {
        val html = """
            <ul>
              <li onclick="goTask(this);" data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/view?courseId=1&amp;classId=2&amp;workId=59290441&amp;answerId=56119431&amp;enc=E">
                <p class="overHidden2 fl">第一次作业</p>
                <p class="status fl">未交</p>
              </li>
              <li onclick="goTask(this);" data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/view?courseId=1&amp;classId=2&amp;workId=678&amp;enc=E">
                <p class="overHidden2 fl">第二次作业</p>
                <p class="status fl">已完成</p>
              </li>
            </ul>
        """.trimIndent()
        val list = XxtWorkText.parseList(html)
        assertEquals(2, list.size)
        assertEquals("第一次作业", list[0].name)
        assertEquals("未交", list[0].status)
        assertEquals("59290441", list[0].workId)
        assertEquals("56119431", list[0].answerId)
        assertTrue(list[0].url.contains("workId=59290441"))
        assertEquals("第二次作业", list[1].name)
        assertEquals("已完成", list[1].status)
    }

    @Test
    fun `新版考试页按 viewExamAnswer 与 overHidden2 解析`() {
        val html = """
            <ul>
              <li data="https://mooc1.chaoxing.com/exam-ans/mooc2/exam/view?examId=777">
                <p class="overHidden2 fl">期末考试</p>
                <p class="status fl">未做</p>
                <a onclick="viewExamAnswer('777','888')">查看</a>
              </li>
            </ul>
        """.trimIndent()
        val list = XxtWorkText.parseList(html)
        assertEquals(1, list.size)
        assertEquals("期末考试", list[0].name)
        assertEquals("未做", list[0].status)
        assertEquals("777", list[0].workId)
        assertEquals("888", list[0].answerId)
    }

    @Test
    fun `真实章节页从 cur 节点解析标题任务数与完成状态`() {
        val html = """
            <div class="chapter_unit">
              <li>
                <div class="chapter_item" id="cur265868153">
                  <a class="clicktitle"><span title="第一章 绪论">第一章 绪论</span></a>
                  <input type="hidden" class="knowledgeJobCount" value="2"/>
                  <span class="bntHoverTips">已完成</span>
                </div>
              </li>
              <li>
                <div class="chapter_item" id="cur265868154">
                  <a class="clicktitle">第二章 实验</a>
                  <span class="bntHoverTips">解锁</span>
                </div>
              </li>
            </div>
        """.trimIndent()
        val chapters = XxtWorkText.parseChapters(html)
        assertEquals(listOf("265868153", "265868154"), chapters.map { it.id })
        assertEquals("第一章 绪论", chapters[0].title)
        assertEquals(2, chapters[0].jobCount)
        assertEquals(true, chapters[0].finished)
        assertEquals(1, chapters[1].jobCount)
        assertEquals(true, chapters[1].needUnlock)
        assertEquals(listOf("265868153", "265868154"), XxtWorkText.parseChapterIds(html))
    }

    @Test
    fun `知识卡片页面里的 mArg 与 property 标题能解析`() {
        val html = """
            <html><script>
            mArg={"attachments":[
              {"type":"video","property":{"name":"第一讲视频"},"isPassed":true},
              {"type":"read","property":{"title":"阅读材料"},"isPassed":false},
              {"type":"workid","property":{"name":"章节测验"}}
            ],"defaults":{"cpi":"568085234"}};
            </script></html>
        """.trimIndent()
        val pts = XxtWorkText.parsePointCards(html, "第一章 绪论")
        assertEquals(3, pts.size)
        assertEquals("第一讲视频", pts[0].name)
        assertEquals("视频", pts[0].kind)
        assertEquals(true, pts[0].passed)
        assertEquals("阅读材料", pts[1].name)
        assertEquals("阅读", pts[1].kind)
        assertEquals(false, pts[1].passed)
        assertEquals("章节测验", pts[2].name)
        assertEquals("作业", pts[2].kind)
        assertEquals(null, pts[2].passed)
    }
}
