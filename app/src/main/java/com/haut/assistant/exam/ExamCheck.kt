package com.haut.assistant.exam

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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SessionRepo
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.grab.RootViewModelKeys
import com.haut.assistant.net.AccountCookieJar
import com.haut.assistant.net.LoginApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import java.util.concurrent.TimeUnit

/**
 * 「考试安排」的后台检查：**每天查一次**教务那一页，比出新的考试并通知。
 *
 * ## 为什么用 WorkManager 而不是常驻服务/闹钟
 * 这件事一天只需要发生一次，而且**必须能被系统推迟到「手机醒着、有网」的时候**。
 * 前台服务要有常驻通知（用户会问「为什么一直挂着一个通知」），
 * `AlarmManager` 要么被省电策略砍、要么得申请 `SCHEDULE_EXACT_ALARM`（精确到秒对这事毫无意义）。
 * WorkManager 是 Android 上「不着急、但希望做完」的标准答案：进程被杀、重启手机之后它都还在。
 *
 * ## 三条「不说话」的规矩（都是本工程的硬约定）
 * 1. **会话不可用就不查、也不通知**：没登录、或者 Cookie 过期了保险柜里也没有密码时，
 *    静默跳过，下一轮再说 —— 谎报「没有新考试」比不报严重得多。
 *    盘上的 Cookie 过期但保险柜里有密码时**重登一次再试一遍**（见 [isSessionGone]）：
 *    这个密码本来就是为这条后台路留的，一天最多两次请求，不会把账号试到锁定。
 * 2. **第一次检查只记指纹、不通知**（见 [ExamPlan.check]）：否则装完应用立刻被十几条
 *    「新考试」轰炸一遍。
 * 3. **教务菜单上没有「考试安排」这一项时**（有的学校没有，或名字不同）把原因如实回给调用方，
 *    界面上能看到「教务里没有这一项」，而不是永远停在「还没检查」。
 */
object ExamCheck {

    /** WorkManager 的唯一任务名（同一个名字只留一个，重复排队会被 [ExistingPeriodicWorkPolicy.KEEP] 忽略） */
    const val WORK_NAME = "exam_check_daily"

    /** 通知 id：与抢课（1001 段）和课前提醒分开，改 id 会让老通知留着不走 */
    const val NOTIFY_ID = 2001

    /** 教务那一页在界面上的标题 */
    private const val TITLE = "考试安排"

    /**
     * 一次检查的结果。`checked=false` 时 [why] 一定是有话说的
     * （没登录 / 会话过期 / 教务没这一项 / 拉取失败），界面直接把它显示出来。
     */
    data class Outcome(
        val checked: Boolean,
        val fresh: Int,
        val total: Int,
        val why: String,
        val notified: Boolean
    ) {
        /** 一行说明，给界面用 */
        fun note(): String = ExamPlan.noteText(checked, fresh, total, why)
    }

