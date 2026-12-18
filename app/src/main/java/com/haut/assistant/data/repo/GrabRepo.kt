package com.haut.assistant.data.repo

import com.haut.assistant.data.db.ActiveGrabRow
import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.db.GrabLogEntity
import com.haut.assistant.data.db.GrabTaskAccountEntity
import com.haut.assistant.data.db.GrabTaskEntity
import com.haut.assistant.grab.GrabDecision
import kotlinx.coroutines.flow.Flow

/**
 * 抢课任务与过程日志。
 *
 * ## 为什么日志也落盘（而不是只打 Logcat）
 * 「为什么一直没抢上」是用户唯一会在意的问题，而答案几乎总是历史里的一行
 * （验证码过期 / 时间冲突 / 人数已满 / 被踢下线）。只打 Logcat 的表现是
 * 用户来问的时候我们手上什么都没有。代价是这个表会长，所以
 * [clearFinished] 与 [clearLogs] 都是必备操作，界面上要能一键清。
 *
 * ## 状态机在哪
 * 真正的状态流转（什么时候 PENDING → RUNNING、什么时候算终态）**不在这个类里**，
 * 我们只负责把状态写进表、把日志追加进去。[GrabStatus] 只提供「终态判定」与
 * 「中文标签」两个纯函数，避免同一个判断在界面与调度器里各写一遍。
 *
 * ## 多账号（一个任务挂好几个账号）
 * 一个任务可以有多个账号在抢，每个账号**各有各的进度**：甲可能已经选上、乙还在试。
 * 进度存在 `grab_task_account` 关联行里（[GrabTaskAccountEntity]），
 * 所以这个类里凡是带 `Link` 的方法都是**按 (taskId, accountId) 精确改一行**，
 * 不带 `Link` 的（[setStatus] / [finish] / [clearFinished]）是**任务级**动作，
 * 会把该任务下**开着的**账号一起改。
 *
 * `grab_task.accountId` 保留着，它现在是这个任务的**主账号**：任务列表按它归属、
 * 自动接抢的队列日志也挂在它名下（见 [startQueue]）。别的账号参与抢课，但不拥有这个任务。
 *
 * ## 汇总值
 * `grab_task.status` / `lastMessage` 现在都是**按关联行算出来的汇总值**
 * （[rollUp] → `GrabDecision.rollupStatus` / `rollupMessage`）。谁要是绕过 [rollUp]
 * 直接写任务级状态，界面就会和实际在抢的账号对不上 —— 引擎每跑完一次都会调它。
 */
class GrabRepo(private val db: AppDb) {

    private val dao = db.grabDao()

    fun observeTasks(accountId: Long): Flow<List<GrabTaskEntity>> = dao.observeTasks(accountId)

    /**
     * 当前账号**名下任务**的全部账号关联行（含别的账号在该任务里的那一行，连账号一起查回来）。
     *
     * 抢课任务页要按账号逐行画开关与状态，所以这里取的是「任务归我」而不是「账号是我」——
     * 后者会让用户看不到／关不掉同一个任务里的其他账号（见 `GrabDao.observeLinkRows`）。
     * 返回的每一行都带 `maxAttempts` 与账号学号，界面不用再查第二张表。
     */
    fun observeLinkRows(accountId: Long): Flow<List<ActiveGrabRow>> =
        dao.observeLinkRows(accountId)

    suspend fun tasks(accountId: Long): List<GrabTaskEntity> = dao.tasks(accountId)

    suspend fun task(id: Long): GrabTaskEntity? = dao.task(id)

    /** 任务级视图：`status IN ('RUNNING','PENDING')` 说的是「这个任务下还有账号在抢」（见 `GrabDao.activeTasks`）。 */
    suspend fun activeTasks(): List<GrabTaskEntity> = dao.activeTasks()

    /**
     * 引擎每一轮就看这一份：**真正在跑的「任务 × 账号」行**。
     *
     * 与 [activeTasks] 的区别是多账号下最要紧的那一条：这里一门课会返回**好几行**
     * （一个账号一行），状态也是**账号自己**的状态而不是汇总值。
     * 引擎如果按任务取一行，同一门课就只能有一个账号在抢。
     */
    suspend fun activeLinks(): List<ActiveGrabRow> = dao.activeLinks()

