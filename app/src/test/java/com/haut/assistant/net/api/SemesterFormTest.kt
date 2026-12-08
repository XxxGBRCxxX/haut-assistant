package com.haut.assistant.net.api

import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 从课表表单页上读「教务自己认的当前学年学期」。
 *
 * ## 这条为什么值钱
 *
 * 2026-10-13 用真账号实测的两种写法：
 * `xnm=2026&xqm=3` 回 33316 字节、21 门课；`xnm=2026-2027&xqm=3` 只回 **4 字节 `null`**。
 * 界面拿不到课表时只会显示「这个学期没有课」—— 把「查错了」说成「没有课」，
 * 是最气人的那种错。所以默认学期必须从页面上读，而且**读出来的值要原样送回去**。
 */
class SemesterFormTest {

    private companion object {
        /**
         * 真页面片段（课表查询页 `xskbcx_cxXskbcxIndex.html?gnmkdm=N2151`，2026-10-13 抓的）。
         * 注意 `selected="selected"` 与 `selected` 两种写法在正方的页面里都出现过，这里各放一个。
         */
        const val FORM = """
            <form id="xskbcxForm" method="post">
              <select name="xnm" id="xnm" class="form-control">
                <option value="2024">2024-2025</option>
                <option value="2025">2025-2026</option>
                <option value="2026" selected="selected">2026-2027</option>
              </select>
              <select name="xqm" id="xqm" class="form-control">
                <option selected value="3">1</option>
                <option value="12">2</option>
                <option value="16">3</option>
              </select>
            </form>
        """

        /** 点过别处、没有 selected 的页面（浏览器此时提交的是第一项） */
        const val NO_SELECTED = """
            <select name="xnm"><option value="2026">2026-2027</option><option value="2025">2025-2026</option></select>
            <select name="xqm"><option value="3">1</option><option value="12">2</option></select>
        """
    }

    @Test
    fun readsSelectedValuesVerbatim() {
        val s = SemesterForm.selectedSemester(FORM, Semester.guess())
        assertEquals(Semester("2026", "3"), s)
    }

    /** `startDate` 是用户自己设的（开学第一周周一），读学期时**一个字都不能动** */
    @Test
    fun keepsStartDateFromFallback() {
        val fallback = Semester("2025", "12", "2025-09-01")
        val s = SemesterForm.selectedSemester(FORM, fallback)
        assertEquals("2026", s?.xnm)
        assertEquals("3", s?.xqm)
        assertEquals("2025-09-01", s?.startDate)
    }

    /** 页面里没写 `selected` 时按第一项算（与浏览器的提交行为一致） */
    @Test
    fun missingSelectedFallsBackToFirstOption() {
        val s = SemesterForm.selectedSemester(NO_SELECTED, Semester.guess())
        assertEquals("2026", s?.xnm)
        assertEquals("3", s?.xqm)
    }

    /** 两个值缺一个就回 null —— 调用方继续用兜底，**绝不拼出半截的学期** */
    @Test
    fun halfFormIsNull() {
        val onlyYear = """<select name="xnm"><option value="2026" selected>2026-2027</option></select>"""
        assertNull(SemesterForm.selectedSemester(onlyYear, Semester.guess()))
        assertNull(SemesterForm.selectedSemester("", Semester.guess()))
        assertNull(SemesterForm.selectedSemester("<html>登录已过期</html>", Semester.guess()))
    }

    /** 选项列表给「手动选学期」用：值原样、标签是人话，且**不丢顺序** */
    @Test
    fun listsOptionsInOrder() {
        assertEquals(listOf("2024", "2025", "2026"), SemesterForm.years(FORM).map { it.value })
        assertEquals("2026-2027", SemesterForm.years(FORM)[2].label)
        assertEquals(listOf("3", "12", "16"), SemesterForm.terms(FORM).map { it.value })
        // 单引号写法与 value 不带引号都要认
        val odd = """<select name=xnm><option value=2026 selected>2026-2027</option></select>"""
        assertEquals(listOf("2026"), SemesterForm.years(odd).map { it.value })
    }
}
