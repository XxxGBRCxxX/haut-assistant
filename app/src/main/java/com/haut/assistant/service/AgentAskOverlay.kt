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
import android.widget.ScrollView
import android.widget.TextView

/**
 * **需要用户做决定时，画在「当前页面」上的悬浮卡**（2026-12-01 用户要求）。
 *
 * 场景：AI 问「你要选哪个？」或者等你点「允许/拒绝」，而**HAUT在后台**
 * （用户正在别的应用里看东西）。这时本应用里的弹窗根本看不见、也点不到 ——
 * 所以把这张卡画成系统悬浮窗，压在用户当前看的页面上。
 *
 * 与 `AgentConfirmOverlay` 的分工：那个只有"允许/拒绝"两颗，专给 phone.* 用；
 * 这个能画**任意多个选项**（`ask.user` 最多 4 个），并且支持一句正文。
 *
 * 三条约束：
 * 1. 要「显示在其他应用上层」权限；没有就返回 false，调用方退回应用内卡片（不假装问过）；
 * 2. 同一时间只有一张（`showing` 挡住重入）；
 * 3. `FLAG_NOT_FOCUSABLE`：不抢焦点，底下页面还能看见、输入法不会被顶掉。
 */
object AgentAskOverlay {

    private var wm: WindowManager? = null
    private var view: View? = null
    private var showing = false

    fun available(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

    /**
     * 显示一张带选项的卡。
     *
     * @param options 选项文字（点哪个就回哪个）
     * @param onPick 回调（在**主线程**调用）
     * @param onDismiss 用户点「先不选」/ 关掉时回调
     * @return true = 真的画出来了；false = 没权限或已有别的卡在显示
     */
    fun show(
        ctx: Context,
        title: String,
        question: String,
        options: List<String>,
        dismissLabel: String = "先不选",
        onPick: (String) -> Unit,
        onDismiss: () -> Unit = {}
    ): Boolean {
        if (!available(ctx) || showing) return false
        val app = ctx.applicationContext
        val manager = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val density = app.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xF2121824.toInt())
                setStroke(dp(1), 0x40FFFFFF)
            }
        }
        root.addView(TextView(app).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 0, dp(6))
        })
        root.addView(TextView(app).apply {
            text = question
            setTextColor(0xFFD6DDE9.toInt())
            textSize = 13f
            setPadding(0, 0, 0, dp(10))
        })
        // 选项垂直堆叠（最多 4 个，文字可能长，放进可滚区域）
        val list = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
        for (o in options.take(4)) {
            list.addView(Button(app).apply {
                text = o
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(0xFF2563EB.toInt())
                }
                setOnClickListener {
                    hide()
                    onPick(o)
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) })
        }
        val scroll = ScrollView(app).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(220)
        ))
        root.addView(Button(app).apply {
            text = dismissLabel
            isAllCaps = false
            setTextColor(0xFFB4C0D4.toInt())
            background = null
            setOnClickListener {
                hide()
                onDismiss()
            }
        })

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM
            y = dp(110)
            horizontalMargin = dp(12).toFloat()
        }
        val ok = runCatching { manager.addView(root, lp); true }.getOrDefault(false)
        if (!ok) return false
        wm = manager
        view = root
        showing = true
        return true
    }

    /** 收掉（幂等）。 */
    fun hide() {
        runCatching { view?.let { wm?.removeView(it) } }
        view = null
        wm = null
        showing = false
    }

    fun isShowing(): Boolean = showing
}