    suspend fun link(taskId: Long, accountId: Long): GrabTaskAccountEntity? =
        dao.link(taskId, accountId)

    suspend fun finished(accountId: Long): List<GrabTaskEntity> = dao.finished(accountId)

    /**
     * 只填了主键之外**必填**字段的空任务壳，用来读「实体声明的默认值」。
     *
     * 为什么不写 `GrabTaskEntity()`：`accountId` 没有默认值，编译不过。
     * 但剩下的字段（`status = "PENDING"`、`intervalMs = 3000L`、`maxAttempts = 100`）
     * 我们**不想在这里再抄一遍** —— 抄一遍就意味着以后改实体默认值时两边会不一致，
     * 而这里的 [create] 正是抢课任务的唯一入口。所以用这个壳把它们读出来。
     */
    private val template = GrabTaskEntity(accountId = 0L)

    /**
     * 新建任务（**单账号**入口：主账号立刻参与抢课）。
     *
     * 默认参数取自 [GrabTaskEntity] 自己声明的默认值（见 [template]）。
     * 界面如果想让默认值跟用户在设置里改过的偏好一致，应当在调用时显式传入
     * `Prefs.grabIntervalMs(ctx)` / `Prefs.grabMaxAttempts(ctx)` ——
     * 这个类**故意不依赖 Context**，所以它不会自己去读偏好。
     *
     * 同时建一条 `enabled = 1` 的关联行：多账号改造之后，**引擎只认关联行**
     * （`grab_task` 上没有账号怎么抢），少了这一条会出现「任务建好了、界面上有、
     * 就是永远不开始抢」这种最难查的状态。
     */
    suspend fun create(
        accountId: Long,
        jxbId: String,
        courseName: String = "",
        teacher: String = "",
        timeText: String = "",
        intervalMs: Long = template.intervalMs,
        maxAttempts: Int = template.maxAttempts
    ): Long {
        val now = System.currentTimeMillis()
        val id = dao.insertTask(
            GrabTaskEntity(
                accountId = accountId,
                jxbId = jxbId,
                courseName = courseName,
                teacher = teacher,
                timeText = timeText,
                status = GrabStatus.PENDING,
                intervalMs = intervalMs,
                maxAttempts = maxAttempts,
                createdAt = now,
                updatedAt = now
            )
        )
        dao.upsertLink(
            GrabTaskAccountEntity(
                taskId = id,
                accountId = accountId,
                enabled = true,
                status = GrabStatus.PENDING,
                lastMessage = "",
                nextAt = 0L
            )
        )
        return id
    }

