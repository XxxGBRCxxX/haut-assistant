package com.haut.assistant.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateRegistry

/**
 * 二级页的「返回之后位置还在」那一层。
 *
 * ## 为什么必须有这一层
 * 本工程的路由在 `ui/Shell.kt` 里是 `AnimatedContent(targetState = nav.current)`。
 * 换页动画放完（140 毫秒）之后，**上一页整棵子树就被组合丢掉了**，回到上一级时
 * 它是重新进组合的。
 *
 * 注意 `remember` 与 `rememberSaveable` 在这里的表现**一模一样** —— 两者都会在
 * 离开组合时丢掉。原因在 `androidx.compose.runtime.saveable` 的实现里写着。
 * `rememberSaveable` 把值登记到当前那个 `SaveableStateRegistry`，而登记项在
 * `RememberObserver.onForgotten()` 里 `unregister()`（见 `RememberSaveable.kt` 的
 * `SaveableHolder.onForgotten`），`SaveableStateRegistryImpl.performSave()`
 * **只收还在册的登记项**（它从 `valueProviders` 现取，已经注销的那些看不见）。
 * 所以「在页面上把 `remember` 换成 `rememberSaveable` 就跨页活下来」这件事在本工程里
 * 不成立 —— 而且 `rememberScrollState()` 与 `rememberLazyListState()` 本来就是
 * `rememberSaveable` 写的（见 `foundation/Scroll.kt` 与 `foundation/lazy/LazyListState.kt`），
 * 页面上再包一层同样的东西不会有任何变化。
 *
 * 真正能跨过这一层的只有两样东西，`SaveableStateHolder` 与 ViewModel。这里用前者，
 * 因为它正是 Compose 为「返回栈里的页面」准备的那件工具
 * （`SaveableStateHolder` 的 KDoc 原话就是 keep the ui state like scroll position for
 * the currently not composed screens from the backstack）。
 *
 * ## 为什么把 holder 放在模块级单例里
 * holder 必须**活在页面组合之外**。放进页面里的话，页面一走它就跟着走，等于没放。
 * 放进 ViewModel 又要每个页面都拿得到 `vm`（好几个页面根本没有 `vm` 参数）。
 * 模块级单例只在进程活着的时候存在，符合「返回上一级位置还在」这件事的边界
 * —— 进程被杀之后回到顶部是对的，不该假装还记着。
 *
 * ## 怎么用
 * 页面根上一个 [PageScrollHost]，名字用**唯一**的常量，例如
 * `PageScrollHost("设置") { ... }`。名字撞了会直接抛
 * `Key xxx was used multiple times`（这一层自己查），
 * 所以千万别在同一个页面里写两个同名的 host。
 *
 * 里面不用改任何东西 —— 页面原有的 `rememberScrollState()` /
 * `rememberLazyListState()` 会自动被这一层收着，滚动位置、以及这一层里所有
 * `rememberSaveable` 记着的东西都跟着回来。
 *
 * ## 一页里换格（子导航）时那一格的位置
 * 上面这一层只在**整页离开组合**时存档，所以「同一页里点底下那条子导航换成另一格」
 * 那种换页**不归它管** —— 换格时被换下去的那一棵子树是真的被丢掉的，那一格滚到哪儿
 * 会回到顶部。要连这个一起留住，就在**每一格的内容上再各套一层**，名字用
 * 「页名 + 一格的名」这种带后缀的 key，例如
 * `PageScrollHost("更多.功能") { ... }` / `PageScrollHost("更多.账号") { ... }` /
 * `PageScrollHost("更多.设置") { ... }`（`ui/MoreScreen.kt` 就是这么摆的）。
 *
 * 两层并存是安全的，理由是这一层的重名查表（`living`）在每一个 holder 实例里各有一份，
 * 外层 `"更多"` 与内层 `"更多.功能"` 名字不一样、查的又是两张表，互不干扰；
 * 而且内层在换格那一刻就把那一格的存档写回了这个模块的字典，外层整页离开时保住的是那份。
 *
 * ⚠️ 唯一的硬要求是**名字不许重**：`check` 那一句会在同一个名字被摆两次时直接抛
 * `Key xxx was used multiple times`。所以「更多」那一格的设置页（它自己另有一层
 * `"设置"`）与本层写的 `"更多.设置"` 必须是两个名字，别图省事写成一样的。
 *
 * @param name 这一页在 holder 里的名字，全工程唯一。
 */
