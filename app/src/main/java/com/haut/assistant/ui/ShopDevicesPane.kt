package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 一家店的设备列表。仿胖乖 App「店铺详情」页。
 *
 * ## 布局
 *
 * ```
 * ┌──────────────────────────────────┐
 * │ 河南工业大学-吹风机               │
 * │ 距您 1.28km · 空闲 50/50          │
 * │                                  │
 * │ [洗衣] [烘干] [洗鞋] [吹风]       │ ← 上方分类
 * │                                  │
 * │ ┌──────┬───────────────────────┐ │
 * │ │ 全部  │ ● 空闲   B01栋1楼南    │ │
 * │ │ B01  │ ● 使用中 B01栋1楼北    │ │ ← 左区域 / 右设备
 * │ │ B02  │ ● 未知   A04N6楼热水   │ │
 * │ └──────┴───────────────────────┘ │
 * │                                  │
 * │ 第 1/8 页          [上一页][下一页]│
 * └──────────────────────────────────┘
 * ```
 *
 * ## 状态三态色
 *
 * | 颜色 | 含义 | 判据 |
 * | --- | --- | --- |
 * | 绿 | 空闲 | `deviceWorkStatus == 10` |
 * | 橙 | 使用中 | `20 / 21 / 30`，带「剩 N 分钟」 |
 * | **灰** | **未知** | 其它值 |
 *
 * 灰色那档是关键：老式刷卡机不上报状态，`deviceWorkStatus` 是个没见过的值。
 * **拿橙色画「未知」会让用户以为有人在用、白等** —— 不知道就画灰。
 *
 * ## 为什么不用 LazyColumn 装两栏
 *
 * 左栏是固定的几个区域名、右栏是设备列表，两栏要一起滚。用 `Row` + 两边各自
 * `LazyColumn` 会出现「左栏滚到底、右栏才滚一半」的错位。所以整页一个
 * `LazyColumn`，每行是一个设备，左栏用固定宽度的 `Box` 对齐 —— 行多了自动滚。
 */
