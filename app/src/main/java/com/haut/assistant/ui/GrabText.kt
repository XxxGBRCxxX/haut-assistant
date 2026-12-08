package com.haut.assistant.ui

import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.grab.GrabDecision
import com.haut.assistant.net.api.GrabApi
import java.util.Locale

/**
 * 抢课页的文案逻辑：**纯函数、零 Android 依赖**，JVM 单测一条条钉住。
 *
 * ## 为什么单独一个文件
 * 抢课这一页要说的话几乎全是「教务到底给了什么」，而有三类输入我们控制不了：
 *   1. 教务**什么都没给**（容量是空串）；
 *   2. 教务给了一个**不是数字**的值（状态列写的是「已满」「不可选」这类文字）；
 *   3. 教务**拒绝了**这次请求，原因只有服务端知道。
 * 把这三类输入的显示规则收在一个纯逻辑文件里，就能对着它们写测试，
 * 不必起模拟器、也不必等教务真的回一次「人数已满」。
 *
 * ## 四条不许破的纪律
 *   1. **转不出数字就是转不出，回 `—`，绝不回 0** —— 0 在教务那边是一个真人数，
 *      拿它冒充「不知道」会让用户以为这门课没人选。
 *   2. **探针原因、教务原文一律原样带上**（[preparedText] / [submitText] / [probeReasonText]），
 *      绝不翻译成「冲突了」这类我们自己下的结论 —— 需求文档第 10 条第 2 款：
 *      冲突由教务服务端校验，客户端只如实展示后端返回的原文。
 *   3. **失败说失败**：拿不到动态 ID 就说拿不到（[notSubmittableText]），
 *      不许说成「暂无数据」，也不许说成「抢课失败」——那是连提交都还没发生。
 *   4. **没有的事不编**：教务没给课程名就说没给，不许造一个占位课程名。
 *
 * ## 字面量里不许出现半角双引号
 * 工程自检脚本会扫这个。所有引用一律用中文引号「」。
 */
object GrabText {

    /** 空值统一用这个破折号（与 [GradeText.DASH] 是同一个字符）。 */
    const val DASH = "—"

    /** 教务某样东西没给时的统一说法。**不写「未知」**：那听着像我们会去查。 */
    const val NOT_GIVEN = "教务没给"

    /** 学期入参是空串时的说法。 */
    const val NO_SEMESTER = "没指定学期"

    /** 待选列表为空时这一块的标题与说明（见 GrabScreen 的空态）。 */
    const val EMPTY_TITLE = "教务没给待选课程"
    const val EMPTY_HINT = "现在是选课时间吗？不是选课时间或本轮没有余量时，教务这一页就是空的。"

    /** 正在拉列表时的说明。 */
    const val LOADING_NOTE = "正在向教务要待选课程"

    /** 两种失败的兜底话术。**必须区分「被拒绝」与「连不上」**：前者重试没用，后者该重试。 */
    const val REJECT_FALLBACK = "教务拒绝了这次请求"
    const val FAIL_FALLBACK = "连不上教务系统"

    /** 需要重新登录时的标题与兜底说明。 */
    const val NEED_LOGIN_TITLE = "需要重新登录"
    const val NEED_LOGIN_HINT = "登录已过期，请重新登录"

    /** 间隔短于 1 秒时的警告。与 `Prefs.MIN_GRAB_INTERVAL_MS` 是同一个门槛。 */
    const val TOO_FAST = "这个间隔太快了，教务通常会拒绝。"

    /** 动态参数没拿到时的说法。**这句是「不能提交」的两种原因之一**，不许混。 */
    const val NO_DYNAMIC_ID = "没拿到这一次的动态 ID（do_jxb_id 是空的）"

    /** 探针不放行时的说法。 */
    const val PROBE_DENIED = "前置校验不放行"

    // ------------------------------------------------------------------ 列表行

    /** 课程名。教务没给就**明说**，不编一个占位课程名。 */
    fun nameText(name: String): String = name.trim().ifEmpty { "教务没给课程名" }

    fun teacherText(teacher: String): String = teacher.trim().ifEmpty { "教务没给教师" }

    fun creditText(credit: String): String = credit.trim().ifEmpty { "教务没给学分" }

    fun timeText(time: String): String = time.trim().ifEmpty { "教务没给上课时间" }

    fun placeText(place: String): String = place.trim().ifEmpty { "教务没给地点" }

