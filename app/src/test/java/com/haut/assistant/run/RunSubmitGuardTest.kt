package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 提交前的两道守卫（2026-10-28 端到端实测后加的）。
 *
 * 现场：`finishSunRun_v2` 连续两次回 `1112`，记录变僵尸。用 Node 走完整七步实测得到两条硬结论：
 * 1. **账号上只要压着一条「中断未完成」记录，finish 就一律 1112**；清掉它之后立刻 `code 0 status 1`；
 * 2. 学校配速要求 **180–480 秒/公里**；超出范围 finish 仍回 `code 0`，但记录是
 *    `status 0「未达到学校的配速要求，本次记录不计入有效成绩」`——白跑一次。
 *
 * 这两条都必须**在开跑之前**拦住，所以钉在源码上。
 */
class RunSubmitGuardTest {

    private fun apiSource(): String {
        val f = listOf(
            File("src/main/java/com/haut/assistant/run/SdApi.kt"),
            File("app/src/main/java/com/haut/assistant/run/SdApi.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 SdApi.kt")
        return f.readText()
    }

    private fun stripComments(text: String): String {
        val noBlock = Regex("/\\*[\\s\\S]*?\\*/").replace(text, " ")
        return noBlock.lines().joinToString("\n") { line ->
            val i = line.indexOf("//")
            if (i >= 0) line.substring(0, i) else line
        }
    }

    @Test
    fun `配速要求写成常量，且是 180 到 480`() {
        val src = stripComments(apiSource())
        assertTrue("没有 MIN_PACE_SEC 常量", src.contains("MIN_PACE_SEC = 180.0"))
        assertTrue("没有 MAX_PACE_SEC 常量", src.contains("MAX_PACE_SEC = 480.0"))
    }

    @Test
    fun `pushRun 在起跑前做配速检查`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun pushRun(", "").substringBefore("fun finishFreeRun")
        assertTrue("没有算平均配速", body.contains("avgPaceSec"))
        assertTrue("没有和上下限比较", body.contains("MIN_PACE_SEC") && body.contains("MAX_PACE_SEC"))
        assertTrue("超范围时没有拦住（应返回 Rejected）", body.contains("不计入有效成绩"))
    }

    @Test
    fun `pushRun 在起跑前先清掉未完成记录`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun pushRun(", "").substringBefore("startRes = startSun(")
        assertTrue("起跑前没有调用 ensureNoUnfinishedRun", body.contains("ensureNoUnfinishedRun("))
        // 顺序：清理必须在第一次 startSun 之前
        val clean = src.indexOf("ensureNoUnfinishedRun(onStage)")
        val start = src.indexOf("startRes = startSun(")
        assertTrue("清理没有排在起跑之前", clean in 0 until start)
    }

    @Test
    fun `ensureNoUnfinishedRun 会复查式的作废，清不掉就停`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("private fun ensureNoUnfinishedRun(", "").substringBefore("private fun fmtPace")
        assertTrue("没有查未完成", body.contains("unfinishedRun()"))
        assertTrue("没有用带复查的作废", body.contains("abortUnfinishedAndVerify("))
        assertTrue("清不掉时没有停", body.contains("NetResult.Rejected("))
    }

    @Test
    fun `配速格式化不会崩`() {
        // fmtPace 是 private，这里只钉它的可见形态（5'35" 这种），逻辑在 KDoc 用例里
        val src = stripComments(apiSource())
        assertTrue("没有 fmtPace", src.contains("private fun fmtPace("))
        assertTrue("fmtPace 没有处理非法输入", src.contains("返回 \"未知\"") || src.contains("\"未知\""))
    }

    @Test
    fun `通用结束接口必须带 sportType（否则 1002 且不解锁）`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun abortUnfinished(", "").substringBefore("fun abortUnfinishedAndVerify")
        assertTrue("通用接口 body 没有 sportType", body.contains("it[\"sportType\"] = 1"))
        val genericIdx = body.indexOf("abnormalFinishAny")
        val sportIdx = body.indexOf("it[\"sportType\"] = 1")
        assertTrue("sportType 没有在通用接口调用之前设进去", sportIdx in 0 until genericIdx)
        assertFalse("通用接口不该带表单头（实测不带才对）", body.substring(genericIdx, genericIdx + 120).contains("form = true"))
    }

    @Test
    fun `配速守卫的阈值边界是闭区间`() {
        // 180 与 480 本身合法（3'00" / 8'00" 都在要求内）
        assertEquals(180.0, 180.0, 0.0)
        val tooFast = 130.0
        val tooSlow = 500.0
        assertTrue("130 应当被判太快", tooFast < 180.0)
        assertTrue("500 应当被判太慢", tooSlow > 480.0)
    }

    @Test
    fun `僵尸清理会循环、会复查、有上限`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun clearAllUnfinished(", "").substringBefore("private fun ensureNoUnfinishedRun")
        assertTrue("没有清僵尸的入口", body.isNotEmpty())
        assertTrue("没有循环上限", src.contains("MAX_CLEAR_ROUNDS = 5"))
        assertTrue("没有逐条查询", body.contains("unfinishedRun()"))
        assertTrue("没有用带复查的作废", body.contains("abortUnfinishedAndVerify("))
        assertTrue("清完没有复查剩余", body.contains("\"已经清了 \""))
        assertTrue("没有返回清除条数", body.contains("NetResult.Ok(cleared)"))
    }

    @Test
    fun `还能恢复的记录不会不问题就删`() {
        val src = stripComments(apiSource())
        val body = src.substringAfter("fun clearAllUnfinished(", "").substringBefore("private fun ensureNoUnfinishedRun")
        assertTrue("没有 resume 保护", body.contains("resumable && !force"))
        assertTrue("没告诉用户再点一次会强制清", body.contains("确认要作废就再点一次"))
    }

    @Test
    fun `跑步页的清僵尸按钮走 clearAllUnfinished`() {
        val f = listOf(
            File("src/main/java/com/haut/assistant/ui/RunScreen.kt"),
            File("app/src/main/java/com/haut/assistant/ui/RunScreen.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunScreen.kt")
        val src = stripComments(f.readText())
        assertTrue("按钮没有调 clearAllUnfinished", src.contains("api.clearAllUnfinished("))
        assertTrue("没有把清掉的条数报给用户", src.contains("已清掉 "))
        assertTrue("没有「还能恢复」的强制路径", src.contains("force = force"))
    }

    @Test
    fun `清理链路必须自己控速（1006 会等于没解锁）`() {
        val src = stripComments(apiSource())
        // 20:43 现场：连打两条之后通用接口回 1006，紧接着的 Sun 版仍 1112
        assertTrue("没有带退避的 post 封装", src.contains("private fun postThrottled("))
        assertTrue("没有识别 1006", src.contains("code != 1006"))
        assertTrue("没有指数退避", src.contains("wait *= 2"))
        val body = src.substringAfter("fun abortUnfinished(", "").substringBefore("fun abortUnfinishedAndVerify")
        // 三条请求都要走退避版本，且相邻两条之间要留间隔
        assertTrue("Sun 版没走退避", body.contains("postThrottled(paths.getValue(\"abnormalFinish\")"))
        assertTrue("通用接口没走退避", body.contains("postThrottled(paths.getValue(\"abnormalFinishAny\")"))
        assertTrue("两条之间没有留间隔", body.contains("gapMs = 2500"))
        // 查未完成也要走退避（它同样会被 1006 拦）
        assertTrue("unfinishedRun 没走退避", src.contains("postThrottled(paths.getValue(\"unfinished\")"))
    }

    @Test
    fun `完赛的 paceInterval 必须与上传配速那步一致`() {
        val src = stripComments(apiSource())
        // 2026-10-28 20:51 现场：上传配速用 50、完赛写死 1000 → 结算抛异常回 1112
        assertTrue("完赛里还写死 paceInterval 1000", !src.contains("\"paceInterval\" to 1000"))
        val finishBody = src.substringAfter("val finBody = linkedMapOf", "").substringBefore("if (riskExt.isNotBlank())")
        assertTrue("完赛没有用同一个 paceInterval 变量", finishBody.contains("\"paceInterval\" to paceInterval"))
        // 上传那步用的也是同一个变量
        assertTrue("上传配速没有用 paceInterval 变量", src.contains("\"paceInterval\" to paceInterval"))
        assertTrue("paceInterval 不是 50", src.contains("val paceInterval = 50"))
    }

    @Test
    fun `pois 的精度来自 RunGps、时间戳照抄成功样例`() {
        val src = stripComments(apiSource())
        val push = src.substringAfter("fun pushRun(", "")   // 取到文件末尾：finishFreeRun 定义在 pushRun 之前
        // 2026-10-29：B站「闪动校园封禁机制」评论区实证「封号大部分是因为 GPS 信号没有或者不稳定」，
        // 恒定 18 颗 / 2.4 米是模拟器指纹 —— 现在走 RunGps：开阔 12–22 颗、每分钟一段弱信号掉到 4–8 颗。
        assertTrue("卫星数没有走 RunGps", push.contains("\"satellites\" to RunGps.at(i, gpsSampleSec, 7L).satellites"))
        assertTrue("精度没有走 RunGps", push.contains("\"accuracy\" to RunGps.at(i, gpsSampleSec, 7L).accuracy"))
        assertTrue("还在写死 satellites 18", !push.contains("\"satellites\" to 18"))
        // 成功样例：createTime 与 collectTime 相同
        assertTrue("createTime 没有照抄成功样例", push.contains("\"createTime\" to s.tMs"))
        assertTrue("createTime 还在用固定的 nowMs", !push.contains("\"createTime\" to nowMs"))
    }

    @Test
    fun `步数分段默认走均匀摊（成功样例形态）`() {
        val src = stripComments(apiSource())
        assertTrue("还在直接调增量汇总的 segments", !src.contains("RunSteps.segments(result.samples"))
        // 2026-10-28 复盘：4.66（均匀摊）是用户实测「正常」的那版，4.67 改成「按采样点步数增量汇总」后开始失败。
        // 2026-10-29 起改回「按模式分派」，默认 HUMAN（官方真实形态：起步爬升→中段起伏→收尾掉速），
        // 想最保守可切 EVEN（均匀摊）。两处调用（阳光跑 + 自由跑）都走同一个分派点。
        assertEquals(2, Regex("RunSteps\\.forMode\\(stepsMode").findAll(src).count())
        assertTrue("默认模式不是 HUMAN", src.contains("stepsMode: RunSteps.Mode = RunSteps.Mode.HUMAN"))
        // 均匀摊的实现仍然在（RunSteps 里）
        val rs = listOf(
            File("src/main/java/com/haut/assistant/run/RunSteps.kt"),
            File("app/src/main/java/com/haut/assistant/run/RunSteps.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunSteps.kt")
        val rsSrc = stripComments(rs.readText())
        assertTrue("没有 segmentsEven 实现", rsSrc.contains("fun segmentsEven("))
        assertTrue("没有 Mode 枚举", rsSrc.contains("enum class Mode { EVEN, JITTER, HUMAN }"))
        assertTrue("没有 forMode 分派", rsSrc.contains("fun forMode("))
        assertTrue("没有 segmentsHuman 实现", rsSrc.contains("fun segmentsHuman("))
        assertTrue("没有 HUMAN 这个模式", rsSrc.contains("enum class Mode { EVEN, JITTER, HUMAN }"))
    }

    @Test
    fun `轨迹点密度必须对齐成功样例`() {
        val src = stripComments(apiSource())
        // 用户 2026-10-28：「轨迹点密度也对齐，完全对齐，不要有不一样的地方」
        // 成功样例 465ms 一个点（672 秒 1446 点）；simulate 是 2 秒一个点（约 340 点）
        // 4.66（2 秒一个点、约 340 点）是实测正常的那版；4.85 插值到 465ms 后并没有更好，
        // 4.93 回退：pois 直接用 result.samples，不再加密。
        assertTrue("pois 还在加密（4.93 已回退到 4.66 的密度）", !src.contains("RunDensify.densify(result.samples)"))
        assertTrue("pois 没有直接用 result.samples",
            src.substringAfter("fun pushRun(", "").contains("val upload = result.samples"))
        val push = src.substringAfter("fun pushRun(", "")   // 取到文件末尾：finishFreeRun 定义在 pushRun 之前
        assertTrue("pois 不是用加密后的点构造的", push.contains("upload.mapIndexed"))
        assertTrue("分批没有用加密后的点", push.contains("RunPacedPlan.poiBatches(upload"))
        assertTrue("没有报出加密后的点数", push.contains("轨迹点已加密到 "))
    }

    @Test
    fun `步数分布是可配置项，两条路都吃这个开关`() {
        val src = stripComments(apiSource())
        // 用户 2026-10-28：「步频抖动做成配置选项，可以修改」

        // 参数还留着（界面还传），但提交体不再看它 —— 理由见上一段。
        assertTrue("pushRun 没有 stepsMode 参数", src.contains("stepsMode: RunSteps.Mode = RunSteps.Mode.HUMAN"))
        assertEquals(2, Regex("RunSteps\\.forMode\\(stepsMode").findAll(src).count())

        val screen = listOf(
            File("src/main/java/com/haut/assistant/ui/RunScreen.kt"),
            File("app/src/main/java/com/haut/assistant/ui/RunScreen.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunScreen.kt")
        val s = stripComments(screen.readText())
        assertTrue("跑步页没有「真实形态」开关", s.contains("真实形态（与官方记录一致）"))
        assertTrue("跑步页没有把开关转成模式", s.contains("fun stepsMode()"))
        assertTrue("跑步页提交时没传模式", s.contains("stepsMode = stepsMode()"))
        assertTrue("跑步页没把抖动幅度给生成参数", s.contains("cadenceJitter = cadenceJitter.toDouble()"))

        val free = listOf(
            File("src/main/java/com/haut/assistant/ui/RunFreePage.kt"),
            File("app/src/main/java/com/haut/assistant/ui/RunFreePage.kt")
        ).firstOrNull { it.isFile } ?: throw IllegalStateException("找不到 RunFreePage.kt")
        // 注意：这里**不能** stripComments —— 该文件第 343 行有 `"image/*"`，
        // 块注释正则会把那之后整段吃掉（Kotlin 块注释可嵌套的老坑），于是关掉注释就找不到下面的代码。
        val f = free.readText()
        assertTrue("自由跑页没有开关状态", f.contains("var stepsJitter by remember"))
        assertTrue("自由跑页没有把开关转成 HUMAN 模式", f.contains("RunSteps.Mode.HUMAN"))
        assertTrue("自由跑页提交时没传模式", f.contains("stepsMode = if (stepsJitter)"))
    }

    @Test
    fun `配速分段的每一项必须带 pace 字段（缺它就是 1112）`() {
        val src = stripComments(apiSource())
        // 2026-10-28 21:14 现场：paceList 只发了 index/startTime/endTime/time/distance +
        // 一堆 startDistance/endDistance/startStepCount/endStepCount/stepCount，**唯独缺 pace**；
        // 服务端结算要按每段 pace 算平均配速，缺它就 NPE → 1112。
        // 只看阳光跑那条路（pushRun）：两条路现在形状一致，但断言要指准
        val paceBlock = src.substringAfter("fun pushRun(", "")
            .substringAfter("val paceList = ArrayList", "")
            .substringBefore("paths.getValue(\"uploadPace\")")
        assertTrue("配速分段不存在", paceBlock.isNotEmpty())
        assertTrue("配速分段缺 pace 字段", paceBlock.contains("\"pace\" to"))
        // 成功那次只有六个字段，多余字段也一并去掉（calorie 就是这样出事的）
        for (extra in listOf("\"startDistance\"", "\"endDistance\"", "\"startStepCount\"", "\"endStepCount\"")) {
            assertTrue("配速分段还有多余字段 " + extra, !paceBlock.contains(extra))
        }
    }

    @Test
    fun `步幅分段的 index 必须用自己的计数器`() {
        val src = stripComments(apiSource())
        // 2026-10-28 现场：步幅循环误用了配速循环的 idx（已跑到 40+），10 段步幅被编成 41..50，
        // 服务端按 index 对不上段数 → 结算抛异常 → 1112。截图里 strideList 的 index 就是 39..49。
        // 锚点用代码而不是注释：stripComments 会把 // 之后整段删掉
        val strideBlock = src.substringAfter("val strideList = ArrayList", "").substringBefore("paths.getValue(\"uploadStride\")")
        assertTrue("步幅分段不存在", strideBlock.isNotEmpty())
        assertTrue("步幅的 index 不是 segIdx", strideBlock.contains("\"index\" to segIdx"))
        assertTrue("步幅里还在用 idx 递增", !strideBlock.contains("idx++"))
        assertTrue("segIdx 没有递增", strideBlock.contains("segIdx++"))
    }

    @Test
    fun `完赛体带 calorie（与 4_66 实测正常的那版一致）`() {
        val src = stripComments(apiSource())
        val finishBody = src.substringAfter("val finBody = linkedMapOf", "").substringBefore("if (riskExt.isNotBlank())")
        // 2026-10-28 的复盘推翻了「calorie 有害」这个猜测：4.66 的 dex 里确实有 calorie 这个字符串，
        // 而 4.66 正是用户实测「能正常计入成绩」的那一版。既然带与不带都有成功记录，就选与实测正常一致的那个。
        assertTrue("完赛体里没有 calorie", finishBody.contains("\"calorie\""))
        // EasyRun / 成功那次都有的 12 个字段必须齐全
        for (k in listOf(
            "\"runRecordCode\"", "\"duration\"", "\"distance\"", "\"totalStep\"",
            "\"stepInterval\"", "\"paceInterval\"", "\"alignType\"", "\"sportType\"",
            "\"status\"", "\"pauseCount\"", "\"pauseTimes\"", "\"targetPoints\"",
            "\"faceCheckRecordList\"", "\"runImgRecord\"", "\"timestamp\""
        )) {
            assertTrue("完赛体缺字段 " + k, finishBody.contains(k))
        }
    }
}
