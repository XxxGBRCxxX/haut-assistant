package com.haut.assistant.grab

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.OpenRoute
import com.haut.assistant.R
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.db.ActiveGrabRow
import com.haut.assistant.data.db.GrabTaskEntity
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SessionRepo
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.data.repo.GrabRepo
import com.haut.assistant.data.repo.GrabStatus
import com.haut.assistant.net.AccountCookieJar
import com.haut.assistant.net.LoginApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.api.GrabApi
import com.haut.assistant.ui.GrabText
import kotlinx.coroutines.delay
import java.util.concurrent.CancellationException

/**
 * 抢课引擎：把「待选列表 → 展开教学班 → 前置探针 → 提交」这条流水线一遍遍跑起来。
 *
 * ## 每轮都必须重新走完整条流水线
 * 需求文档第 10 条第 1 款：**`do_jxb_id` 每次请求动态变化、不可缓存**。
 * 所以这里没有「先准备好，再慢慢提交」这种优化 —— 每一轮都是
 * [GrabApi.prepare] 重新拿凭证、紧接着 [GrabApi.submit] 用掉它。
 * 拿上一轮的凭证去提交，教务会回「教学班不存在」之类的错，而且用户完全看不懂。
 *
 * ## 谁按暂停、谁按继续
 * 引擎只跑 `PENDING` / `RUNNING` 两个状态（见 [GrabDecision.shouldRun]）。
 * `PAUSED` 是用户按下的（或「排队中」与「等登录」），引擎一秒钟都不许绕过它。
 *
 * ## 一个任务可以挂好几个账号（这一层最重要的一条）
 * 一轮开抢的单位**不是任务，是「任务 × 账号」**：同一个任务下每个账号各有各的进度
 * （甲可能已经选上、乙还在试第三次），所以这里的每一行数据都来自
 * `GrabDao.activeLinks()`（关联表 `grab_task_account` 的联表视图），
 * 每一次状态写入也都落到**那个账号自己那一行**上，绝不写任务级字段 ——
 * 任务级那几个字段是 [GrabRepo.rollUp] 按各账号汇总出来的展示值。
 *
 * **同一份会话只打一枪**：同一个账号的多门课共用 `SessionStore` 里那一份会话，
 * 一次 tick 里对它打两枪会被教务当成异常请求（见 [GrabDecision.tickPlan]），
 * 所以每个 tick 每个账号只放行一行；不同账号各有各的会话，可以同时打。
 */
class GrabEngine(context: Context) {

    private val ctx: Context = context.applicationContext

    private val repo: AppRepository = AppRepository.get(this.ctx)

    /** 引擎自己的会话表。**故意不复用界面的那一个** —— 服务可能在界面从没打开过时启动。 */
    private val sessions = SessionStore()

    /**
     * 每个「任务 × 账号」下一次允许开抢的时刻（毫秒），key 见 [linkKey]。
     *
     * 引擎重启就立刻重试，这是抢课该有的性子 —— 所以它是内存里的表、不是数据库。
     * 但**每一次写它都会同时落库**（`GrabRepo.setLinkNextAt`）：服务被系统杀掉再起来时，
     * 那一份等待还在，不会对教务连打两轮。两边取值一致，落库那个是给「下一个进程」看的。
     */
    private val nextAt = HashMap<String, Long>()

    /**
     * 抖动的随机源（回 `0..bound` 闭区间）。**故意留成一个字段**：
     * 抽出来是为了让 `GrabText.jitteredInterval` 的可测边界与「这里真的每轮重抽一次」
     * 这两件事各归各的 —— 引擎里只有这一个随机出口，别处一处都不许随机。
     */
    private val randomSource: (Long) -> Long = { bound ->
        if (bound <= 0L) 0L else kotlin.random.Random.nextLong(0L, bound + 1L)
    }

    @Volatile
    private var stopped = false

    /** 请引擎在下一次循环后收工。用 `@Volatile` 是因为它会被另一个线程（服务的 onDestroy）写。 */
    fun stop() {
        stopped = true
    }

