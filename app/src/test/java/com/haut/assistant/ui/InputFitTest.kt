package com.haut.assistant.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 键盘弹起时的两档收紧：边界都在这里钉着。 */
class InputFitTest {

    @Test
    fun `键盘没弹起时两样都不收`() {
        assertFalse(InputFit.compactInput(360, false))
        assertFalse(InputFit.hideBar(360, false))
        assertFalse(InputFit.compactInput(900, false))
    }

    @Test
    fun `横屏高度两样都收`() {
        assertTrue(InputFit.compactInput(360, true))
        assertTrue(InputFit.hideBar(360, true))
    }

    @Test
    fun `矮屏竖屏只收动作行`() {
        assertTrue(InputFit.compactInput(640 - 1, true))
        assertFalse(InputFit.hideBar(640 - 1, true))
    }

    @Test
    fun `常见竖屏一样都不收`() {
        assertFalse(InputFit.compactInput(780, true))
        assertFalse(InputFit.hideBar(780, true))
    }

    @Test
    fun `阈值本身是开区间`() {
        assertFalse(InputFit.compactInput(InputFit.COMPACT_MAX_DP, true))
        assertFalse(InputFit.hideBar(InputFit.HIDE_BAR_MAX_DP, true))
        assertTrue(InputFit.compactInput(InputFit.COMPACT_MAX_DP - 1, true))
        assertTrue(InputFit.hideBar(InputFit.HIDE_BAR_MAX_DP - 1, true))
    }

    @Test
    fun `收顶栏一定同时收动作行`() {
        for (h in 300..900) {
            if (InputFit.hideBar(h, true)) assertTrue("h=$h", InputFit.compactInput(h, true))
        }
    }
}
