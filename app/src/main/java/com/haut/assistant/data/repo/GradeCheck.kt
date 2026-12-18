package com.haut.assistant.data.repo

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
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.GradeApi
import java.util.concurrent.TimeUnit

/**
 * 「新成绩提醒」的后台检查：**每天看一次**教务的成绩页，比出新增或分数变动的那些并通知。
 *
 * ## 为什么要做这件事
 * 成绩页只有用户自己点开时才拉一次（`ui/GradesScreen.kt` → `GradeApi.query`），
 * 而学生真正关心的时刻是「刚出分那一刻」—— 每天自己翻一遍教务是没人愿意做的事。
 * 这条后台路与「考试安排」（`exam/ExamCheck.kt`）是同一套形状，但**不是同一件事**：
 * 考试是「未来会发生什么」，成绩是「已经发生了什么」，两边的判据、文案、
 * 开关都必须能分别关掉（有人嫌提醒吵，只想关一边）。
 *
 * ## 四条「不说话」的规矩（与本工程其它后台任务一致）
 * 1. **没登录 / 会话不可用就不查、不通知**：静默跳过，绝不说「没有新成绩」；
 *    盘上 Cookie 过期但保险柜里有密码时**重登一次再试一遍**（一天最多两次请求）。
 * 2. **第一次检查只记指纹、不通知**：否则装完应用立刻被几十条「新成绩」轰炸一遍。
 *    分界点是 [Prefs.gradeCheckedAt] 是否为 0，判据只在这一处。
 * 3. **没有更新就一个字都不发**：不发「检查完成、暂无更新」这种骚扰。
 * 4. **查失败要把原因回给调用方**（设置页那一行会显示），不许拿空列表冒充成功。
 *
 * ## 与成绩页的关系
 * 这里**只读**教务、只写本机的指纹与检查时刻，**不往成绩库里写**：
 * 后台悄悄改数据库会让「我手动刷新过的成绩」和「后台拉到的成绩」两个来源混起来，
 * 而成绩库那边的合并逻辑（`GradeMerge`）是为「重修两次取最好」写的，不是为增量同步写的。
 */
object GradeCheck {

    /** WorkManager 的唯一任务名（同名只留一个，重复排队被 [ExistingPeriodicWorkPolicy.KEEP] 忽略） */
    const val WORK_NAME = "grade_check_daily"

    /** 通知 id：与考试（2001）、学习通作业（7501）都分开，共用一个 id 会把老通知顶掉 */
    const val NOTIFY_ID = 7502

    /**
     * 一次检查的结果。`checked=false` 时 [why] 一定是有话说的
     * （没登录 / 会话不可用 / 拉取失败），界面直接显示它。
     */
    data class Outcome(
        val checked: Boolean,
        val fresh: Int,
        val total: Int,
        val why: String,
        val notified: Boolean
    ) {
        /** 给界面用的一句话（判据在 [GradeFresh.noteText]，这里不另编一套说法） */
        fun note(): String = GradeFresh.noteText(checked, fresh, total, why)
    }

    /** 排进 WorkManager：一天一次、要有网。排不上（比如系统禁用后台）就算了，手动那条路照旧能用。 */
    fun schedule(ctx: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<GradeCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (e: Exception) {
            // 静默：这条只是「更省事」，不能让它把启动流程拖垮
        }
    }

    /**
     * 检查一次。[notify] 只给单测/排查用；正常路径一律按 [Prefs.gradeNotify] 走。
     */
    suspend fun checkOnce(ctx: Context, notify: Boolean = Prefs.gradeNotify(ctx)): Outcome =
        check(ctx, notify)

