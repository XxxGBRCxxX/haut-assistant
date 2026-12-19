package com.haut.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * 通知渠道集中注册地。渠道 id 是常量，改了会导致用户已设置的渠道偏好失效。
 */
object Notifications {

    /** 课前提醒 */
    const val CHANNEL_CLASS = "gongda_class_remind"

    /** 抢课结果 */
    const val CHANNEL_GRAB = "gongda_grab"

    /** 后台任务常驻（自动抢课 / 课表刷新） */
    const val CHANNEL_TASK = "gongda_task"

    /** 考试安排（教务那边多出新考试时） */
    const val CHANNEL_EXAM = "gongda_exam"

    /** 消息中心：校园跑、下载、电费、设备空闲、学习通通知统一走这条渠道。 */
    const val CHANNEL_MSG = "gongda_msg"

    /** 座位预约（图书馆约上了座位、快到点之前提醒） */
    const val CHANNEL_SEAT = "gongda_seat"

    /** 自动预约（预约助手替你约座位 / 续约 / 到点没来就取消） */
    const val CHANNEL_BOOK = "gongda_book"

    /** 考证日历：报名/准考证/考试/成绩节点的本机提醒（2026-12-19） */
    const val CHANNEL_EXAM_CALENDAR = "gongda_exam_calendar"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CLASS,
                "课前提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "按自定义课表时间提前提醒下一节课" }
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_GRAB,
                "抢课结果",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "抢课成功或失败时通知" }
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TASK,
                "后台任务",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "自动抢课、课表刷新等后台任务的常驻提示" }
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MSG,
                "消息中心",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "校园跑完成、下载完成、电费不足、设备空闲、学习通作业与考试" }
        )
        // 单独一条渠道（而不是并进「抢课结果」）：考试安排的用户期望与抢课完全不同 ——
        // 有人想把抢课通知静音、但考试安排必须响，渠道分开才由得他挑。
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_EXAM,
                "考试与成绩",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "教务那边多出新的考试安排、或者出了新成绩时通知" }
        )
        // 与课前提醒分开一条渠道：图书馆的座位预约是另一件事，用户可以单独把
        // 课前提醒静音、只留座位预约（反过来也一样）。渠道 id 固定成 gongda_seat。
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SEAT,
                "座位预约提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "快到预约的座位时提前提醒去签到" }
        )
        // 「自动预约」单独一条渠道：那是**本机替用户去提交预约**这件事的通知（约上了、续了、
        // 到点没来替他取消了、以及没约上的原因），与「快到点了提醒你去签到」是两件事 ——
        // 有人愿意让 App 替他约、却不想被预约提醒打扰，反过来也一样。
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BOOK,
                "自动预约",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "预约助手替你约座位、续约、到点没来就取消的结果" }
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_EXAM_CALENDAR,
                "考证与考试提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "普通话、计算机等级、教资、考研、会计、竞赛等报名/准考证/考试/成绩节点的本机提醒" }
        )
    }
}
