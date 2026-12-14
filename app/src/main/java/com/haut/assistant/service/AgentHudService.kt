package com.haut.assistant.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.haut.assistant.Notifications
import com.haut.assistant.core.AppVisible
import com.haut.assistant.ai.AgentHud
import com.haut.assistant.ai.AgentHudText
import com.haut.assistant.data.prefs.Prefs

/**
 * **AI 步骤浮窗**（2026-12-01 用户要求：显示 AI 当前的步骤 / 操作 / 进度 / 思考）。
 *
 * ## 为什么要系统级窗口
 * 用户举的例子是「打开微信扫一扫」—— 那时候**我们的界面在后台、微信在前台**，
 * 软件内的卡片一个像素都看不见。所以这一层必须画在系统窗口上（SYSTEM_ALERT_WINDOW）。
 *
 * ## 摆在哪、显示什么
 * 顶部一张半透明卡片，四块内容（全部来自 [AgentHudText]，这里只管摆）：
 * ```
 *  ┌──────────────────────────────────────────┐
 *  │ AI 操作中 · 第 3/12 步              [×]  │  ← 标题 + 收起
 *  │ ▓▓▓▓▓▓░░░░░░░░░░░                       │  ← 进度条
 *  │ 正在点「扫一扫」                          │  ← 当前动作
 *  │ 思考：先看屏幕上有没有＋号，没有就按返回    │  ← 模型的计划（没有就不显示这一行）
 *  │ · 已打开「微信」（com.tencent.mm）        │  ← 最近几步（最多 3 行）
 *  └──────────────────────────────────────────┘
 * ```
 *
 * ## 三条实现约束
 * 1. **没有悬浮窗权限就自己停**（不硬画、不刷屏），状态仍在 [AgentHud] 里，页面轨迹照常；
 * 2. **不挡操作**：`FLAG_NOT_FOCUSABLE` —— 除「×」那颗按钮外不截触摸；
 * 3. **必须前台服务**：Android 8 起后台服务会被杀，配一条低优先级常驻通知。
 *    收工（DONE/FAILED）之后 [AUTO_HIDE_MS] 自己收起来，不留垃圾窗口。
 */
class AgentHudService : Service() {

    private lateinit var wm: WindowManager
    private var card: View? = null
    private var titleView: TextView? = null
    private var actionView: TextView? = null
    private var thoughtView: TextView? = null
    private var noteView: TextView? = null
    private var tailView: TextView? = null
    private var bar: ProgressBar? = null
    private val main = Handler(Looper.getMainLooper())
    private var hideTask: Runnable? = null

    private val watcher: (AgentHudText.State) -> Unit = { s ->
        main.post {
            last = s
            render(s)
        }
    }

    /** 最近一次状态（判断「是不是在等用户选」）。 */
    private var last: AgentHudText.State = AgentHudText.State()

    /** 前后台一变就重画（2026-12-02）：不再等 500ms 轮询那一拍。 */
    private val visibilityListener: () -> Unit = { main.post { syncVisibility() } }