@Composable
fun PageScrollHost(name: String, content: @Composable () -> Unit) {
    RetainedPages.SaveableStateProvider(name, content)
}

/**
 * 全工程共用的那个 [SaveableStateHolder]。
 *
 * 库里的 `rememberSaveableStateHolder()` 只能**在组合里**建（它内部是
 * `rememberSaveable { SaveableStateHolderImpl() }`），而这一层要的 holder 恰恰必须
 * 活在页面组合之外，所以这里照着库里的 `SaveableStateHolderImpl` 自己写一份，
 * 只保留「按 key 存档、按 key 取回来」这一件事。
 *
 * 与库里那份唯一的差别是存档存在哪儿。库里那份存在自己的 `savedStates` 里、再靠
 * `performSave()` 交给上一层的 registry，所以上一层的组合一走它就没了；
 * 这里直接把这个对象自己的字典当存档，进程活着它就一直在。
 */
private object RetainedPages : SaveableStateHolder {

    /** 每个页面名一份存档。页面离开组合时写进来，回来时从这里恢复。 */
    private val savedStates = mutableMapOf<Any, Map<String, List<Any?>>>()

    /** 当前正摆着的那些页面，用来查重名。 */
    private val living = mutableSetOf<Any>()

    @Composable
    override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) {
        // 这里**故意不用** ReusableContent。它能让子树的 remember 值在换页动画期间
        // 活下来（看着很划算），代价是整棵子树只是被「停用」而不是丢掉 ——
        // 页面里那些正在跑的 LaunchedEffect 与 DisposableEffect 会跟着留在返回栈里
        // 继续跑（拉数据、开临时服务那些正好是它们）。用 Box 包一层就既给了
        // 子树一个能挂 DisposableEffect 的位置，又不改变任何生命周期。
        //
        // 这个 Box **什么都不做**（不 fillMaxSize、不设对齐、不加内边距），量到的尺寸
        // 原样透给子树 —— 页面排版一个像素都不变；「更多」页把整页嵌进自己一格时也靠这一点。
        Box {
            val registryHolder = remember(key) { RegistryHolder(key, savedStates) }
            // 这一句必须排在 content 前面，它给下面整棵子树的 rememberSaveable
            // 换上一个「按页存档」的登记处。
            CompositionLocalProvider(
                LocalSaveableStateRegistry provides registryHolder.registry,
                content = content
            )
            // 而这个 DisposableEffect 必须排在 content **后面**（库里那份也是这么写的）。
            // 组合丢东西的顺序是「后写的先收到 onForgotten」，排在后面才能保证
            // 子树里那些 rememberSaveable 还没注销、这一页的存档已经先写进 savedStates。
            DisposableEffect(Unit) {
                check(key !in living) { "Key $key was used multiple times" }
                // 这一次是重新摆出来的，把上一次剩下的那份存档清掉再说（它就是这次要用的）
                savedStates -= key
                living += key
                onDispose {
                    registryHolder.saveTo()
                    living -= key
                }
            }
        }
    }

    override fun removeState(key: Any) {
        savedStates -= key
    }

    /**
     * 一个页面的登记处。
     *
     * 它自己那个 [SaveableStateRegistry] 只服务这一页，恢复时读 [store] 里这一页的
     * 存档，丢掉时把这一页的存档写回 [store] —— 库里的 RegistryHolder 是同一套写法。
     *
     * @param store 全工程共用的那份存档字典（就是 [savedStates]）。
     */
    private class RegistryHolder(
        private val key: Any,
        private val store: MutableMap<Any, Map<String, List<Any?>>>
    ) {

        val registry: SaveableStateRegistry = SaveableStateRegistry(store[key]) { true }

        fun saveTo() {
            val savedData = registry.performSave()
            if (savedData.isEmpty()) {
                store -= key
            } else {
                store[key] = savedData
            }
        }
    }
}