    internal suspend fun check(ctx: Context, notify: Boolean): Outcome {
        val accountId = Prefs.curAccountId(ctx)
        if (accountId <= 0L) return Outcome(false, 0, 0, "还没登录，没去查成绩。", false)

        var session = sessionFor(ctx, accountId)
            ?: return Outcome(false, 0, 0, "登录状态不可用（保险柜里没留密码），没去查成绩。", false)
        var result = fetch(session)
        if (isSessionGone(result)) {
            val again = sessionFor(ctx, accountId, forceLogin = true)
            if (again != null) {
                session = again
                result = fetch(again)
            }
        }

        val list: List<Grade> = when (result) {
            is NetResult.Ok -> result.data
            is NetResult.NeedLogin -> return Outcome(false, 0, 0, "登录过期了，重新登录后再查。", false)
            is NetResult.Rejected -> return Outcome(false, 0, 0, "教务拒绝了这次成绩查询：" + result.message, false)
            is NetResult.Failed -> return Outcome(false, 0, 0, "没拉到成绩：" + result.message, false)
        }

        // 「第一次」的判据只有一个：**上一次**的检查时刻是 0（见 KDoc 第 2 条）。
        // 必须先读再写，否则写完之后永远不是第一次。
        val previous = Prefs.gradeCheckedAt(ctx, accountId)
        val firstRun = previous <= 0L
        Prefs.setGradeCheckedAt(ctx, accountId, System.currentTimeMillis())

        val saved = Prefs.gradeSeen(ctx, accountId)
        val fresh = if (firstRun) GradeFresh.Fresh(emptyList(), emptyList()) else GradeFresh.diff(saved, list)
        val sent = notify && !firstRun && !fresh.empty && notifyFresh(ctx, fresh, list.size)
        if (!notify || firstRun || fresh.empty || sent) {
            Prefs.setGradeSeen(ctx, accountId, GradeFresh.fingerprint(list))
        }
        val why = if (firstRun) "第一次检查：已经记下来了，下次起有变化才通知。" else ""
        return Outcome(true, if (firstRun) 0 else fresh.count, list.size, why, sent)
    }

    /** 发一条「成绩有更新」的通知；返回是否真的发出去了（没通知权限时是 false）。 */
    @SuppressLint("MissingPermission")
    fun notifyFresh(ctx: Context, fresh: GradeFresh.Fresh, total: Int): Boolean {
        if (!canNotify(ctx)) return false
        return try {
            Notifications.ensureChannels(ctx)
            val body = GradeFresh.bodyText(fresh)
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_EXAM)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(GradeFresh.titleText(fresh))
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

    /** 点通知打开应用（不塞深链：只在通知里存在的入口，以后没人记得它）。 */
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

    // ── 会话与请求 ──────────────────────────────────────────────────────────

    /** 拉一次全部成绩（不带学年学期 = 教务按「在校以来全部」回）。异常全部收成 [NetResult]。 */
    private fun fetch(session: SessionStore.Session): NetResult<List<Grade>> = try {
        GradeApi(session).query()
    } catch (e: Exception) {
        NetResult.Failed(e.message ?: e.javaClass.simpleName, e)
    }

    /** 这一趟失败是不是「会话不行了」（与 `ExamCheck.isSessionGone` 同一判据）。 */
    internal fun isSessionGone(r: NetResult<*>): Boolean = when (r) {
        is NetResult.NeedLogin -> true
        is NetResult.Rejected -> r.code == ZfHttp.SESSION_EXPIRED_CODE
        else -> false
    }

    /**
     * 拿一个能用的会话：内存 → 盘上 Cookie → 用保险柜里的密码重登一次。
     *
     * 与 `ExamCheck` 里那份是同一个顺序，**故意不共用**：两件事各有各的失败兜底，
     * 抽成一个公共对象之后，一边想加个「失败次数上限」就得同时照顾另一边。
     */
    /**
     * 会话获取的唯一实现在 [SessionGate] —— 这一层只留一行委托，
     * 免得将来「考试提醒能自动重登、成绩提醒不能」这种一半好一半坏。
     */
    private suspend fun sessionFor(
        ctx: Context,
        accountId: Long,
        forceLogin: Boolean = false
    ): SessionStore.Session? = SessionGate.open(ctx, accountId, forceLogin)}

/**
 * 每天跑一次 [GradeCheck.checkOnce]。
 *
 * 抛异常回 [Result.retry]（WorkManager 自带退避），正常跑完一律 [Result.success]：
 * 里面的失败已经按种类分好类、也写进了返回值，不该再让 WorkManager 重试。
 */
class GradeCheckWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        GradeCheck.checkOnce(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
