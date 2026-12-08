package com.haut.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityServiceInfo
import com.haut.assistant.ai.PhonePlan
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * **「操作手机」的无障碍服务**（2026-11-30 第三批）。
 *
 * ## 它能做什么（就这几件，不多不少）
 * - **点**：按屏幕上的文字（含无障碍描述）、按控件 id、按坐标点一下；
 * - **滑**：从一点滑到另一点（列表翻页、拖动）；
 * - **输入**：往当前输入框写一段文字（不是逐个按键，是直接设文本）；
 * - **返回**：按一次系统返回；
 * - **读屏**：把当前界面上看得见的文字读出来（给模型当眼睛）。
 *
 * ## 它不能做什么（写在前面，免得误以为万能）
 * - 不能**跨应用**记住上次的界面（每次都是在「当前活动窗口」上操作）；
 * - 不能读**密码框**以外的敏感输入（系统对 password 字段不给文本）；
 * - 不能替用户**开启自己**：开关在系统设置里，只有用户本人能打开；
 * - 不能保证点得准：找不到就如实回「没找到」，**绝不点第一个凑数**。
 *
 * ## 线程
 * 无障碍的回调与 `rootInActiveWindow` 都要在主线程碰；[AgentTools] 在 IO 线程调用这里，
 * 所以每个操作都是「主线程投递 → CountDownLatch 等结果」。等不到就回超时，不阻塞界面。
 */
