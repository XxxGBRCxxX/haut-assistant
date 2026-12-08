package com.haut.assistant.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.haut.assistant.MainActivity
import com.haut.assistant.OpenRoute
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import java.time.LocalDate

/**
 * 两个桌面小组件共用的「取数据 + 什么时候重算」。
 *
 * 工程里有两张卡：大的那张 [TimetableWidget]（最小 2x2，可拉到 4x4）与窄的那张
 * [CourseNowWidget]（1x2，只有一列宽）。两张卡显示的状态是同一套（正在上课 / 下一节课 /
 * 今日课已全部上完），差别只在布局与最小尺寸，所以判定全走 [WidgetPlan]，
 * 取数与刷新这一层也**只留一份**，免得两张卡在「没登录」「拉不到课表」这些分支上说不一样的话。
 *
 * 放在这个文件里的东西一律不许抛异常给调用方：小组件跑在桌面进程里，
 * 崩一次就是桌面上留一块空白，比停在上一次的信息上糟得多。
 */
internal object WidgetData {

    /** 工程里两个课表小组件。加第三个组件时**只改这一行**，取数与刷新自动跟上。 */
    fun providerClasses(): List<Class<*>> = listOf(
        TimetableWidget::class.java,
        CourseNowWidget::class.java
    )

    /** 桌面上所有课表小组件的组件名，各自一套 id。 */
    fun components(context: Context): List<ComponentName> =
        providerClasses().map { ComponentName(context, it) }

    /** 某个小组件当前在桌面上被摆了几份；拿不到就当没有。 */
    fun idsOf(context: Context, cls: Class<*>): IntArray {
        return try {
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, cls))
        } catch (e: Exception) {
            IntArray(0)
        }
    }

    /**
     * 让桌面上**所有**课表小组件立刻重算一次。
     *
     * 两张卡是两条独立的组件，只刷新其中一张的话，用户改完课表会看到一块新一块旧。
     */
    fun refreshQuietly(context: Context) {
        val app = context.applicationContext
        val manager = try {
            AppWidgetManager.getInstance(app)
        } catch (e: Exception) {
            return
        }
        for (cls in providerClasses()) {
            val ids = try {
                manager.getAppWidgetIds(ComponentName(app, cls))
            } catch (e: Exception) {
                continue
            }
            if (ids.isEmpty()) continue
            try {
                val intent = Intent(app, cls).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                app.sendBroadcast(intent)
            } catch (e: Exception) {
                // 单个组件广播失败不影响另一张卡，也不影响 App 里刚存好的数据。
            }
        }
    }

    /**
     * 取数据并算出该显示什么。
     * 每一种「拿不到」都有自己的原话：没登录 / 拉不到课表 / 今天没课，
     * 绝不把「拉不到」伪装成「今天没课」。
     */
    suspend fun loadShowing(ctx: Context): WidgetPlan.Showing {
        val accountId = try {
            Prefs.curAccountId(ctx)
        } catch (e: Exception) {
            -1L
        }
        if (accountId <= 0L) return WidgetPlan.notLoggedIn()

        val courses = try {
            AppRepository.get(ctx).timetable.courses(accountId)
        } catch (e: Exception) {
            return WidgetPlan.loadFailed()
        }

        val rule = try {
            Prefs.loadTimeRule(ctx)
        } catch (e: Exception) {
            return WidgetPlan.loadFailed()
        }

        val today = LocalDate.now()
        val dayOfWeek = WidgetPlan.dayOfWeekOf(today.toEpochDay())
        val week = resolveWeek(ctx, accountId, today)
        return WidgetPlan.compute(courses, week, dayOfWeek, nowMinutesOfDay(), rule)
    }

    /** 当前账号在第几周：手填的优先，其次按第一周周一算；都拿不到回 0 = 不按周次过滤。 */
    private fun resolveWeek(ctx: Context, accountId: Long, today: LocalDate): Int {
        val manual = try {
            Prefs.currentWeek(ctx)
        } catch (e: Exception) {
            0
        }
        if (manual > 0) return manual
        val firstMonday = try {
            val stored = Prefs.firstMonday(ctx)
            if (stored.isBlank()) Prefs.semester(ctx, accountId).startDate else stored
        } catch (e: Exception) {
            ""
        }
        return WidgetPlan.weekOf(firstMonday, today.toString())
    }

    /** 当天 0 点起的分钟数（与 [WidgetPlan.compute] 的口径一致）。 */
    fun nowMinutesOfDay(): Int {
        val now = java.util.Calendar.getInstance()
        return now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
    }

    /** 点整块小组件 → 打开 App 的【课表】Tab。 */
    fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(OpenRoute.EXTRA, OpenRoute.TIMETABLE)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, 0, intent, flags)
    }

    /**
     * 分钟级心跳：只有系统那 30 分钟的常规刷新，会让「还有 25 分钟」一直挂在桌面上。
     * 两张卡各自一条（requestCode 不同），所以哪张被删了都不影响另一张。
     */
    fun ensureTicker(context: Context, cls: Class<*>, requestCode: Int) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            manager.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + FIRST_TICK_DELAY_MS,
                TICK_INTERVAL_MS,
                tickerIntent(context, cls, requestCode)
            )
        } catch (e: Exception) {
            // 个别系统 / 省电策略会拒掉重复闹钟；那就只剩系统自带的 30 分钟刷新，不为此崩。
        }
    }

    fun cancelTicker(context: Context, cls: Class<*>, requestCode: Int) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            manager.cancel(tickerIntent(context, cls, requestCode))
        } catch (e: Exception) {
            // 同上：取消失败不值得让进程崩。
        }
    }

    private fun tickerIntent(context: Context, cls: Class<*>, requestCode: Int): PendingIntent {
        val intent = Intent(context, cls).setAction(ACTION_TICK)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    /** 自唤醒用的私有 action，只在两个 provider 的 onReceive 这条路上用。 */
    const val ACTION_TICK: String = "com.haut.assistant.widget.ACTION_TICK"

    /** 15 分钟一次：比系统下限的 30 分钟细一倍，好让剩余时间不至于长时间僵着。 */
    private const val TICK_INTERVAL_MS = 15L * 60L * 1000L

    /** 第一次自唤醒等 1 分钟，别在刚开机时和系统更新撞一起。 */
    private const val FIRST_TICK_DELAY_MS = 60L * 1000L
}
