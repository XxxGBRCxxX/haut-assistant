package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 信息页清单自身的一致性（不联网，纯查表）。
 *
 * 这里钉的都是「写错了不会报错、只会悄悄不生效」的那类问题：
 * 清单里 key 重了 → 两页在库里互相覆盖；[InfoPages.ALIASES] 的键与清单里的路径不一样 →
 * 别名永远命中不了，用户看到的是「教务里没有这一项」。
 */
class InfoPagesTest {

    /**
     * 存库的那一串路径去掉「怎么取」的前缀与学年学期之后的真路径。
     *
     * 两种前缀都要剥：[InfoPages.POST_PREFIX]（走表单 POST）与 [InfoPages.QUERY_PREFIX]
     * （走 `doType=query` 的 JSON 接口）；`#` 之后的年月学期是查询参数，不是路径的一部分。
     */
    private fun bare(p: String): String = p
        .removePrefix(InfoPages.POST_PREFIX)
        .removePrefix(InfoPages.QUERY_PREFIX)
        .substringBefore(InfoPages.TERM_MARK)
        .trim()

    @Test
    fun keysAreUnique() {
        val keys = InfoPages.ALL.map { it.key }
        assertEquals(keys.size, keys.distinct().size)
        assertNotNull(InfoPages.byKey(InfoPages.STUDENT_INFO_KEY))
    }

    /** 别名表的键必须是清单里**逐字**存在的路径（少一个字就永远命中不了） */
    @Test
    fun aliasesPointAtRealPages() {
        val real = InfoPages.ALL.map { bare(it.path) }.toSet()
        for ((path, names) in InfoPages.ALIASES) {
            assertTrue("别名键在清单里不存在：$path", real.contains(path))
            // 每个候选说法都要有内容，且不能只剩空串
            val candidates = names.split("|").map { it.trim() }
            assertTrue("别名没有候选说法：$path", candidates.all { it.isNotEmpty() })
            assertTrue("别名候选数量异常：$path", candidates.size >= 2)
        }
    }

    /** 哨兵不能长得像真页面，也不能被清单用上 */
    @Test
    fun missingSentinelIsNotAPage() {
        assertFalse(InfoPages.MISSING.startsWith("/"))
        assertTrue(InfoPages.ALL.none { bare(it.path) == InfoPages.MISSING })
        assertTrue(InfoPages.MISSING_HINT.isNotBlank())
    }

    /**
     * 考试安排那条路径：前半是 [InfoPages.QUERY_PREFIX]（真数据在 doType=query 的 JSON 上，
     * 直接 GET 只会拿到查询表单，见 [ExamTable]），后半可以带学年学期。
     */
    @Test
    fun examPathCarriesTheQueryPrefixAndTerm() {
        val plain = InfoPages.examPath()
        assertTrue("考试安排要走 QUERY 前缀：$plain", plain.startsWith(InfoPages.QUERY_PREFIX))
        assertEquals(InfoPages.EXAM_PATH, bare(plain))
        // 别名表的键就是这条真路径 —— 对不上就永远解析不到菜单里那一项
        assertTrue(InfoPages.ALIASES.containsKey(InfoPages.EXAM_PATH))
        // 清单里那一条也是同一条路（不带学期）
        assertEquals(plain, InfoPages.byKey(InfoPages.EXAM_KEY)?.path)

        val withTerm = InfoPages.examPath("2026", "3")
        assertEquals(InfoPages.EXAM_PATH, bare(withTerm))
        assertTrue("学期要写在 # 之后：$withTerm", withTerm.endsWith("${InfoPages.TERM_MARK}xnm=2026&xqm=3"))
        // 只给一半就当没给（教务要两个一起才按学期查）
        assertFalse(InfoPages.examPath("2026", "").contains(InfoPages.TERM_MARK))
        assertFalse(InfoPages.examPath("", "3").contains(InfoPages.TERM_MARK))
    }

    /** POST 前缀是「存库的那一串路径」的一部分，拼/拆必须可逆 */
    @Test
    fun postPrefixRoundTrips() {
        val p = InfoPages.post("/jwglxt/xtgl/index_cxYhxxIndex.html")
        assertTrue(p.startsWith(InfoPages.POST_PREFIX))
        assertEquals("/jwglxt/xtgl/index_cxYhxxIndex.html", p.removePrefix(InfoPages.POST_PREFIX))
        assertTrue(InfoPages.ALL.count { it.path.startsWith(InfoPages.POST_PREFIX) } >= 10)
    }

    /** 个人信息的兜底顺序：首页面板（人人打得开）在前，「修改个人信息」页在后 */
    @Test
    fun profileFallbacksAreOrdered() {
        assertEquals(listOf("user_info", "personal_edit"), InfoPages.PROFILE_FALLBACKS.map { it.key })
        assertTrue(InfoPages.PROFILE_FALLBACKS.all { it.path.startsWith(InfoPages.POST_PREFIX) })
        // 学籍页（老路径）不在兜底里 —— 它在不少年级回「系统维护页面」，当来源会让用户看到一张维护图
        assertTrue(InfoPages.PROFILE_FALLBACKS.none { it.key == InfoPages.STUDENT_INFO_KEY })
    }

    /** 菜单页地址就是登录后的首页（[MenuIndex] 从它上面抓菜单） */
    @Test
    fun menuPathIsTheIndexPage() {
        assertEquals("/jwglxt/xtgl/index_initMenu.html", InfoPages.MENU_PATH)
        assertTrue(InfoPages.MENU_PATH.startsWith("/jwglxt/"))
    }

    /**
     * 「教务里没有这一项」的判据只能是这条消息本身 —— 界面靠 [InfoPages.isMissing]
     * 把它与「拉取失败」分开说，所以两边必须认同一串字。
     */
    @Test
    fun missingHintIsRecognisedByItself() {
        assertTrue(InfoPages.isMissing(InfoPages.MISSING_HINT))
        assertFalse(InfoPages.isMissing(null))
        assertFalse(InfoPages.isMissing(""))
        assertFalse(InfoPages.isMissing("拉取失败"))
        // 911（这一页当前身份打不开）**不是**「没有这一项」：前者换个身份能打开，后者换谁都没有
        assertFalse(InfoPages.isMissing(com.haut.assistant.net.ZfHttp.ROLE_REJECTED_HINT))
        // 界面自己写的那句也得让人看懂，别只有哨兵能对上
        assertTrue(InfoPages.MISSING_HINT.contains("没有这一项"))
    }
}
