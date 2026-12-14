package com.haut.assistant.floatball

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.haut.assistant.Notifications
import com.haut.assistant.ai.AgentSpec
import com.haut.assistant.ai.AiChat
import com.haut.assistant.ai.AiLogin
import com.haut.assistant.ai.AppCapabilities
import com.haut.assistant.ai.Voice
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import kotlin.concurrent.thread

/**
 * **全局悬浮球**（2026-11-30 用户要求）。
 *
 * ## 它只碰软件层面
 * 点开是一个小问答框，问的是「这个 App 怎么用 / 数据在哪」这类问题；
 * 提示词来自 [AppCapabilities.floatingPrompt]，里面明确禁止操作手机、读写系统文件。
 * 要操作手机请去功能页的 Pro 模式。
 *
 * ## 三条实现约束
 * 1. **默认关**：覆盖层属于敏感权限，必须用户自己在设置里打开，并且系统还会再确认一次；
 * 2. **可拖动**：拖动时逐帧 move，松手后记住位置（存在偏好里，下次进来还在原处）；
 * 3. **必须前台服务**：Android 8 起后台服务会被杀，所以带一条低优先级常驻通知。
 */
class FloatingBallService : Service() {

    private lateinit var wm: WindowManager
    private var ball: View? = null
    private var panel: View? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFY_ID, notification())
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (!canOverlay()) {
            // 没权限就别硬画：直接停，让设置页去申请
            stopSelf()
            return
        }
        showBall()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching {
            ball?.let { wm.removeView(it) }
            panel?.let { wm.removeView(it) }
        }
        ball = null
        panel = null
        super.onDestroy()
    }

    private fun canOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(this) else true

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    // 框架类（TextView / LinearLayout）override 不了 performClick；ACTION_UP 里已经显式调了 performClick，
    // 所以这一条按 lint 的建议就地豁免（2026-12-14）
    @SuppressLint("ClickableViewAccessibility")
    private fun showBall() {
        // 与软件内那颗 Compose 球对齐：52dp、圆、主色底（2026-12-01 统一外观）
        val size = (52 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply {
            text = "AI"
            // **读屏用户只能靠这条描述知道这是什么、点一下会怎样**（2026-12-14）
            contentDescription = "工大 AI 悬浮球，点一下打开对话，按住可以拖动"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF2563EB.toInt())
                setStroke((2 * resources.displayMetrics.density).toInt(), 0x66FFFFFF)
            }
        }
        val lp = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Prefs.ballX(this@FloatingBallService)
            y = Prefs.ballY(this@FloatingBallService)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        // 真的点击动作：onTouch 只负责「拖动 / 不算点」，点由 performClick 走这一条，
        // 这样 TalkBack 的「双击激活」也能进来（lint ClickableViewAccessibility）
        tv.setOnClickListener { togglePanel() }
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true
                    lp.x = startX + dx.toInt()
                    lp.y = startY + dy.toInt()
                    runCatching { wm.updateViewLayout(tv, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // 松手吸附到最近的一边（2026-12-01，与软件内那颗球一致）
                    val screenW = resources.displayMetrics.widthPixels
                    val margin = (8 * resources.displayMetrics.density).toInt()
                    lp.x = if (lp.x + size / 2 < screenW / 2) margin else screenW - size - margin
                    runCatching { wm.updateViewLayout(tv, lp) }
                    Prefs.setBallPos(this@FloatingBallService, lp.x, lp.y)
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(tv, lp) }
        ball = tv
        params = lp
    }

    /** 点一下弹出问答框；再点一下收起。 */
    private fun togglePanel() {
        panel?.let {
            runCatching { wm.removeView(it) }
            panel = null
            return
        }
        val dp = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = "问这个软件怎么用（悬浮球只答软件层面）"
            inputType = InputType.TYPE_CLASS_TEXT
            setTextSize(14f)
        }
        val answer = TextView(this).apply {
            setTextSize(13f)
            setPadding(0, (8 * dp).toInt(), 0, 0)
            text = "登录后可以问：成绩在哪看、课表怎么导出、为什么查不到作业。"
        }
        val send = Button(this).apply {
            text = "问"
            setOnClickListener {
                val q = input.text?.toString()?.trim().orEmpty()
                if (q.isEmpty()) return@setOnClickListener
                answer.text = "正在问…"
                askFloating(q) { text ->
                    runCatching {
                        answer.post {
                            answer.text = text
                            if (Prefs.speakFloating(this@FloatingBallService)) {
                                Voice.speak(this@FloatingBallService, text)
                            }
                        }
                    }
                }
            }
        }
        val close = Button(this).apply {
            text = "收起"
            setOnClickListener { togglePanel() }
        }
        // 语音：与软件内那颗球同一个入口（Voice.recognizeIntent），结果由宿主的 Activity 收回
        val speakBtn = Button(this).apply {
            text = "说"
            setOnClickListener {
                runCatching {
                    val i = Voice.recognizeIntent("松开手就开始识别")
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                }
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(send, LinearLayout.LayoutParams((48 * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(speakBtn, LinearLayout.LayoutParams((48 * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(close, LinearLayout.LayoutParams((56 * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = (16 * dp).toInt().toFloat()
                setColor(0xF2202530.toInt())
                setStroke((1 * dp).toInt(), 0x33FFFFFF)
            }
            setPadding((12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(row)
            addView(answer)
        }
        val lp = WindowManager.LayoutParams(
            (280 * dp).toInt(), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 与软件内那颗球一致：球在左半边气泡放左边、球在右半边放右边（2026-12-01）
            val screenW = resources.displayMetrics.widthPixels
            val panelW = (280 * dp).toInt()
            val ballX = Prefs.ballX(this@FloatingBallService)
            val ballY = Prefs.ballY(this@FloatingBallService)
            x = if (ballX < screenW / 2) (8 * dp).toInt()
                else (screenW - panelW - (8 * dp).toInt())
            y = (ballY - (24 * dp).toInt()).coerceIn((8 * dp).toInt(),
                (resources.displayMetrics.heightPixels - (320 * dp).toInt()).coerceAtLeast((8 * dp).toInt()))
        }
        runCatching { wm.addView(box, lp) }
        panel = box
    }

    /**
     * 悬浮球发一轮问答：**软件层面提示词 + 不带任何工具**。
     *
     * 登录凭据与功能页共用（都从 SecureStore 取密码现登一次），拿到的凭据只活在这次调用里。
     */
    private fun askFloating(query: String, done: (String) -> Unit) {
        thread {
            val no = Prefs.studentNo(this) ?: ""
            val pwd = if (no.isNotBlank()) SecureStore.passwordOf(this, no) else ""
            if (no.isBlank() || pwd.isBlank()) {
                done("还没登录：先到 App 里登录一次教务，悬浮球才能用同一套凭据。")
                return@thread
            }
            val login = AiLogin.login(no, pwd)
            if (!login.ok) {
                done("登录没通过：" + login.why)
                return@thread
            }
            val prompt = AppCapabilities.floatingPrompt(Prefs.speakFloating(this))
            val code = login.appCode.ifBlank { Prefs.aiAppCode(this) }
            val r = AiChat.send(login.token, login.cookieHeader, prompt + "\n\n[用户问题]\n" + query, appCode = code)
            done(if (r.ok) r.answer else r.why)
        }
    }

    private fun notification(): Notification {
        Notifications.ensureChannels(this)
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, Notifications.CHANNEL_TASK)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("悬浮球开着")
            .setContentText("点小球问这个软件怎么用；在设置里可以关掉")
            .setSmallIcon(com.haut.assistant.R.drawable.ic_notify_h)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.haut.assistant.floatball.STOP"
        private const val NOTIFY_ID = 7601

        /** 现在有没有悬浮窗权限。 */
        fun canOverlay(ctx: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

        /** 申请悬浮窗权限的 Intent。 */
        fun permissionIntent(ctx: Context): Intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:" + ctx.packageName)
        )

        fun start(ctx: Context) {
            val i = Intent(ctx, FloatingBallService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FloatingBallService::class.java))
        }
    }
}
