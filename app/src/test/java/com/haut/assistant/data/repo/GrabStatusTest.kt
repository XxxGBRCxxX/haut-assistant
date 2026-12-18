package com.haut.assistant.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabStatus] 的纯逻辑单测。
 *
 * 这一层看着只是几个常量，但它是**抢课的后台服务与界面共用的唯一判定**：
 * 「这个任务还要不要继续轮询」取决于 [GrabStatus.isTerminal]，
 * 一旦判错，表现要么是「已经选上了还在傻刷教务」（会被教务风控），
 * 要么是「任务其实还在跑，界面却显示已结束」（用户以为没抢上，重复下单）。
 */
class GrabStatusTest {

    @Test
    fun sixStatusConstantsHaveExpectedValues() {
        // 这些字面量与 `GrabDao.activeTasks()` / `finished()` 两条 SQL 里写的必须逐字一致
        assertEquals("PENDING", GrabStatus.PENDING)
        assertEquals("RUNNING", GrabStatus.RUNNING)
        assertEquals("PAUSED", GrabStatus.PAUSED)
        assertEquals("SUCCESS", GrabStatus.SUCCESS)
        assertEquals("FAILED", GrabStatus.FAILED)
        assertEquals("CANCELLED", GrabStatus.CANCELLED)
        assertEquals(6, GrabStatus.ALL.size)
    }

    @Test
    fun allContainsExactlyTheSixStates() {
        assertTrue(GrabStatus.ALL.contains(GrabStatus.PENDING))
        assertTrue(GrabStatus.ALL.contains(GrabStatus.RUNNING))
        assertTrue(GrabStatus.ALL.contains(GrabStatus.PAUSED))
        assertTrue(GrabStatus.ALL.contains(GrabStatus.SUCCESS))
        assertTrue(GrabStatus.ALL.contains(GrabStatus.FAILED))
        assertTrue(GrabStatus.ALL.contains(GrabStatus.CANCELLED))
    }

    @Test
    fun terminalStatesAreSuccessFailedCancelled() {
        assertTrue(GrabStatus.isTerminal(GrabStatus.SUCCESS))
        assertTrue(GrabStatus.isTerminal(GrabStatus.FAILED))
        assertTrue(GrabStatus.isTerminal(GrabStatus.CANCELLED))
    }

    @Test
    fun nonTerminalStatesArePendingRunningPaused() {
        assertFalse(GrabStatus.isTerminal(GrabStatus.PENDING))
        assertFalse(GrabStatus.isTerminal(GrabStatus.RUNNING))
        // PAUSED 不是终态：用户点了暂停，之后还要能继续
        assertFalse(GrabStatus.isTerminal(GrabStatus.PAUSED))
    }

    @Test
    fun isTerminalIgnoresCaseAndSurroundingSpaces() {
        assertTrue(GrabStatus.isTerminal("success"))
        assertTrue(GrabStatus.isTerminal("  Failed  "))
        assertTrue(GrabStatus.isTerminal("CANCELLED"))
        assertFalse(GrabStatus.isTerminal(" running "))
    }

    @Test
    fun unknownStateIsNotTerminal() {
        // 宁可让用户多点一次「停止」，也不要让一个看不懂的任务看起来已经收工
        assertFalse(GrabStatus.isTerminal(""))
        assertFalse(GrabStatus.isTerminal("   "))
        assertFalse(GrabStatus.isTerminal("WHATEVER"))
        assertFalse(GrabStatus.isTerminal("SUCCEEDED"))
    }

    @Test
    fun labelsAreChineseAndDistinct() {
        assertEquals("等待中", GrabStatus.label(GrabStatus.PENDING))
        assertEquals("抢课中", GrabStatus.label(GrabStatus.RUNNING))
        assertEquals("已暂停", GrabStatus.label(GrabStatus.PAUSED))
        assertEquals("已选上", GrabStatus.label(GrabStatus.SUCCESS))
        assertEquals("失败", GrabStatus.label(GrabStatus.FAILED))
        assertEquals("已取消", GrabStatus.label(GrabStatus.CANCELLED))
        // 六个标签互不相同，否则界面上两行分不清
        val labels = GrabStatus.ALL.map { GrabStatus.label(it) }
        assertEquals(6, labels.toSet().size)
    }

    @Test
    fun labelToleratesCaseAndSpaces() {
        assertEquals("抢课中", GrabStatus.label("running"))
        assertEquals("失败", GrabStatus.label("  FAILED "))
    }

    @Test
    fun blankLabelSaysUnknownInsteadOfEmptyText() {
        assertEquals("未知状态", GrabStatus.label(""))
        assertEquals("未知状态", GrabStatus.label("   "))
    }

    @Test
    fun unknownLabelIsEchoedBackInsteadOfGuessed() {
        // 服务端/旧版本写进来的未知值原样显示 —— 套一个中文标签会把问题藏起来
        assertEquals("SUCCEEDED", GrabStatus.label("SUCCEEDED"))
        assertEquals("待定", GrabStatus.label("待定"))
    }

    @Test
    fun logLevelConstantsAreStable() {
        // 日志等级是写进库的普通字符串，改名等于让历史日志的等级对不上
        assertEquals("INFO", GrabRepo.LEVEL_INFO)
        assertEquals("SUCCESS", GrabRepo.LEVEL_SUCCESS)
        assertEquals("CONFLICT", GrabRepo.LEVEL_CONFLICT)
        assertEquals("ERROR", GrabRepo.LEVEL_ERROR)
    }
}
