package com.haut.assistant.run

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * 内置「校徽」模板：把打包进 APK 的河南工业大学校徽描成一条可跑的轨迹。
 *
 * ## 为什么走「图片 → 点列」而不是手写形状
 * 校徽是曲线 + 中英文环绕字，手写折线只能写个大概，跑出来一眼就不像。
 * 图（`res/drawable-nodpi/school_badge.png`，用户 2026-10-27 提供的原图）直接取深色像素，
 * 再用 [PixelTrace] 的行蛇形排序连成折线 —— 与「黑白图转轨迹」是同一条路，只是图是内置的。
 *
 * ## 判据
 * - 校徽是**深色线条 + 白底**：深色像素就是轨迹（[PixelTrace.isDark]）；
 * - 采样上限沿用 [PixelTrace.DEFAULT_MAX_POINTS]（900）：再密上传体积吃不消；
 * - **读不到资源就回空表**，由界面如实说「校徽图读不到」，绝不拿别的形状糊弄。
 */
object RunBadge {

    /** 资源名（`res/drawable-nodpi/school_badge.png`）。 */
    fun points(ctx: Context?, maxPoints: Int = PixelTrace.DEFAULT_MAX_POINTS): List<Pair<Float, Float>> {
        if (ctx == null) return emptyList()
        val bmp: Bitmap = try {
            BitmapFactory.decodeResource(ctx.resources, com.haut.assistant.R.drawable.school_badge)
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return try {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return emptyList()
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            PixelTrace.fromArgb(px, w, h, maxPoints)
        } finally {
            // 这张图只用来取像素，用完立刻放掉（误在预览里显示它，不是这里的事）
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}