    /**
     * 一次建好一整条「自动接着抢」的队列，可以**多个账号一起抢同一批课**。
     *
     * 只有第一门是 `PENDING`，后面的都是 `PAUSED`；对**每一个**参与账号都是这样
     * （第一个账号先到点、下一个 tick 轮到下一个账号，见 `GrabDecision.tickPlan`）。
     *
     * ## 为什么要一次建完，而不是「没抢到再建下一条」
     * 「没抢到」这件事发生在后台服务里，那个时刻用户可能根本没打开 App。
     * 引擎没有新任务可建的理由，也不该在后台替用户新增任务 ——
     * 所以建任务这一件事只发生在用户按下按钮的那一刻，之后引擎只做 [promoteLink]。
     *
     * 后面几门先写 `PAUSED`：`PAUSED` 引擎一秒钟都不许绕过（见 `GrabDecision.shouldRun`），
     * 所以这样写的效果就是「排队中、谁都别动它」。
     *
     * ## 账号
     * `accountIds` 的**第一个**是主账号（写进 `grab_task.accountId`，任务列表按它归属）。
     * 调用方保证它非空；这里会去重并丢掉非正数，再去掉重复账号 ——
     * 同一个账号在一个任务里只能有一行（主键是 `taskId + accountId`），
     * 界面勾两次的后果是 `REPLACE` 悄悄覆盖，看不出任何异常。
     *
     * 调用方负责用 `GrabDecision.queueLogText(...)` 把队列顺序写进 `[0]` 那条任务的日志 ——
     * 那是引擎认出「下一门是谁」的唯一依据（任务表里没有也不该有这一列）。
     */
    suspend fun startQueue(
        accountIds: List<Long>,
        entries: List<QueueEntry>,
        intervalMs: Long = template.intervalMs,
        maxAttempts: Int = template.maxAttempts
    ): List<Long> {
        if (entries.isEmpty()) return emptyList()
        val owners = accountIds.filter { it > 0L }.distinct()
        if (owners.isEmpty()) return emptyList()
        val owner = owners.first()
        val now = System.currentTimeMillis()
        val ids = ArrayList<Long>(entries.size)
        entries.forEachIndexed { index, e ->
            // 排队的这几门先写一句「排队中」：它们的 PAUSED 是**引擎安排的**，
            // 不是用户按的。不写这一句，界面只能把两者都说成「已暂停」，
            // 用户就会以为队列卡住了、然后手工去「继续」，把顺序打乱。
            val waiting = GrabDecision.queueWaitText(index + 1, entries.size)
            val id = dao.insertTask(
                GrabTaskEntity(
                    accountId = owner,
                    jxbId = e.jxbId,
                    courseName = e.courseName,
                    teacher = e.teacher,
                    timeText = e.timeText,
                    status = if (index == 0) GrabStatus.PENDING else GrabStatus.PAUSED,
                    intervalMs = intervalMs,
                    maxAttempts = maxAttempts,
                    lastMessage = if (index == 0) "" else waiting,
                    createdAt = now,
                    updatedAt = now
                )
            )
            for (a in owners) {
                dao.upsertLink(
                    GrabTaskAccountEntity(
                        taskId = id,
                        accountId = a,
                        enabled = true,
                        status = if (index == 0) GrabStatus.PENDING else GrabStatus.PAUSED,
                        attempts = 0,
                        lastMessage = if (index == 0) "" else waiting,
                        nextAt = 0L
                    )
                )
            }
            ids.add(id)
        }
        return ids
    }

    /**
     * 改**任务级**状态：所有**开着的**账号跟着一起改。
     *
     * **只允许通过 [GrabStatus.isTerminal] 检查过的值**，但这里不强制拦 ——
     * 状态机在别处，硬拦会让「手工把卡住的任务标成失败」这种运维动作做不了。
     * 写进去之前会顺手把 `updatedAt` 顶上。
     *
     * 不碰关掉的账号：用户关掉它就是不想让它再抢，暂停一下再恢复不该把它偷偷打开。
     */
    suspend fun setStatus(taskId: Long, status: String, at: Long = System.currentTimeMillis()) {
        val t = dao.task(taskId) ?: return
        dao.setStatus(taskId, status, at)
        dao.setStatusOfLinks(taskId, status, t.lastMessage)
    }

    /**
     * 任务级收工：改状态并顺手写一句给用户看的结果，**所有开着的账号一起写同样的状态与那句话**。
     * 分成两次写会让界面上一瞬间出现「已取消」配着上一句「正在抢」的矛盾行。
     *
     * 单个账号的收工走 [cancelLink] / [promoteLink]，不要用这个。
     */
    suspend fun finish(taskId: Long, status: String, message: String, at: Long = System.currentTimeMillis()) {
        val t = dao.task(taskId) ?: return
        dao.updateTask(t.copy(status = status, lastMessage = message, updatedAt = at))
        dao.setStatusOfLinks(taskId, status, message)
    }

    // ------------------------------------------------------------------ 按账号（关联行）

    /**
     * 用户在任务列表里拨某一个账号的开关。
     *
     * 打开时，如果这一行已经**失败了 / 取消了**，顺手把它放回 `PENDING` 并把 `nextAt` 清零 ——
     * 否则用户会看到开关是开的、状态却永远停在「失败」，怎么等都不动。
     * 两种状态**故意不动**：
     * - `SUCCESS`：这个账号真真切切抢到过，把「已选上」改回「等待中」是抹掉事实，
     *   而且会真去重抢一门已经选上的课；
     * - `PAUSED`：它可能是「排队中」（引擎安排的），现在叫醒它等于插队。
     *
     * 关掉时**保留状态**（那是历史），只是不再参与；界面那一行会明说「已关掉」。
     * 改完顺手 [rollUp]：任务级的汇总值必须跟着这个开关变。
     */
    suspend fun setLinkEnabled(
        taskId: Long,
        accountId: Long,
        enabled: Boolean,
        at: Long = System.currentTimeMillis()
    ) {
        val l = dao.link(taskId, accountId) ?: return
        val restart = enabled && GrabStatus.isTerminal(l.status) &&
            l.status.trim().uppercase() != GrabStatus.SUCCESS
        val next = if (restart) {
            l.copy(enabled = true, status = GrabStatus.PENDING, nextAt = 0L)
        } else {
            l.copy(enabled = enabled)
        }
        dao.upsertLink(next)
        rollUp(taskId, at)
    }

