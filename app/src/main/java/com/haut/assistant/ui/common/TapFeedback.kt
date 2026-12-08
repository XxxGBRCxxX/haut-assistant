package com.haut.assistant.ui.common

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * 按下去那一下的反馈（用户 2026-10-18 的「点击动画」）。
 *
 * ## 为什么要有这个件
 * 编辑器里带涟漪（ripple）的控件本来就是动的 —— `Modifier.clickable` 与 Material 的
 * `Button` / `Card` / `NavigationBarItem` 按下时会从手指那儿漾开一圈。真正「按下去像没按」
 * 的是那几处**纯自绘的卡片与整行**：它们的可点区就是一块自己画的圆角矩形，
 * 按下去只有系统默认的一点涟漪（甚至没有），手指落上去时界面一点反应都没有。
 *
 * 所以这里补的是**按下缩放**这一种反馈：[PRESS_SCALE] 的缩放 + 一点透明度，
 * 手指落下就压到 0.97、抬起或滑开就弹回来。
 *
 * ## 三条用法规矩
 * 1. **只用在没有涟漪的地方**（见上面那段）。已经有涟漪的按钮上再叠这一层，
 *    读起来就是「既按下去又冒圈」两套反馈打架 —— 全工程凡是 `Button` / `TextButton` /
 *    `IconButton` / `FilterChip` / `Switch` / `NavigationBarItem` 一律**不要**用它。
 * 2. 它**自己就是那个可点修饰符**：用了它就别再 `.clickable`（两个叠着会各点一次，
 *    而且涟漪又回来了）。用法与 `clickable` 一模一样，`onClick` 就是原来那一份。
 * 3. 动画**走 `graphicsLayer` / `scale` 的绘制层，不动布局** —— 缩放不会把旁边的东西挤走，
 *    列表里也不会重排。这一条是硬要求，见 [gdPressable] 的 KDoc。
 *
 * ## 没验的东西（如实说）
 * - 「系统设置里关掉动画 / 把动画缩放调成 0」这一档**没在设备上验过**：
 *   Compose 的 `animateFloatAsState` 在动画器时长为 0 时是直接跳到终值，
 *   理论上不会卡住（也不会有一段永远停在 0.97 的中间态），但这只是看代码的判断。
 * - TalkBack 只走了 semantics（[gdPressable] 里挂了 `role` 与 `onClick`），
 *   **没在开着 TalkBack 的真机或模拟器上点过**。
 * - **没有 `focusable()`**（`Modifier.clickable` 是带的）：本工程现有的可点控件
 *   一处都没接键盘焦点（搜不到 `focusable` / `FocusRequester`），
 *   这一版也不引 —— 也就是说手柄 / 遥控器 / 键盘 Tab 走到这几处时焦点不会停上来。
 *   以后要接，在这一条里加一行 `focusable()` 即可（触屏行为一个字不用改）。
 *
 * ## 滚动列表里的表现
 * 它接的是 `detectTapGestures` 那一套：手指按住后一拖，手势会被外面的可滚动容器
 * 抢走，本节点收到取消、`tryAwaitRelease` 返回 false，于是**缩放立刻弹回**，
 * 不会发生「滑完列表还留着一行是小的」。代价是按住起滑的那一瞬会看到一点缩放，
 * 这与 Material 的涟漪是同一档表现。
 */
private const val PRESS_SCALE = 0.97f

/** 按下时压到多实。刻意只淡一点点（1 → 0.94）—— 卡片上压半透明会显得像禁用。 */
private const val PRESS_ALPHA = 0.94f

/** 按下去用多久。短于 100 毫秒眼睛追不上，长于 150 毫秒就显得「这个应用有点卡」。 */
private const val PRESS_DOWN_MS = 110

/** 弹回来用多久。比按下去略长一点，收尾才不显得突兀。 */
private const val PRESS_UP_MS = 160

