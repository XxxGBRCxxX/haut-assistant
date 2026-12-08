package com.haut.assistant.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.haut.assistant.Notifications
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 自动预约那三种闹钟到点时的那一环：按 [BookAlarm.EXTRA_KIND] 分派给 [BookRunner]，
 * 干完之后**再重排一次闹钟**（不重排的话每一类都只响一次）。
 *
 * **这个接收器 `exported=false`**（见 AndroidManifest.xml）：它没有 intent-filter，
 * 只有本应用排的显式 `PendingIntent` 唤得起来，外部应用伪造不出一条自动预约闹钟。
 *
 * ## 为什么用 `goAsync()` + 协程，而不是 WorkManager
 * 两件事都必须做：**不能阻塞 `onReceive`**（它跑在主线程，系统只给它几秒钟），
 * 但又**必须真把活干完**（一次预约提交要联网）。两条路都成立，这里选 `goAsync()`：
 *
 *   1. 与这个工程里已有的两个广播接收器（`reminder/ReminderBoot`、`SeatReminderReceiver`）
 *      **写法一致** —— 同一件事只有一种做法，后来的人不用再判断该看哪一套；
 *   2. 这一响的**时效性**是它的全部意义。`WorkManager` 的 `OneTimeWorkRequest` 是
 *      「不着急、但希望做完」，系统会在合适的时机跑它（Doze 里可能推迟很久）——
 *      「07:20 去约座位」晚到 08:40 就毫无意义了。`goAsync()` 至少和闹钟是同一刻的。
 *   3. 顺带不必为三种活儿各写一个 `Worker` 类。
 *
 * 代价写清楚：`goAsync()` 拿到的凭据**有上限（约 10 秒，前台广播约 60 秒）**，
 * 一次联网提交跑不完的话系统可能把进程收掉。所以这里的活**一次只做一轮**（几条预约
 * 一口气处理完），并且给整段加了 [TIMEOUT_MS] 的超时兜底：超时也照样 `finish()`。
 *
 * ## 失败只说失败
 * 任何一步抛异常都只写日志，**绝不往上抛**：在广播里抛异常会让进程崩掉，用户看到的是
 * 「手机莫名其妙弹了个崩溃框」，完全不知道和自己的自动预约有关。真正的失败明细由
 * [BookRunner] 一条条发成通知告诉用户。
 */
class BookAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 渠道只在这里确保一次：下面可能什么都不发（没通知权限时），那也没关系。
        Notifications.ensureChannels(context)

        val kind = intent.getStringExtra(BookAlarm.EXTRA_KIND)?.trim().orEmpty()
        if (kind != BookAlarm.KIND_TASK && kind != BookAlarm.KIND_RENEW && kind != BookAlarm.KIND_AUTOCANCEL) {
            // 认不出的类别**什么都不做**（不猜成任务）：老版本排出去的闹钟没有这一项，
            // 猜错的后果可能是拿着一个不存在的任务去提交一次预约。
            Log.w(TAG, "收到一条认不出类别的自动预约闹钟（kind = 「$kind」），什么都不做")
            return
        }

        val app = context.applicationContext
        // 任务那一响带着任务编号（见 BookAlarm.EXTRA_TASK_ID）；另外两类没有这一项。
        val taskId = intent.getStringExtra(BookAlarm.EXTRA_TASK_ID)?.trim().orEmpty()
        val pending = goAsync()
        scope.launch {
            try {
                val done = withTimeoutOrNull(TIMEOUT_MS) { work(app, kind, taskId) }
                if (done == null) {
                    Log.w(TAG, "这一轮（$kind）在 ${TIMEOUT_MS / 1000} 秒内没跑完，先收工（闹钟照旧重排）")
                } else {
                    Log.i(TAG, "这一轮（$kind）跑完了")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "这一轮（$kind）出错了：${t.message}", t)
            } finally {
                // 重排放在 finally 里：**不管这一轮成没成，下一次的闹钟都得排上**。
                // 不排的话「每天 07:20」这种任务响过一次就永远不再响。
                try {
                    BookAlarm.syncNowAndWait(app)
                } catch (t: Throwable) {
                    Log.w(TAG, "这一轮跑完之后重排闹钟失败：${t.message}", t)
                }
                pending.finish()
            }
        }
    }

    /**
     * 真正干活的分派。
     *
     * 任务那一类**按 Intent 里的任务编号回账本查**（[BookAlarm.EXTRA_TASK_ID]）：查得到就用
     * 账本里那一份 —— **账本是权威**，闹钟排下去之后用户可能改过它的时间、时长或开关，
     * 拿一份 Intent 里的旧复印件去跑就是「改了设置它照旧按老样子约」。账本里已经没有那一条
     * （用户删了）**就安静地什么都不做**：删掉的任务本来就不该再跑，这不是错误，
     * 也不值得发一条通知去打扰他。
     */
    private suspend fun work(app: Context, kind: String, taskId: String) {
        when (kind) {
            BookAlarm.KIND_TASK -> {
                if (taskId.isEmpty()) {
                    Log.w(TAG, "这一响是任务闹钟，却没带任务编号（老版本排的？），什么都不敢做")
                    return
                }
                val task = BookPlan.parse(Prefs.bookTasks(app)).firstOrNull { it.id == taskId }
                if (task == null) {
                    Log.i(TAG, "账本里已经没有任务 $taskId 了（用户删了），这一响什么都不做")
                } else {
                    BookRunner.runTask(app, task)
                }
            }
            BookAlarm.KIND_RENEW -> BookRunner.renew(app)
            BookAlarm.KIND_AUTOCANCEL -> BookRunner.autoCancel(app)
        }
    }

    private companion object {
        const val TAG = "BookAlarmReceiver"

        /**
         * 一整轮活儿的超时（毫秒）。
         *
         * **必须小于 `goAsync()` 给的预算**（约 10 秒，前台广播约 60 秒）。原来是 90 秒 ——
         * 那个「兜底」永远轮不到：系统先把进程杀掉，提交与 `finally` 里的重排整段没跑，
         * ONCE 任务从此不再响。现在 8 秒：留 2 秒给收尾与 `finish()`。
         * 超时不是「失败」——该重排的照旧重排，只是不再等这一轮联网。
         *
         * 真需要更长的活儿（比如一次要排十几条预约）应当拆到 WorkManager/前台服务，
         * 不要在这里把预算撑大。
         */
        const val TIMEOUT_MS = 8_000L

        /**
         * 闹钟这一响在开机那个进程里通常只跑一次，用完随进程退场；用 [SupervisorJob]
         * 是为了让一条失败不影响别的重排工作（与 `ReminderBoot` 同一个写法）。
         */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
