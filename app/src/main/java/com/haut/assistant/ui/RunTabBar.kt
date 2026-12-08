package com.haut.assistant.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow

/**
 * 校园跑的四个分页：账号 / 跑步 / 记录 / 自由跑。
 *
 * ## 为什么从「顶上一排 TabRow」换成「底下一条 NavigationBar」
 * 用户 2026-10-27 的原话：「将校园跑布局页改成和图书馆一样的底部导航栏」。
 * 图书馆那一页（`ui/lib/LibHomeScreen.kt` 的 [com.haut.assistant.ui.lib.LibSubBar]）用的就是
 * Material 3 的 [NavigationBar] + [NavigationBarItem]，五格卡在 Material 的硬上限上；
 * 这边四格同理，**不另造一套样式**，两页的底部栏在高度、图标尺寸、选中态上完全一致。
 *
 * ## 以前那条顶上的 TabRow 哪去了
 * 4.60.1 之前 [RunTabBar] 被摆在**滚动区里的第一行**，于是它跟着内容一起滚走；
 * 后来又补了一条摆到底部，界面上就同时有两条分页栏（顶上那条滚到上面去了）。
 * 现在这个文件只提供底部这一条，`RunScreen` 里滚动区那一处已经删掉。
 *
 * 图标只帮忙用眼睛认位置，读屏软件念的是 `label`。
 */
enum class RunTab(val label: String) {
    ACCOUNT("账号"),
    RUN("跑步"),
    RECORD("记录"),
    FREE("自由跑"),
    /** 日志：每次刷跑的结果 + 本周目标进度（2026-11-19 从全局导航挪进来） */
    LOG("日志")
}

/** 每格用哪颗图标（material-icons-extended 里取，`List` 那类已废弃的不用）。 */
private fun iconOf(t: RunTab): ImageVector = when (t) {
    RunTab.ACCOUNT -> Icons.Filled.AccountCircle
    RunTab.RUN -> Icons.Filled.DirectionsRun
    RunTab.RECORD -> Icons.Filled.History
    RunTab.FREE -> Icons.Filled.Timeline
    RunTab.LOG -> Icons.Filled.List
}

/**
 * 底部那条四格导航。选中状态与点击一律由调用方给，这一层自己不存状态。
 *
 * @param selected 当前页
 * @param onSelect 点某一格
 */
@Composable
fun RunTabBar(
    selected: RunTab,
    onSelect: (RunTab) -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") centeredRow: Boolean = true
) {
    // 2026-12-01 用户要求：顶部分页（像浏览器），不再用子底部导航栏
    com.haut.assistant.ui.common.TopTabBar(
        labels = RunTab.entries.map { it.label },
        selected = selected.ordinal,
        onPick = { idx -> RunTab.entries.getOrNull(idx)?.let(onSelect) },
        modifier = modifier,
        title = "校园跑分页"
    )
}
