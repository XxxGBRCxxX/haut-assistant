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
 * 【今日课程】那张课表小组件：声明 4x2（四列宽、两行高），缩回两列宽就换成 2x2 那张布局，
 * 桌面硬给更窄的格子时还有一张 1x2 的兜底布局，所以同一个组件在 4x2 / 2x2 / 1x2 三种宽度下都用得上。
 *
 * 它显示的东西与 2x2 那张卡（[TimetableWidget]）**同一套结论**（判定全在 [WidgetPlan]，
 * 渲染全在 [WidgetRender]，不会两处说法不一致）：
 * 1. 正在上课：课程名 + 教室 + 下课时刻 + 距离下课，下面还有一行「下一节」；
 * 2. 下一节课：课程名 + 教室 + 上课时刻 + 距离上课，下面还有一行「下一节」；
 * 3. 今日课已全部上完 / 今天没有课 / 还没登录 —— 都由 [WidgetPlan.Showing.NoCourse] 与
 *    [WidgetPlan.Showing.AllDone] 的原话说清是哪一种，绝不把「拉不到」说成「今天没课」。
 *
 * 为什么单独一个组件而不是把 2x2 那张卡的最小尺寸改大：桌面上的组件在「添加」那一刻就定了最小尺寸，
 * 想同时提供 2x2 与 4x2 两种加法，只能各报一个组件（Android 的 appwidget-provider 是按组件声明的）。
 */
class CourseNowWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        val ids = appWidgetIds.copyOf()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 取数本身不许抛：真出了意外也要显示一句中文提示，而不是留一张空白卡。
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
        WidgetData.ensureTicker(app, CourseNowWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // 覆盖安装（MY_PACKAGE_REPLACED）与开机一样要重算：升级之后进程是新的，
        // 桌面上这张卡还停在旧画面。刷新时机与两张卡共用的那份说明在 TimetableWidget 的类注释里。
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
        WidgetData.ensureTicker(context.applicationContext, CourseNowWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetData.cancelTicker(context.applicationContext, CourseNowWidget::class.java, TICK_REQUEST_CODE)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.applicationContext
        if (WidgetData.idsOf(app, CourseNowWidget::class.java).isEmpty()) {
            WidgetData.cancelTicker(app, CourseNowWidget::class.java, TICK_REQUEST_CODE)
        }
    }

    /**
     * 宽到四列用 4x2 那张（多出教室、上课时刻与「下一节」），缩回两列用 2x2 那张，
     * 再窄才用 1x2 那张兜底 —— 三种宽度的信息量本来就不一样。
     *
     * 「多宽算够」这个判断本身在 [WidgetPlan.nowLayoutFor] 里（纯函数、单测钉着），
     * 这里只负责把布局标记翻成资源 id；桌面报不出尺寸（拿不到 options 或宽度为 0）时
     * 按这张卡自己声明的 4x2 渲染 —— previewLayout 用的就是它，所见即所得。
     */
    private fun layoutIdFor(manager: AppWidgetManager, id: Int): Int {
        val options = try {
            manager.getAppWidgetOptions(id)
        } catch (e: Exception) {
            null
        }
        if (options == null) return R.layout.widget_timetable
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        if (widthDp <= 0) return R.layout.widget_timetable
        return when (WidgetPlan.nowLayoutFor(widthDp, heightDp)) {
            WidgetPlan.LAYOUT_NARROW -> R.layout.widget_course_now
            WidgetPlan.LAYOUT_SMALL -> R.layout.widget_timetable_small
            WidgetPlan.LAYOUT_LARGE -> R.layout.widget_timetable_large
            else -> R.layout.widget_timetable
        }
    }

    companion object {

        /** 与大卡那条心跳分开的 requestCode（两条闹钟互不干扰）。 */
        private const val TICK_REQUEST_CODE = 0x5712

        /**
         * 让桌面上的今日课程卡立刻重算一次。App 内改完课表时走 [WidgetData.refreshQuietly]，
         * 它会把两张卡一起刷新，所以这里只是给「只想刷这一张」的场合留的入口。
         */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetData.idsOf(app, CourseNowWidget::class.java)
            if (ids.isEmpty()) return
            val intent = Intent(app, CourseNowWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            app.sendBroadcast(intent)
        }
    }
}
