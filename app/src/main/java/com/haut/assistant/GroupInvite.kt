package com.haut.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.haut.assistant.data.prefs.Prefs

/**
 * 首次启动的「加入群聊」弹窗：二维码 + 可复制群号 + 一键跳转。
 *
 * 三条约定：
 *  · 只自动弹一次（Prefs.groupInviteShown），之后不再打扰；
 *  · 群号点一下复制（发不出二维码的人可以直接搜群号）；
 *  · 二维码是本地 drawable，断网也能看。
 *
 * 为什么用代码搭界面而不是 XML：这个弹窗与全 App 的 Compose 主题无关，
 * 用原生 View 搭能保证在任何主题/字体缩放下都稳定显示，也不占 Compose 的重组。
 */
object GroupInvite {

    const val GROUP_NAME = "HAUT Vibe Coding Group."
    const val GROUP_NUMBER = "1131347924"
    const val JOIN_URL = "https://qm.qq.com/q/4OQImGYN9K"

    /** 首次启动调用：弹过就什么都不做。 */
    fun showIfFirstRun(activity: Activity) {
        if (Prefs.groupInviteShown(activity)) return
        show(activity)
    }

    /** 强制弹出（设置/关于页里「加入群聊」用）。 */
    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }

        root.addView(TextView(activity).apply {
            text = GROUP_NAME
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        root.addView(TextView(activity).apply {
            text = "用着别扭、想要新功能，进群直接说。"
            textSize = 12.5f
            setPadding(0, dp(4), 0, dp(10))
        })

        root.addView(ImageView(activity).apply {
            setImageResource(R.drawable.qq_group)
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setBackgroundColor(Color.WHITE)
        })

        root.addView(TextView(activity).apply {
            text = "手机扫码加入"
            textSize = 12f
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(10))
        })

        // 群号 + 复制
        val numberRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        numberRow.addView(TextView(activity).apply {
            text = "群号  $GROUP_NUMBER"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val copyButton = Button(activity).apply {
            text = "复制群号"
            textSize = 12.5f
            setOnClickListener {
                try {
                    val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    manager.setPrimaryClip(ClipData.newPlainText("群号", GROUP_NUMBER))
                    Toast.makeText(activity, "群号已复制，去 QQ 搜索 $GROUP_NUMBER", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(activity, "复制失败：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        numberRow.addView(copyButton)
        root.addView(numberRow)

        // 跳转链接
        root.addView(Button(activity).apply {
            text = "点击链接加入群聊"
            textSize = 14f
            setOnClickListener {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(JOIN_URL))
                    activity.startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(activity, "打不开链接，可以在 QQ 里搜索群号 $GROUP_NUMBER",
                        Toast.LENGTH_LONG).show()
                }
            }
        })

        // 不再提示
        val dontShow = CheckBox(activity).apply {
            text = "以后启动不再自动弹出"
            textSize = 12.5f
        }
        root.addView(dontShow)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("加入群聊")
            .setView(root)
            .setPositiveButton("关闭", null)
            .create()

        dialog.setOnDismissListener {
            // 弹过一次就记下来；勾不勾「不再提示」都不再自动弹（勾选只是让用户放心）
            try {
                Prefs.setGroupInviteShown(activity, true)
            } catch (e: Exception) {
                // 记不住下次再弹一次，不影响功能
            }
        }
        dialog.show()
    }
}