/**
 * 一个**只做按下反馈、不带涟漪**的可点修饰符。
 *
 * 用法与 `Modifier.clickable` 相同：
 *
 * ```
 * Card(modifier = Modifier.fillMaxWidth().gdPressable(onClick = entry.onClick)) { … }
 * ```
 *
 * ## 为什么不用 `clickable` 加一个 `interactionSource`
 * `Modifier.clickable(interactionSource = …)` 拿到的按压信号是**涟漪那一套**的副产物：
 * 它要求调用方自己 `remember { MutableInteractionSource() }`，再
 * `collectIsPressedAsState()`。这条路能用，但每个调用点都要多写三行样板，
 * 而且**涟漪还在**（`clickable` 默认就带），与「不要两套反馈打架」直接冲突。
 * 自己接指针手势反而只有一处实现、一处口径，也不会顺手把涟漪带回来。
 *
 * ## 手势与无障碍
 * - 指针：`detectTapGestures` 的 `onPress` 管按下与抬手（`tryAwaitRelease` 为 false
 *   就是手指滑出了控件，这时**照样弹回来**），`onTap` 才真的调 [action]。
 *   所以「按下去又滑开」不会误触发，这一点与 `clickable` 一致。
 * - 无障碍：挂了 `role = [Role.Button]` 与 `onClick` 语义动作，读屏软件的「双击激活」
 *   与键盘 / 开关控制的「点击」都走 `action` 这一份。
 * - **不做长按**：这三处调用点都没有长按动作（有长按的地方请照旧用 `clickable` 的
 *   `onLongClick`），少一个参数就少一处写错的机会。
 *
 * ## 为什么用两层修饰符
 * 缩放与透明度都画在 [graphicsLayer] 上（**绘制层**，不动测量结果）：旁边的东西不会
 * 因为手指按下就被挤走，列表也不会重排。`scale` 与 `graphicsLayer` 在这里是等价的
 * 省写，用 `scale` 只是因为它读起来就是「按下去缩小」。
 *
 * 形参叫 `action` 而对外叫 `onClick`：`semantics` 里那个 `onClick` 属性与它同名，
 * 同名的话里面那一句得靠 `this.` 才分得清，读的人容易看错。对外仍是 `onClick`。
 */
@Composable
fun Modifier.gdPressable(onClick: () -> Unit): Modifier {
    // 手势回调在 pointerInput 的协程里活很久，直接捕获 action 会一直用最初那一份 lambda；
    // 它每次重组都可能换成新的（闭包里的参数变了），所以过一层 rememberUpdatedState。
    val action = onClick
    val current by rememberUpdatedState(action)
    var pressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESS_SCALE else 1f,
        animationSpec = tween(
            durationMillis = if (pressed) PRESS_DOWN_MS else PRESS_UP_MS,
            easing = FastOutSlowInEasing
        ),
        label = "pressScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed) PRESS_ALPHA else 1f,
        animationSpec = tween(
            durationMillis = if (pressed) PRESS_DOWN_MS else PRESS_UP_MS,
            easing = FastOutSlowInEasing
        ),
        label = "pressAlpha"
    )

    return this
        .scale(scale)
        .graphicsLayer { this.alpha = alpha }
        .pointerInput(Unit) {
            detectTapGestures(
                // 参数是手指按下那一点（这里用不着），下面那个 tryAwaitRelease 是
                // PressGestureScope 上的挂起函数，抬手与滑出去都会让它返回
                onPress = { _ ->
                    pressed = true
                    tryAwaitRelease()
                    // 抬手与「滑出去」两条路都回到原样，所以不看 tryAwaitRelease 的返回值
                    pressed = false
                },
                onTap = { current() }
            )
        }
        .semantics {
            role = Role.Button
            // 语义上的那个动作：读屏软件的「双击激活」走到这里，再回到手势那一份上。
            // 返回 true 表示这次点击我们已经接住了（没有抛给上层）。
            this.onClick(label = null, action = { current(); true })
        }
}