    /**
     * 一直抢到没有可跑的行或 [stop] 被调用。
     *
     * [onProgress] 在每轮循环开头被调用一次，用来刷新前台通知；它跑在调用者的线程上，
     * 所以里面不要做重活。
     *
     * ## 「没有可跑的」只算「一行都没有」
     * 关联行还在、只是**都还没到点**（刚刚打过、正在等间隔）时不能 return ——
     * 那等于「打过一次就收工」，而抢课恰恰要在没抢到时一直等下去。
     * 只有关联表里真的一行在跑的都没有（全被关掉 / 全都结束了），才收工。
     */
    suspend fun run(onProgress: (String) -> Unit) {
        while (!stopped) {
            val rows = try {
                repo.grab.activeLinks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (rows.isEmpty()) {
                onProgress(GrabDecision.progressText(0))
                return
            }
            onProgress(
                GrabDecision.progressText(
                    rows.map { it.taskId }.distinct().size,
                    rows.map { it.accountId }.distinct().size
                )
            )

            // 内存里的等待优先于库里的：库那一列是给「下一个进程」看的，两个值本来就一样，
            // 但同一轮里刚写过的那一次，只有内存里是确定最新的。
            val now = System.currentTimeMillis()
            val plan = GrabDecision.tickPlan(
                rows.map { row ->
                    val at = nextAt[linkKey(row.taskId, row.accountId)]
                    if (at == null) GrabDecision.viewOf(row) else GrabDecision.viewOf(row).copy(nextAt = at)
                },
                now
            )
            for (v in plan) {
                if (stopped) return
                val row = rows.firstOrNull { it.taskId == v.taskId && it.accountId == v.accountId } ?: continue
                try {
                    attempt(row)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 单个账号出意外不许带崩整轮：其余账号照抢，这一条如实记一笔。
                    safeLog(row, GrabRepo.LEVEL_ERROR, "这一轮出了意外：" + reason(e))
                }
                // 间隔之上再加一个 0..jitter 的真随机毫秒数：**只影响什么时候开始下一轮**，
                // 不改提交时序、不改次数上限（README 四.2）。jitter 关着时与老版本逐毫秒一致。
                val wait = GrabText.jitteredInterval(row.intervalMs, Prefs.grabJitterMs(ctx), randomSource)
                val at = System.currentTimeMillis() + wait.waitMs
                nextAt[linkKey(row.taskId, row.accountId)] = at
                try {
                    repo.grab.setLinkNextAt(row.taskId, row.accountId, at)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 落库失败只影响「进程重启之后要不要重等」，不该打断这一次抢课。
                }
            }
            delay(TICK_MS)
        }
    }

    /**
     * 一轮 = 一次「展开教学班 + 探针 + 提交」，加上这一轮跑完之后队列的交接与汇总。
     *
     * ## 交接为什么放在 finally 里
     * 一门判定为「没抢到」之后要接着抢下一门。这个判定**只能在整轮跑完之后做**：
     * 中途那些分支（拿不到凭证、探针不放行、教务说稍后再试）都不是「没抢到」，
     * 那时候动队列就是把还在正常轮询的任务提前判死。
     * 所以这里统一用 [GrabStatus.isTerminal] 看**这个账号**在这一门上的结果，
     * 停了才算「这一门结束了」，然后按计划交接或收尾。
     *
     * 放在 `finally` 里还有一层用：提交路径抛异常也不会把队列卡在「第一门永远在跑」上。
     *
     * [rollUpQuietly] 排在交接之后：交接可能把别的任务叫醒，汇总要读的是**改完之后**的样子。
     */
    private suspend fun attempt(row: ActiveGrabRow) {
        try {
            attemptOnce(row)
        } finally {
            settleQueue(row)
            rollUpQuietly(row.taskId)
        }
    }

    /**
     * 一轮跑完之后的队列交接。**只在这个账号真进了终态时才动**：
     *   - 没抢到（`FAILED`）⇒ 按计划推进下一门；
     *   - 抢到了（`SUCCESS`）⇒ 后面排的备选对这个账号全部收尾（它已经不需要了）。
     *
     * 判定读的是**关联行**而不是任务行：任务是所有账号共用的，甲失败了不代表乙失败。
     */
    private suspend fun settleQueue(row: ActiveGrabRow) {
        try {
            val fresh = repo.grab.link(row.taskId, row.accountId) ?: return
            if (!GrabStatus.isTerminal(fresh.status)) return
            if (fresh.status == GrabStatus.SUCCESS) cancelRemainingQueue(row) else advanceQueue(row)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 交接出错不许把已经拿到手的结果搞乱：日志里留一句，账号状态已经落库。
            safeLog(row, GrabRepo.LEVEL_ERROR, "队列交接没做成：" + reason(e))
        }
    }

    /**
     * 这个账号在这一门上没抢到 → 从队列里按计划取下一门，**只把这个账号叫醒**。
     *
     * 三件事一件都不许省：
     *   1. **判定用 `GrabDecision`**（计划由 `queueLogText` 落盘、`queueFromLog` 读回、
     *      顺序由 `queueChain` 重建），不在这里另发明一套「算不算没抢到」或「下一门是谁」的规则；
     *   2. 推进是**原样推进**（`promoteLink` 只改状态，不改课程名与课号）；
     *   3. **每一次交接都留痕**：日志写一行，通知也发一条（用户多半没在看屏幕）。
     *
     * 与单账号时代不同的一点：这里**不再碰别的账号**。甲的高数没抢到，乙的高数还在正常轮询，
     * 一起改会把乙也推到线代去 —— 那等于替乙放弃高数。
     */
    private suspend fun advanceQueue(row: ActiveGrabRow) {
        val self = row.toTaskEntity()
        val snap = queueSnapshot(self)
        val pos = snap?.chain?.indexOf(row.taskId) ?: -1
        if (snap == null || pos < 0) {
            // 认不出这一条队列（计划日志没写下来、或这一门根本不在计划里）。
            // **宁可如实说「没排上」也不猜一门出来抢** —— 猜错的代价是拿用户的名额去赌。
            safeLog(row, GrabRepo.LEVEL_INFO, GrabDecision.queueEndText(1))
            return
        }
        val planned = snap.chain.size
        val nextId = snap.chain.getOrNull(pos + 1)
        val nextTask = snap.tasks.firstOrNull { it.id == nextId }
        // 认下一门还认这个账号那一行：没有这一行（老库回填不出来的情形）或它已经有结果了，
        // 就老实收工，绝不新建一行 —— 引擎不该替用户增任务。
        val nextLink = nextId?.let { repo.grab.link(it, row.accountId) }
        if (nextTask == null || nextLink == null || GrabStatus.isTerminal(nextLink.status)) {
            safeLog(row, GrabRepo.LEVEL_INFO, GrabDecision.queueEndText(planned))
            return
        }
        val who = accountOf(row)
        val from = labelOf(self)
        val nextName = labelOf(nextTask)
        // 关联行里那句**不带账号前缀**（它那一行本来就属于这个账号，界面上那一行还会再写一次账号）；
        // 日志与通知里那句一定要带，不然用户分不清是哪个账号抢到下一门去了。
        repo.grab.promoteLink(nextTask.id, row.accountId, GrabDecision.autoNextRawText(from, nextName))
        val text = GrabDecision.accountNextText(who, from, nextName)
        safeLog(row, GrabRepo.LEVEL_CONFLICT, text)
        safeLogAt(nextTask.id, GrabRepo.LEVEL_INFO, "接着抢这一门：" + nextName)
        notifyQueue(nextTask.id, row.accountId, "已自动开始抢下一门", text)
        rollUpQuietly(nextTask.id)
    }

    /**
     * 这个账号抢到了一门，它后面排的备选就都取消掉（**只取消它自己的**）。
     *
     * **这是成功之后的收尾，不是失败路径**：`SUCCESS` 已经写在那一门上，
     * 这里只是别让队列接着去抢用户已经不需要的课 —— 那也是白打教务的接口。
     * 别的账号该抢还要抢：甲抢到了不等于乙不需要（乙可能是另一个人）。
     */
    private suspend fun cancelRemainingQueue(row: ActiveGrabRow) {
        val self = row.toTaskEntity()
        val snap = queueSnapshot(self) ?: return
        val pos = snap.chain.indexOf(row.taskId)
        if (pos < 0) return
        val rest = snap.chain.drop(pos + 1).mapNotNull { id -> snap.tasks.firstOrNull { it.id == id } }
        val open = ArrayList<Long>()
        for (t in rest) {
            val l = repo.grab.link(t.id, row.accountId) ?: continue
            if (!GrabStatus.isTerminal(l.status)) open.add(t.id)
        }
        if (open.isEmpty()) return
        val text = GrabDecision.accountCancelText(accountOf(row), labelOf(self), open.size)
        for (id in open) {
            repo.grab.cancelLink(id, row.accountId, GrabDecision.autoCancelRawText(labelOf(self), open.size))
            rollUpQuietly(id)
        }
        safeLog(row, GrabRepo.LEVEL_SUCCESS, text)
    }

    /** 队列这一轮的快照：现有任务 + 重建出来的抢课顺序（任务 id，第 1 门在前）。 */
    private data class QueueSnapshot(val tasks: List<GrabTaskEntity>, val chain: List<Long>)

    /**
     * 把这一条队列读成「谁在第几位」。
     *
     * ## 顺序为什么不用数据库给的
     * `GrabDao.tasks()` 是 `ORDER BY createdAt DESC`，而队列里那几条任务是建任务那一刻
     * **同一毫秒**写进去的：排序键全相等，数据库对它们的先后**没有任何承诺**。
     * 拿它算「下一门是谁」会跳错门，所以顺序一律由 [GrabDecision.queueChain] 重建 ——
     * 依据是两件写下来的事实：队首是谁（队列计划那行日志在谁身上）、计划里写的课名顺序。
     *
     * ## 读不到就回 `null`
     * 回 `null` 的两种情形都是**老实收工**：计划日志被日志上限挤掉了，或者表里的任务
     * 跟计划对不上（用户删了排队中的某一门）。这两种时候接着说「已自动开始抢第 2 门」
     * 都是谎报，所以交给调用方写一句「这一轮到此为止」。
     *
     * 队列是**按任务归属的主账号**组织起来的（见 [GrabTaskEntity.accountId] 的 KDoc）：
     * 参与抢课的账号可以有好几个，但这一串任务只写在一份计划里。
     */
    private suspend fun queueSnapshot(task: GrabTaskEntity): QueueSnapshot? {
        val all = try {
            repo.grab.tasks(task.accountId)
        } catch (e: Exception) {
            return null
        }
        if (all.isEmpty()) return null
        val rows = all.map { GrabDecision.QueueRow(it.id, labelOf(it), it.createdAt) }
        val self = rows.firstOrNull { it.id == task.id } ?: return null
        val owners = ArrayList<GrabDecision.QueueRow>()
        for (t in all) {
            if (hasQueuePlan(t.id)) owners.add(GrabDecision.QueueRow(t.id, labelOf(t), t.createdAt))
        }
        val head = GrabDecision.ownerOf(self, owners) ?: return null
        val names = GrabDecision.queueFromLog(
            repo.grab.logs(head.id, QUEUE_PLAN_SCAN_LIMIT).map { it.message },
            all.size
        ) ?: return null
        val chain = GrabDecision.queueChain(head.id, rows, names)
        if (chain.isEmpty()) return null
        return QueueSnapshot(all, chain)
    }

    /**
     * 这条任务的日志里有没有队列计划。
     *
     * 计划是在**建任务那一刻**写下的第一行日志，而 `GrabDao.logs()` 是
     * `ORDER BY at DESC LIMIT n`（新的在前）—— 一个跑到 100 次的任务会攒下两三百行日志，
     * 默认的 200 条正好会把最早那一行挤出去。所以这里显式要一个更大的上限：
     * 读深一点的代价只是一次多几行的查询，而读漏了的代价是**整条队列在半路悄悄停下**。
     */
    private suspend fun hasQueuePlan(taskId: Long): Boolean =
        try {
            repo.grab.logs(taskId, QUEUE_PLAN_SCAN_LIMIT)
                .any { it.message.trim().startsWith(GrabDecision.QUEUE_LOG_MARK) }
        } catch (e: Exception) {
            false
        }

    /** 任务在界面上的名字。与任务列表那一行**同一个退法**（[GrabDecision.courseLabel]）。 */
    private fun labelOf(t: GrabTaskEntity): String =
        GrabDecision.courseLabel(t.courseName, t.jxbId)

    /** 这一行是谁（学号优先，见 [GrabDecision.accountLabel]）。日志与通知里全靠它分辨。 */
    private fun accountOf(row: ActiveGrabRow): String =
        GrabDecision.accountLabel(row.accStudentNo, row.accRealName, row.accDisplayName, row.accountId)

    /** 一轮 = 一次「展开教学班 + 探针 + 提交」，**只针对一个账号在一个任务上**。 */
    private suspend fun attemptOnce(row: ActiveGrabRow) {
        val who = accountOf(row)
        val session = sessionFor(row.accountId)
        if (session == null) {
            pauseForLogin(row)
            return
        }
        if (row.linkStatus == GrabStatus.PENDING) {
            repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.RUNNING)
        }
        val attemptNo = row.linkAttempts + 1
        repo.grab.bumpLinkAttempt(
            row.taskId,
            row.accountId,
            GrabDecision.withAccount(
                who,
                GrabDecision.attemptText(attemptNo, row.maxAttempts) + "：正在向教务要选课凭证"
            )
        )

        val api = GrabApi(session)
        // 只带得动 jxb_id：kch_id 由 prepare 从教务回包里读回来（任务表里没存它）。
        // 课程名**原样带上**（教务给的原文，也用于通知与日志），不许在这里加工。
        val item = GrabApi.GrabClass(
            jxbId = row.jxbId,
            kchId = "",
            name = GrabDecision.courseLabel(row.courseName, row.jxbId),
            teacher = row.teacher,
            credit = "",
            selected = "",
            capacity = "",
            time = row.timeText,
            place = "",
            stateText = ""
        )

        val prep = api.prepare(item)
        val prepared = prep.valueOrNull()
        if (prepared == null) {
            handlePrepFailure(row, who, attemptNo, prep)
            return
        }
        if (!prepared.submittable) {
            // 探针不放行。教务的原话照抄给用户，够到次数就收工。
            val why = prepared.probeReason.ifBlank { "教务没说原因" }
            safeLog(row, GrabRepo.LEVEL_CONFLICT, "教务没放行：" + why)
            giveUpIfExhausted(row, who, attemptNo, why)
                ?: repo.grab.setLinkMessage(
                    row.taskId,
                    row.accountId,
                    waitingText(row, who, attemptNo) + "（教务没放行：" + GrabDecision.clip(why) + "）"
                )
            return
        }

        when (val out = api.submit(prepared)) {
            is GrabApi.SubmitOutcome.Ok -> {
                repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.SUCCESS)
                // 消息本身不带账号前缀：它显示在**这个账号自己那一行**上（`GrabDecision.rowLineText`
                // 会补前缀），带上就成「账号「甲」：…… 账号「甲」：……」。
                repo.grab.setLinkMessage(row.taskId, row.accountId, GrabDecision.clip(out.message))
                safeLog(row, GrabRepo.LEVEL_SUCCESS, "选上了：" + GrabDecision.clip(out.message))
                notifySuccess(row, item.name, out.message)
            }
            is GrabApi.SubmitOutcome.Rejected -> onRejected(row, who, attemptNo, out.reason)
            is GrabApi.SubmitOutcome.Failed -> {
                safeLog(row, GrabRepo.LEVEL_ERROR, GrabDecision.clip(out.message))
                giveUpIfExhausted(row, who, attemptNo, out.message)
                    ?: repo.grab.setLinkMessage(row.taskId, row.accountId, waitingText(row, who, attemptNo))
            }
            GrabApi.SubmitOutcome.NeedLogin -> pauseForLogin(row)
        }
    }

    /** 教务回「这次不行，原因是……」。**这里一个字都不许预判冲突**，只照抄原文。 */
    private suspend fun onRejected(row: ActiveGrabRow, who: String, attemptNo: Int, reason: String) {
        val text = GrabDecision.clip(reason)
        safeLog(row, GrabRepo.LEVEL_CONFLICT, text)
        if (GrabDecision.looksAlreadyPicked(reason)) {
            // 教务原话就是「这门课你已经有了」。说成「抢课失败」会让用户以为自己没选上，
            // 然后再点一次 —— 所以按成功收尾，并把教务的原话留着让用户自己判断。
            repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.SUCCESS)
            repo.grab.setLinkMessage(row.taskId, row.accountId, text)
            notifySuccess(row, row.courseName, reason)
            return
        }
        if (!GrabDecision.retryable(reason)) {
            repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.FAILED)
            repo.grab.setLinkMessage(row.taskId, row.accountId, GrabDecision.closedText(reason))
            return
        }
        if (giveUpIfExhausted(row, who, attemptNo, reason) == null) {
            repo.grab.setLinkMessage(row.taskId, row.accountId, waitingText(row, who, attemptNo))
        }
    }

    private suspend fun handlePrepFailure(
        row: ActiveGrabRow,
        who: String,
        attemptNo: Int,
        prep: NetResult<GrabApi.Prepared>
    ) {
        when (prep) {
            is NetResult.NeedLogin -> pauseForLogin(row, prep.hint, attemptNo)
            is NetResult.Rejected -> onRejected(row, who, attemptNo, prep.message)
            is NetResult.Failed -> {
                safeLog(row, GrabRepo.LEVEL_ERROR, GrabDecision.clip(prep.message))
                if (giveUpIfExhausted(row, who, attemptNo, prep.message) == null) {
                    repo.grab.setLinkMessage(row.taskId, row.accountId, waitingText(row, who, attemptNo))
                }
            }
            is NetResult.Ok -> Unit
        }
    }

    /**
     * 次数用完了就**这个账号**收工，返回那句人话；还能继续就返回 null。
     *
     * 次数上限是**每个账号各自数**的（关联行上的 `attempts`）：三门课挂两个账号、
     * 上限 100，不是「两个账号加起来 100 次」。想更省事就少挂一个账号。
     */
    private suspend fun giveUpIfExhausted(
        row: ActiveGrabRow,
        who: String,
        attemptNo: Int,
        reason: String
    ): String? {
        if (attemptNo < row.maxAttempts) return null
        val text = GrabDecision.giveUpText(attemptNo, reason)
        repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.FAILED)
        repo.grab.setLinkMessage(row.taskId, row.accountId, text)
        safeLog(row, GrabRepo.LEVEL_ERROR, text)
        return text
    }

    /**
     * 登录过期。
     *
     * **状态是 `PAUSED` 而不是 `FAILED`** —— 任务没死，用户重新登录之后还能接着抢。
     * 说成「失败」等于把用户还没抢到的课判了死刑。
     *
     * 只暂停**这一个账号**：另一个账号的会话可能好好的，凭什么陪它一起停。
     * 卡住的那一行会写明是哪个账号要重新登录，用户才找得到该去登谁。
     */
    private suspend fun pauseForLogin(
        row: ActiveGrabRow,
        hint: String = "",
        attemptNo: Int = row.linkAttempts
    ) {
        val who = accountOf(row)
        val text = GrabDecision.withAccount(who, GrabDecision.needLoginText(hint))
        repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.PAUSED)
        repo.grab.setLinkMessage(row.taskId, row.accountId, text)
        safeLog(row, GrabRepo.LEVEL_ERROR, text)
        if (attemptNo >= row.maxAttempts) {
            repo.grab.setLinkStatus(row.taskId, row.accountId, GrabStatus.FAILED)
            repo.grab.setLinkMessage(
                row.taskId,
                row.accountId,
                GrabDecision.withAccount(who, GrabDecision.giveUpText(attemptNo, hint))
            )
        }
    }

    /**
     * 拿一个能用的会话。
     *
     * 顺序：内存里有没有 → 盘上有没有 Cookie → 用保险柜里的密码重新登一次。
     * **绝不在没有 cookie 也没有密码的时候硬着头皮发业务请求** —— 那只会让教务回一堆登录页 HTML，
     * 然后被 [GrabApi] 判成「格式不对」，用户看到一句莫名其妙的错。
     *
     * 会话是**按账号**的（`SessionStore.session(accountId)`）：多账号下每个账号各登各的，
     * 谁也不覆盖谁 —— 这也正是「同一个账号一个 tick 只打一枪」的前提。
     */
    private suspend fun sessionFor(accountId: Long): SessionStore.Session? {
        sessions.session(accountId)?.let {
            it.route = Prefs.route(ctx, accountId)
            return it
        }
        val account = repo.accounts.byId(accountId) ?: return null
        val jar = AccountCookieJar()
        val session = sessions.open(accountId, account.studentNo, account.host, jar)
        session.route = Prefs.route(ctx, accountId)
        val restored = SessionRepo.load(ctx, accountId, jar)
        if (restored > 0) return session

        // 盘上没会话：用加密保存的密码重新登一次（用户既然建了任务，就是打算让它自己跑的）
        val password = try {
            CredentialVault.load(ctx, RootViewModelKeys.credential(accountId))
        } catch (e: Exception) {
            null
        } ?: return null
        return when (val outcome = LoginApi(session).login(LoginApi.Input(studentNo = account.studentNo, password = password))) {
            is LoginApi.Outcome.Ok -> {
                try {
                    SessionRepo.save(ctx, accountId, session.cookieJar)
                } catch (e: Exception) {
                    // 存不下来不影响这一次抢课，下一轮再试
                }
                Prefs.setRoute(ctx, accountId, session.route)
                session
            }
            else -> null
        }
    }

    /**
     * 记一笔**带账号**的日志。日志是用户唯一能事后对照的东西，
     * 两个账号并存时「12:00:03 选上了」这种句子根本分不清是谁 —— 所以账号前缀在这里统一补上。
     */
    private suspend fun safeLog(row: ActiveGrabRow, level: String, message: String) {
        safeLogAt(row.taskId, level, GrabDecision.withAccount(accountOf(row), message))
    }

    private suspend fun safeLogAt(taskId: Long, level: String, message: String) {
        try {
            repo.grab.appendLog(taskId, level, GrabDecision.clip(message))
        } catch (e: Exception) {
            // 日志写不进去不该挡住抢课
        }
    }

    /**
     * 汇总值写不进去**也不许冒出来**：它只是界面上的展示值，
     * 而调用它的地方在 `finally` 里 —— 抛出去会把「已经抢到了」这件事一起带崩。
     */
    private suspend fun rollUpQuietly(taskId: Long) {
        try {
            repo.grab.rollUp(taskId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 汇总失败只影响那一行的显示，下一次 attempt 的 finally 还会再算一遍
        }
    }

    /**
     * 「第 3 次没成功，实际等 3.4 秒（间隔 3 秒 + 抖动 400 毫秒）再试」。
     *
     * 等待时长**在写这一句的时候才抽一次随机数**：抽出来的这个值只用来告诉用户
     * 「还要等多久」，真正决定下一轮什么时候开始的是 `run()` 里那一处。
     * 两处各抽一次是故意的 —— 这句话说得准不准，都不该反过来影响轮询节奏。
     */
    private fun waitingText(row: ActiveGrabRow, who: String, attemptNo: Int): String {
        val wait = GrabText.jitteredInterval(row.intervalMs, Prefs.grabJitterMs(ctx), randomSource)
        val how = GrabText.jitteredWaitText(wait.waitMs, row.intervalMs, wait.jitterMs)
        return GrabDecision.withAccount(
            who,
            GrabDecision.attemptText(attemptNo, row.maxAttempts) + "没成功，" + how + "再试"
        )
    }

    private fun reason(e: Exception): String = e.message ?: e.javaClass.simpleName

    private fun linkKey(taskId: Long, accountId: Long): String = "$taskId#$accountId"

    // ── 通知 ────────────────────────────────────────────────────────────────

    // lint 追不进 canNotify() 里的分支，只会看到这一行没在调用点检查权限。
    // 真正的检查就在下一行的 canNotify() 里（API 33 以下不申请这个权限）。
    @SuppressLint("MissingPermission")
    private fun notifySuccess(row: ActiveGrabRow, courseName: String, message: String) {
        if (!canNotify()) return
        try {
            Notifications.ensureChannels(ctx)
            val body = GrabDecision.successText(message)
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_GRAB)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(
                    GrabDecision.accountTitle(GrabDecision.successTitle(courseName), accountOf(row))
                )
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openTimetable(row.taskId))
                .build()
            NotificationManagerCompat.from(ctx).notify(notifyId(row.taskId, row.accountId, 0), n)
        } catch (e: Exception) {
            // 通知发不出去不影响「已经选上了」这个事实，任务状态已经落库
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * 「账号「甲」：「高数」没抢到 → 已自动开始抢下一门：「线代」」。
     *
     * ## 为什么这件事也要发通知
     * 自动接抢正是「用户不看屏幕」的时候在发生的事 —— 只在日志里写一行，
     * 用户要到很久以后翻任务列表才知道抢的是哪一门。
     * 通知 id 按**(任务, 账号)** 算、队列这条再错开一位，所以它既不会被别的账号的通知顶掉，
     * 也不会顶掉同一门课「抢到了」的那条。
     */
    @SuppressLint("MissingPermission")
    private fun notifyQueue(taskId: Long, accountId: Long, title: String, body: String) {
        if (!canNotify()) return
        try {
            Notifications.ensureChannels(ctx)
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_GRAB)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(openTimetable(taskId))
                .build()
            NotificationManagerCompat.from(ctx).notify(notifyId(taskId, accountId, 1), n)
        } catch (e: Exception) {
            // 通知发不出去不影响「队列已经接着抢了」这个事实，任务状态已经落库
        }
    }

    private fun openTimetable(taskId: Long): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(OpenRoute.EXTRA, OpenRoute.TIMETABLE)
        }
        return PendingIntent.getActivity(
            ctx,
            900 + (taskId % 100).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 通知 id：**把账号也算进去**。
     *
     * 老版本只按任务号算（`2100 + taskId % 800`），多账号下两个账号先后在同一个任务上抢到，
     * 第二条通知会把第一条**悄悄替换掉** —— 用户只看到一个人抢到了。
     * 这里把 (任务, 账号) 叠成一个数，`extra` 再区分「抢到了」与「接着抢下一门」。
     */
    private fun notifyId(taskId: Long, accountId: Long, extra: Int): Int {
        val t = (if (taskId < 0L) -taskId else taskId) % 400L
        val a = (if (accountId < 0L) -accountId else accountId) % 8L
        return (2100 + (t * 8L + a) * 2L + extra).toInt()
    }

    companion object {
        /** 空转时的轮询间隔。任务各自的 `intervalMs` 才是两次尝试之间的间隔。 */
        const val TICK_MS = 500L

        /**
         * 找队列计划那行日志时一次读多少条。
         *
         * 计划是**建任务那一刻**写下的最早一行，而 `GrabDao.logs()` 是「新的在前」，
         * 默认只取 200 条 —— 一个试到 100 次的任务会攒下两三百行，正好把最早那行挤出去。
         * 读漏的表现是整条队列在半路悄悄停下（用户只看到「这一轮到此为止」），
         * 所以这里给一个离实际用量很远的上限：多读几行的代价，比队列莫名停掉小得多。
         */
        internal const val QUEUE_PLAN_SCAN_LIMIT = 2000

        /**
         * 开始抢课（界面上的入口）。
         *
         * 真正的循环跑在[GrabService]里，这里只是把它拉起来；**界面的调用点
         * （`ui\GrabScreen.kt`）都写成 `runCatching { GrabEngine.start(ctx) }`**，
         * 所以这三个函数刻意做成普通函数、不抛异常出来的那种脾气。
         */
        fun start(ctx: Context) {
            GrabService.start(ctx)
        }

        fun stop(ctx: Context) {
            GrabService.stop(ctx)
        }

        /** 服务在不在跑。界面据此决定按钮文字，**不在跑就说不在跑**。 */
        fun isRunning(ctx: Context): Boolean = GrabService.isRunning(ctx)
    }
}

/**
 * 凭据 key 的唯一真相源在 [com.haut.assistant.ui.RootViewModel.credentialKey]，
 * 但引擎在 `grab` 包里、不该为了一个字符串把界面层拖进来（界面层又反过来依赖服务）。
 * 这里只重申一次同样的拼法，并留一条单测钉住它与界面层一致。
 */
internal object RootViewModelKeys {
    fun credential(accountId: Long): String = "pwd_$accountId"
}
