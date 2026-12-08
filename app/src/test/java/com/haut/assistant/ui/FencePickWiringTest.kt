package com.haut.assistant.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「选场地」必须真的换围栏（用户 2026-10-27：选哪个校区都在嵩山路）。
 *
 * 为什么用「读源码」的测试：这条链路全在 Compose 页面里（点 chips → 改三个状态 → 提交时带 fenceCode），
 * 没有可注入的接缝，也没法在 JVM 里跑 Compose。上一版的病根恰恰是**只改了经纬度**：
 * `fenceCode` 还是「拉围栏」时取的第一个 —— 界面上看着换了校区，提交落在嵩山路。
 *
 * 这个测试钉三件事：
 * 1. 场地 chips 的点击必须走 `chooseFence(...)`，不许再自己写 `latText = ...`；
 * 2. `chooseFence` 里必须同时设置 `fence`、`fenceCode`、中心坐标；
 * 3. 提交前必须校验「起点在该围栏内」。
 */
class FencePickWiringTest {

    private fun source(): String {
        val candidates = listOf(
            File("src/main/java/com/haut/assistant/ui/RunScreen.kt"),
            File("app/src/main/java/com/haut/assistant/ui/RunScreen.kt")
        )
        val f = candidates.firstOrNull { it.isFile }
            ?: throw IllegalStateException("找不到 RunScreen.kt，试过：" + candidates.joinToString(" 与 "))
        return f.readText()
    }

    /** 去掉注释，避免把说明文字当成代码。 */
    private fun code(): String {
        val noBlock = Regex("/\\*[\\s\\S]*?\\*/").replace(source(), " ")
        return noBlock.lines().joinToString("\n") { line ->
            val i = line.indexOf("//")
            if (i >= 0) line.substring(0, i) else line
        }
    }

    @Test
    fun `场地选择必须同时换围栏与围栏码`() {
        val src = code()
        assertTrue("没有 chooseFence：场地选择又退化成「只填坐标」了", src.contains("fun chooseFence("))
        // chooseFence 函数体里三样都要有
        val body = src.substringAfter("fun chooseFence(", "")
        assertTrue("chooseFence 没有设置围栏多边形 fence = ...", body.contains("fence = pts"))
        assertTrue("chooseFence 没有设置围栏码 fenceCode = ...", body.contains("fenceCode = code"))
        assertTrue("chooseFence 没有换中心坐标 latText = ...", body.contains("latText = "))
    }

    @Test
    fun `场地 chips 的点击走 chooseFence，不再自己改坐标`() {
        val src = code()
        // 场地那排 chips：出现 onClick = { chooseFence(o) }
        assertTrue("场地 chips 没有调用 chooseFence", src.contains("onClick = { chooseFence(o) }"))
        // 旧写法（chip 里直接 latText = ...）不许再出现在 chips 分支里
        val chipsBlock = src.substringAfter("场地（点一下换围栏与中心坐标", "")
            .substringBefore("摇杆", "")
        assertTrue("场地 chips 里还在自己改 latText：又回到「只填坐标」了", !chipsBlock.contains("latText = \"%.6f\".format(c.lat)"))
    }

    @Test
    fun `提交前校验起点在选中围栏内`() {
        val src = code()
        assertTrue("提交前没有校验「起点在围栏内」", src.contains("pointInPolygon(lat, lng, fence)"))
        assertTrue("校验后没有对应的提示文案", src.contains("不在当前场地"))
    }

    @Test
    fun `换场地会把旧轨迹作废`() {
        val body = code().substringAfter("fun chooseFence(", "").substringBefore("LaunchedEffect", "")
        assertTrue("换场地后没有清掉旧轨迹（result = null），会拿旧场地的轨迹去提交", body.contains("result = null"))
    }

    @Test
    fun `生成时必须把距离传进 Config（改距离失效的根因）`() {
        val src = code()
        // 2026-10-28 的现场：Config 里漏了 targetDistanceM，输入框改什么都跑 2005 米
        assertTrue("Config 里没有 targetDistanceM：改距离会再次失效", src.contains("targetDistanceM = dist"))
        // 距离要走区间解析，不能再直接 toDoubleOrNull
        assertTrue("距离没有走 RunDistance.parse", src.contains("RunDistance.parse(distText)"))
        // 人脸那张卡的目标距离也要走解析（否则区间会退回 2005）
        assertTrue("人脸卡片还在直接 toDoubleOrNull 距离", !src.contains("targetDistanceM = distText.trim().toDoubleOrNull()"))
    }

    @Test
    fun `生成完成要报出实际距离`() {
        val src = code()
        assertTrue("生成后没有报出实际用的距离（用户没法判断改没生效）", src.contains("本次生成 "))
    }
}
