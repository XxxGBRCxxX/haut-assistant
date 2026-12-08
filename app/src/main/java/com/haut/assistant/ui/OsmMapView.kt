package com.haut.assistant.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * OpenStreetMap 瓦片地图（不需要 API key）。
 *
 * 两套坐标映射，按「瓦片有没有加载出来」自动切：
 *  - **有瓦片**：标准 Web 墨卡托，经纬度落在真实地理位置；
 *  - **没瓦片**（国内网络经常连不上 tile 站点）：退回**按图形自身外接框自适应缩放**，
 *    这样轨迹/围栏至少能铺满整个画面 —— 以前固定用瓦片映射，离线时轨迹会被压成一个小点。
 *
 * 离线时还会画一条标准 400 米跑道轮廓（两直道 + 两半圆）当参照。
 * 图内固定标 `© OpenStreetMap`（这是瓦片使用条件）。
 */
object OsmTiles {
    private const val UA = "HautAssistant/1.0 (personal use)"

    /** 缓存：LRU（accessOrder=true）。**所有读写都在这把锁里** —— 多路协程会同时来要瓦片。 */
    private val cache = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > MAX
    }
    private const val MAX = 120
    private val lock = Any()

    suspend fun load(z: Int, x: Int, y: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$z/$x/$y"
        synchronized(lock) { cache[key] }?.let { return@withContext it }
        // 依次试几个源：国内网络对 tile.openstreetmap.org 常常不通
        val hosts = listOf(
            "https://tile.openstreetmap.org",
            "https://tile.openstreetmap.de",
            "https://tiles.wmflabs.org/osm"
        )
        for (host in hosts) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("$host/$z/$x/$y.png").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", UA)
                }
                if (conn.responseCode !in 200..299) continue   // 404 之类直接换源，别往下 decode
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    // LRU 自己按 removeEldestEntry 淘汰，不再整个 clear（那会把正在用的瓦片一起扔掉）
                    synchronized(lock) { cache[key] = bmp }
                    return@withContext bmp
                }
            } catch (e: Exception) {
                // 换下一个源
            } finally {
                conn?.disconnect()   // 以前不关：离线时每秒积一串连接
            }
        }
        null
    }
}

private fun lonToTileX(lng: Double, z: Int) = (lng + 180.0) / 360.0 * (1 shl z)
private fun latToTileY(lat: Double, z: Int): Double {
    val rad = lat * PI / 180.0
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * (1 shl z)
}

