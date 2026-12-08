package com.haut.assistant.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * **顶部小导航栏（像浏览器标签页那种）**（2026-12-01 用户要求）。
 *
 * 用户原话：「重构带子底部导航栏页面布局，类似更多、设置、学习通签到、闪动校园等；
 * **不再用子底部导航栏，而是改成顶部小导航栏切换功能，类似浏览器**。」
 *
 * ## 样子与理由
 * - 一条 40dp 高的**胶囊行**，横向可滚（`LazyRow`），选项多也不会挤成蚂蚁；
 * - 选中那颗 = 主色底 + 白字；未选中 = 透明底 + 次要字色；
 * - 只有**一行字**，没有图标：子分页在这一页里是"换个视角看同一件事"，
 *   图标只会让一排窄格子更挤、读屏也多念一遍；
 * - 位置：页面标题栏**下面**，跟着内容一起不滚（页面自己把它摆在顶部的固定位置）。
 *
 * ## 底部内边距的旧规则怎么办
 * 原来子栏在底部时，还要算计"谁出系统手势条的内边距"（见 `MoreScreen` 里那段注释）。
 * 挪到顶部以后**这件事不存在了**：底部内边距只由主栏或页面自己负责，别再传 insets。
 *
 * 读屏：整行 `semantics { }` 里每颗都会报"已选中/未选中"，标签就是 `labels[i]`。
 */
@Composable
fun TopTabBar(
    labels: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "分页"
) {
    if (labels.isEmpty()) return
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        // 居中（2026-12-01 用户要求）：格子少时摆中间，多了仍然可以横向滚
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(labels) { i, label ->
            val isOn = i == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (isOn) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                    .clickable { onPick(i) }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .semantics {
                        contentDescription = title + "：" + label
                        // 用 this. 前缀：不然会解析到函数参数 selected（Int），编译报「val 不能重新赋值」
                        this.selected = isOn
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isOn) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
