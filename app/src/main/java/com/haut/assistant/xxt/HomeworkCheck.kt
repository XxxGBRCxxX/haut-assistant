package com.haut.assistant.xxt

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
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
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.xxt.XxtAccountStore
import java.util.concurrent.TimeUnit

/**
 * **作业提醒进通知栏**（2026-11-30 用户要求「作业 DDL 进通知栏」）。
 *
 * ## 为什么只能提醒「有作业没交」，做不到「截止前一天」
 * 实测（2026-11-30，账号 13800138001）：作业列表只给 `名称 ; 状态`，
 * **作业详情页 93KB HTML 里没有截止时间字段**（只有一条页面生成时刻的时间戳）。
 * 拿不到截止时间就编一个「还剩 2 天」是骗人，所以这里只做：
 *
 * > 每天查一次，有未交的就发一条「你有 N 项作业没交：…」
 *
 * 每天**只发一次**（`homeworkNotifiedDay`），且只在**有未交**时发。
 *
 * ## 与 ExamCheck 同一套规矩
 * - 会话过期就**如实说**「学习通登录过期了」，不静默失败；
 * - 通知权限没给就**什么都不发也不写「已提醒」**（否则以后永久漏报）。
 */
object HomeworkCheck {

    /** 一天一次，早晨 9:00 左右（WorkManager 不保证精确，这里只求「一天一次」）。 */
    private const val WORK_NAME = "xxt_homework_daily"

    /** 一次最多看几门课 —— 每门 2 个请求，太多会触发限流（今天已经撞到过）。 */
    const val MAX_COURSES = 6

    /** 检查结果。 */
    data class Outcome(
        val checked: Boolean,
        val todo: List<Pair<String, XxtWorkText.Task>> = emptyList(),
        val why: String = "",
        val sent: Boolean = false
    )

    /**
     * 查一次并（可选）发通知。
     */
    fun checkOnce(ctx: Context, notify: Boolean = true): Outcome {
        if (!Prefs.homeworkNotify(ctx)) return Outcome(false, why = "「作业提醒」是关着的")
        val uname = Prefs.xxtUname(ctx)
        if (uname.isBlank()) return Outcome(false, why = "没登录过学习通")
        val saved = XxtAccountStore.session(ctx, uname)
        if (saved == null || saved.header.isBlank()) {
            return Outcome(false, why = "学习通会话过期了，去「学习通待办」页重新登录一次")
        }
        val api = XxtApi().also { it.restore(saved.header) }
        val courses = (api.courses() as? NetResult.Ok)?.data ?: return Outcome(
            false, why = "课程列表没拉到（多半是会话过期）"
        )
        val todo = ArrayList<Pair<String, XxtWorkText.Task>>()
        val cache = LinkedHashMap<String, Int>()
        var opened = 0
        for (c in courses.take(MAX_COURSES)) {
            val r = api.workTasks(c.courseId, c.classId)
            if (r is NetResult.Ok) {
                opened++
                val unread = r.data.count { it.todo }
                if (unread > 0) cache[c.name] = unread
                for (t in r.data) if (t.todo) todo.add(c.name to t)
            }
        }
        // 缓存「课程名 → 未交数」：课表页与课程详情靠它对上号（不用再联网）
        Prefs.setHomeworkCache(ctx, encodeCache(cache))
        if (opened == 0) {
            return Outcome(false, why = "一门课的作业列表都没打开（workEnc 没抠到或会话过期）")
        }
        if (todo.isEmpty()) return Outcome(true, why = "没有未交的作业")
        if (!notify) return Outcome(true, todo, "")
        val today = TrafficToday()
        if (Prefs.homeworkNotifiedDay(ctx) == today) {
            return Outcome(true, todo, why = "今天已经提醒过了")
        }
        val sent = post(ctx, todo)
        if (sent) Prefs.setHomeworkNotifiedDay(ctx, today)
        return Outcome(true, todo, why = if (sent) "" else "通知没发出去（没有通知权限）", sent = sent)
    }

    private fun TrafficToday(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())

    /** `课程A|2;课程B|1` */
    fun encodeCache(map: Map<String, Int>): String =
        map.entries.joinToString(";") { it.key + "|" + it.value }

    fun decodeCache(text: String): Map<String, Int> {
        if (text.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (p in text.split(";")) {
            val i = p.lastIndexOf('|')
            if (i <= 0) continue
            val n = p.substring(i + 1).toIntOrNull() ?: continue
            out[p.substring(0, i)] = n
        }
        return out
    }

    /** 发一条通知：列出前 3 项，多出来的只报个数。 */
    private fun post(ctx: Context, todo: List<Pair<String, XxtWorkText.Task>>): Boolean {
        if (!canPost(ctx)) return false
        Notifications.ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val head = "有 " + todo.size + " 项作业没交"
        val body = todo.take(3).joinToString("\n") { (course, t) -> "· " + course + "：" + t.name } +
            if (todo.size > 3) "\n…还有 " + (todo.size - 3) + " 项" else ""
        val open = PendingIntent.getActivity(
            ctx, NOTIFY_ID, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_TASK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(head)
            .setContentText(body.replace("\n", " · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        val ok = runCatching { nm.notify(NOTIFY_ID, n) }.isSuccess
        if (ok) {
            runCatching {
                com.haut.assistant.notify.MessageStore.post(
                    ctx,
                    com.haut.assistant.notify.MessageFeed.Kind.XXT,
                    head,
                    body.replace("\n", "；"),
                    target = "xxt"
                )
            }
        }
        return ok
    }

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 排上「每天一次」。App 每次启动都调，靠 KEEP 保证不越排越多。 */
    fun schedule(ctx: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<HomeworkWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req
            )
        } catch (e: Exception) {
            // 排不上不影响手动用页面查
        }
    }

    private const val NOTIFY_ID = 7501
}

/** 后台每跑一次的那个 Worker。 */
class HomeworkWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        HomeworkCheck.checkOnce(applicationContext, notify = true)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