    /**
     * 每 500ms 对一次「应用是不是在前台」（2026-12-01 用户要求）。
     *
     * 为什么轮询：Activity 的前后台切换不会通知这个服务；而每 500ms 读一个 volatile 布尔
     * 比注册一整套监听又退订要稳得多 —— 页面被系统杀掉时监听会漏，轮询不会。
     */
    private val ticker = object : Runnable {
        override fun run() {
            syncVisibility()
            // 顺带把「用时」刷进状态（只在 RUNNING/WAITING 时有效，见 AgentHud.tick）
            AgentHud.tick()
            main.postDelayed(this, 500L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFY_ID, notification())
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        com.haut.assistant.core.AppVisible.addListener(visibilityListener)
        if (!canOverlay(this)) {
            // **没悬浮窗权限也留在这**（2026-12-02）：不画窗口，但把进度写进前台通知，
            // 用户切到别的应用/分屏时下拉通知栏仍能看到它走到哪一步。
            // 以前这里直接 stopSelf()，结果后台/分屏时「什么提示都没有」。
            AgentHud.observe(watcher)
            return
        }
        showCard()
        AgentHud.observe(watcher)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        main.removeCallbacks(ticker)
        main.post(ticker)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { com.haut.assistant.core.AppVisible.removeListener(visibilityListener) }
        hideTask?.let { main.removeCallbacks(it) }
        main.removeCallbacks(ticker)
        AgentHud.unobserve(watcher)
        runCatching { card?.let { wm.removeView(it) } }
        card = null
        super.onDestroy()
    }

    // ────────────────────────── 窗口 ──────────────────────────

    // 框架类（TextView / LinearLayout）override 不了 performClick；ACTION_UP 里已经显式调了 performClick，
    // 所以这一条按 lint 的建议就地豁免（2026-12-14）
    @SuppressLint("ClickableViewAccessibility")
    private fun showCard() {
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()

        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(0, 0, px(6f), 0)
        }
        val close = TextView(this).apply {
            text = "×"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 16f
            setPadding(px(8f), 0, px(8f), 0)
            setOnClickListener {
                // 用户点「×」= 取消这次任务（不是只收起窗口）：置标记，让工具循环下一步就停
                AgentHud.cancel(this@AgentHudService)
            }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = false
        }
        actionView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, px(4f), 0, 0)
        }
        thoughtView = TextView(this).apply {
            setTextColor(0xB3FFFFFF.toInt())
            textSize = 12f
            setPadding(0, px(2f), 0, 0)
        }
        tailView = TextView(this).apply {
            setTextColor(0x99FFFFFF.toInt())
            textSize = 11f
            setPadding(0, px(2f), 0, 0)
        }
        noteView = TextView(this).apply {
            setTextColor(0xFF8BC34A.toInt())
            textSize = 12f
            setPadding(0, px(2f), 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = px(16f).toFloat()
                setColor(0xF2202530.toInt())
                setStroke(px(1f), 0x33FFFFFF)
            }
            setPadding(px(12f), px(10f), px(12f), px(12f))
            addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(4f)))
            addView(actionView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(thoughtView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(tailView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(noteView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val width = (minOf(resources.displayMetrics.widthPixels - px(24f), px(340f)).coerceAtLeast(px(200f)))
        val lp = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            // 不抢焦点、也不吃触摸（那颗「×」自己可点）
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Prefs.hudX(this@AgentHudService)
            y = Prefs.hudY(this@AgentHudService)
        }
        // 拖标题栏挪位置（F3）：只挂 head，不动那颗「×」，也不吃正文的点击
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        head.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = lp.x
                    sy = lp.y
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    // 边界夹取（2026-12-02）：横屏/换分辨率后别把浮窗拖出屏幕
                    val dm = resources.displayMetrics
                    val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - lp.height).coerceAtLeast(0)
                    lp.x = (sx + (e.rawX - dx).toInt()).coerceIn(0, maxX)
                    lp.y = (sy + (e.rawY - dy).toInt()).coerceIn(0, maxY)
                    runCatching { wm.updateViewLayout(v.parent as android.view.View, lp) }
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    Prefs.setHudX(this@AgentHudService, lp.x)
                    Prefs.setHudY(this@AgentHudService, lp.y)
                    // 标题栏本身没有点击动作，但按无障碍惯例要给出 click 语义，
                    // 读屏用户才能用「双击」把它当成一个可聚焦、可操作的对象（lint ClickableViewAccessibility）
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(box, lp) }
        card = box
        render(AgentHud.state())
    }

    private fun render(s: AgentHudText.State) {
        // 通知里也写当前进度（2026-12-02）：没有悬浮窗权限时，用户下拉通知栏就能看到
        // 「AI 正在思考 / 正在调用工具」，而不是一条永远不变的「正在操作手机」。
        updateNotification(s)
        if (card == null) return
        titleView?.text = AgentHudText.title(s)
        bar?.progress = (AgentHudText.progress(s) * 100).toInt()
        actionView?.text = AgentHudText.action(s)
        val thought = AgentHudText.thought(s)
        thoughtView?.apply {
            visibility = if (thought.isEmpty()) View.GONE else View.VISIBLE
            text = if (thought.isEmpty()) "" else "思考：" + thought
        }
        val tail = AgentHudText.tail(s)
        tailView?.apply {
            visibility = if (tail.isEmpty()) View.GONE else View.VISIBLE
            text = if (tail.isEmpty()) "" else tail.joinToString("\n") { "· " + it }
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        val note = AgentHudText.note(s)
        noteView?.apply {
            visibility = if (note.isEmpty()) View.GONE else View.VISIBLE
            text = note
            setTextColor(if (s.phase == AgentHudText.Phase.FAILED) 0xFFEF5350.toInt() else 0xFF8BC34A.toInt())
        }
        syncVisibility()
        // 收工之后自己收（成功 6 秒、失败 12 秒，够看清最后一句）
        hideTask?.let { main.removeCallbacks(it) }
        main.removeCallbacks(ticker)
        if (s.phase == AgentHudText.Phase.DONE || s.phase == AgentHudText.Phase.FAILED) {
            val delay = if (s.phase == AgentHudText.Phase.DONE) 6000L else 12000L
            val t = Runnable { stopSelf() }
            hideTask = t
            main.postDelayed(t, delay)
        }
    }

    /**
     * 只在本应用**不在前台**时显示浮窗（用户原话：「仅当软件不在前台时显示步骤弹窗」）。
     *
     * 理由不只是挡视线：这块卡是会截触摸的，盖在 AI 页顶部时把标题栏、菜单、右上角都挡住了。
     * 用户在本软件里看的时候，页内那条轨迹已经够用。
     */
    private fun syncVisibility() {
        val v = card ?: return
        // 2026-12-02：分屏/小窗里也要显示 —— 那时两个 App 都算「前台」，
        // 只看 inForeground 会把浮窗藏起来，可用户明明在看别的应用。
        val watchingUs = AppVisible.inForeground && !AppVisible.multiWindow
        // **在等用户选/确认时不浮到别的应用上**（2026-12-02 用户反馈）：
        // 选项与确认按钮都在应用内，浮窗上只有一句话，用户点不到。
        val waitingUser = last.needsUser
        val want = if (watchingUs || waitingUser) View.GONE else View.VISIBLE
        if (v.visibility != want) v.visibility = want
        if (waitingUser && !watchingUs) {
            // 后台时改走通知，告诉用户回应用里点
            updateNotification(last.copy(action = "AI 在等你选：回应用里点一下"))
        }
    }

    /** 把当前阶段写进那条常驻通知（失败不影响浮窗）。 */
    private fun updateNotification(s: AgentHudText.State) {
        runCatching {
            val nm = getSystemService(NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            val title = AgentHudText.title(s)
            val body = AgentHudText.action(s)
            nm.notify(NOTIFY_ID, notification(title, body))
        }
    }

    private fun notification(
        title: String = "AI 正在操作手机",
        body: String = "顶部浮窗显示它走到哪一步；点浮窗上的 × 可以收起"
    ): Notification {
        Notifications.ensureChannels(this)
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, Notifications.CHANNEL_TASK)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        // 点通知直接回到 AI 页（2026-12-02）：在等用户选的时候，通知是唯一的入口
        runCatching {
            val it = Intent(this, Class.forName("com.haut.assistant.MainActivity"))
                .putExtra(com.haut.assistant.OpenRoute.EXTRA, "ai")
                .putExtra(com.haut.assistant.OpenRoute.EXTRA_CONV, last.conv)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = android.app.PendingIntent.getActivity(
                this, 1001, it,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                        android.app.PendingIntent.FLAG_IMMUTABLE else 0)
            )
            b.setContentIntent(pi)
        }
        return b.setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(com.haut.assistant.R.drawable.ic_notify_h)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.haut.assistant.service.HUD_STOP"
        private const val NOTIFY_ID = 7602

        /** 现在有没有悬浮窗权限。 */
        fun canOverlay(ctx: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

        /** 申请悬浮窗权限的 Intent。 */
        fun permissionIntent(ctx: Context): Intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:" + ctx.packageName)
        )

        private fun overlayType(): Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        fun start(ctx: Context) {
            if (!canOverlay(ctx)) return
            val i = Intent(ctx, AgentHudService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, AgentHudService::class.java)) }
        }
    }
}