@Composable
fun OsmMapView(
    centerLat: Double,
    centerLng: Double,
    zoom: Int = 17,
    fence: List<Pair<Double, Double>> = emptyList(),
    track: List<Pair<Double, Double>> = emptyList(),
    marks: List<Pair<Double, Double>> = emptyList(),
    modifier: Modifier = Modifier,
    heightDp: Int = 260,
    overlayBottomEnd: (@Composable () -> Unit)? = null
) {
    var tiles by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    val span = 3

    // 用**瓦片坐标**当 key，而不是连续的经纬度：
    // 摇杆那一页的中心点就是「轨迹最后一点」，每秒都在动；以前 key 是 centerLat/centerLng，
    // 于是每秒重新拉 9 张瓦片 —— 离线时更是每秒新建 9 个连接再半途丢掉，地图永远是空的。
    // 只要还落在这 3×3 格子里，就不该重新拉（瓦片缓存自己会挡住重复下载）。
    val tileX0 = floor(lonToTileX(centerLng, zoom)).toInt() - span / 2
    val tileY0 = floor(latToTileY(centerLat, zoom)).toInt() - span / 2

    LaunchedEffect(tileX0, tileY0, zoom) {
        val loaded = HashMap<String, Bitmap>()
        for (dx in 0 until span) for (dy in 0 until span) {
            val bmp = OsmTiles.load(zoom, tileX0 + dx, tileY0 + dy)
            if (bmp != null) loaded["${tileX0 + dx}/${tileY0 + dy}"] = bmp
        }
        tiles = loaded
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val all = fence + track + marks
            val hasBounds = all.size >= 2

            // 有瓦片 → 墨卡托；没瓦片 → 按轨迹/围栏外接框自适应
            fun toXY(lat: Double, lng: Double): Offset {
                if (tiles.isNotEmpty()) {
                    val cx = lonToTileX(centerLng, zoom)
                    val cy = latToTileY(centerLat, zoom)
                    val x0 = floor(cx).toInt() - span / 2
                    val y0 = floor(cy).toInt() - span / 2
                    val tile = size.width / span
                    return Offset(
                        ((lonToTileX(lng, zoom) - x0) * tile).toFloat(),
                        ((latToTileY(lat, zoom) - y0) * tile).toFloat()
                    )
                }
                if (!hasBounds) {
                    return Offset(size.width / 2f, size.height / 2f)
                }
                var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
                var minLng = Double.MAX_VALUE; var maxLng = -Double.MAX_VALUE
                for ((la, ln) in all) {
                    if (la < minLat) minLat = la
                    if (la > maxLat) maxLat = la
                    if (ln < minLng) minLng = ln
                    if (ln > maxLng) maxLng = ln
                }
                val spanLat = (maxLat - minLat).coerceAtLeast(1e-6)
                val spanLng = (maxLng - minLng).coerceAtLeast(1e-6)
                val pad = 0.92f
                val scale = minOf(size.width * pad / spanLng, size.height * pad / spanLat)
                val ox = (size.width - (spanLng * scale).toFloat()) / 2f
                val oy = (size.height - (spanLat * scale).toFloat()) / 2f
                return Offset(
                    ((lng - minLng) * scale).toFloat() + ox,
                    ((maxLat - lat) * scale).toFloat() + oy
                )
            }

            // 瓦片
            if (tiles.isNotEmpty()) {
                val cx = lonToTileX(centerLng, zoom)
                val cy = latToTileY(centerLat, zoom)
                val x0 = floor(cx).toInt() - span / 2
                val y0 = floor(cy).toInt() - span / 2
                val tile = size.width / span
                for (dx in 0 until span) for (dy in 0 until span) {
                    val bmp = tiles["${x0 + dx}/${y0 + dy}"] ?: continue
                    drawImage(
                        image = bmp.asImageBitmap(),
                        dstOffset = IntOffset((dx * tile).toInt(), (dy * tile).toInt()),
                        dstSize = IntSize(tile.toInt(), tile.toInt())
                    )
                }
            } else {
                // 离线：淡网格
                val grid = Color(0x1A374B5F)
                var gx = 0f
                while (gx < size.width) { drawLine(grid, Offset(gx, 0f), Offset(gx, size.height), 1f); gx += 48f }
                var gy = 0f
                while (gy < size.height) { drawLine(grid, Offset(0f, gy), Offset(size.width, gy), 1f); gy += 48f }
            }

            // 围栏（绿）
            if (fence.size >= 3) {
                val p = Path()
                fence.forEachIndexed { i, (la, ln) ->
                    val o = toXY(la, ln)
                    if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y)
                }
                p.close()
                drawPath(p, color = Color(0x882E7D32), style = Stroke(width = 4f))
            }

            // 轨迹（紫）
            if (track.size >= 2) {
                val p = Path()
                track.forEachIndexed { i, (la, ln) ->
                    val o = toXY(la, ln)
                    if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y)
                }
                drawPath(p, color = Color(0xFF6A1B9A), style = Stroke(width = 3f, cap = StrokeCap.Round))
            }

            // 打卡点：白底 + 绿心 + 序号
            marks.forEachIndexed { i, (la, ln) ->
                val o = toXY(la, ln)
                drawCircle(Color.White, radius = 9f, center = o)
                drawCircle(Color(0xFF2E7D32), radius = 6.5f, center = o)
                drawIntoCanvas { c ->
                    val paint = android.graphics.Paint().apply {
                        color = android.graphics.Color.WHITE
                        textSize = 19f
                        textAlign = android.graphics.Paint.Align.CENTER
                        isAntiAlias = true
                        isFakeBoldText = true
                    }
                    c.nativeCanvas.drawText("${i + 1}", o.x, o.y + 6.5f, paint)
                }
            }

            // 起点（蓝）
            track.firstOrNull()?.let { (la, ln) ->
                drawCircle(Color(0xFF1565C0), radius = 5.5f, center = toXY(la, ln))
            }

            // 署名
            drawIntoCanvas { c ->
                val paint = android.graphics.Paint().apply {
                    color = android.graphics.Color.argb(150, 0, 0, 0)
                    textSize = 24f
                    isAntiAlias = true
                }
                c.nativeCanvas.drawText("© OpenStreetMap", size.width - 200f, size.height - 10f, paint)
            }
        }

        if (tiles.isEmpty()) {
            Text(
                "底图没加载出来（离线）—— 轨迹/围栏按自身范围自适应铺满",
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (overlayBottomEnd != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp)) {
                overlayBottomEnd()
            }
        }
    }
}