    /**
     * 人数那一行。
     *
     * 规则（每一条都有单测钉着）：
     *   - 两个都转得出数字 → `已选 30 / 容量 50`（0 也是真数字，照写）；
     *   - 容量转不出 → `已选 30 / 容量教务没给`；
     *   - 只有容量转得出 → `已选人数教务没给 / 容量 50`；
     *   - 两个都是空串 → `已选人数和容量教务都没给`（**是真的没给**，不是没转出来）；
     *   - 有值但都不是数字（教务写的是「满」这类文字）→ `—`，**绝不回 0**。
     */
    fun capacityText(selected: String, capacity: String): String {
        val sn = selected.trim().toIntOrNull()
        val cn = capacity.trim().toIntOrNull()
        return when {
            sn != null && cn != null -> "已选 $sn / 容量 $cn"
            sn != null -> "已选 $sn / 容量" + NOT_GIVEN
            cn != null -> "已选人数" + NOT_GIVEN + " / 容量 $cn"
            selected.isBlank() && capacity.isBlank() -> "已选人数和容量教务都没给"
            else -> DASH
        }
    }

    /**
     * 状态那一格。
     *
     * **教务写了什么就显示什么**（`stateText` 原文优先）——
     * 它可能带着我们猜不出的含义（比如「预选」「限本专业」），
     * 拿「可以试」去覆盖它就是在替教务下结论。
     * 教务没写时才按容量给一句我们自己的话。
     *
     * ## 这里**故意没有**「已选上」这一档
     * `GrabClass.selected` 是**这个教学班已经有多少人选了**，不是「我选上了没」。
     * 早期版本把它当布尔量用，界面上就会出现「已选上」紧挨着「已选 30 / 容量 50」
     * 这种自相矛盾的一行 —— 而且那是凭空捏造的结论（需求文档第 10 条第 2 款：
     * 选课状态由教务服务端说了算，客户端不预判）。
     * 真的「我选上了」只会出现在教务原文里，走上面的原文优先那一支。
     */
    fun stateOf(full: Boolean, stateText: String): String {
        val t = stateText.trim()
        if (t.isNotEmpty()) return t
        return if (full) "已满" else "可以试"
    }

    /**
     * 一行待选教学班的全部正文（不含课程名）。顺序固定，供界面与单测共用。
     *
     * 四行分别是：教师与学分 / 人数与状态 / 上课时间 / 地点。
     */
    fun rowLines(item: GrabApi.GrabClass): List<String> = listOf(
        "教师 " + teacherText(item.teacher) + " · 学分 " + creditText(item.credit),
        capacityText(item.selected, item.capacity) + " · " + stateOf(item.full, item.stateText),
        "上课时间 " + timeText(item.time),
        "地点 " + placeText(item.place)
    )

    // ------------------------------------------------------------------ 手动单次抢课

    /** 探针原因的原文。教务没给就**承认没给**，不替它编一个原因。 */
    fun probeReasonText(p: GrabApi.Prepared): String =
        p.probeReason.trim().ifEmpty { "教务没给不允许选的原因原文" }

    /**
     * 展开教学班 + 前置探针之后，把中间结果拼成人话给用户看。
     *
     * 三件事各占一行、都要出现：**动态 ID 拿到了没 / 选课控制参数拿到了没 / 探针放行没**。
     * 探针不放行时，紧接着一行是**教务的原因原文**（[probeReasonText]）。
     * 这一步只是「问」，还没有提交，所以这里的文案不许出现「抢课失败」。
     */
    fun preparedText(p: GrabApi.Prepared): String {
        val lines = ArrayList<String>(5)
        lines.add("教学班号（jxb_id）：" + p.jxbId.trim().ifEmpty { NOT_GIVEN })
        lines.add(
            "这一次请求的动态参数（do_jxb_id）：" +
                (if (p.doJxbId.isNotBlank()) "拿到了" else "没拿到")
        )
        lines.add(
            "选课控制参数（xkkz_id）：" +
                (if (p.xkkzId.isNotBlank()) "拿到了" else NOT_GIVEN)
        )
        lines.add("前置校验：" + (if (p.allowed) "教务放行" else "教务不允许选"))
        if (p.allowed) {
            if (p.probeReason.isNotBlank()) {
                lines.add("前置校验的说明：" + p.probeReason.trim())
            }
        } else {
            lines.add("教务的原话：" + probeReasonText(p))
        }
        return lines.joinToString("\n")
    }

