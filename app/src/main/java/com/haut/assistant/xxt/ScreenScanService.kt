package com.haut.assistant.xxt

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R

/**
 * 悬浮窗实时读屏幕上的二维码（2026-11-11 用户要求「支持悬浮窗实时读取屏幕上的二维码，扫到了停止」）。
 *
 * ## 为什么必须是前台服务
 * 抓屏（`MediaProjection`）在 Android 10 起就要求前台服务，Android 14 起更严：
 * **必须挂 `mediaProjection` 类型的前台服务，且每次授权都过期**。所以这里：
 * 1. `onStartCommand` 里**先** `startForeground(...)`；
 * 2. `getMediaProjection` 放在之后（顺序反了会抛 `SecurityException`）；
 * 3. 用户下次进这个功能还要重新授权 —— 这是系统的规矩，不是我们能绕的。
 *
 * ## 怎么读
 * ```
 * MediaProjection → VirtualDisplay（缩到 1/2） → ImageReader(RGBA_8888)
 *    ↓ 按 ScanLogic.FRAME_INTERVAL_MS 节流
 *    ↓ zxing 解 → 命中就停（ScanLogic.shouldStop 一律 true）
 * ```
 * 缩到一半是为了解码快：大屏 1440p 的整帧 zxing 要几百毫秒，缩一半后二三十毫秒。
 *
 * ## 悬浮窗
 * 屏幕上挂一个圆角小窗，写「扫图中…」；扫到后写成「扫到了」、2 秒后自己撤掉并停服务 ——
 * 用户要的是「扫到了停止」，不是「一直挂在那儿」。
 */
class ScreenScanService : Service() {

    companion object {
        private const val TAG = "ScreenScan"

        const val NOTIFY_ID = 2004
        const val CHANNEL = Notifications.CHANNEL_TASK

        const val EXTRA_CODE = "result_code"
        const val EXTRA_DATA = "result_data"

        /** 服务扫到之后把原文放在这里，签到页回来就能用。 */
        const val PREF_KEY = "xxt_scanned_qr"

        /** 存扫描结果用的偏好文件（与全应用的偏好分开，免得被「重置数据」顺手清掉）。 */
        const val SCAN_PREFS = "haut_scan"

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, ScreenScanService::class.java).apply {
                putExtra(EXTRA_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, ScreenScanService::class.java)) }
        }
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var overlay: TextView? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastDecodeAt = 0L
    private var lastHit = ""

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ① 先立前台（Android 14 强制顺序）
        startForeground(NOTIFY_ID, buildNotification("正在读屏幕上的二维码"))

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (code == 0 || data == null) {
            Log.w(TAG, "没有投屏授权，停")
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val p = runCatching { mpm?.getMediaProjection(code, data) }.getOrNull()
        if (p == null) {
            Log.w(TAG, "拿不到 MediaProjection")
            stopSelf()
            return START_NOT_STICKY
        }
        projection = p

        showOverlay()
        beginCapture(p)
        return START_NOT_STICKY
    }

    /** 建虚拟屏幕 + ImageReader，开始逐帧解。 */
    private fun beginCapture(p: MediaProjection) {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = resources.displayMetrics
        // 缩到一半：解码快十倍，二维码照样认得出来
        val w = (metrics.widthPixels / 2).coerceAtLeast(320)
        val h = (metrics.heightPixels / 2).coerceAtLeast(320)
        val dpi = metrics.densityDpi

        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r

        r.setOnImageAvailableListener({ rd ->
            val image = try { rd.acquireLatestImage() } catch (t: Throwable) { null } ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (!ScanLogic.shouldDecode(now, lastDecodeAt)) return@setOnImageAvailableListener
                lastDecodeAt = now

                val bmp = imageToBitmap(image, w, h) ?: return@setOnImageAvailableListener
                val text = QrImage.decode(bmp) ?: return@setOnImageAvailableListener
                if (!ScanLogic.isSignQr(text)) return@setOnImageAvailableListener
                if (text == lastHit) return@setOnImageAvailableListener
                lastHit = text
                onHit(text)
            } catch (t: Throwable) {
                // 单帧失败不打断
            } finally {
                runCatching { image.close() }
            }
        }, main)

        val d = p.createVirtualDisplay(
            "haut-qr-scan",
            w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, main
        )
        display = d
    }

    /**
     * `Image` → `Bitmap`。
     *
     * **不能直接 `copyPixelsFromBuffer`**：屏幕抓到的 `rowStride` 往往大于 `width * 4`
     * （硬件对齐），直接拷会把每行错开、解出来是花屏。所以按行拷。
     */
    private fun imageToBitmap(image: android.media.Image, w: Int, h: Int): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rowBytes = w * 4
        val out = ByteArray(rowBytes)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val start = y * rowStride
            if (start + rowBytes > buf.limit()) break
            buf.position(start)
            buf.get(out, 0, rowBytes)
            for (x in 0 until w) {
                val i = x * 4
                val r = out[i].toInt() and 0xFF
                val g = out[i + 1].toInt() and 0xFF
                val b = out[i + 2].toInt() and 0xFF
                pixels[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }

    /** 扫到了：写偏好、提示、停止。 */
    private fun onHit(text: String) {
        Log.i(TAG, "扫到签到码：" + text.take(60))
        // 存到本机的一个小槽位，签到页回来读（刷课那套删掉后没有现成的槽位了）
        runCatching {
            getSharedPreferences(SCAN_PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_KEY, text)
                .putLong(PREF_KEY + "_at", System.currentTimeMillis())
                .apply()
        }

        val sign = ScanLogic.parse(text)
        val title = if (sign != null) "扫到了" else "扫到一段二维码"
        val body = if (sign != null) ScanLogic.hitText(sign) else text.take(120)
        overlay?.let { it.text = title }
        notify(title, body)

        // 用户要的是「扫到了停止」：2 秒后撤窗、停服务
        main.postDelayed({
            removeOverlay()
            stopSelf()
        }, 2000L)
    }

    // ────────────────────────── 悬浮窗 ──────────────────────────

    private fun showOverlay() {
        if (overlay != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !android.provider.Settings.canDrawOverlays(this)
        ) {
            Log.w(TAG, "没有悬浮窗权限，只发通知")
            return
        }
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val tv = TextView(this).apply {
            text = "扫图中…"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            setPadding(28, 16, 28, 16)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 40f
                setColor(0xE6202124.toInt())
                setStroke(2, 0xFF66BB6A.toInt())
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 120
        }
        runCatching { wm.addView(tv, lp) }.onSuccess { overlay = tv }
    }

    private fun removeOverlay() {
        val tv = overlay ?: return
        overlay = null
        runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(tv)
        }
    }

    // ────────────────────────── 通知 ──────────────────────────

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle("读屏幕上的二维码")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }

    private fun notify(title: String, body: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val open = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            nm?.notify(
                NOTIFY_ID,
                NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notify_h)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(open)
                    .build()
            )
        }
    }

    override fun onDestroy() {
        removeOverlay()
        runCatching { display?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        display = null
        reader = null
        projection = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
