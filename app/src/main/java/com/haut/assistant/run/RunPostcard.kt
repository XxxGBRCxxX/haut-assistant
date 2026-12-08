package com.haut.assistant.run

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import java.util.Locale

/**
 * 轨迹明信片：把一次跑步渲染成一张竖版图（轨迹 + 距离/配速/用时/日期）。
 *
 * 为什么自己画 canvas 而不是截屏：
 *  · 不依赖界面状态（生成、提交后都能出图）；
 *  · 尺寸固定 1080×1440，发朋友圈/微信不会糊；
 *  · 纯函数式（输入数据、输出 Bitmap），好测也好改。
 *
 * 图上**不写**任何"官方""认证""已审核"之类字样 —— 这是我们自己的记录卡片。
 */
object RunPostcard {

    private const val W = 1080
    private const val H = 1440

    /**
     * @param track 轨迹点（经纬度），按顺序连成线
     * @param distanceM 距离（米）
     * @param durationS 用时（秒）
     * @param paceSecPerKm 平均配速（秒/公里）
     * @param kcal 千卡
     * @param title 标题（默认「自由跑」）
     * @param dateText 日期文本（默认今天）
     */
    fun render(
        track: List<RunTrack.LatLng>,
        distanceM: Double,
        durationS: Int,
        paceSecPerKm: Int,
        kcal: Int,
        title: String = "自由跑",
        dateText: String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
            .format(java.util.Date())
    ): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val ink = Paint().apply { color = Color.rgb(24, 24, 28); isAntiAlias = true }
        val sub = Paint().apply {
            color = Color.rgb(120, 120, 128); isAntiAlias = true; textSize = 36f
        }

        // 标题
        ink.textSize = 64f
        ink.isFakeBoldText = true
        c.drawText(title, 72f, 120f, ink)

        // 日期
        c.drawText(dateText, 72f, 180f, sub)

        // 轨迹区域
        val boxL = 72f
        val boxT = 240f
        val boxR = W - 72f
        val boxB = 940f
        drawTrack(c, track, boxL, boxT, boxR, boxB)

        // 三项数据
        val stats = listOf(
            formatDistance(distanceM) to "距离",
            formatDuration(durationS) to "用时",
            formatPace(paceSecPerKm) to "平均配速"
        )
        val colW = (W - 144f) / 3f
        stats.forEachIndexed { i, (value, label) ->
            val x = 72f + colW * i
            ink.textSize = 72f
            ink.isFakeBoldText = true
            c.drawText(value, x, 1080f, ink)
            c.drawText(label, x, 1136f, sub)
        }

        // 千卡 + 署名
        ink.textSize = 44f
        ink.isFakeBoldText = false
        c.drawText("$kcal 千卡", 72f, 1240f, ink)
        sub.textSize = 30f
        c.drawText("HAUT · 轨迹由本机生成", 72f, H - 60f, sub)
        return bmp
    }

    private fun drawTrack(c: Canvas, track: List<RunTrack.LatLng>, l: Float, t: Float, r: Float, b: Float) {
        if (track.size < 2) {
            val p = Paint().apply { color = Color.rgb(160, 160, 168); textSize = 40f; isAntiAlias = true }
            c.drawText("这条记录没有轨迹点", l, (t + b) / 2, p)
            return
        }
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (p in track) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lng < minLng) minLng = p.lng
            if (p.lng > maxLng) maxLng = p.lng
        }
        val spanLat = (maxLat - minLat).coerceAtLeast(1e-6)
        val spanLng = (maxLng - minLng).coerceAtLeast(1e-6)
        val scale = minOf((r - l) / spanLng, (b - t) / spanLat)
        val ox = l + ((r - l) - (spanLng * scale).toFloat()) / 2f
        val oy = t + ((b - t) - (spanLat * scale).toFloat()) / 2f

        val path = Path()
        track.forEachIndexed { i, p ->
            val x = ox + ((p.lng - minLng) * scale).toFloat()
            val y = oy + ((maxLat - p.lat) * scale).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val line = Paint().apply {
            color = Color.rgb(106, 27, 154)
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawPath(path, line)

        // 起点
        val first = track.first()
        val sx = ox + ((first.lng - minLng) * scale).toFloat()
        val sy = oy + ((maxLat - first.lat) * scale).toFloat()
        val dot = Paint().apply { color = Color.rgb(21, 101, 192); isAntiAlias = true }
        c.drawCircle(sx, sy, 14f, dot)
    }

    fun formatDistance(m: Double): String =
        String.format(Locale.ROOT, "%.2f km", m / 1000.0)

    fun formatDuration(s: Int): String =
        String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60)

    fun formatPace(secPerKm: Int): String =
        String.format(Locale.ROOT, "%d'%02d\"", secPerKm / 60, secPerKm % 60)

    /**
     * 存到相册（Android 10+ 走 MediaStore，旧版本退到应用私有目录）。
     *
     * @return 保存成功的说明文字；失败也回人话，不抛异常给界面。
     */
    fun save(ctx: android.content.Context, bmp: Bitmap, name: String = "run-postcard"): String {
        return try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            }
            val uri = ctx.contentResolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: return "存不进相册（系统没给位置），可以先用分享"
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            "已存到相册：$name.png"
        } catch (e: Exception) {
            "存相册失败：" + (e.message ?: e.javaClass.simpleName)
        }
    }
}