    /** 某一个账号改状态（引擎用）。 */
    suspend fun setLinkStatus(taskId: Long, accountId: Long, status: String) =
        dao.setLinkStatus(taskId, accountId, status)

    /** 某一个账号只改「最近一条消息」。 */
    suspend fun setLinkMessage(taskId: Long, accountId: Long, message: String) =
        dao.setLinkMessage(taskId, accountId, message)

    /** 某一个账号记一次尝试：次数 +1，并带上最近一条给用户看的文字。 */
    suspend fun bumpLinkAttempt(taskId: Long, accountId: Long, message: String) =
        dao.bumpLinkAttempt(taskId, accountId, message)

    /**
     * 某一个账号下一次允许开抢的时刻。引擎每一轮都写它，所以进程被杀掉再重启之后，
     * 这一行的等待不会从头再来一遍、也不会立刻重打一次教务。
     */
    suspend fun setLinkNextAt(taskId: Long, accountId: Long, nextAt: Long) =
        dao.setLinkNextAt(taskId, accountId, nextAt)

    /** 自动接抢轮到下一门了：只把这**一个账号**的那一行叫醒（并把 `nextAt` 清零）。 */
    suspend fun promoteLink(taskId: Long, accountId: Long, message: String) {
        dao.promoteLink(taskId, accountId, GrabStatus.PENDING, message)
    }

    /**
     * 某一个账号的某一门不用再抢了（它自己抢到了别的 / 自己被关掉）。
     * 已经有结果的那一行（`SUCCESS` / `FAILED` / `CANCELLED`）一个字都不改 —— 那是事实。
     */
    suspend fun cancelLink(taskId: Long, accountId: Long, message: String) {
        dao.cancelLinkIfOpen(taskId, accountId, GrabStatus.CANCELLED, message)
    }

    /**
     * 把任务级的汇总状态与消息按各账号的状态重算一遍。
     *
     * 引擎每跑完一次（不管成没成、哪怕抛了异常）都会调它，所以 `grab_task` 那一行
     * 总是「最后一次动作之后」的样子：界面上的任务状态、`ui/MoreScreen.kt` 数的
     * 「还有几个任务在跑」，读的都是这个值。
     *
     * 账号名不参与汇总计算（`rollupStatus` 只看状态、`rollupMessage` 只看消息），
     * 所以这里不用为了拼名字再查一次账号表 —— 消息里的账号前缀是引擎写进去的。
     */
    suspend fun rollUp(taskId: Long, at: Long = System.currentTimeMillis()) {
        val t = dao.task(taskId) ?: return
        val views = dao.links(taskId).map { GrabDecision.viewOf(it, t.maxAttempts, "") }
        dao.updateTask(
            t.copy(
                status = GrabDecision.rollupStatus(views),
                lastMessage = GrabDecision.rollupMessage(views),
                updatedAt = at
            )
        )
    }

    // ------------------------------------------------------------------ 日志

    /**
     * 追加一条过程日志。
     *
     * 时间戳在这里取 `System.currentTimeMillis()`：抢课是**对时**的应用，
     * 日志时刻错一点会让「为什么 12:00:00 那次没成」判断不了。
     */
    suspend fun appendLog(taskId: Long, level: String, message: String) {
        dao.insertLog(
            GrabLogEntity(
                taskId = taskId,
                at = System.currentTimeMillis(),
                level = if (level.isBlank()) LEVEL_INFO else level,
                message = message
            )
        )
    }

    /** 某任务的日志，**新的在前**（界面直接从上往下画）。`limit` 默认 200 条。 */
    suspend fun logs(taskId: Long, limit: Int = 200): List<GrabLogEntity> = dao.logs(taskId, limit)

