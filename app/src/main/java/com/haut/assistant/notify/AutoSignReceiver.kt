package com.haut.assistant.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.haut.assistant.Notifications
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.Kind
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.net.api.XxtSignApi
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * 自动签到：闹钟 + 接收器（2026-11-08）。
 *
 * ## 一次被叫醒干什么
 * ```
 * 读会话 → AutoSign.decide() 判定
 *   ├─ SKIP_* → 只写日志，不联网
 *   └─ RUN    → 拉课程 → 每门课拉活动 → 只挑签到类 → 逐条签 → 发结果通知
 * ```
 *
 * ## 三条边界
 * 1. **不占前台服务**：一次性短任务（几秒），用 `BroadcastReceiver` + `goAsync()` 就够；
 *    卡住时 `goAsync()` 的超时（约 10 秒）会掐掉它，不会泄漏。
 * 2. **只签「类型是签到」的活动**：问卷/测验/随堂练习一律跳过 ——
 *    判据与手工签到页**必须一致**（见 [isSignIn] 的注释），两边分叉就会「手工能签、自动漏签」。
 * 3. **同一活动 24 小时内不重复签**：`Prefs.markXxtSigned` 记一份记录。
 *
 * ## 失败要说清是哪一种
 * 会话读不出 / 拉课程失败 / 没有课程 / 签到被拒 —— 分开报，别统一成「自动签到失败」。
 */
class AutoSignReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AutoSign"

        /** 闹钟的 action。 */
        const val ACTION_TICK = "com.haut.assistant.action.AUTO_SIGN_TICK"

        /** 重复登记用的 requestCode（固定值才会替换旧的，不会排一堆）。 */
        private const val REQ = 9101

        /** 结果通知 id。 */
        const val NOTIFY_ID = 2003

        /**
         * 按当前设置重排闹钟。
         *
         * **用 `setInexactRepeating`**：签到窗口通常几分钟到几十分钟，不需要秒级精确；
         * 而精确闹钟（`setExact*`）在 Android 12+ 要用户单独授权，
         * 为了「几十秒的准点」去要 `SCHEDULE_EXACT_ALARM` 不划算。
         */
        fun reschedule(ctx: Context) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = pending(ctx)
            runCatching { am.cancel(pi) }
            if (!Prefs.autoSignOn(ctx)) {
                Log.i(TAG, "自动签到关着，只撤闹钟")
                return
            }
            val minutes = Prefs.autoSignInterval(ctx).coerceIn(1, 60).toLong()
            val intervalMs = minutes * 60_000L
            runCatching {
                am.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + intervalMs,
                    intervalMs,
                    pi
                )
                Log.i(TAG, "自动签到闹钟已排：每 " + minutes + " 分钟")
            }.onFailure { Log.w(TAG, "排闹钟失败：" + it.message) }
        }

        private fun pending(ctx: Context): PendingIntent {
            val i = Intent(ctx, AutoSignReceiver::class.java).apply { action = ACTION_TICK }
            return PendingIntent.getBroadcast(
                ctx,
                REQ,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return
        val app = context.applicationContext
        // 短任务：拿 goAsync()，跑完必须 finish()，否则系统会认为广播卡住
        val pending = goAsync()
        Thread {
            try {
                work(app)
            } catch (t: Throwable) {
                Log.w(TAG, "自动签到异常：" + t.message, t)
            } finally {
                runCatching { pending.finish() }
            }
        }.start()
    }

    /** 真正干活（在后台线程）。 */
    private fun work(ctx: Context) {
        val now = System.currentTimeMillis()
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val session = readSession(ctx)
        val d = AutoSign.decide(Prefs.autoSignOn(ctx), session, Prefs.xxtLastAutoSignAt(ctx), now, hour)
        if (d != AutoSign.Decision.RUN) {
            Log.i(TAG, "跳过：" + AutoSign.explain(d))
            return
        }
        val saved = session ?: return
        Prefs.setXxtLastAutoSignAt(ctx, now)

        runBlocking {
            val api = XxtApi()
            val restored = api.restore(saved.header)
            if (restored <= 0) {
                notify(ctx, "自动签到", "存下来的会话读不出来，去「账号」页重新登录一次")
                return@runBlocking
            }

            val cr = api.courses()
            if (cr !is NetResult.Ok) {
                notify(ctx, "自动签到", AutoSign.resultLine(0, 0, "拉课程失败：" + cr.message()))
                return@runBlocking
            }
            val courses = cr.data
            if (courses.isEmpty()) {
                notify(ctx, "自动签到", AutoSign.resultLine(0, 0, "这个账号下没有课程"))
                return@runBlocking
            }

            val sign = XxtSignApi(cookie = api.cookieHeader(), uid = saved.uid, fid = saved.fid.ifBlank { "0" })
            var found = 0
            var signed = 0
            var lastFailure = ""
            for (c in courses) {
                val ar = sign.activeList(c.courseId, c.classId)
                if (ar !is NetResult.Ok) continue
                for (a in signActsOf(ar.data)) {
                    if (Prefs.xxtSignedRecently(ctx, a.first)) continue
                    found++
                    val res = sign.sign(kind = Kind.NORMAL, activeId = a.first)
                    if (res is NetResult.Ok) {
                        signed++
                        Prefs.markXxtSigned(ctx, a.first)
                    } else {
                        lastFailure = res.message()
                    }
                }
            }
            notify(ctx, "自动签到", AutoSign.resultLine(signed, found, if (signed > 0) "" else lastFailure))
        }
    }

    /**
     * 从活动列表回包里挑出「签到类」的 (id, 标题)。
     *
     * **判据与手工页 must 一致**（`ui/XxtScreen.kt` 的 `isSignIn`）：
     * 类型标签是「签到」（activeType 2 / 42 / 45），或标题里带「签到」二字。
     * 那边是 private 的（UI 内部用），所以这里复写一份最小的；**改一边必须改另一边**。
     */
    private fun signActsOf(root: org.json.JSONObject): List<Pair<String, String>> {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("activeList") ?: data.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("activeId") }
            if (id.isBlank()) continue
            val title = o.optString("nameOne").ifBlank { o.optString("name") }.ifBlank { o.optString("title") }
            val typeRaw = o.optString("activeType").ifBlank { o.optString("type") }
            val isSignType = typeRaw == "2" || typeRaw == "42" || typeRaw == "45"
            if (isSignType || title.contains("签到")) out.add(id to title)
        }
        return out
    }

    private fun readSession(ctx: Context): XxtSession.Saved? = runCatching {
        XxtSession.parse(File(ctx.filesDir, XxtSession.FILE_NAME).readText(Charsets.UTF_8))
    }.getOrNull()

    private fun notify(ctx: Context, title: String, body: String) {
        runCatching {
            Notifications.ensureChannels(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            val open = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, com.haut.assistant.MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = androidx.core.app.NotificationCompat.Builder(ctx, Notifications.CHANNEL_TASK)
                .setSmallIcon(com.haut.assistant.R.drawable.ic_notify_h)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                .setContentIntent(open)
                .build()
            nm?.notify(NOTIFY_ID, n)
        }
    }
}
