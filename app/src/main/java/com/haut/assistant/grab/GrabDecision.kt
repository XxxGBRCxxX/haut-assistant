package com.haut.assistant.grab

import com.haut.assistant.data.db.ActiveGrabRow
import com.haut.assistant.data.db.GrabTaskAccountEntity
import com.haut.assistant.data.repo.GrabStatus

/**
 * 抢课引擎的判断逻辑。
 *
 * ## 为什么单独拆一个「零 Android 依赖」的文件
 * 抢课是**唯一会在用户不看屏幕的时候花钱花风险**的功能：它反复打教务接口，
 * 打错了轻则被风控、重则把账号试到锁定。这种事必须能上单测 ——
 * 而 Android 服务、通知、闹钟这些东西在 JVM 单测里跑不起来，所以判据全部搬到这里。
 *
 * ## 一条写进骨头里的规矩
 * **教务说「人数已满」「与已选课程冲突」不是停止重试的理由，恰恰是要继续试的理由** ——
 * 有人退课的那一刻余量就出来了，抢课工具存在的意义就是等那一刻。
 * 反过来，教务说「不在选课时间」时重试一万次也没用，纯属拿账号冒险。
 * 所以这里只挡「窗口关了」这一类，其余一律继续。
 *
 * 需求文档第 10 条第 2 款：**冲突由教务服务端校验，客户端不做预判**。
 * 这条代码一个字都没猜「这门课会不会冲突」——它只负责把教务的原话带回来。
 */
object GrabDecision {

    /** 最后一条消息最多留多少个字。数据库里那一列不该被一整页 HTML 撑爆。 */
    const val MAX_MESSAGE_CHARS = 200

    /**
     * 教务说了这些话，说明**选课窗口已经不在了**，再试没有意义。
     *
     * 这些都是「门关了」的说法，不是「这次没抢到」的说法。
     * 判别用「包含」而不是相等，是因为不同小版本的文案会多几个字、少几个字。
     */
    private val CLOSED_WORDS = listOf(
        "不在选课时间",
        "未到选课时间",
        // 「选课时间还没开始」这一句有两个来源：教务可能这么写，**我们自己那句兜底文案也长这样**
        // （`GrabApi.prepare` 拿不到选课凭证时说的）。以前我们自己的句子匹配不上，
        // 于是非选课期的自动抢课会一轮一轮重试到次数上限 —— 2026-10-15 由子代理读代码发现，
        // 这里补上；`GrabApi` 那边也改成优先把教务原话带出来（两边一起修才不会再犯）。
        "选课时间还没开始",
        "选课时间未开始",
        "选课时间未开放",
        "选课未开放",
        "选课窗口未开放",
        "选课窗口已关闭",
        "选课通道未开放",
        "选课时间已过",
        "选课时间已截止",
        "选课已截止",
        "本轮选课已结束",
        "选课时间已结束",
        "选课已结束",
        "选课尚未开始",
        "已过选课时间",
        "选课已经结束",
        "未开放",
        "禁止选课",
        "禁选",
        "不允许选课",
        "没有选课权限",
        "超出选课学分",
        "已达到选课学分上限"
    )

    /**
     * 值得再试一次吗？
     *
     * `reason` 是教务返回的原因原文。**空串算值得再试**（没给原因不等于门关了，
     * 而「不确定」时的正确做法是照用户设的次数继续试，不是悄悄停下）。
     */
    fun retryable(reason: String): Boolean {
        val t = reason.trim()
        if (t.isEmpty()) return true
        return CLOSED_WORDS.none { t.contains(it) }
    }

    /**
     * 这条原因是不是「其实已经有了」。
     *
     * 单独判出来是为了**文案**：教务回「该课程已选」时，把它说成「抢课失败」
     * 会让用户以为没抢到、再去点一次，而它其实已经在课表上了。
     * 这里只认那几句明确的说法，**不猜**（`已选人数` 这种含「已选」的容量字段不算）。
     */
    private val ALREADY_WORDS = listOf(
        "该课程已选",
        "已选中该课程",
        "已经选过",
        "已选过该课",
        "重复选课",
        "不能重复选",
        "请勿重复"
    )

    fun looksAlreadyPicked(reason: String): Boolean {
        val t = reason.trim()
        if (t.isEmpty()) return false
        return ALREADY_WORDS.any { t.contains(it) }
    }

