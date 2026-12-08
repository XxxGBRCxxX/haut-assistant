package com.haut.assistant.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.haut.assistant.assistant.BookAlarm
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.seat.SeatReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机 / 应用更新之后把课前提醒重新排一遍的接收器。
 *
 * ## 为什么必须重排
 * [android.app.AlarmManager] 里的闹钟**不跨重启**。手机一重启，所有闹钟都没了；
 * 应用被更新（或在设置里被「强行停止」）时同样会被清空。没有这一环的话，
 * 用户会在「重启一次手机」之后**再也收不到任何课前提醒**，而设置页里开关还开着。
 *
 * ## 为什么 onReceive 里不直接干活
 * `onReceive` 跑在主线程上，而且系统只给它很短的时间；在里面同步读 Room 会
 * ANR 或者被系统直接掐掉。这里用 `goAsync()` 拿到一个「我还在干」的凭据，
 * 把活交给 IO 线程上的协程，干完（无论成败）在 finally 里 `finish()`。
 *
 * ## 失败只说失败
 * 读出账号、读课表、排闹钟，任何一步抛异常都只写日志，**绝不往上层抛**：
 * 在广播里抛异常会让进程崩掉，而用户看到的是「开机之后弹了个崩溃框」，
 * 完全不知道和自己的课前提醒有关。真正的失败明细由
 * [ClassReminder.syncNow] 的 [ClassReminder.Report.troubles] 带回来，逐条写进 logcat。
 *
 * 除了课前提醒，这里顺带把图书馆的座位预约提醒也重新排一遍（[SeatReminder.syncNow]）：
 * 两种提醒都躺在 AlarmManager 里，重启之后是一起没的，没有理由让座位预约漏掉这一环。
 * 座位预约的账本与教务账号无关（它是用户在图书馆自己点出来的），所以它排在
 * 「还没登录就早退」那一步之前，并且自己兜异常 —— 座位提醒排不上不该连累课前提醒。
 *
 * 本类**不由这个文件注册**：`<receiver>` 与 intent-filter 由主控加进 AndroidManifest
 * （见交付说明里的 XML 片段）。
 */
class ReminderBoot : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: ""
        Log.i(TAG, "收到 $action，开始重排课前提醒")
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                // 座位预约的账本与教务账号是两回事，所以要在下面那一步「还没登录就早退」
                // 之前单独重排一次，并且自己兜异常（[SeatReminder.syncNow] 内部也尽量不抛）。
                try {
                    SeatReminder.syncNow(app)
                } catch (t: Throwable) {
                    Log.w(TAG, "重排座位预约提醒失败（$action）：${t.message}", t)
                }

                // 自动预约（预约助手）那三类闹钟也是闹钟，重启之后一起没，所以也在这儿重排。
                // 它自己会发一次网络请求（要读平台上的进行中预约才能排续约与自动取消），
                // 所以用挂起版：排完再往下走（`goAsync().finish()` 的时机才准），
                // 而且整段自己兜异常 —— 自动预约排不上不该连累课前提醒。
                try {
                    BookAlarm.syncNowAndWait(app)
                } catch (t: Throwable) {
                    Log.w(TAG, "重排自动预约闹钟失败（$action）：${t.message}", t)
                }

                val accountId = Prefs.curAccountId(app)
                if (accountId <= 0L) {
                    // -1 或 0 = 还没登录过任何账号。不是错误，只是没有东西要排。
                    Log.i(TAG, "还没有登录的账号（curAccountId = $accountId），这一轮没有课前提醒要重排")
                    return@launch
                }
                val report = ClassReminder.syncNow(app, accountId)
                Log.i(
                    TAG,
                    "开机重排完成：账号 $accountId，排了 ${report.scheduled} 条，撤了 ${report.cancelled} 条，" +
                        "精确闹钟 = ${report.exactAlarms}，排不出来的 ${report.troubles.size} 条"
                )
                for (trouble in report.troubles) {
                    Log.w(TAG, "课前提醒没排上：$trouble")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "重排课前提醒失败（$action）：${t.message}", t)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "ReminderBoot"

        /**
         * 开机这一个进程里通常只跑一次广播，用完就随进程退场；
         * 用 [SupervisorJob] 是为了让一条提醒的失败不影响别的重排工作。
         */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
