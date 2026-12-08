package com.haut.assistant.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * **只在 debug 包里生效的测试钩子**（2026-12-02）。
 *
 * 真机上没法用 adb 往输入框打字（中文输入法会把 `input text` 吃进候选栏），
 * 于是「排队/插队」这条 UI 路径造不出来。这里给接收器一个口子：广播塞两条假排队，
 * 界面按正常逻辑显示队列条与管理面板，用来验证「插队/删除」不再闪退。
 *
 * release 包里 `BuildConfig.DEBUG` 为 false，接收器直接返回，**这个口子等于不存在**。
 */
object DebugHooks {
    /**
     * 待塞进队列的文本（界面消费后清空）。
     *
     * **必须是 Compose 的 state**：普通 `@Volatile var` 在组合里读不到变化，
     * `LaunchedEffect(queueText)` 不会重跑（2026-12-02 真机踩到：广播收下了但界面没反应）。
     */
    var queueText by androidx.compose.runtime.mutableStateOf<String?>(null)
}
