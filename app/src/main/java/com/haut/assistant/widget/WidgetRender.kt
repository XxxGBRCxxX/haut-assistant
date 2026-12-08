package com.haut.assistant.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.RemoteViews
import com.haut.assistant.R

/**
 * 把 [WidgetPlan] 的结论套进 RemoteViews 的渲染层。
 *
 * 单独一个文件的理由：让 [TimetableWidget] 只剩「取数据 + 发更新」两件事，短一点好读。
 *
 * 两条硬约束：
 * 1. 只用系统内置 View 类（LinearLayout / TextView / ImageView / FrameLayout / Button），
 *    几个布局里没有自定义 View。
 * 2. 颜色只能在 [com.haut.assistant.widget.WidgetRender.render] 里按 uiMode 现算：
 *    小组件跑在桌面进程里，不在 App 的主题环境里，用 ?attr 一律取不到值。
 */
object WidgetRender {

    /** 深色模式判断：系统开了深色就用深色配色。 */
    fun isNight(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    /** 正在上课。 */
    const val LABEL_IN_CLASS: String = "正在上课"

    /** 下一节课。 */
    const val LABEL_NEXT_CLASS: String = "下一节课"

    /** 一列宽的窄卡放不下四个字，缩成两三个字。 */
    const val LABEL_IN_CLASS_SHORT: String = "上课中"

    /** 窄卡上的「下一节课」。 */
    const val LABEL_NEXT_CLASS_SHORT: String = "下一节"

    /** 今日汇总那一行。 */
    const val LABEL_TODAY: String = "今日"

    /** 没有内容可显示时的抬头。 */
    const val LABEL_TIMETABLE: String = "课表"

    /** 下课时刻的前缀。 */
    const val PREFIX_END: String = "下课 "

    /** 上课时刻的前缀。 */
    const val PREFIX_START: String = "上课 "

    /**
     * 生成一张 RemoteViews。
     *
     * @param layoutId 由 [WidgetPlan.layoutFor] 选中的布局。
     * @param click 点整块小组件要跳的地方（跳 App 的课表 Tab），为 null 时不挂点击。
     */
    fun render(
        context: Context,
        layoutId: Int,
        showing: WidgetPlan.Showing,
        click: PendingIntent?
    ): RemoteViews {
        val night = isNight(context)
        val rv = RemoteViews(context.packageName, layoutId)

        val accent = context.getColor(if (night) R.color.widget_accent_dark else R.color.widget_accent_light)
        val primary = context.getColor(if (night) R.color.widget_text_primary_dark else R.color.widget_text_primary_light)
        val secondary = context.getColor(if (night) R.color.widget_text_secondary_dark else R.color.widget_text_secondary_light)

        var label = LABEL_TIMETABLE
        var title = ""
        var room = ""
        var time = ""
        var remain = ""
        var nextLine = ""
        when (showing) {
            is WidgetPlan.Showing.InClass -> {
                label = LABEL_IN_CLASS
                title = showing.name
                room = showing.room
                time = PREFIX_END + showing.endText
                remain = showing.remainText
                nextLine = showing.nextText
            }

            is WidgetPlan.Showing.BeforeClass -> {
                label = LABEL_NEXT_CLASS
                title = showing.name
                room = showing.room
                time = PREFIX_START + showing.startText
                remain = showing.remainText
                nextLine = showing.nextText
            }

            is WidgetPlan.Showing.AllDone -> {
                label = LABEL_TODAY
                title = showing.title
                room = ""
                time = ""
                remain = ""
                // 2026-11-30：上完课也要告诉用户「下次什么时候」——
                // 小组件最大的用处就是这一眼，别让人再进 App 查。
                nextLine = showing.nextText
            }

            is WidgetPlan.Showing.NoCourse -> {
                label = LABEL_TIMETABLE
                title = showing.reason
                room = ""
                time = ""
                remain = ""
                // 今天没课时同样给出下次课（一周内没有就空串，那一行自动隐藏）
                nextLine = showing.nextText
            }
        }

        val narrow = layoutId == R.layout.widget_course_now
        val compact = layoutId == R.layout.widget_timetable_small || narrow
        val large = layoutId == R.layout.widget_timetable_large

        // 一列宽只有 70dp 上下，四个字的抬头会被截掉尾巴，窄卡改用两三个字的说法。
        // 这一步必须在 setTextViewText **之前**做，否则短句永远到不了桌面（只改了本地变量）。
        if (narrow) {
            if (label == LABEL_IN_CLASS) label = LABEL_IN_CLASS_SHORT
            if (label == LABEL_NEXT_CLASS) label = LABEL_NEXT_CLASS_SHORT
        }

        rv.setTextViewText(R.id.widget_status, label)
        rv.setTextViewText(R.id.widget_title, title)
        rv.setTextViewText(R.id.widget_room, room)
        rv.setTextViewText(R.id.widget_time, time)
        rv.setTextViewText(R.id.widget_remain, remain)
        rv.setTextViewText(R.id.widget_next, nextLine)

        rv.setInt(R.id.widget_status, "setTextColor", accent)
        rv.setInt(R.id.widget_title, "setTextColor", primary)
        rv.setInt(R.id.widget_room, "setTextColor", secondary)
        rv.setInt(R.id.widget_time, "setTextColor", secondary)
        rv.setInt(R.id.widget_remain, "setTextColor", accent)
        rv.setInt(R.id.widget_next, "setTextColor", secondary)
        rv.setInt(R.id.widget_footer, "setTextColor", secondary)

        // 教室、上课时刻与下一节：一列宽 / 2x2 那两张摆不下，塞进去只会被截成半句话，
        // 所以那两张里恒不显示（widget_next 在 4x2 与 4x4 两张里才可能出现）。
        rv.setViewVisibility(R.id.widget_room, if (!compact && room.isNotBlank()) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.widget_time, if (!compact && time.isNotBlank()) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.widget_remain, if (remain.isNotBlank()) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.widget_next, if (!compact && nextLine.isNotBlank()) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.widget_footer, if (large) View.VISIBLE else View.GONE)

        val bg = if (night) R.drawable.widget_bg_dark else R.drawable.widget_bg_light
        rv.setInt(R.id.widget_root, "setBackgroundResource", bg)

        if (click != null) rv.setOnClickPendingIntent(R.id.widget_root, click)
        return rv
    }
}
