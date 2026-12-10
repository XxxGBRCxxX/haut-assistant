package com.haut.assistant.ui

/**
 * 键盘弹起时，对话页该收多少东西。
 *
 * 判据只看「窗口高度」和「键盘是否弹出」，不看机型、不看方向 —— 方向已经体现在高度里：
 * 横屏手机大约 360dp 高，矮屏竖屏（360×640）约 640dp 高，常见竖屏 780~900dp。
 *
 * 两个阈值分开，是因为两种收紧的代价不一样：
 * - 收动作行（[compactInput]）只是把「智能搜索 / ＋ / 麦克风」藏起来，打字时本来也点不到；
 * - 收顶栏（[hideBar]）会把返回、会话列表、搜索一起藏起来，只在真挤不下时才做。
 *
 * 阈值是 2026-12-10 在模拟器上量出来的：横屏 360dp 高时两样都必须收才看得见对话；
 * 640dp 高时收动作行就够，顶栏留着更顺手。
 */
object InputFit {

    /** 低于这个高度（且键盘弹出）收掉动作行。 */
    const val COMPACT_MAX_DP = 640

    /** 低于这个高度（且键盘弹出）连顶栏一起收。 */
    const val HIDE_BAR_MAX_DP = 520

    fun compactInput(heightDp: Int, imeVisible: Boolean): Boolean = imeVisible && heightDp < COMPACT_MAX_DP

    fun hideBar(heightDp: Int, imeVisible: Boolean): Boolean = imeVisible && heightDp < HIDE_BAR_MAX_DP
}
