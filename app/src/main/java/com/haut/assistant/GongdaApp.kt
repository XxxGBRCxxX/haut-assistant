package com.haut.assistant

import android.app.Application
import com.haut.assistant.assistant.BookAlarm
import com.haut.assistant.exam.ExamCheck

/**
 * 应用入口。全局做四件事：初始化偏好存储、通知渠道，把「每天检查一次考试安排」排上，
 * 以及把「自动预约」（预约助手）那几类闹钟重排一遍。
 * 真正的教务会话状态由 data/session 里的 SessionStore 按账号分份维护。
 */
class GongdaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // 崩溃记录第一件事就装（2026-12-01）：越早装，越不会漏掉初始化阶段的崩溃。
        com.haut.assistant.core.CrashLog.install(this)
        // 「应用在前台还是后台」：步骤浮窗只在后台显示（2026-12-01 用户要求）。
        // 这个回调越早装越好 —— 冷启动时第一个 Activity 的 onStart 就在 onCreate 之后立刻来。
        com.haut.assistant.core.AppVisible.install(this)
        Notifications.ensureChannels(this)
        // 每次启动都排一次：WorkManager 那边是「同名任务只留一个」，
        // 所以这里重复调用不会越排越多。用户升级、换机、清了数据之后，
        // 靠的就是这一次启动把任务重新挂上。
        ExamCheck.schedule(this)
        // 成绩同理：每天看一次，有新成绩或分数变了才通知（见 data/repo/GradeCheck）。
        com.haut.assistant.data.repo.GradeCheck.schedule(this)
        // 定时任务同理：AlarmManager 里的闹钟被强停/清理/升级之后会没，每次启动重排一遍（2026-12-01）
        runCatching { com.haut.assistant.schedule.TaskAlarm.scheduleAll(this) }
        // 自动预约的闹钟同理要每次启动重排一次：`AlarmManager` 里的闹钟
        // **被「强行停止」、被系统清理、或应用更新之后都会没**，而设置页里那几条任务还开着。
        // [BookAlarm.syncNow] 是「发起一次重排」——它内部在 IO 线程上读偏好、拉一次平台数据，
        // **不在主线程上等它做完**（启动路径上绝不能阻塞），所以这里不担心拖慢冷启动。
        BookAlarm.syncNow(this)
        // 场地预约的闹钟（2026-12-08）：同上，强停/清理/升级之后 AlarmManager 里的闹钟会没，
        // 而计划表还在。这里同步重排一次（就几条，开销可忽略），排不上的留给界面再排。
        runCatching { com.haut.assistant.reserve.VenueStore.reschedule(this) }
        // 考证日历的本机提醒（2026-12-19）：同上，每次启动按开启的事件重排一遍
        runCatching { com.haut.assistant.exam.ExamReminder.sync(this) }
    }
}
