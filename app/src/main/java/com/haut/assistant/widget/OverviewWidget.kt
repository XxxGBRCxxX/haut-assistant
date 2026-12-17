package com.haut.assistant.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.haut.assistant.MainActivity
import com.haut.assistant.OpenRoute
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.express.PickupStore
import com.haut.assistant.lib.LibDue
import com.haut.assistant.planner.DdlStore
import java.time.LocalDate

/** 今日概览组件：取件码、DDL、考试与还书都读取本机已有数据，不发网络请求。 */
class OverviewWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                val views = render(app)
                for (id in ids) manager.updateAppWidget(id, views)
            } catch (t: Throwable) {
                // 保留桌面旧画面，避免组件进程崩溃。
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun render(ctx: Context): RemoteViews {
        val today = LocalDate.now()
        val account = runCatching { Prefs.curAccountId(ctx) }.getOrDefault(0L)
        val pickups = PickupStore.load(ctx).count { it.pickedAt == 0L }
        val ddl = runCatching { DdlStore.list(ctx).filter { !it.done && it.dueAt != null }.sortedBy { it.dueAt } }.getOrDefault(emptyList())
        val exams = runCatching {
            Prefs.examTexts(ctx, account).lines().filter { it.isNotBlank() }
                .map { ExamCountdown.parseItem(ExamPlan.Item(it, it), today) }
        }.getOrDefault(emptyList()).let { ExamCountdown.upcoming(it, today) }
        val books = runCatching { LibDue.dueSoon(LibDue.decode(Prefs.libLoans(ctx)), today, Prefs.libRemindDays(ctx)).size }.getOrDefault(0)
        val views = RemoteViews(ctx.packageName, R.layout.widget_overview)
        views.setTextViewText(R.id.overview_title, "HAUT 今日 · " + when {
            today.monthValue == 12 -> "期末季"
            else -> "校园总览"
        })
        views.setTextViewText(R.id.overview_line1, "待取件 $pickups · 未完成 DDL ${ddl.size}")
        val nextDdl = ddl.firstOrNull()?.let { "最近：" + it.title.take(10) } ?: "没有带时间的待办"
        views.setTextViewText(R.id.overview_line2, "考试 ${exams.size} 场 · 图书到期 $books 本 · $nextDdl")
        val intent = Intent(ctx, MainActivity::class.java).apply {
            putExtra(OpenRoute.EXTRA, "today")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val click = android.app.PendingIntent.getActivity(ctx, 0, intent, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.overview_root, click)
        return views
    }

    companion object {
        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            val m = AppWidgetManager.getInstance(app)
            val ids = m.getAppWidgetIds(ComponentName(app, OverviewWidget::class.java))
            if (ids.isNotEmpty()) m.notifyAppWidgetViewDataChanged(ids, 0)
            ctx.sendBroadcast(Intent(app, OverviewWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            })
        }
    }
}
