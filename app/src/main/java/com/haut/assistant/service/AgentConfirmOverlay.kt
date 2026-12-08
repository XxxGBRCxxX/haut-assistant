package com.haut.assistant.service

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred

/**
 * **在当前页面上弹「允许 / 拒绝」**（2026-12-01 用户要求）。
 *
 * 场景：AI 正在操作**别的应用**（微信、设置…）。这时候如果只在本应用里弹确认框，
 * 用户根本看不到被操作的那个页面，也不知道自己在批准什么。
 * 所以这里画一层**系统悬浮窗**（`TYPE_APPLICATION_OVERLAY`），压在**当前那个应用**上面：
 * 上面写着「AI 想点『发送』」这种具体动作，下面两颗按钮。
 *
 * ## 三条约束
 * 1. 需要「显示在其他应用上层」权限（`Settings.canDrawOverlays`）。**没有就返回 null**，
 *    调用方退回本应用内的对话框 —— 绝不假装问过了；
 * 2. 只有一次能有一个（同时来两个请求会互相盖住）；
 * 3. **不抢焦点**（`FLAG_NOT_FOCUSABLE`）：用户还能看见底下的页面，输入法也不会被顶掉。
 *
 * 用法（挂起等到用户点）：
 * ```kotlin
 * val ok = AgentConfirmOverlay.ask(ctx, "允许 AI 点一下「发送」吗？", "微信 · 当前页面") ?: fallback()
 * ```
 */
object AgentConfirmOverlay {

    private var wm: WindowManager? = null
    private var view: View? = null
    private var waiting: CompletableDeferred<Boolean>? = null

    /** 现在能不能画系统悬浮窗。 */
    fun available(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

    /** 申请悬浮窗权限的入口（与悬浮球同一个页面）。 */
    fun permissionIntent(ctx: Context) = com.haut.assistant.floatball.FloatingBallService.permissionIntent(ctx)

    /**
     * 弹一张确认卡并**挂起等用户点**。
     *
     * @return true=允许，false=拒绝，null=画不出来（没权限 / 已有别的在等）—— 调用方自己决定怎么降级
     */
    suspend fun ask(ctx: Context, title: String, detail: String = "", yes: String = "允许", no: String = "拒绝"): Boolean? {
        if (!available(ctx)) return null
        if (waiting != null) return null          // 已经有一张在等，别叠
        val app = ctx.applicationContext
        val manager = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null

        val root = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(app, 18), dp(app, 14), dp(app, 18), dp(app, 12))
            background = GradientDrawable().apply {
                cornerRadius = dp(app, 16).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(app, 1), 0x22000000)
            }
        }
        root.addView(TextView(app).apply {
            text = title
            setTextColor(0xFF111111.toInt())
            textSize = 16f
            setPadding(0, 0, 0, dp(app, 6))
        })
        if (detail.isNotBlank()) {
            root.addView(TextView(app).apply {
                text = detail
                setTextColor(0xFF666666.toInt())
                textSize = 13f
                setPadding(0, 0, 0, dp(app, 10))
            })
        }
        val row = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val result = CompletableDeferred<Boolean>()
        row.addView(Button(app).apply {
            text = no
            setOnClickListener { result.complete(false); hide() }
        })
        row.addView(Button(app).apply {
            text = yes
            setOnClickListener { result.complete(true); hide() }
        })
        root.addView(row)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            // 不抢焦点：用户还能看见被操作的那个页面，也不用担心顶掉输入法
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            // 贴在屏幕下方、抬到手势条/导航栏之上（2026-12-02 用户要求
            // 「这个时候确认/操作弹窗显示在屏幕下方」）
            gravity = Gravity.BOTTOM
            y = dp(app, 132)
            horizontalMargin = dp(app, 12).toFloat()
        }

        val ok = runCatching { manager.addView(root, lp); true }.getOrDefault(false)
        if (!ok) return null
        wm = manager
        view = root
        waiting = result
        return try {
            result.await()
        } finally {
            hide()
        }
    }

    /** 收掉（用户点了、或者调用方被取消）。 */
    fun hide() {
        runCatching { view?.let { wm?.removeView(it) } }
        view = null
        wm = null
        waiting = null
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}
