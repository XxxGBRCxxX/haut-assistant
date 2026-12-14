package com.haut.assistant.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * **「正在共享屏幕」的悬浮窗**（2026-12-01 用户要求，参考图 2：可拖动的提示条）。
 *
 * 为什么要有它：屏幕共享开着的时候，用户会切到别的应用去演示；这时候本应用在后台，
 * 没有任何「我还在共享」的提示 —— 既不放心也不知道怎么停。所以画一条**系统悬浮窗**：
 * 一句「正在共享屏幕 · 点我停止」，可拖动，点一下就把共享关掉。
 *
 * 约束与 `AgentHud` 一致：需要「显示在其他应用上层」；不抢焦点（`FLAG_NOT_FOCUSABLE`）；
 * 只允许存在一条；`hide()` 幂等。
 */
// 同 AgentAskOverlay：hide() 里窗口与视图都置空
@SuppressLint("StaticFieldLeak")
object ScreenShareOverlay {

    private var wm: WindowManager? = null
    private var view: View? = null
    private var onStop: (() -> Unit)? = null

    fun available(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

    /**
     * 显示（已经显示就只更新回调）。
     *
     * @param onStop 点提示条时调用（界面把共享关掉）
     */
    // 框架类（TextView / LinearLayout）override 不了 performClick；ACTION_UP 里已经显式调了 performClick，
    // 所以这一条按 lint 的建议就地豁免（2026-12-14）
    @SuppressLint("ClickableViewAccessibility")
    fun show(ctx: Context, onStop: () -> Unit) {
        this.onStop = onStop
        if (view != null) return
        if (!available(ctx)) return
        val app = ctx.applicationContext
        val manager = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val density = app.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val pill = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(0xE6101824.toInt())
                setStroke(dp(1), 0x40FFFFFF)
            }
        }
        val dot = TextView(app).apply {
            text = "●"
            setTextColor(0xFF34D399.toInt())
            textSize = 13f
            setPadding(0, 0, dp(6), 0)
        }
        val label = TextView(app).apply {
            text = "正在共享屏幕 · 点我停止"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        pill.addView(dot)
        pill.addView(label)
        // 整颗胶囊当一个节点念，读屏用户才知道「点一下会发生什么」
        pill.contentDescription = "正在共享屏幕，点一下停止共享"


        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(64)
        }

        // 可拖动 + 点一下停止（拖动超过 8dp 不算点）
        var dx = 0f
        var dy = 0f
        var downX = 0f
        var downY = 0f
        var moved = false
        pill.setOnClickListener { runCatching { onStop?.invoke() } }
        pill.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = lp.x.toFloat(); dy = lp.y.toFloat()
                    downX = e.rawX; downY = e.rawY; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val mx = kotlin.math.abs(e.rawX - downX)
                    val my = kotlin.math.abs(e.rawY - downY)
                    if (mx > 8 || my > 8) moved = true
                    lp.x = (dx + (e.rawX - downX)).toInt()
                    lp.y = (dy + (e.rawY - downY)).toInt()
                    runCatching { manager.updateViewLayout(pill, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }

        val ok = runCatching { manager.addView(pill, lp); true }.getOrDefault(false)
        if (!ok) return
        wm = manager
        view = pill
    }

    /** 收掉（幂等）。 */
    fun hide() {
        runCatching { view?.let { wm?.removeView(it) } }
        view = null
        wm = null
    }
}
