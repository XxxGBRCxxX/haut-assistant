package com.haut.assistant.reserve

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.haut.assistant.data.prefs.Prefs

/**
 * 场地预约计划的账本与闹钟（2026-12-08）。
 *
 * ## 为什么先全撤再全排
 *
 * 改了时刻、换了星期、关掉一条 —— 任何一样变动都会让系统里已排的闹钟不再是「下一次」。
 * 逐条 diff 要一套「哪条变了」的判据，判错的后果是**旧闹钟留在系统里、到点响一条已经改过的计划**。
 * 一个人手里最多 8 条，全撤全排的开销可以忽略。撤的时候逐个 cancel（`AlarmManager` 没有 cancelAll）。
 *
 * ## 精确闹钟
 *
 * API 31+ 要 `SCHEDULE_EXACT_ALARM`。先 `canScheduleExactAlarms()` 问一次；没权限降级成
 * `setAndAllowWhileIdle`（可能晚几分钟，但一定不崩），再兜一层 `SecurityException`。
 * 场地放号是秒级的事 —— 降级之后提醒可能已经晚了，界面上照实标一句「系统没给精确闹钟权限」。
 *
 * ## 响完怎么办
 *
 * 一声响之后 [VenueReceiver] 会把**下一条**排上（同一个 requestCode），所以一条计划
 * 每周都会自己续上，不需要用户再进页面。
 */
object VenueStore {

    private const val TAG = "VenueStore"

    /** 自己的偏好文件，只放这一个键。 */
    const val PREF = "gongda_venue"
    private const val KEY_PLANS = "plans"

    /** requestCode 基址。与座位提醒（5000 起）错开，两套闹钟互不覆盖。 */
    private const val BASE_CODE = 7000

    fun load(ctx: Context): List<VenuePlan.Plan> {
        val raw = Prefs.raw(ctx).getString(KEY_PLANS, "") ?: ""
        return VenuePlan.decode(raw)
    }

    /** 存盘并重排全部闹钟。**唯一的写入口**，别的函数不许直接写这个键。 */
    fun save(ctx: Context, plans: List<VenuePlan.Plan>) {
        val clean = plans.take(VenuePlan.MAX_PLANS).map { VenuePlan.sane(it) }
        Prefs.raw(ctx).edit().putString(KEY_PLANS, VenuePlan.encode(clean)).apply()
        reschedule(ctx, clean)
    }

    fun hasExactPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    /** 先撤掉全部旧闹钟，再给每条启用的计划排「下一次」。 */
    fun reschedule(ctx: Context, plans: List<VenuePlan.Plan> = load(ctx)) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        // 1) 撤：编号可能来自已经被删掉的计划，所以按 BASE_CODE..BASE_CODE+MAX 全扫一遍。
        for (i in 0 until VenuePlan.MAX_PLANS) {
            runCatching { am.cancel(pending(ctx, BASE_CODE + i)) }
        }
        // 2) 排：每条计划一个 requestCode = BASE_CODE + 序号（不是 id，id 会越涨越大）。
        val now = System.currentTimeMillis()
        plans.filter { it.enabled }.take(VenuePlan.MAX_PLANS).forEachIndexed { i, p ->
            val at = VenuePlan.nextAt(p, now) ?: return@forEachIndexed
            setAlarm(ctx, am, BASE_CODE + i, at, p)
        }
    }

    /** 一条计划响过之后续订下一次。 */
    fun rescheduleOne(ctx: Context, index: Int, plan: VenuePlan.Plan) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        if (index !in 0 until VenuePlan.MAX_PLANS) return
        val at = VenuePlan.nextAt(plan, System.currentTimeMillis()) ?: return
        setAlarm(ctx, am, BASE_CODE + index, at, plan)
    }

    private fun setAlarm(ctx: Context, am: AlarmManager, code: Int, at: Long, p: VenuePlan.Plan) {
        val pi = pending(ctx, code, p.id)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "精确闹钟被拒，降级成 setAndAllowWhileIdle: ${p.title}", e)
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        }
    }

    private fun pending(ctx: Context, code: Int, planId: Long = -1L): PendingIntent {
        val i = Intent(ctx, VenueReceiver::class.java).setAction(ACTION_FIRE)
            .putExtra(VenueReceiver.EXTRA_ID, planId)
        return PendingIntent.getBroadcast(
            ctx, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 闹钟带的 action。 */
    const val ACTION_FIRE = "com.haut.assistant.venue.FIRE"
}