    /**
     * 为什么不能提交。**两种原因必须分开说**：是[NO_DYNAMIC_ID]，还是[PROBE_DENIED]。
     * 混成一句「不能选这门」会让用户不知道是该重试还是该换一门。
     *
     * [GrabApi.Prepared.submittable] 为 true 时回空串（调用方据此不画这一行）。
     */
    fun notSubmittableText(p: GrabApi.Prepared): String {
        if (p.submittable) return ""
        val noId = p.doJxbId.isBlank()
        val denied = !p.allowed
        return when {
            noId && denied ->
                "不能提交：" + NO_DYNAMIC_ID + "，而且" + PROBE_DENIED +
                    "。教务的原话：" + probeReasonText(p)
            noId ->
                "不能提交：" + NO_DYNAMIC_ID + "。没有它，提交必然被教务拒。"
            denied ->
                "不能提交：" + PROBE_DENIED + "。教务的原话：" + probeReasonText(p)
            else -> "不能提交：这一步教务没有给出可用的结果。"
        }
    }

    /** 提交这一会的标题。四种结果各是一件事，标题就不许合并。 */
    fun submitTitle(outcome: GrabApi.SubmitOutcome): String = when (outcome) {
        is GrabApi.SubmitOutcome.Ok -> "教务接受了这次选课"
        is GrabApi.SubmitOutcome.Rejected -> "教务拒绝了这次选课"
        is GrabApi.SubmitOutcome.Failed -> "这次提交没有完成"
        GrabApi.SubmitOutcome.NeedLogin -> NEED_LOGIN_TITLE
    }

    /**
     * 提交结果的正文。四分支各有明确文案：
     *   - [GrabApi.SubmitOutcome.Ok]：**带上教务原文**，不自己替它宣布成功细节；
     *   - [GrabApi.SubmitOutcome.Rejected]：**原样带上教务的 reason**（可能写着冲突 / 已满 / 不满足条件）；
     *   - [GrabApi.SubmitOutcome.Failed]：说清这是**请求没走通**，不是教务拒绝（这两种该做的事不同）；
     *   - [GrabApi.SubmitOutcome.NeedLogin]：说清要重新登录，并说明之后要重走一遍。
     */
    fun submitText(outcome: GrabApi.SubmitOutcome): String = when (outcome) {
        is GrabApi.SubmitOutcome.Ok ->
            "教务接受了这一次选课。教务的原话：" +
                outcome.message.trim().ifEmpty { "教务没有再做说明" }
        is GrabApi.SubmitOutcome.Rejected ->
            "教务拒绝了这一次选课。教务的原话：" +
                outcome.reason.trim().ifEmpty { "教务没给原因原文" }
        is GrabApi.SubmitOutcome.Failed ->
            "这一次提交没有完成：不是教务拒绝，是这次请求本身没走通。" +
                outcome.message.trim().ifEmpty { "网络层没给原因" }
        GrabApi.SubmitOutcome.NeedLogin ->
            "教务说这次会话不认了，需要重新登录。登录之后再从「抢这门」重新走一遍 —— " +
                "每一步的动态参数都要现取，不能拿刚才那一组接着用。"
    }

    /** 提交结果下面那句「接下来能做什么」。告诉用户下一步，而不是空泛地让他重试。 */
    fun submitHint(outcome: GrabApi.SubmitOutcome): String = when (outcome) {
        is GrabApi.SubmitOutcome.Ok ->
            "到底是不是你要的那一门，去教务网页或课表上核一遍。"
        is GrabApi.SubmitOutcome.Rejected ->
            "上面是教务的原话。本机不做冲突预判，也不会替你把它改写成别的原因。"
        is GrabApi.SubmitOutcome.Failed ->
            "可以再试一次；每次提交都要重新展开教学班拿新的动态参数。"
        GrabApi.SubmitOutcome.NeedLogin ->
            "这一页不会拿旧会话硬试 —— 密码可能已经改了，反复试会把账号试到锁定。"
    }

    // ------------------------------------------------------------------ 学期与自动抢课

    /**
     * 学期显示。空串回[NO_SEMESTER]，否则**原样**显示。
     *
     * 故意不解析：`2025-2026-3` 是教务的 xnm-xqm 原值，美化过的字符串再拼回去经常差一格。
     */
    fun semesterText(key: String): String = key.trim().ifEmpty { NO_SEMESTER }

