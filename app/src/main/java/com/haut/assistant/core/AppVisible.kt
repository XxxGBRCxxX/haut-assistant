package com.haut.assistant.core

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * **应用在前台还是后台**（2026-12-01 用户要求）。
 *
 * 用户原话：「仅当软件不在前台时显示步骤弹窗」。要判这件事，只能由 Activity 的生命周期说话：
 * 用 [Application.ActivityLifecycleCallbacks] 数一下「有几个 Activity 已经 start 还没 stop」，
 * `> 0` 就是前台。比 `ActivityManager.getRunningAppProcesses()` 可靠（新系统上那个经常返回空），
 * 也不引入 lifecycle 依赖。
 *
 * ## 三条纪律
 * 1. **只用 onStart / onStop 数**：`onResume/onPause` 在弹窗、分屏、权限页上会抖，
 *    「开了个系统权限页」不该被当成「退到后台了」；
 * 2. **计数不会变负**：Activity 被系统直接杀掉时不保证回调，所以 `--` 里夹一下；
 * 3. **只在主线程读写**：所有回调本来就在主线程，加 `@Volatile` 是给别的线程读着方便。
 */
object AppVisible {

    @Volatile
    var inForeground: Boolean = false
        private set

    /**
     * **是不是处在分屏 / 小窗里**（2026-12-02 用户截图：四个窗口并排时，HUD 该出来）。
     *
     * 分屏时两个 Activity 都算「已启动」（inForeground 为 true），只按前后台判断会把
     * 浮窗藏起来 —— 可用户这会儿明明在看别的应用。由 MainActivity 的
     * `onMultiWindowModeChanged`/[setMultiWindow] 维护。
     */
    @Volatile
    var multiWindow: Boolean = false
        private set

    /** MainActivity 在 onMultiWindowModeChanged / onCreate 里调。 */
    fun setMultiWindow(v: Boolean) {
        if (multiWindow == v) return
        multiWindow = v
        notifyChanged()
    }

    /** 前后台变化监听（2026-12-02）：浮窗要在**切换的瞬间**反应，不靠 500ms 轮询。 */
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }

    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    private fun notifyChanged() {
        for (l in listeners) runCatching { l() }
    }

    private var started = 0

    /** 在 [GongdaApp.onCreate] 里调一次。 */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                started++
                inForeground = true
                notifyChanged()
            }

            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                inForeground = started > 0
                notifyChanged()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
