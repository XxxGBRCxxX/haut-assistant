package com.haut.assistant.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.ui.timetable.WeekLayout

/**
 * 「上课倒计时」的前台服务（2026-11-08 用户要求「一些功能支持在通知栏显示进度，如上课倒计时」）。
 *
 * ## 为什么必须是前台服务
 * 通知栏里要**一直**有一个会更新的条目，而普通 Service 在 Android 8 起活不过几分钟就被冻。
 * 前台服务 + 常驻通知是唯一被系统允许的形态；代价是必须显示一条不可划掉的通知（这正是用户要的）。
 *
 * ## 多久更新一次
 * 30 秒。倒计时显示到「分钟」，30 秒的刷新足够让 12 分钟变 11 分钟时几乎立刻反映，
 * 又不会让系统背着我们频繁唤醒（Android 12 起对后台唤醒很敏感）。
 *
 * ## 数据从哪来
 * **每次刷新都从本机库读一次**（\`vm\` 那边只负责写）。理由：用户可能在看课表时刚改了课，
 * 缓存一份在服务里就会显示旧数据；一天读几十次本地 SQLite 的代价可以忽略。
 *
 * ## 什么时候自己停
 * 用户关掉开关（\`Prefs.classCountdownOn = false\`）、或者今天没课且已经过了最后一节 ——
 * 后者不停，只把文案改成「今天的课上完了」：第二天早上它会自己变成「还有 N 分钟上课」。
 */
class ClassCountdownService : Service() {

    companion object {
        /** 通知栏常驻条目的 id。**固定值**：同一个 id 才会「更新」而不是「再发一条」。 */
        const val NOTIFY_ID = 2001

        /** 渠道 id（Android 8 起必须有）。 */
        const val CHANNEL_ID = Notifications.CHANNEL_TASK

        /** 刷新间隔。 */
        const val TICK_MS = 30_000L

        /** 打开倒计时（幂等：已经在跑就只更新一次）。 */
        fun start(ctx: Context) {
            runCatching {
                val i = Intent(ctx, ClassCountdownService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            }
        }

        /** 关掉倒计时。 */
        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, ClassCountdownService::class.java)) }
        }

        /** 建渠道（幂等；\`IMPORTANCE_LOW\` = 不响不要震动，只静静挂着）。 */
        fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "上课倒计时",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "常驻显示下一节课还有多久、现在在上什么课"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }
    }

    /** 每 30 秒跑一次的线程（用 \`postDelayed\` 而不是 \`Handler(scheduleAtFixedRate)\`，避免堆积）。 */
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /** 读库是 suspend（Room/timetable.courses 是挂起函数），所以要在协程里跑。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        // Android 14 起 \`startForeground\` 必须在 5 秒内调用，否则直接抛
        startForeground(NOTIFY_ID, build(ClassCountdown.Result(ClassCountdown.State.EMPTY), "启动中…"))
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 开关被关掉就自己退（防止「用户关了开关但服务还活着」）
        if (!Prefs.classCountdownOn(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        refresh()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ────────────────────────── 干活 ──────────────────────────

    /** 重新算一次并更新通知。 */
    /** 重新算一次并更新通知。 */
    private fun refresh() {
        if (!Prefs.classCountdownOn(this)) {
            stopSelf()
            return
        }
        // 读课表是挂起函数（Room 查询），整段放 IO 协程；算完回主线程发通知
        scope.launch {
            val r = runCatching { compute() }.getOrElse {
                ClassCountdown.Result(ClassCountdown.State.UNKNOWN)
            }
            handler.post {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return@post
                runCatching { nm.notify(NOTIFY_ID, build(r, "")) }
            }
        }
    }

    /**
     * 从本机库算「今天下一节」。
     *
     * 读库是同步的 SQLite 调用 —— 在服务里做可以接受（一次几十毫秒），但**放在主线程**会卡通知更新，
     * 所以这里用一个独立线程跑，算完再回主线程 notify。
     */
    private suspend fun compute(): ClassCountdown.Result {
        val app = applicationContext
        val accountId = Prefs.curAccountId(app)
        // 读法与 ClassReminder 完全一致（同一份 AppRepository + 同一个 loadTimeRule），
        // 这样「课前提醒」与「倒计时」不会因为算法不同而互相矛盾
        val courses = if (accountId > 0) AppRepository.get(app).timetable.courses(accountId) else emptyList()
        val rule = Prefs.loadTimeRule(app)
        val semester = Prefs.semester(app, accountId)
        val firstMonday = Prefs.firstMonday(app).ifBlank { semester.startDate }
        val week = TimeEngine.weekOf(firstMonday, TimeEngine.today())

        // 用课表页同一套格子：WeekLayout.cells 会把「这一周有课」的课摊成格子
        val cells: List<WeekLayout.Cell> = WeekLayout.cells(courses, week, rule)
        val todayColumn = com.haut.assistant.ui.timetable.todayColumn()
        if (todayColumn !in 1..7) return ClassCountdown.Result(ClassCountdown.State.EMPTY)
        val items = ClassCountdown.itemsOf(cells, todayColumn)
        val now = java.util.Calendar.getInstance()
        val nowMinutes = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        return ClassCountdown.of(items, nowMinutes)
    }

    /** 拼通知（常驻、不响、点了打开应用）。 */
    private fun build(r: ClassCountdown.Result, override: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(if (override.isNotBlank()) override else r.title)
            .setContentText(r.text)
            .setOngoing(true)                 // 不可划掉：这是常驻倒计时
            .setOnlyAlertOnce(true)           // 更新时不响
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }
}
