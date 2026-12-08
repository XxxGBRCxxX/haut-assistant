package com.haut.assistant.lib

/**
 * 图书馆里面那几层「返回上级」该回哪儿（用户 m17354 第 3 项）。
 *
 * ## 为什么要单独一个纯逻辑类
 * 图书馆这一页本身是一级标签，它里面的子页（智能图书馆 / 图书检索 / 预约）与
 * 更里面的「预约 · 我的」「预约 · 空间」都**不是路由**——它们是页内状态，
 * 压进返回栈会让「返回」一次只退半层，用户按三四次才出得去。所以这三级
 * 的高低关系只能自己算：算错了表现为「返回上级没反应」或者「一下退到底」。
 *
 * 把这一步做成纯函数，就能在单测里把每一层都钉住（`LibNavTest`）。
 *
 * ## 层级（上面那格是下面那格的上级）
 * ```
 * 智慧图书馆 / 图书检索 / 预约 / 预约助手 / 我的   ← 图书馆那一页**底部**那条导航（五格）
 *   └ 预约 · 座位 / 预约 · 空间                  ← 二级（只有「预约」这一格里面还有）
 * ```
 * 到顶之后再按返回，就交还给「进图书馆之前停在哪一格」（见
 * `com.haut.assistant.ui.Shell` 里的 `libReturnTab`）。
 *
 * 2026-10-15 用户把「我的」从「预约」里面那一层提到了底部导航，所以 `Step.mine` 现在恒为
 * false（这一格本身还在，是为了不让 `LibNavTest` 与 `RootViewModel.libUp` 的调用点跟着改口径）。
 */
object LibNav {

    /** 子页在底部那条导航里的位置，与 `ui/lib/LibHomeScreen.kt` 的 `SUB_TITLES` 同序。 */
    const val SMART = 0
    const val SEARCH = 1
    const val BOOK = 2

    /**
     * 预约助手（用户 2026-10-15 新加的一格：排在「预约」右边、「我的」左边）。
     *
     * 它自己那一页只读本机偏好里那几条计划（`assistant/BookPlan.kt`），
     * **不压路由**，所以与其它几格一样只是 [LibNav] 里的一个下标。
     */
    const val ASSISTANT = 3

    /** 我的（预约与空间都在这儿看、也在这儿签到/签退） */
    const val MINE = 4

    /**
     * 一次「上/下」之后页面该停在哪。
     *
     * @param sub 停在哪个子页（[SMART] / [SEARCH] / [BOOK]）
     * @param mine 「预约」里要不要停在「我的」
     * @param rooms 「预约」里要不要停在「空间」
     * @param exit 图书馆这一层已经到顶，调用方该把整页交还给进来之前那个一级标签
     */
    data class Step(val sub: Int, val mine: Boolean, val rooms: Boolean, val exit: Boolean)

    /**
     * 返回上级。
     *
     * 顺序是**先退最里面那层**：在「我的」或「空间」上按返回，退回「预约」本身
     * （不是直接跳到智能图书馆）；在「图书检索」上按返回回到智能图书馆；
     * 已经在智能图书馆上才是 [Step.exit]。
     */
    fun back(sub: Int, mine: Boolean, rooms: Boolean): Step = when {
        sub == BOOK && mine -> Step(BOOK, false, false, false)
        sub == BOOK && rooms -> Step(BOOK, false, false, false)
        sub != SMART -> Step(SMART, false, false, false)
        else -> Step(SMART, false, false, true)
    }

    /**
     * 用户在一级 TabRow 上点了某一格。
     *
     * 换子页时把「预约」里那两层的选择收掉：再回到「预约」应当看到它自己的开头
     * （座位 / 空间那一层），而不是上次停在「我的」。
     */
    fun openSub(sub: Int): Step = Step(sub, false, false, false)

    /** 越界的子页下标一律当第一格处理，免得 `when (sub)` 走进不存在的分支。 */
    fun saneSub(sub: Int): Int = if (sub in SMART..MINE) sub else SMART
}