    /** 截断一条要被写进数据库 / 通知的消息。空白折叠成单空格，超长留省略号。 */
    fun clip(text: String, max: Int = MAX_MESSAGE_CHARS): String {
        // 折叠**连续**空白，而不是把每个不可见字符各换成一个空格：
        // 教务回的正文常带 \r\n 与缩进，逐字符替换会得到「a  b」这种双空格。
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= max) return flat
        if (max <= 1) return flat.take(max)
        return flat.take(max - 1) + "…"
    }

    /** 「第 3 次 / 最多 100 次」。 */
    fun attemptText(attempts: Int, maxAttempts: Int): String {
        val a = if (attempts < 0) 0 else attempts
        val m = if (maxAttempts < 1) 1 else maxAttempts
        return "第 $a 次 / 最多 $m 次"
    }

    /** 「第 3 次没成功，等 3 秒再试」。 */
    fun waitingText(attempts: Int, maxAttempts: Int, intervalMs: Long): String {
        val secs = intervalMs / 1000.0
        val shown = if (secs == secs.toLong().toDouble()) {
            secs.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", secs)
        }
        return "${attemptText(attempts, maxAttempts)}没成功，等 $shown 秒再试"
    }

    /** 前台通知里那行进度：「正在抢课：2 个任务在跑」。 */
    fun progressText(running: Int): String {
        if (running <= 0) return "没有在跑的任务"
        return "正在抢课：$running 个任务在跑"
    }

    /**
     * 前台通知里那行进度（多账号版）：「正在抢课：2 个任务、3 个账号在跑」。
     *
     * 为什么不复用上面那个只报任务数的：多账号下「几个任务在跑」会**明显少报** ——
     * 一门课挂三个账号时它就报 1，用户会以为只有一个账号在替他抢，
     * 关不关另外两个账号都没底。两个数一起报才是实情。
     */
    fun progressText(tasks: Int, accounts: Int): String {
        if (accounts <= 0) return "没有在跑的任务"
        val t = if (tasks < 1) 1 else tasks
        return "正在抢课：$t 个任务、$accounts 个账号在跑"
    }

    /** 抢到了。标题带上课程名，正文说清「这是教务说的」。 */
    fun successTitle(courseName: String): String {
        val n = courseName.trim().ifBlank { "一门课" }
        return "抢到了：$n"
    }

    fun successText(message: String): String {
        val m = clip(message)
        return if (m.isBlank()) "教务确认选课成功，去课表页重新拉一次就能看到。" else "教务说：$m"
    }

    /** 彻底失败（试满了次数 / 窗口关了）。 */
    fun failedTitle(courseName: String): String {
        val n = courseName.trim().ifBlank { "这门课" }
        return "没抢上：$n"
    }

    fun giveUpText(attempts: Int, reason: String): String {
        val r = clip(reason)
        return if (r.isBlank()) {
            "试了 $attempts 次都没成功，教务一直没给原因。"
        } else {
            "试了 $attempts 次都没成功。教务最后说：$r"
        }
    }

    /** 窗口关了：立刻停，并如实说这是「没机会了」而不是「网络不好」。 */
    fun closedText(reason: String): String {
        val r = clip(reason)
        return "教务说选课窗口关了（$r），再试也没有意义，任务已停下。"
    }

    /** 需要重新登录。**任务要停下但不是失败** —— 用户登录之后还能接着抢。 */
    fun needLoginText(hint: String): String {
        val h = clip(hint)
        return if (h.isBlank()) {
            "教务说登录已过期。任务暂停了，重新登录之后可以继续。"
        } else {
            "教务说登录已过期（$h）。任务暂停了，重新登录之后可以继续。"
        }
    }

    /**
     * 这个任务现在该不该被引擎跑。
     *
     * `PAUSED` **不在**里面 —— 它是用户主动按下的暂停，引擎不许偷偷绕过它。
     * （`GrabStatus.isTerminal(PAUSED)` 为 false，所以只按 `activeTasks()` 过滤是不够的。）
     */
    fun shouldRun(status: String): Boolean =
        status == GrabStatus.PENDING || status == GrabStatus.RUNNING

    // ------------------------------------------------------------------ 多账号抢同一门课

    /**
     * 多账号文案里「这是哪个账号」的固定前缀。**全工程只有这一处写它**：
     * 通知、日志、任务行都靠 [withAccount] 拼，[withAccount] 又拿它做幂等判断，
     * 各自手写一遍的话迟早会出现「账号「甲」：账号「甲」：……」这种双前缀。
     */
    const val ACCOUNT_MARK = "账号「"

    /**
     * 一个账号在人话里叫什么。
     *
     * 顺序是**学号 → 姓名 → 昵称 → 账号 id**，与 `AccountEntity.label`（昵称优先）故意不同：
     * 抢课是多账号并行的场景，用户要一眼分清「哪一行是谁」——
     * 而昵称完全可以两个账号都叫「我」，学号不会重名。
     * 四样都没有（理论上不该发生）时退到 `账号 id`：**宁可难看，也不能两行长得一样**。
     */
    fun accountLabel(
        studentNo: String,
        realName: String,
        displayName: String,
        accountId: Long
    ): String {
        val no = studentNo.trim()
        if (no.isNotEmpty()) return no
        val real = realName.trim()
        if (real.isNotEmpty()) return real
        val nick = displayName.trim()
        if (nick.isNotEmpty()) return nick
        return "账号 $accountId"
    }

    /**
     * 把账号标识缀在一句话前面：`账号「2024001」：第 3 次没成功…`。
     *
     * **幂等**：已经带着前缀的文本原样返回。这条不是洁癖 —— 引擎里
     * 「写进关联行」与「写进日志」是两个出口，任何一处先拼过一次都会变成双前缀，
     * 而那种错在单账号下一年都看不出来。
     */
    fun withAccount(account: String, text: String): String {
        val t = text.trim()
        val who = account.trim().ifBlank { return t }
        if (t.startsWith(ACCOUNT_MARK)) return t
        if (t.isEmpty()) return "$ACCOUNT_MARK$who」"
        return "$ACCOUNT_MARK$who」：$t"
    }

    /** 通知标题也要能分辨是谁发的：「抢到了：高数（账号「2024001」）」。 */
    fun accountTitle(title: String, account: String): String {
        val t = title.trim()
        val who = account.trim()
        if (who.isEmpty()) return t
        return "$t（$ACCOUNT_MARK$who」）"
    }

    /**
     * 建任务时「用哪一个账号抢」列表里的一行。
     *
     * 单独一个类型是为了让界面那一行**不必自己拼字**：叫什么、是不是当前账号、
     * 有没有存着密码，全在这一份数据里，而它可以单测（Compose 那一层没法单测）。
     */
    data class AccountChoice(
        val accountId: Long,
        val label: String,
        val current: Boolean = false,
        val canAutoLogin: Boolean = true
    )

    /** 账号实体上的几个字段 → 勾选列表里的一行。叫什么由 [accountLabel] 定（**学号优先**）。 */
    fun accountChoice(
        accountId: Long,
        studentNo: String,
        realName: String,
        displayName: String,
        currentAccountId: Long,
        canAutoLogin: Boolean
    ): AccountChoice = AccountChoice(
        accountId = accountId,
        label = accountLabel(studentNo, realName, displayName, accountId),
        current = accountId == currentAccountId,
        canAutoLogin = canAutoLogin
    )

    /**
     * 勾选列表里那一行的补充说明；没什么可说的时候就回空串。
     *
     * 「没存密码」这句必须**现在就写在勾选列表里**，不能等建完任务、在任务页里
     * 才显示「等登录」—— 那时用户已经以为它在抢了，白等一场。
     */
    fun accountChoiceHint(c: AccountChoice): String {
        val parts = ArrayList<String>(2)
        if (c.current) parts.add("当前账号")
        if (!c.canAutoLogin) parts.add("这台手机没存它的密码，后台抢课时它会先要你去登录一次")
        return parts.joinToString("；")
    }

    /**
     * 勾选的账号 → 真正写进任务的顺序：**当前账号排第一**。
     *
     * 第一个是主账号（写进 `grab_task.accountId`，任务列表按它归属，见
     * `GrabRepo.startQueue`）。界面上的勾选是一个 `Set`，它的遍历顺序不是用户点出来的顺序，
     * 更不能拿来决定「这条任务归谁」—— 否则用户点了半天，任务跑到别的账号名下，
     * 他在自己的任务列表里就找不到刚建的这一条了。其余账号按 id 升序，保证每次都一样。
     */
    fun orderAccounts(selected: Collection<Long>, currentAccountId: Long): List<Long> {
        val ids = selected.filter { it > 0L }.distinct().sorted()
        val primary = ids.firstOrNull { it == currentAccountId } ?: return ids
        return listOf(primary) + ids.filter { it != primary }
    }

    /**
     * 建任务之前「这一门交给哪几个账号」的交代。
     *
     * 除了逐字列出账号（用户勾了三个，他要能确认第三个也勾上了），还要**说清各抢各的**：
     * 「一个账号抢到了，别的账号是不是也停」是这里最容易被误解的一件事 ——
     * 实际是不停（甲抢到不等于乙不需要，乙可能是另一个人；判据见 `GrabEngine.cancelRemainingQueue`），
     * 界面上不写清，用户会以为抢到一次就全停了。
     */
    fun accountSelectionText(chosen: List<AccountChoice>): String {
        if (chosen.isEmpty()) return ""
        val names = chosen.map { "$ACCOUNT_MARK${it.label.trim()}」" }
        val head = if (chosen.size == 1) {
            "就用这一个账号抢："
        } else {
            "用这 ${chosen.size} 个账号抢同一门课："
        }
        return head + names.joinToString("、") +
            "。每个账号各自抢、各自记次数；谁抢到了都会单独记在「抢课任务」里。"
    }

    /** 一个账号都没勾时按钮是禁用的，这句话说明为什么。 */
    fun noAccountChosenText(): String =
        "一个账号都没勾。至少要选一个账号，才知道拿谁去抢这门课。"

    /**
     * 一个「任务 × 账号」在界面与判据里的样子。
     *
     * 单独一个类型而不是直接用 [com.haut.assistant.data.db.GrabTaskAccountEntity]，
     * 是为了让 `maxAttempts`（在任务上）和账号名（在账号表上）跟着一起走：
     * 判据要「这个账号试了几次 / 最多几次」，界面要「这一行是谁」，
     * 两样都在别的表里，不带上就得在 UI 里再查一遍，而 UI 里查出来的东西没法单测。
     */
    data class AccountTaskView(
        val taskId: Long,
        val accountId: Long,
        val account: String,
        val enabled: Boolean = true,
        val status: String = GrabStatus.PENDING,
        val attempts: Int = 0,
        val maxAttempts: Int = 0,
        val lastMessage: String = "",
        val nextAt: Long = 0L
    )

    /** [ActiveGrabRow] → 判据用的视图（引擎每一轮走这一条）。 */
    fun viewOf(row: ActiveGrabRow): AccountTaskView = AccountTaskView(
        taskId = row.taskId,
        accountId = row.accountId,
        account = accountLabel(row.accStudentNo, row.accRealName, row.accDisplayName, row.accountId),
        enabled = row.linkEnabled,
        status = row.linkStatus,
        attempts = row.linkAttempts,
        maxAttempts = row.maxAttempts,
        lastMessage = row.linkLastMessage,
        nextAt = row.linkNextAt
    )

    /** 关联行 + 任务上的上限 + 账号名 → 判据用的视图（抢课任务页画每一行走这一条）。 */
    fun viewOf(link: GrabTaskAccountEntity, maxAttempts: Int, account: String): AccountTaskView =
        AccountTaskView(
            taskId = link.taskId,
            accountId = link.accountId,
            account = account,
            enabled = link.enabled,
            status = link.status,
            attempts = link.attempts,
            maxAttempts = maxAttempts,
            lastMessage = link.lastMessage,
            nextAt = link.nextAt
        )

    /**
     * **同一个账号在一个 tick 里只打一次** —— 引擎这一轮到底该打哪几行。
     *
     * ## 为什么要按账号去重
     * 同一个账号的多门课共用一份会话（`SessionStore` 里按 accountId 存），
     * 而教务对同一会话是**串行**的：一次 tick 里对同一个账号打两枪，
     * 后一枪拿到的往往是前一枪那次会话刷新的中间态，轻则白打一次、重则被当成异常请求。
     * 所以每个账号每个 tick 只放行一行，其余等下一个 tick（`GrabEngine.TICK_MS` 是 500 毫秒，
     * 用户感觉不出来）。**不同账号互不影响**：它们各有各的会话，可以同时打。
     *
     * ## 排序
     * 「谁先到点谁先打」——按 `nextAt` 升序；同一时刻（老库回填出来的那一批 `nextAt = 0`）
     * 按 taskId、accountId 排，保证**每一轮的顺序都一样**（顺序抖动的表现是
     * 「同一个账号这次打的是这门、下次是那门」，排查问题时看着像随机丢任务）。
     *
     * `enabled = false`（用户关掉的）、`PAUSED`（排队中 / 等登录 / 用户按的暂停）、
     * 已经终态的、以及**还没到点**（`now < nextAt`）的一律不放行。
     * SQL 那边已经把「关掉的和不在跑的状态」挡过一道（见 `GrabDao.activeLinks`），
     * 这里再挡一遍是**故意的**：判据必须在能单测的这一层，SQL 那一层是性能，不是规则。
     */
    fun tickPlan(views: List<AccountTaskView>, now: Long): List<AccountTaskView> {
        val due = views
            .filter { it.enabled && shouldRun(it.status) && now >= it.nextAt }
            .sortedWith(compareBy({ it.nextAt }, { it.taskId }, { it.accountId }))
        val used = HashSet<Long>()
        val out = ArrayList<AccountTaskView>(due.size)
        for (v in due) {
            if (!used.add(v.accountId)) continue
            out.add(v)
        }
        return out
    }

    /**
     * 任务行上「每个账号各自那一行」的文字：
     * `账号「2024001」：正在抢 · 已试 3 次 / 上限 100 次 · 教务说人数已满`。
     *
     * 关掉的账号要**明确说「已关掉」**，而不是照抄它上一次的状态：
     * 关掉之前它的状态多半正好是 `RUNNING`，照抄的话界面上写着「正在抢」、
     * 实际一行都不打，用户会以为还在抢。
     */
    fun rowLineText(v: AccountTaskView): String {
        val who = "$ACCOUNT_MARK${v.account.trim().ifBlank { "账号 ${v.accountId}" }}」"
        if (!v.enabled) return "$who：已关掉，这个账号不再抢这一门"
        val state = if (isQueuedWaiting(v.status, v.lastMessage)) "排队中" else GrabStatus.label(v.status)
        val tries = if (v.maxAttempts <= 0) {
            "已试 ${v.attempts} 次（不限次数）"
        } else {
            "已试 ${v.attempts} 次 / 上限 ${v.maxAttempts} 次"
        }
        val tail = v.lastMessage.trim()
        if (tail.isEmpty()) return "$who：$state · $tries"
        return "$who：$state · $tries · " + clip(tail)
    }

    /** 一个任务的账号全被关掉时的说明（引擎不会再碰它，得让用户知道怎么恢复）。 */
    fun allAccountsOffText(): String =
        "这个任务的账号都被关掉了，不会再抢。想把某个账号放回来，就把它那一行的开关打开。"

    /**
     * 任务级的汇总状态（`grab_task.status` 现在就是这个值）。
     *
     * 界面按它把任务分成「进行中 / 已结束」，`ui/MoreScreen.kt` 的
     * `isTaskActive` 也按 `PENDING` + `RUNNING` 数「还有几个任务在跑」，
     * 所以这里**必须**只产出 `GrabStatus` 里那几个字面量之一。
     *
     * 优先级：关掉的不参与（全关掉就是 `PAUSED`，因为它既没在跑也没结束）→
     * 有人在跑就是 `RUNNING` → 有人待跑就是 `PENDING` → 有人抢到就是 `SUCCESS`
     * （**只要有一个账号抢到就算这门课到手**，用户最关心的是这个；别的账号各自的
     * 结果在下面按账号逐行列出来）→ 剩下按 `PAUSED` / `FAILED` / `CANCELLED` 收敛。
     * 认不出来的状态一律回 `PENDING`：**说「还在跑」比说「结束了」安全** ——
     * 说错了最多是空转，反过来会让用户以为没戏了而离开。
     */
    fun rollupStatus(views: List<AccountTaskView>): String {
        val live = views.filter { it.enabled }
        if (live.isEmpty()) return GrabStatus.PAUSED
        if (live.any { it.status == GrabStatus.RUNNING }) return GrabStatus.RUNNING
        if (live.any { it.status == GrabStatus.PENDING }) return GrabStatus.PENDING
        if (live.any { it.status == GrabStatus.SUCCESS }) return GrabStatus.SUCCESS
        if (live.any { it.status == GrabStatus.PAUSED }) return GrabStatus.PAUSED
        if (live.any { it.status == GrabStatus.FAILED }) return GrabStatus.FAILED
        if (live.any { it.status == GrabStatus.CANCELLED }) return GrabStatus.CANCELLED
        return GrabStatus.PENDING
    }

    /**
     * 任务级的「最近一条消息」：优先拿**正在跑的那个账号**说的话，其次是待跑的，
     * 最后才是随便哪一行。挑法要稳定，不能 `random` 或者依赖 SQL 的返回顺序 ——
     * 任务行上那行字每刷新一次跳一句，用户读不下去。
     *
     * 这一句**要带账号前缀**：它是把好几个账号的话压成一行来显示的（各账号自己的原话
     * 在下面按账号逐行列着，见 [rowLineText]），不写是谁说的，用户就分不清
     * 「已试 3 次」是哪个账号试的。
     */
    fun rollupMessage(views: List<AccountTaskView>): String {
        val live = views.filter { it.enabled && it.lastMessage.isNotBlank() }
        val pick = live.firstOrNull { it.status == GrabStatus.RUNNING }
            ?: live.firstOrNull { it.status == GrabStatus.PENDING }
            ?: live.firstOrNull()
            ?: return ""
        return withAccount(pick.account, clip(pick.lastMessage))
    }

    /**
     * 一个账号在自动接抢里轮到下一门，**不带账号前缀**那一版。
     *
     * 它写给关联行（`grab_task_account.lastMessage`）：那一行本来就属于某个账号，
     * 界面上还会再补一次账号（见 [rowLineText]），带前缀就成了「账号「甲」：…… 账号「甲」：……」。
     * 日志与通知要用带账号的那一版（[accountNextText]）。
     */
    fun autoNextRawText(from: String, next: String): String =
        "「" + courseLabel(from, "") + "」没抢到 → 已自动开始抢下一门：「" +
            courseLabel(next, "") + "」"

    /** 一个账号在自动接抢里轮到下一门：`账号「甲」：「高数」没抢到 → 已自动开始抢下一门：「线代」`。 */
    fun accountNextText(account: String, from: String, next: String): String =
        withAccount(account, autoNextRawText(from, next))

    /**
     * 一个账号抢到了某一门，它后面排的那几门对这个账号就此作罢（**不带账号前缀**那一版，
     * 用途同 [autoNextRawText]）。
     */
    fun autoCancelRawText(success: String, cancelled: Int): String =
        "「" + courseLabel(success, "") + "」已经选上，后面排的 $cancelled 门对这个账号不再抢了。"

    /** 一个账号抢到了某一门，它后面排的那几门对这个账号就此作罢。 */
    fun accountCancelText(account: String, success: String, cancelled: Int): String =
        withAccount(account, autoCancelRawText(success, cancelled))

    /**
     * 建完多账号任务之后那句「哪几个账号在抢」。
     *
     * 必须逐字列出账号：用户勾了三个账号、页面上只回一句「任务已建」，
     * 他没法确认第三个人到底勾上没有。
     */
    fun multiAccountNoticeText(accounts: List<String>): String {
        val names = accounts.map { it.trim() }.filter { it.isNotEmpty() }.map { "$ACCOUNT_MARK$it」" }
        if (names.isEmpty()) return ""
        return "参与抢课的账号：${names.joinToString("、")}。" +
            "每个账号各自试、各自记次数；想停掉哪一个，就在抢课任务页里把它那一行关掉。"
    }

    // ------------------------------------------------------------------ 自动接着抢下一门

    /**
     * 一轮里最多再抢几门。与 `Prefs.grabAutoNextRounds` 的 1..8 是**同一套边界**：
     * 任务表里没有「这一轮打算抢几门」这一列，所以这个上限跟着 [queueLogText]
     * 一起写进日志，引擎从日志里读回来。两处不一致就等于自动接抢自己把队列截短了。
     */
    const val QUEUE_MIN_MORE = 1
    const val QUEUE_MAX_MORE = 8

    /** 队列计划那行日志的标记。**只有抢课自己的日志会以它开头**，见 [queueFromLog]。 */
    const val QUEUE_LOG_MARK = "【自动接抢计划】"

    /**
     * 要抢的一门课。**故意只带抢课真正用得上的三个字段**（名字 / 教师 / 时间），
     * 不带 `GrabApi.GrabClass`：队列计划是引擎与界面共用的判断，
     * 拖一个网络层的类型进来，这个文件就不再是「零 Android 依赖的判据」了。
     */
    data class QueueCourse(
        val name: String,
        val teacher: String = "",
        val time: String = ""
    )

    /**
     * 自动接着抢的计划。
     *
     * @param startRank 从队列第几门开始（`1` = 第一门；调用方保证不小于 1）
     * @param courses 归一化之后的队列（已去掉空课号的行，顺序保持调用方给的顺序）
     * @param more 这一轮最多再抢几门（已经把 [QUEUE_MAX_MORE] 夹进去）
     */
    data class QueuePlan(val startRank: Int, val courses: List<QueueCourse>, val more: Int) {

        /** 这一门抢不到时，往后接着抢的那几门。 */
        val next: List<QueueCourse> get() = courses.drop(startRank)

        /** 计划里到底有几门能抢的课。 */
        val total: Int get() = courses.size
    }

    /**
     * 把用户点的那一门与它后面还未开始的几门排成一条队列。
     *
     * 三条纪律：
     *   1. **有课号的才算数**（[jxbId] 空 = 点下去必然失败，不能占队列里的一格）；
     *   2. **上一门已经选上的不再排队**（[already] 说它那时已经在课表上了，重复抢同一门毫无意义）；
     *   3. **同一门只排一次**（同课号只留最前面那一次），并且最多往后排 [more] 门。
     *
     * 不做的事：**不替用户重排优先级、也不自己猜哪门更容易抢上**。顺序就是调用方给的顺序。
     */
    fun queuePlanOf(
        startRank: Int,
        courses: List<QueueCourse>,
        jxbIds: List<String>,
        more: Int,
        already: Set<Long> = emptySet()
    ): QueuePlan {
        val start = if (startRank < 1) 1 else startRank
        val rounds = more.coerceIn(QUEUE_MIN_MORE, QUEUE_MAX_MORE)

        val normalized = ArrayList<QueueCourse>(courses.size)
        val seen = HashSet<String>()
        for (i in courses.indices) {
            val row = courses[i]
            val id = (if (i < jxbIds.size) jxbIds[i] else "").trim()
            if (id.isEmpty()) continue
            if (i.toLong() in already) continue
            if (!seen.add(id)) continue
            normalized.add(QueueCourse(row.name.trim(), row.teacher.trim(), row.time.trim()))
        }
        return QueuePlan(startRank = start, courses = normalized, more = rounds)
    }

    /**
     * 只有一门时的空计划（自动接抢关着、或者队列里只有它一门）。
     * [QueuePlan.next] 是空的 ⇒ 引擎永远走不到「接着抢下一门」那一步。
     */
    fun singleCoursePlan(name: String): QueuePlan =
        QueuePlan(startRank = 1, courses = listOf(QueueCourse(name.trim())), more = QUEUE_MIN_MORE)

    /** 课程名，教务没给就退回教学班号 —— 与任务列表那一行的退法一致。 */
    fun courseLabel(name: String, jxbId: String): String {
        val n = name.trim()
        if (n.isNotEmpty()) return n
        val id = jxbId.trim()
        return if (id.isNotEmpty()) id else "（教学班信息为空）"
    }

    /** 队列里一门的说法：`高等数学（张三）`。教师没给就只说课名。 */
    fun courseEntryText(course: QueueCourse): String =
        if (course.teacher.isBlank()) courseLabel(course.name, "") else courseLabel(course.name, "") + "（" + course.teacher + "）"

    /**
     * 这一轮最多再抢几门。`more <= 0` 时**照实说「不往下接了」**，
     * 宁可让用户看到一句「没排」也不要给一个假装排过的计划。
     */
    fun autoNextChainText(more: Int): String {
        if (more <= 0) return "自动接抢：关着（这一门没抢到就停在这里）。"
        return "自动接抢：这一门没抢到就按顺序往下抢，最多再抢 $more 门。"
    }

    /** 队列顺序的人话，给用户看「等下会按什么顺序抢」。 */
    fun queueOrderText(queue: List<QueueCourse>): String {
        if (queue.isEmpty()) return "后面没有排队的课了。"
        return queue.mapIndexed { i, c -> (i + 1).toString() + ". " + courseEntryText(c) }.joinToString("；")
    }

    /**
     * 计划写进日志的那一行。**这一行是 [queuePlanOf] 唯一落盘的地方** ——
     * 引擎靠它知道「下一门是谁」，任务因此不需要新增任何一列。
     *
     * 格式固定成 `标记 + 起点 + 课数 + 课名（用 ⟶ 分隔）`，解析在 [queuePlanOf] 的姊妹函数 [queueFromLog]。
     */
    fun queueLogText(plan: QueuePlan): String {
        if (plan.next.isEmpty()) return ""
        val names = plan.next.joinToString("⟶") { courseLabel(it.name, "") }
        return QUEUE_LOG_MARK + " 从第 " + plan.startRank + " 门开始，这一轮共 " + plan.total +
            " 门；这一门没抢到就按这个顺序往下抢：" + names
    }

    /**
     * 从日志里读回队列顺序（课名，按抢的顺序）。读不出来一律回 `null`。
     *
     * ## 为什么校验「计划门数 ≤ 队列里的任务数」
     * 计划是**建任务那一刻**写下的，之后用户可能把排队中的某一门删了。
     * 门数对不上就说明这条队列已经不是当初那一条了 —— 这时候接着说「已自动开始抢第 2 门」
     * 就是谎报，所以回 `null` 让引擎老实收工。
     *
     * @param taskCount 这些任务里**已经写进表的**条数
     */
    fun queueFromLog(logs: List<String>, taskCount: Int): List<String>? {
        if (taskCount <= 0) return null
        val line = logs.firstOrNull { it.trim().startsWith(QUEUE_LOG_MARK) } ?: return null
        val cut = line.indexOf('：')
        if (cut < 0) return null
        val names = line.substring(cut + 1)
            .split('⟶')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (names.isEmpty()) return null
        if (taskCount < names.size) return null
        return names
    }

    // ---------------------------------------------------------------- 队列顺序（不靠数据库排序）

    /**
     * 队列里的一行任务，只留重建顺序真正用得上的三样。
     *
     * **故意不带整个 `GrabTaskEntity`**：这个文件是判据，不是数据搬运工；
     * 带整个实体进来，测试就得把 Room 的字段全造一遍。
     */
    data class QueueRow(val id: Long, val label: String, val createdAt: Long)

    /**
     * 重建这条队列的抢课顺序（任务 id，第 1 门在前）。重建不出来就回空表。
     *
     * ## 为什么不直接用数据库给的顺序
     * `GrabDao.tasks()` 是 `ORDER BY createdAt DESC`，而队列里那几条任务是**建任务那一刻
     * 同一毫秒**写进去的 —— 排序键全相等，谁在前谁在后数据库根本没承诺。
     * 拿它算「下一门是谁」就是拿一个没保证的东西当判据，迟早跳错门（甚至跳过一整门）。
     * 所以顺序只由两件**写下来的事实**决定：
     *   1. 队首是谁（队列计划那行日志写在谁身上，见 [queueLogText]）；
     *   2. 计划里写的课名顺序（[names]，就是用户看到的抢课顺序）。
     *
     * 「同一个课名有两条任务」时取**同批建出来的那一条**（`createdAt` 不早于队首），
     * 且靠前的先用一次 —— 队列里同一门课不会排两次（[queuePlanOf] 去过重）。
     */
    fun queueChain(headId: Long, rows: List<QueueRow>, names: List<String>): List<Long> {
        val head = rows.firstOrNull { it.id == headId } ?: return emptyList()
        val used = HashSet<Long>()
        used.add(head.id)
        val out = ArrayList<Long>(names.size + 1)
        out.add(head.id)
        for (name in names) {
            val hit = rows.firstOrNull {
                it.id !in used && it.createdAt >= head.createdAt && it.label == name
            }
            if (hit == null) continue
            used.add(hit.id)
            out.add(hit.id)
        }
        return out
    }

    /**
     * 从一堆「身上有队列计划」的任务里，挑出 [task] 所属那一条队列的队首。
     *
     * 为什么需要它：用户完全可以先建一条队列、过一会儿再建第二条。这时表里有两个队首、
     * 两行计划日志，随便挑一个都会把另一条队列的课名套到这一条上（跳错门）。
     * 判据是「不晚于我的那一个」：队列一定是先有队首、再有我。
     * 自己就是队首时回自己。一个都不满足就回 `null`（**宁可不接抢，也不乱接**）。
     */
    fun ownerOf(task: QueueRow, owners: List<QueueRow>): QueueRow? =
        owners
            .filter { it.createdAt < task.createdAt || (it.createdAt == task.createdAt && it.id <= task.id) }
            .maxWithOrNull(compareBy({ it.createdAt }, { it.id }))

    // ---------------------------------------------------------------- 排队中（还没轮到的那几门）

    /**
     * 「排队中」那几门的最近消息标记。
     *
     * 队列里没轮到的那几门任务状态是 `PAUSED` —— 那是**引擎故意写的**（见 [shouldRun]：
     * `PAUSED` 谁都不许绕过），但它跟「用户自己按了暂停」在界面上长得一模一样。
     * 光看状态分不出这两种情况，所以排队时多写这一句，界面靠它把话说准。
     */
    const val QUEUE_WAIT_MARK = "【排队中】"

    /** 还没轮到的这一门的说法。[rank] 是它在队列里的位次（第 1 门就是正在抢的那门）。 */
    fun queueWaitText(rank: Int, total: Int): String {
        val r = if (rank < 1) 1 else rank
        val n = if (total < r) r else total
        if (n <= 1) return QUEUE_WAIT_MARK + "等前面那门有结果再轮到你。"
        return QUEUE_WAIT_MARK + "排在队列第 " + r + " 门（共 " + n + " 门），等前面那门有结果再轮到你。"
    }

    /**
     * 它到底是「排队中」还是「用户自己按了暂停」。
     *
     * 判据只有一个：状态是 `PAUSED` **且**最近一条消息以 [QUEUE_WAIT_MARK] 开头。
     * 认不出来一律回 `false` ⇒ 退回原来的「已暂停」——
     * **绝不把用户自己按下的暂停说成「系统安排的排队」**，那样用户会一直等一个不会动的东西。
     *
     * 传进来的那句话可能已经被 [withAccount] 加过账号前缀（任务行上的汇总消息就是，
     * 见 [rollupMessage]），所以先过一道 [withoutAccount] 再去认标记；
     * 否则多账号之后「排队中」这几个字永远不在开头，界面会把排队说成「已暂停」。
     */
    fun isQueuedWaiting(status: String, lastMessage: String): Boolean =
        status.trim().uppercase() == GrabStatus.PAUSED &&
            withoutAccount(lastMessage).startsWith(QUEUE_WAIT_MARK)

    /**
     * 去掉可能存在的「账号「X」：」前缀，**只认开头那一段**，认不出就原样返回（trim 过）。
     *
     * 为什么要这一手：同一个「消息是不是排队中」的判定要同时吃得下
     * 「关联行里的原话」与「任务行上的汇总话（带账号前缀）」两种输入，
     * 与其在调用点各判一次，不如让判据自己容错。
     * 认不出前缀时**不猜、不截断**——把用户消息里正常出现的「」或：留着，
     * 总比把半句话吃掉强。
     */
    fun withoutAccount(text: String): String {
        val t = text.trim()
        if (!t.startsWith(ACCOUNT_MARK)) return t
        val close = t.indexOf('」')
        if (close < 0) return t
        return t.substring(close + 1).removePrefix("：").trim()
    }

    /** 没抢到时，这一门的结果那一行（日志级用 CONFLICT，与教务拒绝同一档）。 */
    fun autoNextBeginText(from: String, next: String): String =
        "第 1 门「" + courseLabel(from, "") + "」没抢到 → 已自动开始抢下一门：" + courseLabel(next, "")

    /** 队列里排的每一门都试过了。**说清是「试过了」而不是「抢到了」**。 */
    fun queueEndText(tried: Int): String =
        "自动接抢结束：这一轮排的 " + (if (tried < 1) 1 else tried) + " 门都试过了，都没抢到。"

    /** 有一门抢到了，后面排的自动接抢取消 —— 它是成功之后的收尾，不是失败路径。 */
    fun queueCancelledText(success: String, cancelled: Int): String =
        "「" + courseLabel(success, "") + "」已经选上，后面排的 " + cancelled + " 门自动接抢取消了（它们本来就是备选）。"
}
