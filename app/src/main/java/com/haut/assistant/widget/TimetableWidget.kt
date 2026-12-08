package com.haut.assistant.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.haut.assistant.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 桌面课表小组件的**大卡**：最小 2x2，可拉到 4x2 / 4x4。
 *
 * 职责只有两件：取数据（[WidgetPlan] 负责判定，[WidgetRender] 负责套界面）与在正确的时机重算。
 * 取数、周次、点击跳转、心跳这些与窄卡 [CourseNowWidget] 共用的部分全在 [WidgetData]，
 * 这个类只留下「大卡自己怎么挑布局」。
 *
 * 重算的五个入口：
 * 1. 系统按 `updatePeriodMillis`（`gongda_widget_info.xml` 里写 1800000 = 30 分钟，这是系统下限）
 *    发 [AppWidgetManager.ACTION_APPWIDGET_UPDATE]。
 * 2. App 内改完课表主动调 [refresh]（主控在改课表后接线）。
 * 3. 用户点一下小组件：跳课表 Tab，同时这次启动会走一遍系统的更新流程。
 * 4. 每 15 分钟的 `WidgetData.ACTION_TICK` 自唤醒，以及系统每分钟一次的 [Intent.ACTION_TIME_TICK]。
 *    第 4 条是为了「剩余时间」不显得僵死 —— 只有 30 分钟的常规刷新会让「还有 25 分钟」一直挂着。
 * 5. 覆盖安装之后系统发的 [Intent.ACTION_MY_PACKAGE_REPLACED]（过滤器在 `AndroidManifest.xml` 里）。
 *    升级完进程是新的、数据可能已经换了一套，桌面那张卡却还停在旧画面上，这条把它拉回来；
 *    顺带把升级时被系统清掉的心跳重挂一遍（[onUpdate] 末尾那句 `ensureTicker`）。
 *
 * 取数据必须在后台线程：用 `goAsync()` 拿 [android.content.BroadcastReceiver.PendingResult]，
 * 在 IO 线程上读仓库，读完 / 出错都 `finish()`。没有用 GlobalScope。
 */
class TimetableWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        val ids = appWidgetIds.copyOf()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 取数本身不许抛：真出了意外也要显示一句中文提示，而不是留一张空白卡
                // （「还没登录」「课表没读出来」这两句的判据都在 WidgetPlan 与 WidgetData 里）。
                val showing = try {
                    WidgetData.loadShowing(app)
                } catch (t: Throwable) {
                    WidgetPlan.loadFailed()
                }
                // 点击意图失败不该让整张卡不刷新：拿不到就渲染一张不带点击的卡。
                val click = try {
                    WidgetData.contentIntent(app)
                } catch (t: Throwable) {
                    null
                }
                for (id in ids) {
                    // 每一张单独兜底：某一张渲染失败不影响同一批里别的卡。
                    try {
                        val layoutId = layoutIdFor(appWidgetManager, id)
                        appWidgetManager.updateAppWidget(id, WidgetRender.render(app, layoutId, showing, click))
                    } catch (t: Throwable) {
                        // 这一张保留上一次的画面：宁可停在旧信息上，也不显示假课程。
                    }
                }
            } catch (t: Throwable) {
                // 兜底：渲染层出问题时保留上一次的画面，绝不崩在桌面的广播里。
            } finally {
                pending?.finish()
            }
        }
        WidgetData.ensureTicker(app, TimetableWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_TIME_TICK,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            WidgetData.ACTION_TICK -> refresh(context)
            else -> Unit
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetData.ensureTicker(context.applicationContext, TimetableWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetData.cancelTicker(context.applicationContext, TimetableWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.applicationContext
        if (WidgetData.idsOf(app, TimetableWidget::class.java).isEmpty()) {
            WidgetData.cancelTicker(app, TimetableWidget::class.java, TICK_REQUEST_CODE)
        }
    }

    /**
     * 按小组件实际被拉成多大挑布局。
     *
     * 取不到 `appWidgetOptions`（部分 ROM 会这样，也正是小米那类机器上要特别小心的地方）时，
     * 用**这张卡自己声明的那张**（2x2 那张）：桌面就是照 minWidth / minHeight 摆的，
     * 按声明的那张渲染一定放得下；硬塞 4x2 那张反而可能被裁掉半行。
     */
    private fun layoutIdFor(manager: AppWidgetManager, id: Int): Int {
        val options = try {
            manager.getAppWidgetOptions(id)
        } catch (e: Exception) {
            null
        }
        if (options == null) return R.layout.widget_timetable_small
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        if (widthDp <= 0) return R.layout.widget_timetable_small
        return when (WidgetPlan.layoutFor(widthDp, heightDp)) {
            WidgetPlan.LAYOUT_SMALL -> R.layout.widget_timetable_small
            WidgetPlan.LAYOUT_LARGE -> R.layout.widget_timetable_large
            else -> R.layout.widget_timetable
        }
    }

    companion object {

        /** 大卡那条心跳的 requestCode（窄卡用的是另一个，两条闹钟互不干扰）。 */
        private const val TICK_REQUEST_CODE = 0x5711

        /**
         * 让桌面上所有课表小组件立刻重算一次。App 内改完课表 / 切完账号 / 换完学期后调用。
         * 实现是给每个组件发一条带上全部 id 的 [AppWidgetManager.ACTION_APPWIDGET_UPDATE] 广播，
         * 广播回到各自的 onUpdate 后照常异步取数。
         */
        fun refresh(context: Context) {
            WidgetData.refreshQuietly(context)
        }

        /**
         * 界面里的落点用这个：改完课表 / 换完时间规则 / 重新拉完课表之后都要叫一次。
         *
         * 与 [refresh] 的区别只有一条 —— **绝不往外抛**。桌面上一张小组件都没有时
         * 它什么都不做，广播发不出去也不该把「课已经存好了」这件事带崩
         * （保存流程的成败由写库结果决定，与桌面有没有小组件无关）。
         */
        fun refreshQuietly(context: Context) {
            WidgetData.refreshQuietly(context)
        }
    }
}