    /**
     * 毫秒 → 人话。整秒不带小数点（3000 → `3 秒`），不是整秒保留一位小数（1500 → `1.5 秒`）。
     *
     * 说「1.5 秒」而不是「2 秒」：轮询间隔是我们真会照着发的值，
     * 四舍五入会让用户按 2 秒的预期去理解一个 1.5 秒的请求节奏。
     */
    fun secondsText(ms: Long): String {
        if (ms <= 0L) return "0 秒"
        if (ms % 1000L == 0L) return "${ms / 1000L} 秒"
        return String.format(Locale.US, "%.1f 秒", ms / 1000.0)
    }

    /**
     * 建自动抢课任务时那句参数说明：`每隔 3 秒试一次，最多 100 次`。
     *
     * 两条：
     *   - 次数小于 1 时的语义是**不限次数**（与抢课任务实体一致），照实说，不显示「最多 0 次」；
     *   - 间隔短于 1 秒（`Prefs.MIN_GRAB_INTERVAL_MS`）时追加[TOO_FAST]。
     */
    fun taskConfirmText(intervalMs: Long, maxAttempts: Int): String {
        val tries = if (maxAttempts <= 0) "不限次数" else "最多 $maxAttempts 次"
        val base = "每隔 " + secondsText(intervalMs) + "试一次，" + tries
        return if (intervalMs < 1000L) base + "。" + TOO_FAST else base
    }

    /**
     * 任务建好之后的那段话。
     *
     * **必须写明「这一版后台自动抢课的开关在抢课任务页」**，并且不许让用户以为
     * 本页已经把它跑起来了 —— 本页只负责把任务写进本机任务表这一件事。
     */
    fun autoTaskNoticeText(taskId: Long, intervalMs: Long, maxAttempts: Int): String {
        val tries = if (maxAttempts <= 0) "不限次数" else "最多 $maxAttempts 次"
        return "任务已经建立（本机编号 $taskId）：每隔 " + secondsText(intervalMs) + "试一次，" + tries + "。\n\n" +
            "这一版后台自动抢课的开关在「抢课任务」页：去那里能看到每一个任务是等待中、在抢、还是已经结束，" +
            "也能暂停、恢复、删除。\n\n" +
            "本页不替你启动后台：如果「抢课任务」页显示它还没在跑，那就是后台引擎还没接上 —— " +
            "这一页不会假装它已经在替你抢。"
    }

    /** 建任务失败时的说法。**说失败**，不假装任务建好了。 */
    const val AUTO_CREATE_FAILED = "任务没有建成：写本机任务表的时候出了错，请再试一次。"

    // ------------------------------------------------------------------ 随机延迟（轮询抖动）

    /**
     * 随机延迟的出厂默认（毫秒）。与 `Prefs.DEFAULT_GRAB_JITTER_MS` 是同一个数 ——
     * 偏好被清掉之后界面读到的就是那个默认值，这里只在界面上把它写出来。
     */
    const val DEFAULT_JITTER_MS = 800L

    /**
     * 「抖动为什么要存在」那句话。设置页与建任务对话框**逐字用这一句**，
     * 好让两个地方说的是同一件事，改也只改一处。
     */
    const val JITTER_WHY =
        "抖动是为了不让自己看起来像机器：每轮实际等待 = 间隔 + 一个 0 到上限之间的随机毫秒数。" +
            "教务看到的是忽快忽慢的请求，而不是一个精确到毫秒的节拍。"

    /** 抖动上限滑杆的顶。与 `Prefs.setGrabJitterMs` 的夹取上限是同一个数。 */
    const val JITTER_MAX_MS = 10_000L

    /** 抖动滑杆的步进。 */
    const val JITTER_STEP_MS = 100L

    /** 抖动关着时那句话。**照实说固定间隔更容易被认出来**，不粉饰。 */
    const val JITTER_OFF_NOTE = "现在是固定间隔（不加抖动）：请求间隔一模一样，最容易被风控看出规律。"

    /** 间隔下限那句话。这是**真的理由**，不是随便定的数。 */
    const val MIN_INTERVAL_NOTE =
        "间隔下限是 1 秒：再快不是更努力，是更容易被教务当成机器请求、把你的 IP 封掉。"

    /**
     * 一次实际等待：间隔本身 + 这一轮抖出来的随机毫秒数。
     */
    data class Jittered(val waitMs: Long, val jitterMs: Long)