class AgentA11yService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        // **真机上踩到的坑（2026-11-30）**：只有 xml 里的 canPerformGestures 时，
        // 系统给的 capabilities 是 33（读窗口内容 + 增强网页），**没有「执行手势」(2)**，
        // 于是 ACTION_CLICK 点不动时想按坐标点也发不出去，报「点不动」。
        // 这里按代码再要一次能力，比只靠 xml 稳（个别 ROM 会忽略 xml 里的手势位）。
        runCatching {
            val info = serviceInfo ?: return@runCatching
            // 用反射写字段：新版 SDK 里 `capabilities` / `flags` 在 Kotlin 侧是只读属性，
            // 但底层仍是 public 字段（AccessibilityServiceInfo.capabilities）。
            info.javaClass.getField("capabilities").let { f ->
                val now = f.getInt(info)
                f.setInt(
                    info,
                    now or AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES or
                        AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT
                )
            }
            info.javaClass.getField("flags").let { f ->
                val now = f.getInt(info)
                f.setInt(
                    info,
                    now or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                        AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                )
            }
            setServiceInfo(info)
        }
        inst = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 不需要监听事件：所有操作都是「点名前先现读一次界面」。
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        inst = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        inst = null
        super.onDestroy()
    }

    // ────────────────────────── 对外操作（同步，带超时） ──────────────────────────

    /** 按 [PhonePlan.Target] 点一下。 */
    fun tap(target: PhonePlan.Target, timeoutMs: Long = 3000L): String {
        val root = rootInActiveWindow ?: return "看不到当前屏幕（可能刚切页，稍等一下再试）"
        return when (target) {
            is PhonePlan.Target.ByText -> {
                val node = findByText(root, target.text)
                if (node == null) return PhonePlan.tapReport(target, false, false)
                val ok = clickNode(node) ?: tapCenter(node, timeoutMs)
                if (ok) PhonePlan.tapReport(target, true, true)
                else PhonePlan.tapReport(target, true, false) + "（ACTION_CLICK 与按坐标点都没成）"
            }
            is PhonePlan.Target.ById -> {
                val node = findById(root, target.id)
                if (node == null) return PhonePlan.tapReport(target, false, false)
                val ok = clickNode(node) ?: tapCenter(node, timeoutMs)
                if (ok) PhonePlan.tapReport(target, true, true)
                else PhonePlan.tapReport(target, true, false) + "（ACTION_CLICK 与按坐标点都没成）"
            }
            is PhonePlan.Target.ByPoint -> {
                val ok = gestureTap(target.x.toFloat(), target.y.toFloat(), timeoutMs)
                if (ok) "已点(" + target.x + "," + target.y + ")" else "点(" + target.x + "," + target.y + ")没成功（手势被系统拦了）"
            }
        }
    }

    /** 读当前屏幕上的文字（去重、限长）。 */
    fun screenText(maxChars: Int = 1200): String {
        val root = rootInActiveWindow ?: return "看不到当前屏幕（可能刚切页，稍等一下再试）"
        val out = ArrayList<String>()
        collect(root, out, 0)
        return PhonePlan.screenText(out, maxChars)
    }

    /** 往当前输入框写字；找不到输入框就如实说。 */
    fun typeText(text: String): String {
        if (text.isEmpty()) return "要写什么？给个 text"
        val root = rootInActiveWindow ?: return "看不到当前屏幕"
        val edit = findEditable(root)
            ?: return "当前界面上没有可输入的框（先点一下那个输入框，让它获得焦点）"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) "已往输入框写入 " + text.length + " 个字" else "写入没成功（这个框可能不接受直接设文本）"
    }

    /**
     * **截一张当前屏幕**（2026-11-30：用户要「允许截图确认状态」）。
     *
     * 走无障碍自带的 `takeScreenshot`（Android 11 / API 30 起），**不需要录屏授权弹窗、
     * 不需要前台服务**：这是它比 MediaProjection 省事的地方；代价是只能截「当前这一屏」，
     * 而且是系统替你截（截不到受保护的界面，比如银行 App）。
     *
     * @return 成功回「已截屏：<绝对路径>」，失败回原因（不假装截到了）
     */
    fun captureScreen(ctx: Context): String {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            return "这台手机是 Android " + android.os.Build.VERSION.SDK_INT + "，无障碍截屏要 Android 11 以上"
        }
        val latch = CountDownLatch(1)
        var savedPath: String? = null
        var error: String? = null
        runCatching {
            takeScreenshot(
                android.view.Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        runCatching {
                            val hb = result.hardwareBuffer
                            val bmp = android.graphics.Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                                ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                            hb.close()
                            if (bmp == null) {
                                error = "系统没给出位图"
                            } else {
                                val dir = java.io.File(ctx.filesDir, "shots").apply { mkdirs() }
                                val f = java.io.File(dir, "shot_" + System.currentTimeMillis() + ".jpg")
                                f.outputStream().use {
                                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it)
                                }
                                savedPath = f.absolutePath
                            }
                        }.onFailure { e ->
                            error = e.message ?: e.javaClass.simpleName
                        }
                        latch.countDown()
                    }

                    override fun onFailure(errorCode: Int) {
                        error = "系统拒绝截屏（错误码 " + errorCode + "）"
                        latch.countDown()
                    }
                }
            )
        }.onFailure {
            error = "发起截屏失败：" + (it.message ?: it.javaClass.simpleName)
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
        val p = savedPath
        return if (p != null) "已截屏：" + p else "没截成：" + (error ?: "超时（5 秒没回）")
    }

    /** 系统返回。 */
    fun back(): String = if (performGlobalAction(GLOBAL_ACTION_BACK)) "已按返回" else "返回没成功"

    /**
     * **等某个字出现**（点之前先等页面加载完）。
     *
     * 用户要的是「操作一步、看一眼、再决定下一步」：页面切过去时控件往往还没画出来，
     * 立刻点就是点空。这里每 150ms 读一次界面，直到出现或超时，并如实回报等了多久。
     */
    fun waitForText(text: String, timeoutMs: Long = 4000L): String {
        val key = PhonePlan.normalize(text)
        if (key.isEmpty()) return "要等什么字？给个 text"
        val started = System.currentTimeMillis()
        val limit = started + timeoutMs.coerceIn(300L, 15000L)
        while (System.currentTimeMillis() < limit) {
            val root = rootInActiveWindow
            if (root != null && findByText(root, text) != null) {
                return "已等到「" + text + "」出现（等了 " + (System.currentTimeMillis() - started) + " 毫秒）"
            }
            runCatching { Thread.sleep(150) }
        }
        return "等了 " + timeoutMs + " 毫秒也没等到「" + text + "」（可能页面慢，或者它不在这一屏）"
    }

    /** 从 (x1,y1) 滑到 (x2,y2)。 */
    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 260L, timeoutMs: Long = 3000L): String {
        val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        val ok = dispatch(path, durationMs, timeoutMs)
        return if (ok) "已从(" + x1 + "," + y1 + ")滑到(" + x2 + "," + y2 + ")" else "滑动没成功"
    }

    /** 按文字找到控件并回它的屏幕中心（找不到回 null）。长按要用。 */
    fun findCenterOfText(text: String): Pair<Int, Int>? {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        val node = findByText(root, text) ?: return null
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return null
        return rect.centerX() to rect.centerY()
    }

    /**
     * **长按**（2026-12-01）：在一点上按住 [holdMs] 毫秒。
     *
     * 实现是「起点=终点、时长=holdMs」的手势 —— 与真实长按等价（系统按按压时长判定）。
     */
    fun longPress(x: Int, y: Int, holdMs: Long = 800L, timeoutMs: Long = 4000L): String {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val ok = dispatch(path, holdMs.coerceIn(500L, 3000L), timeoutMs)
        return if (ok) "已在(" + x + "," + y + ")长按 " + holdMs + " 毫秒" else "长按没成功"
    }

    /**
     * **按比例滚动**（2026-12-01）：`dir` 取 up/down/left/right，[ratio] 是屏高的比例。
     *
     * 为什么不直接给坐标：模型不知道屏幕尺寸。这里用屏幕真实像素算，
     * 手指起点放在屏幕中部偏一侧，滑动距离 = 屏高 × ratio。
     */
    fun scroll(dir: String, ratio: Float = 0.6f, timeoutMs: Long = 4000L): String {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val r = ratio.coerceIn(0.1f, 0.9f)
        val (x1, y1, x2, y2) = when (dir.lowercase()) {
            "up" -> intArrayOf(w / 2, (h * 0.75f).toInt(), w / 2, (h * (0.75f - r)).toInt())
            "down" -> intArrayOf(w / 2, (h * 0.25f).toInt(), w / 2, (h * (0.25f + r)).toInt())
            "left" -> intArrayOf((w * 0.8f).toInt(), h / 2, (w * (0.8f - r)).toInt(), h / 2)
            else -> intArrayOf((w * 0.2f).toInt(), h / 2, (w * (0.2f + r)).toInt(), h / 2)
        }
        val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        val ok = dispatch(path, 320L, timeoutMs)
        return if (ok) "已向" + dir + "滚动 " + (r * 100).toInt() + "%" else "滚动没成功"
    }

    // ────────────────────────── 找控件 ──────────────────────────

    /**
     * 按文字找控件。
     *
     * **真机上踩到的坑（2026-11-30）**：页面上往往有好几处都含这几个字 ——
     * 比如按钮写「自检按钮（点我一下）」、下面那行说明写「点上面的『点自检按钮』之后……」。
     * 早期实现取 BFS 遇到的第一个，结果经常点到**那行说明**（不可点），报「点不动」。
     *
     * 现在把所有命中收集起来打分，取最好的那个：
     * 1. 文字**完全相等**的优先（说明文字一般更长）；
     * 2. 自己可点、或祖先是可点控件的优先；
     * 3. 分一样时取面积大的（按钮一般比标签大）。
     */
    private fun findByText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val key = PhonePlan.normalize(text)
        if (key.isEmpty()) return null
        val hits = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600 && hits.size < 40) {
            val n = queue.removeFirst()
            visited++
            val label = (n.text?.toString().orEmpty() + " " + (n.contentDescription?.toString().orEmpty()))
            if (label.isNotBlank() && PhonePlan.normalize(label).contains(key)) hits.add(n)
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        if (hits.isEmpty()) return null
        return hits.minByOrNull { n -> score(n, key) }
    }

    /** 分数越小越像「用户说的那个按钮」。 */
    private fun score(n: AccessibilityNodeInfo, key: String): Int {
        val label = PhonePlan.normalize(
            (n.text?.toString().orEmpty()) + " " + (n.contentDescription?.toString().orEmpty())
        ).trim()
        var score = if (label == key) 0 else if (label.startsWith(key)) 1 else 2
        if (!clickableish(n)) score += 4
        // 面积越大的排前面：用负的短边当次级排序（按钮通常比一行小字高）
        val r = Rect()
        runCatching { n.getBoundsInScreen(r) }
        val side = minOf(r.width(), r.height()).coerceAtLeast(0)
        return score * 100000 - side
    }

    /** 自己可点，或者往上 6 层里有可点的容器。 */
    private fun clickableish(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable) return true
        var n = node.parent
        var hops = 0
        while (n != null && hops < 6) {
            if (n.isClickable) return true
            n = n.parent
            hops++
        }
        return false
    }

    private fun findById(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? {
        val key = id.trim()
        if (key.isEmpty()) return null
        // 简写（不带包名）时按后缀比对：`btn` 命中 `com.tencent.mm:id/btn`
        val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(key) }.getOrNull().orEmpty()
        if (nodes.isNotEmpty()) return nodes.first()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600) {
            val n = queue.removeFirst()
            visited++
            val vid = n.viewIdResourceName
            if (vid != null && (vid == key || vid.endsWith(":id/" + key) || vid.endsWith("/" + key))) return n
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600) {
            val n = queue.removeFirst()
            visited++
            if (n.isEditable && n.isVisibleToUser) return n
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > 40 || out.size > 400) return
        val t = node.text?.toString().orEmpty()
        val d = node.contentDescription?.toString().orEmpty()
        if (t.isNotBlank()) out.add(t)
        if (d.isNotBlank() && d != t) out.add(d)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out, depth + 1) }
        }
    }

    // ────────────────────────── 点 / 手势 ──────────────────────────

    /** 直接 ACTION_CLICK；点不动回 null（交给上层退化成按坐标点）。 */
    private fun clickNode(node: AccessibilityNodeInfo): Boolean? {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 10) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
            hops++
        }
        return null
    }

    /** 退路：点在控件中心（有些自定义控件只认触摸）。 */
    private fun tapCenter(node: AccessibilityNodeInfo, timeoutMs: Long): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        return gestureTap(r.exactCenterX(), r.exactCenterY(), timeoutMs)
    }

    private fun gestureTap(x: Float, y: Float, timeoutMs: Long): Boolean {
        // 只 moveTo 的路径在部分 ROM 上被判成空路径，加一个 1px 的 lineTo 更稳
        val path = Path().apply { moveTo(x, y); lineTo(x + 1f, y) }
        return dispatch(path, 40L, timeoutMs)
    }

    private fun dispatch(path: Path, durationMs: Long, timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        val result = booleanArrayOf(false)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(20L)))
            .build()
        val ok = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    result[0] = true
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    latch.countDown()
                }
            }, null)
        }.getOrDefault(false)
        if (!ok) return false
        latch.await(timeoutMs.coerceIn(500L, 8000L), TimeUnit.MILLISECONDS)
        return result[0]
    }

    companion object {
        @Volatile
        private var inst: AgentA11yService? = null

        /** 服务已经连着（本次运行内）。 */
        fun connected(): Boolean = inst != null

        /**
         * 系统里这个服务**是不是开着**（读系统设置，比 [connected] 更可信：
         * 刚打开开关、服务还没连上时也能判对）。
         */
        fun enabled(ctx: Context): Boolean = runCatching {
            val flat = Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (flat.isBlank()) return false
            val want = ComponentName(ctx, AgentA11yService::class.java)
            val wantFlat = want.flattenToString()
            val wantShort = want.flattenToShortString()
            flat.split(':').any {
                it.equals(wantFlat, true) || it.equals(wantShort, true)
            }
        }.getOrDefault(false)

        /** 拿服务实例（没连接就 null，调用方据此回「去开启」）。 */
        fun get(): AgentA11yService? = inst

        /** 当前系统给这个服务的能力位（自检页显示用；真机上一眼看出有没有「执行手势」）。 */
        fun capabilitiesNow(): Int = runCatching { inst?.serviceInfo?.capabilities ?: -1 }.getOrDefault(-1)

        /** 有没有「执行手势」这一位（`CAPABILITY_CAN_PERFORM_GESTURES`）。 */
        fun canGestureNow(): Boolean =
            (capabilitiesNow() and AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES) != 0

        /** 跳系统无障碍设置页。 */
        fun settingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
