package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「未完成跑步」这条链路的接线与口径（对齐 EasyRun）。
 *
 * 现场（用户 2026-10-28 截图）：闪动 App 自己点「结束跑步」都回「结束操作失败，请稍后再试！」，
 * 于是阳光跑再也起不来。EasyRun 的做法是 `run/queryUnFinishRun` → `run/abnormalFinishSunRun`
 * （`abnormalCodes=[7001]`，**不带** `app/api/v/pv/e/k` 表单头）→ **复查一次**，清不掉就停下并如实报错。
 *
 * 这里钉四件事：路径、无表单头优先、复查、以及「不许编造成功」。
 */
class RunAbortWiringTest {

    private fun apiSource(): String {
        val candidates = listOf(
            File("src/main/java/com/haut/assistant/run/SdApi.kt"),
            File("app/src/main/java/com/haut/assistant/run/SdApi.kt")
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: throw IllegalStateException("找不到 SdApi.kt")
    }

    private fun stripComments(text: String): String {
        val noBlock = Regex("/\\*[\\s\\S]*?\\*/").replace(text, " ")
        return noBlock.lines().joinToString("\n") { line ->
            val i = line.indexOf("//")
            if (i >= 0) line.substring(0, i) else line
        }
    }

    @Test
    fun `作废走 EasyRun 同一条路径 abnormalFinishSunRun`() {
        val src = stripComments(apiSource())
        assertTrue("路径不是 run/abnormalFinishSunRun", src.contains("\"abnormalFinish\" to \"/run/abnormalFinishSunRun\""))
        assertTrue("没发 abnormalCodes=7001", src.contains("\"abnormalCodes\" to listOf(7001)"))
        assertTrue("没带 runImgRecord", src.contains("SdCrypto.runImgRecord(runRecordCode"))
    }

    @Test
    fun `作废要按实测顺序来：Sun 版 → 通用接口再 Sun 版 → 不带表单头`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun abortUnfinished(", "").substringBefore("fun abortUnfinishedAndVerify")
        // 实测：先打 run/abnormalFinishRun 再打 abnormalFinishSunRun 才能清掉僵尸记录
        assertTrue("没有通用结束接口这条路径", src.contains("\"abnormalFinishAny\" to \"/run/abnormalFinishRun\""))
        val firstSun = body.indexOf("paths.getValue(\"abnormalFinish\")")
        val generic = body.indexOf("paths.getValue(\"abnormalFinishAny\")")
        val secondSun = body.indexOf("paths.getValue(\"abnormalFinish\")", firstSun + 1)
        assertTrue("通用接口没有排在第二次 Sun 版之前（实测顺序）", generic >= 0 && secondSun > generic)
        assertTrue("两次都失败还当成成功", body.contains("NetResult.Rejected("))
        // 文案统一由 RunAbortText 生成
        val verifyBody = src.substringAfter("fun abortUnfinishedAndVerify(", "").substringBefore("fun startFreeRun")
        assertTrue("复查时没有用 RunAbortText 生成文案", verifyBody.contains("RunAbortText.describe("))
    }

    @Test
    fun `1112 的解释放在 RunAbortText 里，且不劝人去闪动 App 点结束`() {
        val f = listOf(
            File("src/main/java/com/haut/assistant/run/RunAbortText.kt"),
            File("app/src/main/java/com/haut/assistant/run/RunAbortText.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunAbortText.kt")
        val src = stripComments(f.readText())
        assertTrue("没解释 1112", src.contains("1112"))
        assertTrue("没说下一步（过期/客服）", src.contains("过期") && src.contains("客服"))
        assertTrue("没提醒闪动 App 也一样失败", src.contains("一样"))
    }

    @Test
    fun `作废后必须复查未完成列表`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun abortUnfinishedAndVerify(", "").substringBefore("fun startFreeRun")
        assertTrue("作废后没有复查 unfinishedRun()", body.contains("unfinishedRun()"))
        assertTrue("复查发现仍在却没报错", body.contains("2070"))
    }

    @Test
    fun `起跑与自由跑两处都用了带复查的作废`() {
        val src = stripComments(apiSource())
        val count = Regex("abortUnfinishedAndVerify\\(").findAll(src).count()
        assertTrue("带复查的作废只用了 " + count + " 次（应为定义 1 次 + 至少 2 处调用）", count >= 3)
    }

    @Test
    fun `跑步页有手动结束入口（僵尸记录自救）`() {
        val f = listOf(
            File("src/main/java/com/haut/assistant/ui/RunScreen.kt"),
            File("app/src/main/java/com/haut/assistant/ui/RunScreen.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunScreen.kt")
        val src = stripComments(f.readText())
        assertTrue("没有「结束上次未完成跑步」按钮", src.contains("结束上次未完成跑步"))
        assertTrue("按钮没有调用带复查的作废", src.contains("api.abortUnfinishedAndVerify("))
    }

    @Test
    fun `起跑目标距离回到 4_66 的加五（那一版用户实测正常）`() {
        val src = stripComments(apiSource())
        // 2026-10-28 复盘：4.72 照 EasyRun 的「实际 − 目标 ∈ [0, +50]」把 +5 改成 −2，
        // 但 4.66（+5，差值 −5）才是用户实测「能正常计入成绩」的那版 —— 说明这所学校不按 EasyRun 那条卡。
        // 所以回到 +5，两处（阳光跑 / 自由跑）口径一致。
        assertTrue("阳光跑起跑目标不是 +5", src.contains("Math.round(result.distanceM).toInt() + 5"))
        assertTrue("自由跑起跑目标不是 +5", src.contains("startFreeRun(Math.max(1, Math.round(result.distanceM).toInt() + 5)"))
        assertTrue("还留着 -2 的老写法", !src.contains("Math.round(result.distanceM).toInt() - 2"))
    }
}