    /**
     * 本轮实际等多少毫秒。
     *
     * 三条规则（都有单测钉着）：
     *   - 间隔先夹到 `Prefs.MIN_GRAB_INTERVAL_MS`（0 或负数不许当「立刻重试」用）；
     *   - `jitter <= 0` ⇒ [Jittered.jitterMs] 恒为 0、等待**严格等于**间隔；
     *   - `jitter > 0` ⇒ 在 `0..jitter` 之间取一个随机毫秒数加上去，
     *     `random(0)` 回 0、`random(jitter)` 回 jitter，两端都取得到。
     *
     * [random] 是随机源本身（`(Long) -> Long`，回 `0..bound` 闭区间）。
     * 单测传固定函数进去，所以「真随机」这件事与「边界对不对」这件事能分开验。
     */
    fun jitteredInterval(intervalMs: Long, jitterMs: Long, random: (Long) -> Long): Jittered {
        val base = intervalMs.coerceAtLeast(Prefs.MIN_GRAB_INTERVAL_MS)
        if (jitterMs <= 0L) return Jittered(base, 0L)
        val bound = jitterMs.coerceAtMost(JITTER_MAX_MS)
        val extra = random(bound).coerceIn(0L, bound)
        return Jittered(base + extra, extra)
    }

    /** 抖动上限的人话：`关着` / `最多再等 800 毫秒`。 */
    fun jitterText(jitterMs: Long): String =
        if (jitterMs <= 0L) "关着（不加抖动）" else "最多再等 $jitterMs 毫秒"

    /**
     * 等待那一句（给日志与「最近一条消息」用）：
     * `实际等 3.4 秒（间隔 3 秒 + 抖动 400 毫秒）`。
     *
     * 为什么要说清「实际」：用户按 3 秒的预期数着日志里的条数，
     * 结果每一条都比 3 秒慢一点或快一点，不写明白就会以为程序算错了。
     */
    fun jitteredWaitText(waitMs: Long, intervalMs: Long, jitterMs: Long): String {
        if (jitterMs <= 0L) return "实际等 " + secondsText(waitMs) + "（间隔 " + secondsText(intervalMs) + "）"
        return "实际等 " + secondsText(waitMs) + "（间隔 " + secondsText(intervalMs) +
            " + 抖动 " + jitterMs + " 毫秒）"
    }

    /** 建任务时把等待规则写进日志的那一句。**固定间隔与随机抖动说的是两句话**，不许合并。 */
    fun waitLogText(intervalMs: Long, jitterMs: Long, maxAttempts: Int): String {
        val tries = if (maxAttempts <= 0) "不限次数" else "最多 $maxAttempts 次"
        return taskConfirmText(intervalMs, maxAttempts) + "（" + tries + "）；" +
            if (jitterMs <= 0L) {
                "不加抖动：每一轮等的时间都一样。"
            } else {
                "每一轮在间隔之上再加 0 到 $jitterMs 毫秒的随机延迟。"
            }
    }

    // ------------------------------------------------------------------ 自动接着抢下一门

    /** 这一门后面排了几门（给建任务对话框用的人话）。 */
    fun autoNextSummaryText(queue: List<GrabDecision.QueueCourse>, rounds: Int): String {
        if (queue.isEmpty()) return ""
        val first = queue.first()
        val head = "这一门没抢到就接着抢「" + first.name + "」"
        val rest = if (queue.size > 1) "，再往后还有 " + (queue.size - 1) + " 门" else ""
        return "自动接抢最多 $rounds 门：" + head + rest + "。"
    }

    /** 自动接抢关着（或者队列里没有下一门）时的那句话。 */
    fun autoNextNoneText(rounds: Int): String =
        "自动接抢最多 $rounds 门（现在关着，这一门没抢到就停在这里）。"

    /**
     * 建好队列之后的那段话。**必须说清两件事**：先抢哪一门、后面排了哪几门。
     * 用户以为「建了一条任务」，实际建的是好几条 —— 不说清楚，任务列表里多出来的行就成了惊吓。
     */
    fun autoQueueNoticeText(head: String, queue: List<GrabDecision.QueueCourse>, intervalMs: Long, maxAttempts: Int): String {
        val tries = if (maxAttempts <= 0) "不限次数" else "最多 $maxAttempts 次"
        val order = queue.mapIndexed { i, c -> (i + 2).toString() + ". " + c.name }.joinToString("；")
        return "任务已经建好：先抢「" + head + "」；没抢到就按这个顺序自动接着抢：" + order + "。\n\n" +
            "每一门都是「每隔 " + secondsText(intervalMs) + "试一次，" + tries + "」，" +
            "一门试完才轮到下一门。\n\n" +
            "每一门在「抢课任务」里各占一行，谁在抢、谁在等、谁没抢到都看得到。"
    }
}
