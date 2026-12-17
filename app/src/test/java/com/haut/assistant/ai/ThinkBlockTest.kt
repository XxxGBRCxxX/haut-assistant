package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 2026-12-14：按实测的工大 AI 协议，模型会把思考写在正文里的【思考】…（常省略收尾）。
 * 这里钉住 [ThinkBlock] 的拆法：思考进 think、正文干净、切不开就一个字都不动；
 * 以及流式任意分片结果与非流式一致（界面是流式收字，思考块被切开成多片是常态）。
 */
class ThinkBlockTest {

    private fun norm(s: String): String = s.filterNot { it.isWhitespace() }

    private fun streamOf(text: String, cuts: List<Int>): Pair<String, String> {
        var think = ""
        var content = ""
        val st = ThinkBlock.Stream(
            onThink = { think += it },
            onContent = { content += it }
        )
        var last = 0
        for (c in cuts) {
            st.push(text.substring(last, c))
            last = c
        }
        st.push(text.substring(last))
        st.flush()
        return think to content
    }

    private fun check(text: String, wantThink: String, wantContent: String) {
        val s = ThinkBlock.split(text)
        assertEquals(wantThink, s.think)
        assertEquals(wantContent, s.text)
        // 流式：任意两刀分片，结果与整段一致
        for (i in 0..text.length) {
            val (t, c) = streamOf(text, listOf(i))
            assertEquals(text, norm(wantThink), norm(t))
            assertEquals(text + "@" + i, norm(wantContent), norm(c))
        }
        // 多处分片（每隔两字一刀）
        val cuts = (0..text.length step 2).toList()
        val (t, c) = streamOf(text, cuts)
        assertEquals(text, norm(wantThink), norm(t))
        assertEquals(text, norm(wantContent), norm(c))
    }

    @Test
    fun `成对思考块：思考进 think，正文干净`() {
        check("【思考】想法一\n想法二【/思考】正文", "想法一\n想法二", "正文")
    }

    @Test
    fun `没收尾的单行思考：按换行切`() {
        check("【思考】用户要求只回答四个字，直接照做。\n1 + 1 等于 2。", "用户要求只回答四个字，直接照做。", "1 + 1 等于 2。")
    }

    @Test
    fun `没收尾的多行思考：按空行切`() {
        check("【思考】第一行想法\n第二行想法\n\n正文开始。", "第一行想法\n第二行想法", "正文开始。")
    }

    @Test
    fun `没收尾就直接吐工具围栏：围栏之前算思考`() {
        check("【思考】打算写文件\n```tool\n{\"tool\":\"write\"}\n```", "打算写文件", "```tool\n{\"tool\":\"write\"}\n```")
    }

    @Test
    fun `没收尾也没有换行：一个字都不动`() {
        check("【思考】没有换行也没有收尾", "", "【思考】没有换行也没有收尾")
    }

    @Test
    fun `正文中段的思考块也切得出来`() {
        check("前一句。【思考】想两秒【/思考】后一句。", "想两秒", "前一句。后一句。")
    }

    @Test
    fun `尖括号写法的思考块也认`() {
        check("<思考>多行一\n多行二</思考>正文", "多行一\n多行二", "正文")
    }

    @Test
    fun `没有标记的回答原样返回`() {
        val raw = "普通回答\n第二行\n"
        val s = ThinkBlock.split(raw)
        assertEquals("", s.think)
        assertEquals(raw, s.text)
        val (t, c) = streamOf(raw, listOf(1, 3, 7))
        assertEquals("", t)
        assertEquals(raw, c)
    }

    @Test
    fun `流式：开头标记被拆到多片也认得出来`() {
        val pieces = listOf("【", "思", "考", "】计划", "【/", "思考", "】\n", "正文")
        var think = ""
        var content = ""
        val st = ThinkBlock.Stream(
            onThink = { think += it },
            onContent = { content += it }
        )
        for (p in pieces) st.push(p)
        st.flush()
        assertEquals("计划", think)
        assertEquals("正文", content)
    }

    @Test
    fun `流式：收尾后正文开头空白被吃掉`() {
        var content = ""
        val st = ThinkBlock.Stream(onContent = { content += it })
        st.push("【思考】想一下【/思考】")
        st.push("\n")
        st.push("  正文")
        st.flush()
        assertEquals("正文", content)
    }

    @Test
    fun `流式：没有标记照常逐片吐出`() {
        var content = ""
        val st = ThinkBlock.Stream(onContent = { content += it })
        st.push("你")
        st.push("好")
        st.flush()
        assertEquals("你好", content)
    }

    @Test
    fun `流式：思考块后的工具围栏原样保留`() {
        var think = ""
        var content = ""
        val st = ThinkBlock.Stream(onThink = { think += it }, onContent = { content += it })
        st.push("【思考】先查个东西")
        st.push("\n```tool\n{}")
        st.push("\n```")
        st.flush()
        assertEquals("先查个东西", think)
        assertEquals("```tool\n{}\n```", content)
    }
}