    /**
     * 检查一次。[notify] 只给单测/排查用；正常路径一律按 [Prefs.examNotify] 走。
     *
     * 这一路会真的出网（教务那页），必须在 IO 线程上调。
     */
    suspend fun checkOnce(ctx: Context, notify: Boolean = true): Outcome {
        if (!Prefs.examNotify(ctx)) {
            return Outcome(false, 0, 0, "「有新考试就通知」是关着的，这一轮不查", false)
        }
        val accountId = Prefs.curAccountId(ctx)
        if (accountId <= 0) {
            return Outcome(false, 0, 0, "还没有登录教务账号", false)
        }
        val session = sessionFor(ctx, accountId)
            ?: return Outcome(false, 0, 0, "教务会话不可用（没登录或登录过期了），这一轮先不查", false)

        var outcome = fetchExam(ctx, session)
        // 会话过期就**拿保险柜里的密码重登一次再试一遍**（见 KDoc 第 1 条）。
        // 只在「会话不行了」这一种失败上重登：网络抖、教务没这一项、911 都不重登
        // —— 那些重登也没用，白拿用户的密码去打一次登录接口。
        if (isSessionGone(outcome)) {
            val again = sessionFor(ctx, accountId, forceLogin = true)
            if (again != null) outcome = fetchExam(ctx, again)
        }
        val page = outcome.valueOrNull()
            ?: return Outcome(false, 0, 0, outcome.message("考试安排没拉到"), false)

        // 拉到了就存一份：这样从「个人主页 → 考试安排」进去先看到内容，后台再刷新
        try {
            AppRepository.get(ctx).info.save(page, accountId)
        } catch (e: Exception) {
            // 存不下来不影响「比出新的」这件事
        }

        val items = ExamPlan.items(page.headers, page.rows, page.paragraphs)
        // 存一份**给人看的文本**（指纹串只有 key，界面上要显示科目/日期/考场）：
        // 「我的」页那张倒计时卡读的就是这里。
        runCatching { Prefs.setExamTexts(ctx, accountId, items.joinToString("\n") { it.text }) }
        // 倒计时与考前提醒（2026-11-30）：与「新考试通知」是两件事 ——
        // 那个只在第一次见到时响，这个在**前一天 / 当天**各响一次。
        runCatching { ExamCountdown.notifyDue(ctx, items, accountId) }
        // 「查没查过」看时刻，不看指纹串：0 条考试时指纹串本身就是空串（见 ExamPlan.seenBefore）
        val seen = ExamPlan.seenBefore(
            Prefs.examSeen(ctx, accountId),
            Prefs.examCheckedAt(ctx, accountId)
        )
        val check = ExamPlan.check(seen, items)
        val at = System.currentTimeMillis()
        Prefs.setExamCheckedAt(ctx, accountId, at)

        // 「已读指纹」要等**通知真的发出去**之后再写：
        // 以前先写 seen 再调 notifyFresh，没通知权限 / notify 抛异常时这批新考试就被记成
        // 「已经看过了」，从此永久漏报（用户永远不会知道有这场考试）。
        var sent = false
        if (notify && check.fresh.isNotEmpty()) {
            sent = notifyFresh(ctx, check.fresh, check.total)
        }
        if (!notify || check.fresh.isEmpty() || sent) {
            Prefs.setExamSeen(ctx, accountId, ExamPlan.encode(items))
        }
        return Outcome(true, check.fresh.size, check.total, "", sent)
    }

    /**
     * 排上「每天检查一次」。App 每次启动都会调用它 —— 靠 `KEEP` 保证不会越排越多。
     *
     * 只在有网时跑：没网时把任务留在队列里，等有网了系统自然会叫它，
     * 比「这次没网就算了，明天再说」强。
     */
    fun schedule(ctx: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<ExamCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (e: Exception) {
            // 排不上就算了：手动点「考试安排」那条路照样能用，不能让启动流程崩在这里
        }
    }

    // ── 通知 ────────────────────────────────────────────────────────────────