    /**
     * 多个任务的日志各取前 [limit] 条，合成 `taskId -> 列表`。
     * 一次展开多个任务时用，避免在循环里同步查库。
     */
    suspend fun logsOf(taskIds: List<Long>, limit: Int = 50): Map<Long, List<GrabLogEntity>> {
        if (taskIds.isEmpty()) return emptyMap()
        return dao.logsFor(taskIds, limit).groupBy { it.taskId }
    }

    suspend fun clearLogs(taskId: Long) = dao.clearLogs(taskId)

    /**
     * 删一个任务：**先删日志与关联行，再删任务**。
     * 反过来（或只删任务）会让 `grab_log` 与 `grab_task_account` 里留下一堆
     * 指向不存在任务的孤儿行，它们再也不会被显示，却一直占着库。
     */
    suspend fun deleteTask(taskId: Long) {
        dao.clearLogs(taskId)
        dao.deleteLinks(taskId)
        dao.deleteTask(taskId)
    }

    /**
     * 清掉当前账号名下「已结束」的任务（含它们的日志与关联行）。
     *
     * 关联行要**按任务**一起删：那些任务马上就不在了，留在 `grab_task_account`
     * 里的行会让别的账号的「抢课任务」页上出现一行查不到课程的记录。
     */
    suspend fun clearFinished(accountId: Long) {
        for (t in dao.finished(accountId)) dao.clearLogs(t.id)
        dao.deleteLinksOfFinishedTasks(accountId)
        dao.clearFinished(accountId)
    }

    companion object {
        /** [GrabLogEntity.level] 的取值，与实体 KDoc 一致 */
        const val LEVEL_INFO = "INFO"
        const val LEVEL_SUCCESS = "SUCCESS"
        const val LEVEL_CONFLICT = "CONFLICT"
        const val LEVEL_ERROR = "ERROR"

        /**
         * 「因为别的事成了而主动收手」的日志等级（自动接抢里有一门抢到了，后面排队的那几门就不再抢）。
         * **不能算失败** —— 用户已经拿到他要的那门课了，把收尾画成红色会让人以为出了问题。
         */
        const val LEVEL_CANCELLED = "CANCELLED"
    }
}

/**
 * 建队列时交给 [GrabRepo.startQueue] 的一门课。
 *
 * **只带任务表真正存得下的字段**：队列顺序不进这个类型 ——
 * 它是「第几条」这件事，由列表顺序表达，落盘时靠日志那一行（见 `GrabDecision.queueLogText`）。
 */
data class QueueEntry(
    val jxbId: String,
    val courseName: String,
    val teacher: String = "",
    val timeText: String = ""
)

/**
 * 抢课状态的纯逻辑。零 Android 依赖，JVM 单测直接跑。
 *
 * 值本身与 [GrabTaskEntity.status]、[GrabTaskAccountEntity.status] 的 KDoc、以及
 * `GrabDao.activeTasks()` / `GrabDao.activeLinks()` / `finished()` 三条 SQL 里的字面量
 * 是**同一套** —— 改这里必须同时改那几条 SQL，
 * 否则「停止全部」会漏掉某个状态的任务。
 */
object GrabStatus {

    const val PENDING = "PENDING"
    const val RUNNING = "RUNNING"
    const val PAUSED = "PAUSED"
    const val SUCCESS = "SUCCESS"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"

    /** 终态：不会再自己动了的。判定只此一处，界面与调度器共用。 */
    private val TERMINAL = setOf(SUCCESS, FAILED, CANCELLED)

    /** 认不出的状态一律按「非终态」处理 —— 宁可让用户多点一次停止，也不要让任务看起来已经收工。 */
    fun isTerminal(s: String): Boolean = s.trim().uppercase() in TERMINAL

    /** 认不出的状态**原样显示**，不硬套一个中文标签（那会掩盖服务端/旧版本写进来的未知值）。 */
    fun label(s: String): String {
        val t = s.trim().uppercase()
        return when (t) {
            PENDING -> "等待中"
            RUNNING -> "抢课中"
            PAUSED -> "已暂停"
            SUCCESS -> "已选上"
            FAILED -> "失败"
            CANCELLED -> "已取消"
            else -> if (t.isEmpty()) "未知状态" else s
        }
    }

    /** 六种合法状态，供设置页/调试页列清单 */
    val ALL: List<String> = listOf(PENDING, RUNNING, PAUSED, SUCCESS, FAILED, CANCELLED)
}