@Composable
fun ShopDevicesPane(
    shopName: String,
    meta: String,
    groups: Map<String, List<TabDevice>>,
    onBack: () -> Unit
) {
    val freeColor = Color(0xFF22A05A)      // 绿
    val busyColor = Color(0xFFE88A2A)      // 橙
    val unknownColor = Color(0xFF969CA8)   // 灰

    // 分类：只留有设备的那几类
    val tabs = remember(groups) { groups.keys.toList() }
    var selTab by remember { mutableStateOf(tabs.firstOrNull().orEmpty()) }

    // 区域：从当前分类的设备名里抠
    val regions = remember(groups, selTab) {
        val pool = groups[selTab].orEmpty()
        val set = LinkedHashSet<String>()
        for (d in pool) set.add(regionOf(d.name))
        listOf("全部") + set.sorted()
    }
    var selRegion by remember(groups, selTab) { mutableStateOf("全部") }
    var page by remember(groups, selTab, selRegion) { mutableIntStateOf(1) }

    val pool = groups[selTab].orEmpty()
    val filtered = remember(pool, selRegion) {
        if (selRegion == "全部") pool else pool.filter { regionOf(it.name) == selRegion }
    }
    val per = 20
    val pages = maxOf(1, (filtered.size + per - 1) / per)
    val safePage = page.coerceIn(1, pages)
    val shown = filtered.drop((safePage - 1) * per).take(per)

    val totalFree = filtered.count { it.free }

    // 盯单台机器（2026-12-14）：记下名字，从「使用中」变「空闲」时发一条消息。
    // 只在进程活着时有效 —— 真正的后台盯守要协议，这里不假装有。
    val wasFree = remember { mutableMapOf<String, Boolean>() }

    // 「设备空出来了」提醒（2026-12-08）：只在进程活着时有基线，见 PangAlerts 的说明。
    // 用全部设备（不是当前筛选/分页后的那一屏）算，翻页、切分类都不会误报。
    val allDevices = remember(groups) { groups.values.flatten() }
    val allFree = remember(groups) { allDevices.count { it.free } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var watching by remember { mutableStateOf(WatchDesk.names(ctx)) }
    androidx.compose.runtime.LaunchedEffect(groups) {
        runCatching {
            com.haut.assistant.notify.PangAlerts.onDevices(
                ctx, shopName, allFree, allDevices.size
            )
        }
    }

    androidx.compose.runtime.LaunchedEffect(groups) {
        runCatching {
            for (d in allDevices) {
                val key = WatchDesk.key(shopName, d.name)
                val before = wasFree[key]
                wasFree[key] = d.free
                if (before == false && d.free && WatchDesk.names(ctx).contains(key)) {
                    com.haut.assistant.notify.MessageStore.post(
                        ctx,
                        com.haut.assistant.notify.MessageFeed.Kind.UTILITY,
                        "洗衣机空了",
                        "${d.name} 刚空出来，去胖乖里约。",
                        "pangguai"
                    )
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        // ── 头部 ──
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    shopName.ifBlank { "店铺" },
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ── 上方分类 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (tab in tabs) {
                FilterChip(
                    selected = tab == selTab,
                    onClick = { selTab = tab; selRegion = "全部"; page = 1 },
                    label = { Text(tab) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // ── 左区域 + 右设备 ──
        Row(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            // 左栏
            Column(
                Modifier
                    .width(96.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .padding(vertical = 6.dp)
            ) {
                for (rg in regions) {
                    val on = rg == selRegion
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                            .background(
                                if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { selRegion = rg; page = 1 }
                            .padding(horizontal = 8.dp, vertical = 9.dp)
                    ) {
                        Text(
                            rg,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (on) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 右栏
            LazyColumn(Modifier.weight(1f)) {
                items(shown) { d ->
                    val col = when {
                        d.free -> freeColor
                        d.state.contains("未知") -> unknownColor
                        else -> busyColor
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                d.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(7.dp).background(col, CircleShape)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            d.state,
                            style = MaterialTheme.typography.bodySmall,
                            color = col,
                            maxLines = 1
                        )
                        if (!d.free) {
                            val key = WatchDesk.key(shopName, d.name)
                            TextButton(
                                onClick = {
                                    WatchDesk.toggle(ctx, key)
                                    watching = WatchDesk.names(ctx)
                                    com.haut.assistant.notify.MessageStore.post(
                                        ctx,
                                        com.haut.assistant.notify.MessageFeed.Kind.SYSTEM,
                                        if (watching.contains(key)) "已盯上这台" else "不再盯这台",
                                        d.name,
                                        "pangguai"
                                    )
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                            ) {
                                Text(
                                    if (watching.contains(key)) "已预约" else "预约",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
                if (shown.isEmpty()) {
                    item {
                        Text(
                            "这个区域暂时没有设备",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }

        // ── 底部：页码 + 翻页 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "第 $safePage/$pages 页 · 共 ${filtered.size} 台，空闲 $totalFree 台",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { if (safePage > 1) page = safePage - 1 },
                enabled = safePage > 1
            ) { Text("上一页") }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(
                onClick = { if (safePage < pages) page = safePage + 1 },
                enabled = safePage < pages
            ) { Text("下一页") }
        }
    }
}

/** 一台设备在界面上的样子。 */
data class TabDevice(
    val name: String,
    val state: String,
    val free: Boolean,
)

/**
 * 从设备名抠区域。和 bot 侧 `device_card.region_of` 同一套规则。
 *
 * ```
 * B01公寓1号机  → B01公寓
 * B01洗鞋机     → B01
 * B01栋1楼南    → B01栋
 * 博士公寓21楼热水 → 博士公寓
 * ```
 */
fun regionOf(name: String): String {
    val s = name.trim()
    if (s.isEmpty()) return "其它"

    Regex("^([A-Za-z]?\\d*\\s*[栋幢]?\\s*(?:公寓|号楼|栋|幢|楼|区|苑|园))")
        .find(s)?.let { return it.value.replace(" ", "") }

    Regex("^([A-Za-z]{1,3}\\d{1,3})").find(s)?.let { return it.groupValues[1] }

    Regex("^([\\u4e00-\\u9fa5]{2,6})").find(s)?.let { return it.groupValues[1] }

    return "其它"
}

/**
 * `deviceWorkStatus` → 界面文字。
 *
 * **10 = 空闲**（抓包对照 App 界面确认）。`20/21/30` 归成「使用中」，
 * 其它一律「未知」—— **不拿「使用中」去填不知道的值**。
 */
fun deviceStateText(status: Int, endTime: String): String = when (status) {
    10 -> "空闲"
    20, 21, 30 -> if (endTime.isNotBlank()) "使用中（剩 $endTime）" else "使用中"
    else -> "未知"
}

/**
 * 「盯这台机器」的名单。
 *
 * 存的是「店铺 + 设备名」拼成的键 —— 接口回包里设备名就够定位，
 * 不编一个假的 machineId 去调详情接口。
 */
internal object WatchDesk {
    private const val PREF = "pg_watch"
    fun key(shop: String, name: String): String = shop.trim() + "|" + name.trim()
    fun names(ctx: android.content.Context): Set<String> =
        com.haut.assistant.data.prefs.Prefs.raw(ctx).getStringSet(PREF, emptySet()).orEmpty()
    fun toggle(ctx: android.content.Context, key: String) {
        val now = names(ctx).toMutableSet()
        if (!now.add(key)) now.remove(key)
        com.haut.assistant.data.prefs.Prefs.raw(ctx).edit().putStringSet(PREF, now).apply()
    }
}