    /** 发一条「有新考试」的通知；返回是否真的发出去了（没通知权限时是 false） */
    @SuppressLint("MissingPermission")
    fun notifyFresh(ctx: Context, fresh: List<ExamPlan.Item>, total: Int): Boolean {
        if (!canNotify(ctx)) return false
        return try {
            Notifications.ensureChannels(ctx)
            val body = ExamPlan.bodyText(fresh, total)
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_EXAM)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(ExamPlan.titleText(fresh.size))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
            NotificationManagerCompat.from(ctx).notify(NOTIFY_ID, n)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * 点通知打开应用。
     *
     * **不往深链里塞「直接打开考试安排页」**：那需要给 MainActivity 加一条新的路由入口，
     * 而这一批的入口已经在「个人主页 → 考试安排」摆好了；多一条只在通知里存在的深链，
     * 以后没人记得它，还不如让通知正文直接说清去哪儿看。
     */
    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx,
            NOTIFY_ID,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ── 会话 ────────────────────────────────────────────────────────────────

    /**
     * 拉一次教务的考试表；连异常都收成 [NetResult]（这一路不允许把异常抛给 WorkManager 去猜）。
     *
     * 路径里带上本机记着的学年学期（见 [InfoPages.examPath]）：这一页直接 GET 回来的只是
     * 查询表单，真数据在同一路径的 `doType=query` JSON 上，而那张表**按学期查**
     * （[ExamTable] 里有 2026-10-15 的实测记录）。学期是空的时候就不带，
     * 让教务按它自己的默认学期回。
     */
    private fun fetchExam(ctx: Context, session: SessionStore.Session): NetResult<InfoPage> {
        val sem = Prefs.semester(ctx, session.accountId)
        val path = InfoPages.examPath(sem.xnm, sem.xqm)
        return try {
            InfoApi(session).fetch(InfoPages.EXAM_KEY, path, TITLE)
        } catch (e: Exception) {
            NetResult.Failed(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /**
     * 这一趟失败是不是「会话不行了」。
     *
     * 只有这一种失败值得重登：[NetResult.NeedLogin]（打到了登录页），以及正方自己报的
     * 过期码 [ZfHttp.SESSION_EXPIRED_CODE]（901）。
     *
     * **911（身份打不开）刻意不算**：那一条 KDoc 里写得很清楚 —— 同一时刻同一会话打课表、
     * 成绩都是 200，重登一次也还是打不开，只会让用户白等一次登录。
     */
    internal fun isSessionGone(r: NetResult<*>): Boolean = when (r) {
        is NetResult.NeedLogin -> true
        is NetResult.Rejected -> r.code == ZfHttp.SESSION_EXPIRED_CODE
        else -> false
    }

    /**
     * 拿一个能用的会话：内存里有没有 → 盘上有没有 Cookie → 用保险柜里的密码重登一次。
     *
     * [forceLogin] 是给「Cookie 还在、但已经过期」这条路的：那时 [SessionRepo.load] 会
     * 正常读出几个 Cookie 来，于是这一路会带着已经失效的 Cookie 去请求，被教务打回登录页。
     * 这种情况下跳过前两步、直接用保险柜里的密码重新登一次。
     *
     * 与 [com.haut.assistant.grab.GrabEngine] 里那份是同一个顺序，
     * 但**故意不共用同一个对象**：那边是抢课引擎的私有方法，把它的可见性放开
     * 只为了给这里用，会让「抢课」和「考试检查」从此互相牵制。
     * 两边都只有十几行，重复的代价小于耦合的代价。
     */
    private suspend fun sessionFor(
        ctx: Context,
        accountId: Long,
        forceLogin: Boolean = false
    ): SessionStore.Session? {
        val sessions = SessionStore()
        if (!forceLogin) {
            sessions.session(accountId)?.let {
                it.route = Prefs.route(ctx, accountId)
                return it
            }
        }
        val account = AppRepository.get(ctx).accounts.byId(accountId) ?: return null
        val jar = AccountCookieJar()
        val session = sessions.open(accountId, account.studentNo, account.host, jar)
        session.route = Prefs.route(ctx, accountId)
        if (!forceLogin && SessionRepo.load(ctx, accountId, jar) > 0) return session

        val password = try {
            CredentialVault.load(ctx, RootViewModelKeys.credential(accountId))
        } catch (e: Exception) {
            null
        } ?: return null
        val input = LoginApi.Input(studentNo = account.studentNo, password = password)
        return when (val outcome = LoginApi(session).login(input)) {
            is LoginApi.Outcome.Ok -> {
                try {
                    SessionRepo.save(ctx, accountId, session.cookieJar)
                } catch (e: Exception) {
                    // 存不下来不影响这一次检查
                }
                Prefs.setRoute(ctx, accountId, session.route)
                session
            }
            else -> null
        }
    }
}

/**
 * 每天跑一次 [ExamCheck.checkOnce]。
 *
 * 抛异常时回 [Result.retry]（WorkManager 自带退避，不会变成死循环）：
 * 网络抖一下就等到明天再查，对「考试安排」这种一天一变的东西太迟钝了。
 * 正常跑完一律 [Result.success] —— 里面已经按失败种类分好类了，不该再让 WorkManager 重试。
 */
class ExamCheckWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        ExamCheck.checkOnce(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
