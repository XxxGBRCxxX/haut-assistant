package com.haut.assistant.ui.lib

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.lib.BookingArchive
import com.haut.assistant.lib.BookingClock
import com.haut.assistant.lib.BookingKind
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.SeatDraw
import com.haut.assistant.lib.SeatFilter
import com.haut.assistant.lib.SeatJson
import com.haut.assistant.lib.SeatPick
import com.haut.assistant.lib.SeatWindow
import com.haut.assistant.net.NetResult
import com.haut.assistant.seat.SeatReminder
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdInfoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 预约：座位、空间。以及它右边那一格「我的」（[LibMinePane]）。
 *
 * ## 与智慧空间综合平台的关系
 * 这里做的是**读 + 约**两件事，形状照抄学校那套平台（`wslib.haut.edu.cn`）：
 * 楼层 → 区域 → 座位图；空间按「空闲优先」列。
 *
 * **取消预约挂在「我的」那一格上**（[MineActionKind.CANCEL]，只给还没签到的那些）：
 * 座位调 `WslibApi.cancelSeat`、研讨间调 `WslibApi.cancelRoom`，按
 * [SeatJson.Booking.isRoom] 分（见 [callOp]）。原来挂这两个接口的「我的座位 / 我的空间」
 * 两段列表已经删掉（理由见 [LibMinePane] 的 KDoc），**别的页面到不了这两个接口**，
 * 要再开入口也请补在 [LibMinePane] 里。已经签到的那些反过来有「签退」
 * （[MineActionKind.SIGN_OFF]），那是结束这次使用，不是取消预约。
 *
 * ## 签到 / 签退 / 临时离开现在能在这一页里做了
 * 平台规定签到要在开始前 10 分钟到开始后 65 分钟内完成（不签到就释放）。2026-10-15
 * 把这四个写操作接上了（`WslibApi.signIn` / `signOff` / `leaveShort` / `leaveBack`），
 * 入口在底部导航那一格「我的」（[LibMinePane]）里 —— 那里本来就摊着「我的预约」，
 * 操作摆在它旁边最顺手。**请求失败一律照抄平台的原文**（见 [LibText.serverSaid]），
 * 一个字都不自己编：平台回什么，用户就看到什么。
 *
 * ## 「预约 / 我的」那条两格栏已经删掉了
 * 原来这一页里有一条只在「预约」格出现、写着「预约 / 我的」的两格栏（`BookNavBar`）；
 * 现在「我的」是**底部导航里独立的一格**（`LibNav.MINE`），所以那条栏整块删掉，
 * 这一页只留「座位 / 空间」这一组切换。返回口径不变，仍由 `vm.libUp()` 走 `LibNav.back`。
 */
@Composable
fun LibBookPane(vm: RootViewModel) {
    Column(Modifier.fillMaxSize()) {
        if (!vm.lib.wslib.isLoggedIn()) {
            Text(
                "还没登录智慧空间",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        LibBookWhatSection(vm)
    }
}

@Composable
private fun LibBookWhatSection(vm: RootViewModel) {
    val rooms = vm.ui.libRooms
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = !rooms, onClick = { vm.ui.libRooms = false }, label = { Text("座位") })
            FilterChip(selected = rooms, onClick = { vm.ui.libRooms = true }, label = { Text("空间") })
        }
        if (rooms) LibRoomSection(vm) else LibSeatSection(vm)
    }
}

// ------------------------------------------------------------------ 座位

/**
 * 座位预约。
 *
 * 筛选分三级：馆舍 → 楼层 → 区域，再定约多久。**每一级都能折**（用户要求：子项能折、
 * 整块也能折）——五组筛选全摊开要占满一屏，座位反而看不见了。右上角那颗「刷新」
 * 是重取这一屏（区域数、可约数都是活的，跳出去一趟回来数就变了）。
 *
 * 座位图右下角还叠着一颗写着「随机」的圆按钮（[RandomBookFab]）：点开先设约多久，确定之后
 * **从下到上**挑一个此刻能约的座位，选中就提交一次。**它不另开一套挑选逻辑** —— 区域与时段
 * 来自这一页现成的 `slots`（`seatPlan` + `defaultTime` 算出来的那一份），区域之间的次序用
 * [SeatFilter.floorOf] 读层号，座位那一层整份交给 [SeatDraw.candidates]。
 */
@Composable
private fun LibSeatSection(vm: RootViewModel) {
    // 用户 m19225 要「支持多项筛选」：所以不再是馆舍/楼层/区域三级单选，而是一个
    // [SeatFilter.Query] —— 馆舍、楼层、方位、区域四个维度都能多选（维度之间「与」、
    // 同一维度里多选是「或」），连坐档位（1 / 2 / 3 / 最多 4）也在这份筛选里。
    var q by remember { mutableStateOf(SeatFilter.Query()) }
    var hours by remember { mutableStateOf(2) }
    var onlyCan by remember { mutableStateOf(true) }
    var filtersOpen by remember { mutableStateOf(true) }
    var openPlace by remember { mutableStateOf(true) }
    var openLayer by remember { mutableStateOf(true) }
    var openRegion by remember { mutableStateOf(true) }
    var openWant by remember { mutableStateOf(true) }
    var openTime by remember { mutableStateOf(true) }
    var nonce by remember { mutableStateOf(0) }

    LibAsync(key = "seat-plan-$nonce", note = "正在取馆舍、楼层与区域", load = {
        withContext(Dispatchers.IO) { seatPlan(vm) }
    }) { plan ->
        // hits = 筛选命中的区域（画 chips、说「命中几个」用）；loaded = 真正要拉座位的区域。
        // 为什么后者另有上限：平台一次只认一个区域的座位图，而一个区域就有六万多字节
        // （`SeatFilter.MAX_MERGE_REGIONS` 的头注里写着实测数）。
        val hits = remember(plan, q) { SeatFilter.pick(plan.regions, plan.layers, q) }
        // 一个维度都没挑就什么都不拉：`toLoad` 在空 Query 上会给出前四个区域
        // （40 个区域按层号排下来的头四个），那不是用户挑的，白拉四个区域
        // 六万多字节的座位图还容易让人以为「系统替我选了三层东书库北区」。
        val loaded = remember(plan, q) {
            if (q.touched == 0) emptyList() else SeatFilter.toLoad(plan.regions, plan.layers, q)
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { filtersOpen = !filtersOpen }) {
                    Text(if (filtersOpen) "收起筛选" else "筛选")
                }
                Text(
                    SeatFilter.summary(plan.regions, plan.layers, q),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { nonce++ }) { Text("刷新") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (filtersOpen) {
                // 用户 m19225：「优化预约的搜索栏 仅占屏幕的1/3 可滚动 可展开」。
                // 五组筛选全摊开能占满一屏多，所以：**展开时最多占屏幕三分之一**、里面
                // 自己滚动；收起时只留上面那一行摘要。高度用屏幕高度的三分之一算，
                // 不靠 BoxWithConstraints —— 里面套了 verticalScroll，子项拿到的高度约束
                // 是无限的，量出来的 maxHeight 没有意义。
                val screenH = LocalConfiguration.current.screenHeightDp.dp
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = screenH / 3)
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        LibFold("地点", open = openPlace, onToggle = { openPlace = !openPlace }) {
                            LibChips {
                                FilterChip(
                                    selected = q.buildings.isEmpty(),
                                    onClick = { q = q.copy(buildings = emptySet()) },
                                    label = { Text("全部") }
                                )
                                plan.buildings.forEach { b ->
                                    FilterChip(
                                        selected = b.id in q.buildings,
                                        onClick = { q = q.copy(buildings = flip(q.buildings, b.id)) },
                                        label = { Text(b.name) }
                                    )
                                }
                            }
                            if (plan.buildings.isEmpty()) {
                                Text(
                                    "服务器没给馆舍列表，只能按楼层挑。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            } else {
                                // 用户说的是「筛选嵩山路和莲花街」，但座位系统里只有这几个馆舍 ——
                                // 嵩山路是 OPAC 藏书地（书在那儿），不是座位馆舍。不编一个假筛选项，
                                // 也不假装没听懂：把两边的区别写在这儿。
                                Text(
                                    "座位只有服务器给的这几个馆舍。「嵩山路」是藏书书库（书在那边的架上），" +
                                        "不是座位馆舍，所以座位预约里没有它。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                        LibFold("楼层", open = openLayer, onToggle = { openLayer = !openLayer }) {
                            LibChips {
                                FilterChip(
                                    selected = q.layers.isEmpty(),
                                    onClick = { q = q.copy(layers = emptySet()) },
                                    label = { Text("全部") }
                                )
                                layerChoices(plan.regions, plan.layers).forEach { (id, floor) ->
                                    FilterChip(
                                        selected = id in q.layers,
                                        onClick = { q = q.copy(layers = flip(q.layers, id)) },
                                        label = { Text(floorChipText(floor)) }
                                    )
                                }
                            }
                        }
                        LibFold(
                            "区域",
                            open = openRegion,
                            onToggle = { openRegion = !openRegion },
                            sub = "命中 ${hits.size} / 共 ${plan.regions.size} 个"
                        ) {
                            LibChips {
                                Text("方位", style = MaterialTheme.typography.bodySmall)
                                SeatFilter.DIRECTIONS.forEach { d ->
                                    FilterChip(
                                        selected = d in q.dirs,
                                        onClick = { q = q.copy(dirs = flip(q.dirs, d)) },
                                        label = { Text(d) }
                                    )
                                }
                            }
                            LibChips {
                                hits.sortedByDescending { it.available }.forEach { r ->
                                    FilterChip(
                                        selected = r.id in q.regions,
                                        onClick = { q = q.copy(regions = flip(q.regions, r.id)) },
                                        label = { Text("${r.name}（${r.available}）") }
                                    )
                                }
                                if (hits.isEmpty()) {
                                    Text(
                                        "这几个条件凑不出区域，去掉一两个再试。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (loaded.size < hits.size) {
                                Text(
                                    "一次最多同时看 ${SeatFilter.MAX_MERGE_REGIONS} 个区域，先看可约数最多的那几个。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                        LibFold(
                            "连坐",
                            open = openWant,
                            onToggle = { openWant = !openWant },
                            sub = wantText(q.want)
                        ) {
                            LibChips {
                                WANT_CHOICES.forEach { n ->
                                    FilterChip(
                                        selected = q.want == n,
                                        onClick = { q = q.copy(want = n) },
                                        label = { Text(wantChip(n)) }
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (loaded.isEmpty()) {
                LibHint(
                    if (plan.regions.isEmpty()) "服务器没给区域列表，现在挑不了座位。"
                    else "先挑一个区域。区域名后面括号里是现在能约的座位数。"
                )
            } else {
                // 一次要看多个区域，就得每个区域各自的「今天几点开、几点关」——所以先逐区域问一次
                // defaultTime，再把各自算出来的时段交给下面的座位列表。不这么做的话，拿第一个
                // 区域的闭馆时间套给所有区域，别的区域就会拿到超出开放时间的时段（平台会回绝）。
                LibAsync(
                    key = "seat-time-${loaded.joinToString("-") { it.id.toString() }}-$nonce",
                    note = "正在看今天的可约时段",
                    load = {
                        withContext(Dispatchers.IO) {
                            // 每一处各自问一次，失败的那一处也带回来（下面按处显示）
                            NetResult.Ok(loaded.map { r -> r to vm.lib.wslib.defaultTime(r.id) })
                        }
                    }
                ) { asked ->
                    val slots = asked.mapNotNull { (r, res) ->
                        if (res !is NetResult.Ok) return@mapNotNull null
                        val start = res.data.startTime
                        val close = r.closeTime.ifBlank { res.data.endTime }
                        SeatSlot(
                            region = r,
                            date = SeatWindow.dateOf(res.data.startDate),
                            start = start,
                            close = close,
                            end = SeatWindow.endOf(start, hours, close),
                            blocks = q.want > 1 && r.continuity
                        )
                    }
                    if (slots.isEmpty()) {
                        LibHint("没问到这个区域今天几点开，点上面那个「刷新」再试一次。")
                    } else {
                        val head = slots.first()
                        val earliestClose = slots.minOf { it.close }
                        val sameClose = slots.all { it.close == earliestClose }
                        val gridOnly = slots.filter { !it.blocks && q.want > 1 }
                        Column(Modifier.fillMaxSize()) {
                            LibFold(
                                "约多久",
                                open = openTime,
                                onToggle = { openTime = !openTime },
                                sub = SeatWindow.label(
                                    head.date,
                                    head.start,
                                    SeatWindow.endOf(head.start, hours, earliestClose)
                                )
                            ) {
                                LibChips {
                                    SeatWindow.lengths(head.start, earliestClose).forEach { h ->
                                        FilterChip(
                                            selected = hours == h,
                                            onClick = { hours = h },
                                            label = { Text("$h 小时") }
                                        )
                                    }
                                }
                                if (!sameClose) {
                                    Text(
                                        "这几个区域的闭馆时间不一样，能约多久按最早关的那个算" +
                                            "（最早 $earliestClose）。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                            }
                            LibChips {
                                FilterChip(
                                    selected = onlyCan,
                                    onClick = { onlyCan = true },
                                    label = { Text("只看能约的") }
                                )
                                FilterChip(
                                    selected = !onlyCan,
                                    onClick = { onlyCan = false },
                                    label = { Text("全部座位") }
                                )
                            }
                            if (gridOnly.isNotEmpty()) {
                                Text(
                                    "这几处不支持连座预约，只画座位图：" +
                                        gridOnly.joinToString("、") { it.region.name },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                            // 座位列表与右下角那颗「随机」圆按钮叠在同一块里（叠法与「预约助手」
                            // 那一页那颗 + 一样：Box + align(BottomEnd)）。座位列表自己末尾留了
                            // RANDOM_FAB_ROOM 那么高的一段，最后一条不会被盖住。
                            Box(Modifier.fillMaxSize()) {
                                SeatResultList(
                                    vm = vm,
                                    slots = slots,
                                    want = q.want,
                                    onlyCan = onlyCan,
                                    reload = nonce,
                                    onReload = { nonce++ }
                                )
                                RandomBookFab(
                                    vm = vm,
                                    slots = slots,
                                    hours = hours,
                                    choices = SeatWindow.lengths(head.start, earliestClose),
                                    onHours = { hours = it },
                                    onReload = { nonce++ }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 一次取齐：馆舍 + 全部区域 + 「层属于哪个馆舍」。区域回包里只有 `layerId`，所以要多问两下。
 *
 * `internal` 是因为**从一本书去约座位**那一个弹窗（`ui/lib/LibBookSeatDialog.kt`）也要读
 * 同一份区域表：两处各拉一遍的话，「哪些区域能约」在两个地方可能不一样，用户会看到一个
 * 页面说能约、另一个页面说不能。
 */
internal fun seatPlan(vm: RootViewModel): NetResult<SeatPlan> {
    val b = vm.lib.wslib.buildings()
    // 失败要原样还回去（协变也救不了：List<建筑> 不是座位方案），见 NetResult.castFailure
    if (b !is NetResult.Ok) return b.castFailure()
    val r = vm.lib.wslib.regions()
    if (r !is NetResult.Ok) return r.castFailure()
    val map = mutableMapOf<Int, Int>()
    val layers = mutableListOf<SeatJson.Layer>()
    b.data.forEach { bd ->
        val ls = vm.lib.wslib.layers(bd.id)
        if (ls is NetResult.Ok) ls.data.forEach { l -> map[l.id] = bd.id; layers += l }
    }
    return NetResult.Ok(SeatPlan(b.data, r.data, map, layers))
}

internal data class SeatPlan(
    val buildings: List<SeatJson.Building>,
    val regions: List<SeatJson.Region>,
    /** layerId → buildingId（拼不出来的层就不在里面） */
    val layerBuilding: Map<Int, Int>,
    /** 服务器给的层（[SeatFilter] 从区域名认层数，认不出时拿它兜底） */
    val layers: List<SeatJson.Layer>
)

/** 多选 chips 都用这一颗：选着的再点一下就取消。 */
private fun <T> flip(set: Set<T>, v: T): Set<T> = if (v in set) set - v else set + v

/** 连坐档位：1 个就是座位图，2/3/4 是「找连着的座位」 */
private val WANT_CHOICES = listOf(1, 2, 3, 4)

private fun wantChip(n: Int): String = if (n >= 4) "最多 4 个" else "$n 个"

private fun wantText(n: Int): String = if (n <= 1) "只约一个座位" else "要 $n 个连着的"

/**
 * 楼层 chips 的候选：**出现在区域里的那些层**，按层数从小到大。
 *
 * 为什么从区域名认层数而不是直接信服务器的层名：筛座位时对得上的是区域，
 * 区域名里那个「三层」才和 `plan.regions` 对得上；区域名认不出时退回服务器的层名。
 */
private fun layerChoices(regions: List<SeatJson.Region>, layers: List<SeatJson.Layer>): List<Pair<Int, Int>> {
    val floorOfLayer = mutableMapOf<Int, Int>()
    regions.forEach { r ->
        val f = SeatFilter.floorOf(r.name)
        if (f > 0) floorOfLayer.putIfAbsent(r.layerId, f)
    }
    layers.forEach { l ->
        if (l.id !in floorOfLayer) {
            val f = SeatFilter.floorOf(l.name)
            if (f > 0) floorOfLayer[l.id] = f
        }
    }
    return floorOfLayer.entries.map { it.key to it.value }.sortedWith(compareBy({ it.second }, { it.first }))
}

private fun floorChipText(floor: Int): String = "$floor 层"

/**
 * 把座位提醒的账本对齐到服务器上**还活着**的那些座位预约，返回真正排上闹钟的条数。
 *
 * 只认座位（[SeatJson.Booking.isRoom] 为 false）：研讨间的规矩（要几个人、要不要签到）
 * 还没在真账号上验过，**没验过的事不假装**，所以研讨间一条提醒都不排，界面也不提它。
 *
 * `mybooking?bookingstatus=1` 是「已预约」那一档：签到过的、取消过的都不在里面，
 * 于是它们留在账本上的提醒会被 [SeatReminder.sync] 顺手摘掉。
 */
private suspend fun syncSeatReminders(vm: RootViewModel, ctx: Context): Int {
    val live = withContext(Dispatchers.IO) { vm.lib.wslib.mySeatBookings(1) }.valueOrNull().orEmpty()
    return withContext(Dispatchers.IO) { SeatReminder.sync(ctx, reminderItems(live, ctx)) }
}

/**
 * 约上座位之后：先从服务器把它找回来落账（[SeatReminder.put] 会立刻排一次闹钟 ——
 * 提前量比剩下的时间还长时，这一响就是「现在」），再把整体对一遍。
 *
 * 为什么要回头找一次：`addbooking` 的成功回包里虽然有 `bookingid`，但 [com.haut.assistant.lib.WslibApi.bookSeat]
 * 只把服务器那句话带回来（成功回的是「成功」两个字），**我们手里没有那个编号** ——
 * 那就去问服务器要，而不是自己编一个（编出来的编号排的提醒，取消时对不上号）。
 */
internal suspend fun afterSeatBooked(vm: RootViewModel, ctx: Context, seatName: String): Int {
    val live = withContext(Dispatchers.IO) { vm.lib.wslib.mySeatBookings(1) }.valueOrNull().orEmpty()
    val mine = live.firstOrNull { it.what.trim() == seatName.trim() }
    return withContext(Dispatchers.IO) {
        val at = mine?.let { SeatReminder.startAtOf(it.start) } ?: 0L
        if (mine != null && at > 0L) {
            SeatReminder.put(
                ctx,
                SeatReminder.Item(
                    bookingId = mine.id,
                    seatName = mine.what,
                    startAt = at,
                    aheadMinutes = SeatReminder.aheadMinutes(ctx),
                    endAt = SeatReminder.startAtOf(mine.end),
                    endAheadMinutes = SeatReminder.endAheadMinutes(ctx)
                )
            )
        }
        SeatReminder.sync(ctx, reminderItems(live, ctx))
    }
}

/** 把服务器那几条预约换成账本条目（开始/结束时刻认不出的那一头按 0 算，不编时间） */
private fun reminderItems(live: List<SeatJson.Booking>, ctx: Context): List<SeatReminder.Item> {
    val ahead = SeatReminder.aheadMinutes(ctx)
    val endAhead = SeatReminder.endAheadMinutes(ctx)
    return live.filterNot { it.isRoom }.mapNotNull { b ->
        val at = SeatReminder.startAtOf(b.start)
        if (at <= 0L) {
            null
        } else {
            SeatReminder.Item(
                bookingId = b.id,
                seatName = b.what,
                startAt = at,
                aheadMinutes = ahead,
                // 结束提醒单算一个时刻：`end` 认不出就 0（[SeatReminder] 见到 0 就不排那一声）
                endAt = SeatReminder.startAtOf(b.end),
                endAheadMinutes = endAhead
            )
        }
    }
}


/**
 * 一处区域的时段：区域 + 今天这一段的起止 + 这一段要不要「找连着的座位」。
 *
 * 为什么一个区域算一段：闭馆时间各区域不一样，问服务器要时段时本来就是按区域问的。
 */
internal data class SeatSlot(
    val region: SeatJson.Region,
    val date: String,
    val start: String,
    val close: String,
    val end: String,
    val blocks: Boolean
) {
    val stampStart: String get() = SeatWindow.stamp(date, start)
    val stampEnd: String get() = SeatWindow.stamp(date, end)
}

/** 点了、等着确认的那一个座位：座位本身 + 它属于哪一段（提交与确认弹窗都用那一段的时段） */
private data class PendingSeat(val seat: SeatJson.Seat, val slot: SeatSlot)

/** 一处区域取回来的结果（失败的那一处也要画出来，不然用户以为漏了） */
private data class SeatPage(val slot: SeatSlot, val result: NetResult<SeatJson.SeatLayout>)

/** 一处区域那一行标题：说清这一处是可约几个还是找到几组连座 */
internal fun seatHead(slot: SeatSlot, layout: SeatJson.SeatLayout, want: Int): String {
    if (!slot.blocks) {
        return "${layout.regionName} —— ${layout.seats.count { it.can }} 个可约，" +
            "这一页 ${layout.seats.size} 个"
    }
    val n = SeatPick.blocks(SeatPick.order(layout.seats).filter { it.can }, want).size
    return "${layout.regionName} —— 找到 $n 组 $want 个连着的座位"
}

/**
 * 座位结果。**选了几处区域就发几个请求**（最多 [SeatFilter.MAX_MERGE_REGIONS] 个）：
 * 查座位图与查连座是两个接口，回的是同一套座位对象，所以按每一段自己的选择发。
 *
 * 座位图一行四个（原来一行一个，一屏只看得到七八个座位，扫不出哪里空）。
 */
@Composable
private fun SeatResultList(
    vm: RootViewModel,
    slots: List<SeatSlot>,
    want: Int,
    onlyCan: Boolean,
    reload: Int,
    onReload: () -> Unit
) {
    var pending by remember { mutableStateOf<PendingSeat?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val key = "seat-${slots.joinToString("-") { it.region.id.toString() }}-$want-$onlyCan-$reload"

    LibAsync(key = key, note = "正在取座位", load = {
        withContext(Dispatchers.IO) {
            // 一处一个请求；某一处失败不影响别处（失败的按处显示原因）
            NetResult.Ok(
                slots.map { s ->
                    val r = if (s.blocks) vm.lib.wslib.continuity(s.region.id, s.stampStart, s.stampEnd)
                    else vm.lib.wslib.seats(s.region.id, s.stampStart, s.stampEnd, onlyCan = onlyCan)
                    SeatPage(s, r)
                }
            )
        }
    }) { pages ->
        Column(Modifier.fillMaxSize()) {
            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                pages.forEach { page ->
                    val id = page.slot.region.id
                    item(key = "head-$id") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                when (page.result) {
                                    is NetResult.Ok -> seatHead(page.slot, page.result.data, want)
                                    else -> "${page.slot.region.name} —— 没取到"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onReload) { Text("刷新") }
                        }
                    }
                    when (page.result) {
                        is NetResult.Ok -> {
                            if (page.slot.blocks) {
                                val blocks = SeatPick.blocks(
                                    SeatPick.order(page.result.data.seats).filter { it.can },
                                    want
                                )
                                if (blocks.isEmpty()) {
                                    item(key = "none-$id") {
                                        LibHint("这一段里没有 $want 个连着的空座。可以少要一个，或者换一个区域")
                                    }
                                }
                                items(blocks, key = { "b-$id-${it.table}-${it.label}" }) { b ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            LibText.blockLine(b),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(onClick = { pending = PendingSeat(b.seats.first(), page.slot) }) {
                                            Text("约第一个")
                                        }
                                    }
                                }
                            } else {
                                val seats = SeatPick.order(page.result.data.seats)
                                items(seats.chunked(SEAT_COLUMNS), key = { "g-$id-${it.first().id}" }) { chunk ->
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                        chunk.forEach { s ->
                                            Box(Modifier.weight(1f)) {
                                                SeatCell(seat = s) { pending = PendingSeat(s, page.slot) }
                                            }
                                        }
                                        repeat(SEAT_COLUMNS - chunk.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        else -> item(key = "err-$id") {
                            Text(
                                page.result.message("这一处的座位没取到"),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
                // 给右下角那颗「随机」圆按钮留地方（与「预约助手」那一页那颗 + 同高）：
                // 不留的话它会盖住列表最后一条座位。
                item(key = "fab-room") { Spacer(Modifier.fillMaxWidth().height(RANDOM_FAB_ROOM)) }
            }
        }
    }

    val target = pending
    if (target != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_seat),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text("确认约座", modifier = Modifier.padding(start = 6.dp))
                }
            },
            text = {
                Column {
                    // 用户 m19225：「到座位前提示和结束前提示均放在点击预约后的详细弹窗中」。
                    // 两条提前量的档位在「我的」里改，这里把当前生效的两个数老实写出来。
                    Text(
                        LibText.confirmSeat(
                            target.seat.name,
                            target.slot.stampStart,
                            target.slot.stampEnd,
                            LibText.remindBoth(
                                SeatReminder.aheadMinutes(ctx),
                                SeatReminder.endAheadMinutes(ctx)
                            )
                        )
                    )
                    if (busy) {
                        Text(
                            "正在提交，先别退出这一页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                vm.lib.wslib.bookSeat(
                                    target.seat.id,
                                    target.slot.stampStart,
                                    target.slot.stampEnd
                                )
                            }
                            message = when (r) {
                                is NetResult.Ok -> {
                                    // 约上了就把这条提醒也排上（编号从服务器要回来）
                                    val n = afterSeatBooked(vm, ctx, target.seat.name)
                                    // 顺手把这一页的座位重新拉一遍：不重拉的话刚约上的那个
                                    // 还写着「可约」，用户会以为没约上、再点一次
                                    onReload()
                                    LibText.afterSeat("座位", target.seat.name) +
                                        if (n > 0) " 这台手机会提前叫你一声。" else ""
                                }
                                is NetResult.NeedLogin -> LibText.needLogin("约座位")
                                else -> r.message("智慧空间没接受这次预约")
                            }
                            busy = false
                            pending = null
                        }
                    }
                ) { Text(if (busy) "正在提交" else "约这个座位") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pending = null }) { Text("再看看") }
            }
        )
    }
}

/** 座位图里的一格：椅子图标 + 座位短名。点一下就是约这个座位（不可约的点不动）。
 *
 * `internal` 是给**从一本书去约座位**那个弹窗复用的（同一颗格子、同一套配色与语义），
 * 不另画一套 —— 两套画法迟早会在两页里长得不一样。
 */
@Composable
internal fun SeatCell(seat: SeatJson.Seat, onClick: () -> Unit) {
    val on = seat.can
    Column(
        Modifier
            .padding(4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (on) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(enabled = on, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = LibText.seatLine(seat) }
            .padding(vertical = 8.dp)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_seat),
            contentDescription = null,
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(24.dp)
        )
        Text(
            // 用户 m19225：「座位增加显示几号ABCD…」。服务器给的短名在模拟器上只有一个字母
            // （B/C/D/E），所以这里不走 seatShort，直接把「几号桌 + 字母」拼出来。
            SeatFilter.seatLabel(seat),
            style = MaterialTheme.typography.labelSmall,
            color = if (on) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** 座位图一行几个 —— 用户点名要四个（一屏看得到十六个座位）。
 *
 * `internal`：那个从书去约座位的弹窗按同一个数分行（同一页里两处行数不一样会很难看）。
 */
internal const val SEAT_COLUMNS = 4

// ------------------------------------------------------------ 随机（从下到上）

/** 「随机」那颗圆按钮占的高度加上一点余量（与「预约助手」那一页的 `FAB_ROOM` 同一个数） */
private val RANDOM_FAB_ROOM = 88.dp

/**
 * 「随机」这一次的结果。
 *
 * **「一个可约的都没挑到」与「提交被服务器拒了」是两件事**，所以分开装：[None] 只有一句实话
 * （可能是「现在没有可约的座位」，也可能是某一处座位图没取到 —— 后者不能冒充前者，
 * 见 [LibText.RANDOM_NO_SEAT] 与 [LibText.RANDOM_SEAT_UNREAD]）；[Picked] 带着挑中的座位、
 * 它那一段时段、以及服务器对这次提交的答复（原话，一个字不改）。
 */
private sealed interface RandomOutcome {
    data class None(val why: String) : RandomOutcome

    data class Picked(
        val seat: SeatJson.Seat,
        val slot: SeatSlot,
        val said: NetResult<String>,
        /** 这一次真排上的本机提醒条数（0 = 一条都没排上，界面据此不许说「会提前叫你一声」） */
        val reminder: Int
    ) : RandomOutcome
}

/**
 * 「随机」点完「开始随机」之后真正做的事：**从下到上**挑一个此刻能约的座位，选中就提交一次。
 *
 * ## 「从下到上」是怎么算的
 * 分两步，两步都拿现成的件，**这里不自己写第二套挑选逻辑**：
 *   ① **区域按层号升序**（低楼层先问）—— 层号从区域名里读，判据是 [SeatFilter.floorOf]
 *      （这一页「楼层」那一组 chips 的候选也是拿它算的）。**层号认不出的（它回 0）排最后**，
 *      不能把「名字里没写楼层」冒充成「它在一层」（见 [floorRankOf]）。
 *      同一层里按区域 id 升序 —— 结果定死，不随刷新飘。
 *   ② **区域内取靠前的那个座位** —— 座位图的筛与排整份交给 [SeatDraw.candidates]
 *      （只留接口说 `can` 的、按 [SeatPick.order] 排好），取第一个。
 * 某一处一个可约的都没有就问下一处；一处座位图都没取到时**不把失败说成「没有座位」**
 * （那是两件事，见 [RandomOutcome.None.why]）。
 *
 * ## 为什么用 `seats` 而不是这一页画图时用的 `continuity`
 * 连座那一档取的是「同一桌连续字母」的一串，随机只要**一个**座位，走单座那条现成的接口
 * （`WslibApi.seats`，与手动点格子的路同一条）。所以连座档位拨到 2/3/4 时，「随机」也照旧
 * 只约一个座位 —— 这句话写在界面上（[LibText.RANDOM_ORDER_NOTE]），不闷着。
 *
 * @param hours 用户在时长弹窗里选的那一档。每一处各自的结束时刻都按**它自己的闭馆时间**夹一次
 *   （[SeatWindow.endOf]），所以低楼层那一段不会用别处的闭馆时间。
 */
private suspend fun randomBookSeat(
    vm: RootViewModel,
    slots: List<SeatSlot>,
    hours: Int
): RandomOutcome {
    val ordered = slots.sortedWith(compareBy<SeatSlot>({ floorRankOf(it.region.name) }, { it.region.id }))
    var why: String? = null
    for (slot in ordered) {
        val start = SeatWindow.stamp(slot.date, slot.start)
        val end = SeatWindow.endOf(slot.start, hours, slot.close)
        val stop = SeatWindow.stamp(slot.date, end)
        if (start.isBlank() || stop.isBlank()) {
            // 这一刻平台没给出可约时段：一次都不提交（复用那本书那条路的同一句话）
            if (why == null) why = LibText.BOOK_SEAT_NO_WINDOW
            continue
        }
        val mine = slot.copy(end = end)
        val layout = vm.lib.wslib.seats(slot.region.id, start, stop, onlyCan = true)
        if (layout !is NetResult.Ok) {
            // 某几处没取到不影响别处；一句都不留时才知道「一个都没有」到底是不是实话
            if (why == null) why = layout.message(LibText.RANDOM_SEAT_UNREAD)
            continue
        }
        val seat = SeatDraw.candidates(layout.data.seats).firstOrNull() ?: continue
        return RandomOutcome.Picked(
            seat = seat,
            slot = mine,
            said = vm.lib.wslib.bookSeat(seat.id, start, stop),
            reminder = 0
        )
    }
    return RandomOutcome.None(why ?: LibText.RANDOM_NO_SEAT)
}

/**
 * 一处区域在「从下到上」里的次序：**层号升序**，层号认不出的排最后。
 *
 * 为什么不把 [SeatFilter.floorOf] 回的 0 当成「0 层」：0 的意思是「这个区域名里没写楼层」，
 * 不是「它在最下面」。拿它排最前，就是先给用户约一个我们根本不知道在哪儿的座位。
 */
private fun floorRankOf(regionName: String): Int {
    val f = SeatFilter.floorOf(regionName)
    return if (f > 0) f else Int.MAX_VALUE
}

/**
 * 座位图右下角那颗写着「随机」的圆按钮（用户点名要文字，不要图标）。
 *
 * ## 三步
 *   ① 点一下先弹**设置约多久**的框：档位就是调用方算好的 [choices]（这一页「约多久」那一块
 *      用的 `SeatWindow.lengths` 那一份，不另造一套），选了写回这一页的 `hours`（[onHours]）
 *      —— 两处是同一个数，不各记一份；
 *   ② 确定之后从下到上挑一个能约的座位并**提交一次**（[randomBookSeat]）；
 *   ③ 约上弹窗提示（哪个座位、哪一段时间、去哪儿签到看这条预约），失败与「一个都没有」
 *      各弹一句实话。**结果一律照实呈服务器的原话**。
 *
 * ## 为什么刷新放在弹窗关掉之后
 * 这一块整个活在 [LibSeatSection] 那个取数块里（`LibAsync`）：`onReload()` 会把取数块推回
 * 「正在取座位」，那一瞬间这一块离开组合，弹窗与它的状态一起没了 —— 所以**先让用户看完弹窗、
 * 关掉时再刷新**（手动约座位那条路也是约上就重拉，免得刚约上的那格还写着「可约」）。
 *
 * @param hours 这一页「约多久」当前那一档
 * @param choices 时长档位（与「约多久」同一份）。空 = 平台这一刻没给出可约时段，那就一次都不提交
 * @param onReload 约上之后把这一页重新拉一遍（放在弹窗关掉之后，见上）
 */
@Composable
private fun BoxScope.RandomBookFab(
    vm: RootViewModel,
    slots: List<SeatSlot>,
    hours: Int,
    choices: List<Int>,
    onHours: (Int) -> Unit,
    onReload: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf(false) }
    // 弹窗里选的那一档：进弹窗时先按这一页当前的 hours 摆好（改了就写回这一页，见 onHours）
    var pick by remember(hours) { mutableStateOf(hours) }
    var busy by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<RandomOutcome?>(null) }

    FloatingActionButton(
        onClick = {
            pick = if (hours in choices) hours else (choices.firstOrNull() ?: hours)
            ask = true
        },
        shape = CircleShape,
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
    ) {
        // 字就是「随机」这两个字：读屏念出来的也是它（一颗只画图标的按钮，读屏就只剩一个空按钮）
        Text("随机")
    }

    if (ask) {
        AlertDialog(
            onDismissRequest = { if (!busy) ask = false },
            title = { Text("设置约多久") },
            text = {
                Column {
                    Text(LibText.RANDOM_HOURS_NOTE)
                    LibChips {
                        choices.forEach { h ->
                            FilterChip(
                                selected = pick == h,
                                onClick = { pick = h },
                                label = { Text("$h 小时") }
                            )
                        }
                    }
                    Text(
                        LibText.RANDOM_ORDER_NOTE,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if (choices.isEmpty()) {
                        // 平台这一刻没给可约时段就不提交（那句「什么都没提交」写在正文里）
                        Text(
                            LibText.BOOK_SEAT_NO_WINDOW,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    if (busy) {
                        Text(
                            "正在提交，先别退出这一页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && choices.isNotEmpty(),
                    onClick = {
                        val h = if (pick in choices) pick else (choices.firstOrNull() ?: hours)
                        onHours(h)
                        busy = true
                        scope.launch {
                            val got = withContext(Dispatchers.IO) { randomBookSeat(vm, slots, h) }
                            // 约上了就与手动约座位同一条收尾：把这台手机的提醒排上（编号从服务器
                            // 要回来，见 afterSeatBooked）。排上几条照实带进文案 —— 0 条时不许说
                            // 「会提前叫你一声」。
                            outcome = when (got) {
                                is RandomOutcome.None -> got
                                is RandomOutcome.Picked -> got.copy(
                                    reminder = if (got.said is NetResult.Ok) {
                                        withContext(Dispatchers.IO) {
                                            afterSeatBooked(vm, ctx, got.seat.name)
                                        }
                                    } else {
                                        0
                                    }
                                )
                            }
                            busy = false
                            ask = false
                        }
                    }
                ) { Text(if (busy) "正在提交" else "开始随机") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { ask = false }) { Text("再看看") }
            }
        )
    }

    val done = outcome
    if (done != null) {
        when (done) {
            is RandomOutcome.None -> AlertDialog(
                onDismissRequest = { outcome = null },
                title = { Text("没有可约的座位") },
                text = { Text(done.why) },
                confirmButton = { TextButton(onClick = { outcome = null }) { Text("知道了") } }
            )
            is RandomOutcome.Picked -> when (val r = done.said) {
                is NetResult.Ok -> AlertDialog(
                    onDismissRequest = {
                        outcome = null
                        onReload()
                    },
                    title = { Text("约上了") },
                    text = {
                        Text(
                            LibText.randomDone(
                                done.seat.name,
                                done.slot.region.name,
                                done.slot.stampStart,
                                done.slot.stampEnd,
                                LibText.serverSaid(r.data),
                                done.reminder
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                outcome = null
                                onReload()
                            }
                        ) { Text("知道了") }
                    }
                )
                else -> AlertDialog(
                    onDismissRequest = { outcome = null },
                    title = { Text("没约上") },
                    text = {
                        Column {
                            Text(r.message(LibText.BOOK_SEAT_REJECTED))
                            Text(
                                "挑中的是「${done.seat.name}」。上面那句是平台自己的说法，我们一个字都没改。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                outcome = null
                                // 要重新登录时那颗按钮就带人去登录（别的失败给「知道了」就够）
                                if (r is NetResult.NeedLogin) vm.nav.push(Route.UnifiedLogin)
                            }
                        ) { Text(if (r is NetResult.NeedLogin) "去登录" else "知道了") }
                    }
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 空间

@Composable
private fun LibRoomSection(vm: RootViewModel) {
    var freeOnly by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf<SeatJson.Room?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var nonce by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LibAsync(key = "rooms-$nonce", note = "正在取研讨间", load = {
        withContext(Dispatchers.IO) { vm.lib.wslib.roomBuildings() }
    }) { rooms ->
        val free = rooms.filter { it.status.trim() == "0" }
        val shown = if (freeOnly) free else rooms
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = freeOnly,
                    onClick = { freeOnly = true },
                    label = { Text("只看空闲的（${free.size}）") }
                )
                FilterChip(
                    selected = !freeOnly,
                    onClick = { freeOnly = false },
                    label = { Text("全部（${rooms.size}）") }
                )
                TextButton(onClick = { nonce++ }) { Text("刷新") }
            }
            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }
            if (shown.isEmpty()) {
                LibHint("现在没有空闲的研讨间。点「全部」看谁在用（有人用的会写使用人所在的单位）")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.id }) { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                // 用户 m19225：研讨间一行做成圆角长方形卡片（与全工程的卡片
                                // 一个形状），一行一间；不这么做的话十几间连着排下来，
                                // 每行两行文字加一颗按钮，看着就是一大片糊在一起的字。
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    LibText.roomLine(r),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = LibText.roomSubLine(r)
                                if (sub.isNotBlank()) {
                                    Text(
                                        sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { pending = r }) { Text("预约") }
                        }
                    }
                }
            }
        }
    }

    val target = pending
    if (target != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = { Text("确认约研讨间") },
            text = {
                Column {
                    Text(LibText.confirmRoom(target.name))
                    if (busy) {
                        Text(
                            "正在提交，先别退出这一页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            // 研讨间要一个「今天 + 现在起 2 小时」的窗口；服务器给的默认时段就是当天
                            val got = withContext(Dispatchers.IO) { vm.lib.wslib.defaultTime(0) }.valueOrNull()
                            val date = SeatWindow.dateOf(got?.startDate.orEmpty())
                            val start = SeatWindow.stamp(date, got?.startTime.orEmpty())
                            val end = SeatWindow.stamp(
                                date,
                                SeatWindow.endOf(got?.startTime.orEmpty(), 2, got?.endTime.orEmpty())
                            )
                            if (start.isBlank() || end.isBlank()) {
                                message = "没拿到智慧空间今天的可约时段，先不提交了（过一会儿再试）。"
                                busy = false
                                pending = null
                                return@launch
                            }
                            val r = withContext(Dispatchers.IO) {
                                vm.lib.wslib.bookRoom(target.id, start, end)
                            }
                            message = when (r) {
                                is NetResult.Ok -> LibText.afterSeat("研讨间", target.name)
                                is NetResult.NeedLogin -> LibText.needLogin("约研讨间")
                                else -> r.message("智慧空间没接受这次预约")
                            }
                            busy = false
                            pending = null
                        }
                    }
                ) { Text(if (busy) "正在提交" else "约这间") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pending = null }) { Text("再看看") }
            }
        )
    }
}

// ------------------------------------------------------------------ 我的

/**
 * 「我的」——底部导航那一格里独立的一页（`LibNav.MINE`）。
 *
 * ## 这一页里有什么
 *   ① **最上面一张「最新一次预约」卡片**（[MinePinnedCard]）：正在用的那一条（`mybookingInProgress`
 *      的第一条）优先，一条都没有时退到 `mybooking` 里最近一次**已经结束**的那条，并如实标注
 *      「这是最近一次（已经结束）」。卡片上按状态给一行**每秒都在走的倒计时**
 *      （已预约看的是「距离违约」，已签到 / 临时离开看的是「距离结束」），
 *      卡片本身**可点**，点的动作与下面对应的那颗按钮**完全同一套**（都出自 [actionsOf]）
 *      —— 已预约点一下就是签到、临时离开点一下就是回来；**已预约与已签到两档还把这一条
 *      当前能做的事画成按钮摆在卡里**（已预约 = 签到 + **取消预约**，已签到 = 临时离开 + 签退），
 *      已经收场的卡片**不挂点击**（读屏也不会念成按钮）；
 *   ② 一句 `BookingKind.summary` 的汇总（「进行中 2 · 已签退 1」这种）；
 *   ③ **按状态分组的我的预约**（[BookingKind] 那五组：进行中 / 已签退 / 违约 / 已取消 /
 *      状态认不出）。每组是被 [LibFold] 折起来的一块，**「进行中」默认展开、其余默认收起**；
 *      折叠状态在 `folds` 这张表里按组存 —— 默认值是 `null`，也就是「没碰过这一块」，
 *      那么 [LibFold] 的 `open` 就取「这一组是不是进行中」。用户点过之后才记 true/false；
 *   ④ 每条**进行中**的预约右边给操作按钮（签到 / 取消预约 / 临时离开 / 回到座位 / 签退，
 *      见 [actionsOf]），点了先弹确认框（正文写清是哪一条），确认后才发请求；
 *   ⑤ **违约与封禁**（[MineViolationBlock]）：把**这一页这一批记录里**状态码是 `7` 的条数
 *      数出来、写明这是在这一页记录里数出来的、并写清平台那条 65 分钟的规矩；到 3 次时弹一次
 *      「平台会封禁 3 天（以平台为准）」，点过「我已知晓」之后不再重复弹（本机偏好，见
 *      [banWarned] / [markBanWarned]）。**我们不知道平台到底封没封，所以一个字都不替它宣布**；
 *   ⑥ 页面底部两块原有的东西一块都没丢 ——「座位提醒」（[SeatReminder] 的 5/10/15/30/60
 *      档位）与「已结束的预约可以在这台手机上删掉、也能恢复」（[BookingArchive] +
 *      `Prefs.hiddenBookings`）。原来那两块各自还会把预约列表再画一遍（「我的座位」与
 *      「我的空间」两段），**那两段整段删掉**：列表现在只按分组画一份，免得同一条预约
 *      在一页里出现两次、说法还可能不一样。
 *
 * ## 倒计时那个计时器只在需要时走
 * 卡片上那一行倒计时靠一个每秒加一的 `nowTick`（`LaunchedEffect` + `delay(1000)`）。
 * 它**不在这一页常驻**：那一块离开页面时协程就跟着取消了；而且它只在「卡片真在画倒计时」
 * 时才起来（`BOOKED` / `SIGNED` / `LEFT` 三种状态，见 [BookingClock.countdownLabel]），
 * 已经收场的记录一次都不走。
 *
 * ## 「取消预约」补回来了（只给还没签到的那些）
 * 那两段重复列表删掉的时候，挂在它们上面的「取消」也跟着没了（`cancelSeat` / `cancelRoom`
 * 一度全工程没有调用点）。现在它回到 [actionsOf] 里，**只挂在
 * [BookingKind.Kind.BOOKED]（已预约、还没签到）上**，座位与研讨间按
 * [SeatJson.Booking.isRoom] 分走两个接口（见 [callOp]）。已签到 / 临时离开 / 回来过的
 * 那几种**不给**这一颗：平台自己会回「已开始不能取消」，我们不拿一颗点了必然被拒的按钮
 * 去糊弄用户。
 *
 * 与「删除」那颗按钮的区别要一直说清（确认框里写着）：**删除**只把这条记录从这台手机上
 * 收起来，平台上的预约照旧；**取消预约**是去平台上把它撤掉，位子放给别人。
 *
 * ## 写操作的口径（工程硬约定）
 * 请求全走 [Dispatchers.IO]；结果按 [NetResult] 四支给话 —— **一个字都不自己编**：
 *   · `Ok` 显示服务器给的那句话（[LibText.serverSaid] 只负责把 i18n 兜底串里的错误码
 *     抠出来转述，抠不出就原样回它的话）；
 *   · `Rejected` / `Failed` 显示它的 `message`（还是服务器 / 网络层的原话）；
 *   · `NeedLogin` 显示「去登录」那一句并把登录页推上来。
 * 请求在飞的时候按钮禁用、确认框里写「正在提交」；回来之后把列表重新拉一遍
 * （`reload` 加一，`loadMine` 再问一次 `mySeatBookings` 与 `myRoomBookings`），
 * 提醒账本跟着对一次，最后把结果落盘一次 `vm.lib.persist(vm.ui.accountId)`，
 * 并让预约助手那边的 `assistant.BookAlarm.syncNow(ctx)` 也过一个：
 * 用户在这里取消掉的要是它替人约的那一条，那条计划就不该再留着排闹钟。
 */
@Composable
fun LibMinePane(vm: RootViewModel) {
    var reload by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    // 提前量存在 SeatReminder 自己的偏好里（不是这个 composable 的 remember）：
    // 进「我的」时读一次，改了就地落盘，重进这一页看到的还是用户选的那一档。
    var ahead by remember { mutableStateOf(SeatReminder.aheadMinutes(ctx)) }
    // 结束前那一声的提前量（0 = 关着）。它是**第二个**闹钟：用户 m19225 要的就是
    // 快结束时再叫一次（不然人走开了、位子被平台收回去都不知道）。
    var endAhead by remember { mutableStateOf(SeatReminder.endAheadMinutes(ctx)) }
    var armed by remember { mutableStateOf(-1) }
    // 服务器上还活着的座位预约条数（-1 = 还没取回来）。上面那行状态要用它区分两件事：
    // 「压根没约」和「约了但这几条都不需要再提醒了」—— 后者说成「没有要提醒的预约」会让
    // 用户以为我们没看到他刚约上的座位（真机上就这么显示过，见 README §七）。
    var liveSeats by remember { mutableStateOf(-1) }
    // 本机删掉的「已经结束」的那些记录（只在这台手机上不显示，服务器上那条还在）。
    // 存的是预约编号，恢复就是把编号从名单里拿掉 —— 判据与名单形状都在 BookingArchive 里。
    var hiddenIds by remember { mutableStateOf(Prefs.hiddenBookings(ctx)) }
    // 正在提交哪一条、提交的是哪一件事（空串 = 没有在提交）。按钮的禁用与那颗「正在提交」
    // 都看它，所以失败/成功后必须清掉 —— 否则按钮会永久灰着。
    var busyId by remember { mutableStateOf("") }
    // 每组的折叠状态。null = 用户没碰过这一块（那就按「进行中默认展开」算）。
    val folds = remember { mutableStateMapOf<BookingKind.Group, Boolean?>() }
    // 点了哪一条的哪一颗按钮、正等着确认（确认框画在最外层，见下面的 LibConfirmOp）。
    // **卡片上的那一下也走这里**（动作与下面那几颗按钮同一个来源，见 actionsOf）。
    var pendingOp by remember { mutableStateOf<Pair<MineActionKind, SeatJson.Booking>?>(null) }
    // 「已经提示过第 3 次违约」那位（本机偏好，见文件末尾的 banWarned / markBanWarned）。
    // 只在进入这一页时读一次；点过「我已知晓」之后就地更新，不再读盘。
    var banAcked by remember { mutableStateOf(banWarned(ctx)) }

    Column(Modifier.fillMaxSize()) {
        if (!vm.lib.wslib.isLoggedIn()) {
            LibNeedLogin(LibText.needLogin("看自己的预约、取消预约"), onLogin = { vm.nav.push(Route.UnifiedLogin) })
            return@Column
        }
        Text(
            "签到这个页面上也能做了。约的时间开始前 10 分钟到开始后 65 分钟内可以签到，" +
                "不签到平台会把座位收回去。平台回什么，这里就照实显示什么。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
        if (message.isNotBlank()) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { LibSection("最新一次预约") }
            item {
                // 卡片与违约那一块合在一个取数块里：两者说的是同一批记录（`mybookingInProgress`
                // 优先，空了才退到 `mybooking` 里最近一次已经结束的），一次网络取回来一起画。
                LibAsync(key = "mine-pinned-$reload", note = "正在看最新一次预约", load = {
                    withContext(Dispatchers.IO) { minePlan(vm) }
                }) { plan ->
                    MinePinnedSection(
                        plan = plan,
                        banAcked = banAcked,
                        busyId = busyId,
                        onAction = { kind, b -> pendingOp = kind to b },
                        onAckBan = {
                            markBanWarned(ctx)
                            banAcked = true
                        },
                        onClearBanWarn = { unmarkBanWarned(ctx) }
                    )
                }
            }
            item { LibSection("我的预约") }
            item {
                LibAsync(key = "my-booking-$reload", note = "正在取我的预约", load = {
                    withContext(Dispatchers.IO) { loadMine(vm) }
                }) { rows ->
                    // 账本以服务器为准：这里对一遍，取消掉的会被摘掉、新约上的会排上提醒
                    LaunchedEffect(rows) {
                        // 只数**还活着**的：服务器这份清单里连取消掉的历史记录一起给，
                        // 拿它当「还有几条座位预约」会让上面那行永远说「这几条已经提醒过…」
                        liveSeats = rows.count { !it.isRoom && BookingArchive.isActive(it.status) }
                        armed = if (rows.isEmpty()) {
                            withContext(Dispatchers.IO) { SeatReminder.sync(ctx, emptyList()) }
                        } else {
                            withContext(Dispatchers.IO) { syncSeatReminders(vm, ctx) }
                        }
                    }
                    // 已经被本机删掉的那几条留一个清单：它们不再画在分组里，
                    // 但下面「已删除的记录」里要能一条条恢复（恢复就是把编号摘出来）
                    val gone = BookingArchive.split(rows, hiddenIds).second
                    // 分组只看**还看得见的**那些：删掉的记录要是还混在「进行中」里，
                    // 用户会以为自己刚删的那条根本删不掉
                    val grouped = BookingKind.groupOfBookings(
                        BookingArchive.split(rows, hiddenIds).first
                    )
                    val rowsOfFold = foldRows(grouped, folds)
                    val counts = grouped.mapValues { it.value.size }

                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            BookingKind.summary(counts),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        if (rows.isEmpty()) {
                            Text(
                                "现在一条预约记录都没有。去「预约」那一格挑一个座位或者一间研讨间，" +
                                    "约上之后这里就会列出来。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        } else if (rowsOfFold.isEmpty()) {
                            Text(
                                "这一页的预约都被你从这台手机上删掉了，下面「已删除的记录」里能一条条恢复。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        } else {
                            rowsOfFold.forEach { fr ->
                                when (fr) {
                                    is MineFold -> LibFold(
                                        title = BookingKind.groupTitle(fr.group) + "（${fr.count} 条）",
                                        open = fr.open,
                                        onToggle = { folds[fr.group] = !fr.open }
                                    ) {}
                                    is MineRow -> MineBookingRow(
                                        b = fr.b,
                                        line = BookingKind.lineOf(fr.b),
                                        actions = fr.actions,
                                        canDelete = BookingArchive.canDelete(fr.b),
                                        hidden = BookingArchive.has(hiddenIds, fr.b.id),
                                        busy = busyId == fr.b.id,
                                        onAction = { kind -> pendingOp = kind to fr.b },
                                        onDelete = {
                                            hiddenIds = BookingArchive.add(hiddenIds, fr.b.id)
                                            val ids = hiddenIds
                                            scope.launch {
                                                withContext(Dispatchers.IO) { Prefs.setHiddenBookings(ctx, ids) }
                                            }
                                            message = "把这条记录从这台手机上删掉了，下面「已删除的记录」里还能恢复。"
                                        },
                                        onRestore = {
                                            hiddenIds = BookingArchive.remove(hiddenIds, fr.b.id)
                                            val ids = hiddenIds
                                            scope.launch {
                                                withContext(Dispatchers.IO) { Prefs.setHiddenBookings(ctx, ids) }
                                            }
                                            message = "把这条记录找回来了。"
                                        }
                                    )
                                }
                            }
                        }
                        if (gone.isNotEmpty()) {
                            Text(
                                BookingArchive.hiddenTitle(gone.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            gone.forEach { b ->
                                HiddenBookingRow(b) {
                                    hiddenIds = BookingArchive.remove(hiddenIds, b.id)
                                    val ids = hiddenIds
                                    scope.launch {
                                        withContext(Dispatchers.IO) { Prefs.setHiddenBookings(ctx, ids) }
                                    }
                                    message = "把这条记录找回来了。"
                                }
                            }
                        }
                    }
                }
            }
            item { LibSection("座位提醒") }
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "约上座位之后提前多久叫你一声。提醒是这台手机上的闹钟，" +
                            "签到这个页面上也能做，另外「云上工大」里也能签。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    LibChips {
                        SeatReminder.AHEAD_CHOICES.forEach { m ->
                            FilterChip(
                                selected = m == ahead,
                                onClick = {
                                    ahead = m
                                    // 改完就把账上那几条按新提前量重排（setAheadMinutes 内部会排）
                                    scope.launch {
                                        withContext(Dispatchers.IO) { SeatReminder.setAheadMinutes(ctx, m) }
                                    }
                                },
                                label = { Text("$m 分钟") }
                            )
                        }
                    }
                    Text(
                        "快结束时要不要再叫一声（0 = 关掉）。关掉的话只有开始前那一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    LibChips {
                        FilterChip(
                            selected = endAhead <= 0,
                            onClick = {
                                endAhead = SeatReminder.END_AHEAD_OFF
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        SeatReminder.setEndAheadMinutes(ctx, SeatReminder.END_AHEAD_OFF)
                                    }
                                }
                            },
                            label = { Text("关掉") }
                        )
                        SeatReminder.END_AHEAD_CHOICES.forEach { m ->
                            FilterChip(
                                selected = m == endAhead,
                                onClick = {
                                    endAhead = m
                                    scope.launch {
                                        withContext(Dispatchers.IO) { SeatReminder.setEndAheadMinutes(ctx, m) }
                                    }
                                },
                                label = { Text("$m 分钟") }
                            )
                        }
                    }
                    Text(
                        when {
                            armed < 0 -> "正在把预约对一遍…"
                            armed > 0 -> "已排上 $armed 条座位提醒：开始前 $ahead 分钟" +
                                if (endAhead > 0) "、结束前 $endAhead 分钟。" else "（结束那一声关着）。"
                            liveSeats > 0 -> "这几条已经提醒过、或者离开始太近来不及提醒了（提醒只响一次）。"
                            else -> "现在没有要提醒的座位预约（约上之后回来这里就能看到）。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }
            item { LibSection("智慧空间的规矩") }
            item {
                LibAsync(key = "rules", note = "正在取规矩", load = {
                    withContext(Dispatchers.IO) { vm.lib.wslib.rules() }
                }) { rules ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        rules.forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }

    // 确认框摆在最外层：它是整页唯一的一个，点哪一条的哪一颗按钮都往这里送。
    // 选中哪条与「正在提交」都不存在这里 —— 提交时的禁用看 busyId，弹窗只负责问一句。
    val ask = pendingOp
    if (ask != null) {
        LibConfirmOp(
            kind = ask.first,
            b = ask.second,
            busy = busyId == ask.second.id,
            onDismiss = { pendingOp = null },
            onConfirm = {
                val (kind, b) = ask
                pendingOp = null
                busyId = b.id
                scope.launch {
                    // 签到之前顺手请用户把蓝牙打开（平台的签到位置来源里有一档就是 beacon，
                    // 见 assistant/BluetoothGate 的 KDoc：**我们不说「不开就签不上」**，
                    // 只说「定位那一路才有依据」）。startActivity 要在主线程，所以放在
                    // withContext(IO) 之前那一句。
                    val bt = if (kind == MineActionKind.SIGN_IN) {
                        com.haut.assistant.assistant.BluetoothGate.ensureOn(ctx)
                    } else {
                        ""
                    }
                    val r = withContext(Dispatchers.IO) { callOp(vm, kind, b) }
                    message = opLine(kind, r) + if (bt.isBlank()) "" else "  " + bt
                    if (r is NetResult.NeedLogin) vm.nav.push(Route.UnifiedLogin)
                    // 服务器那边的状态真的变了，列表与提醒账本都要重新对一遍
                    reload++
                    withContext(Dispatchers.IO) {
                        syncSeatReminders(vm, ctx)
                        vm.lib.persist(vm.ui.accountId)
                        // 预约助手那边的账本也要跟着对一次（一个闹钟都不排，只把过期的计划清掉）。
                        // 全限定名是因为它在本批里由另一位并行落地 —— 不额外 import，
                        // 免得两个文件同时抢一个 import 块；签名按 object BookAlarm.syncNow(ctx)
                        com.haut.assistant.assistant.BookAlarm.syncNow(ctx)
                    }
                    busyId = ""
                }
            }
        )
    }
}

// ------------------------------------------------------------ 最新一次预约：卡片与违约

/**
 * 「最新一次预约」那一块：卡片 + 违约与封禁。
 *
 * 两块画在一起是因为它们说的是同一批记录（[minePlan] 一次取回来的）：卡片要「最新那条」、
 * 违约要「这一页有多少条 `7`」，分两次取数就可能一块是新的一块是旧的。
 *
 * @param onAction 卡片上点出来的动作；**必须与列表里那几颗按钮走同一个去处**
 *   （`LibMinePane` 里那个 `pendingOp`），这样才有同一套确认弹窗与同一套「服务器原话」。
 * @param onAckBan 点过「我已知晓」之后落盘（[markBanWarned]）
 * @param onClearBanWarn 违约次数掉回 3 次以下时把那位清掉（[unmarkBanWarned]），
 *   这样**下一次**再攒到 3 次时还会再提示一次
 */
@Composable
private fun MinePinnedSection(
    plan: MinePlan,
    banAcked: Boolean,
    busyId: String,
    onAction: (MineActionKind, SeatJson.Booking) -> Unit,
    onAckBan: () -> Unit,
    onClearBanWarn: () -> Unit
) {
    // 拼卡片要用的那几行。**排序与「取哪一条」全在 BookingClock.pinnedOf 里**（纯逻辑、有单测）。
    val pinned = plan.pinned
    val rows = plan.rows.orEmpty() + plan.fallback.orEmpty()
    val violations = BookingClock.violationCount(rows)
    // 这位是「这一页现在是不是已经提示过第 3 次」。点过「我已知晓」之后本机的值变了，
    // 但上面传下来的那句话还是进来时读的那一份；次数掉回 3 以下才把它清掉重来。
    var warned by remember(rows, banAcked) { mutableStateOf(banAcked) }
    val ask = BookingClock.shouldWarnBan(violations, warned)
    LaunchedEffect(violations, warned) {
        if (violations < BookingClock.BAN_AT && warned) {
            warned = false
            onClearBanWarn()
        }
    }

    if (pinned != null) {
        MinePinnedCard(
            b = pinned,
            busy = busyId == pinned.id,
            onAction = onAction
        )
    } else {
        LibHint("现在没有能摆出来的预约记录。约上一条之后，这里会一直显示最新那一条。")
    }
    MineViolationBlock(violations = violations, rowsAreEmpty = rows.isEmpty())

    if (ask) {
        // 到 3 次时提示一次。**不许谎报封禁**：我们读不到封禁状态，所以说的是平台的规则、
        // 并写明「以平台为准」，按钮也只有「我已知晓」这一颗（点过不再重复弹）。
        AlertDialog(
            // 只让「我已知晓」那一颗关掉它 —— 随手点外面关掉、下次进来又弹一次，用户会烦
            onDismissRequest = {},
            title = { Text("违约已经到 ${BookingClock.BAN_AT} 次") },
            text = {
                Column {
                    Text(BookingClock.banText(violations))
                    Text(
                        "这条是平台的规矩，我们读不到平台的封禁状态，所以只能这样告诉你。" +
                            "点过「我已知晓」之后这一条不再重复弹，违约次数照旧显示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        warned = true
                        onAckBan()
                    }
                ) { Text(BookingClock.BAN_ACK) }
            }
        )
    }
}

/**
 * 「最新一次预约」那张卡片。
 *
 * 五段：状态词、时段、地点与位置、倒计时、那一句「这是不是正在用的那一条」。
 *
 * ## 点击只有两种（其余一律不挂 `clickable`）
 *   · [BookingKind.Kind.BOOKED] —— 整张卡片点一下就是**签到**（与卡里那颗「签到」按钮、
 *     以及下面列表那一行那颗「签到」完全同一个动作，见 [actionsOf]）；
 *   · [BookingKind.Kind.LEFT] —— 点一下就是**回来**（`leaveBack`）。
 * 这两种卡片带 `clickable` + `role = Role.Button`，读屏念得出「按一下能签到」；
 * **其余状态一个都不挂** —— 已经收场的连 `clickable` 都没有，读屏不会把它当成一个能按的东西。
 *
 * ## 卡片里那几颗按钮
 * 「已签到」与「已预约」两档把这一条当前能做的事画在卡里（都是 [actionsOf] 给的，
 * 与下面列表那一行同一处来源）：
 *   · 已签到 → 临时离开、签退；
 *   · 已预约 → **签到、取消预约**。`BOOKED` 这一档原来卡里一颗都没有，而「取消预约」
 *     只挂在下面列表那一行上 —— 用户拿着这张卡片找不到取消的路。现在它就在卡片上，
 *     **整卡点击仍然是签到**（取消这种会放掉位子的动作**不放在整卡点击上**，
 *     免得手一抖就退了）。
 * 卡片本体与卡里那几颗按钮点起来是两件事（点按钮只走按钮那一个动作）。
 * 其余三档（临时离开 / 回来过 / 已收场）卡里照旧不画按钮，动作在下面列表那一行。
 *
 * ## 倒计时
 * 只有 [BookingClock.countdownLine] 给出句子的那三种状态才画、也才起那个每秒加一的
 * 计时器。那一行**故意不带 `liveRegion`**（每秒播报一次比不播报更烦人）：剩余时间已经拼进
 * 卡片的 `contentDescription`，聚焦到卡片时读屏会念出来。
 *
 * @param busy 这一条正在提交（按钮灰着，卡片也不响应点击）
 */
@Composable
private fun MinePinnedCard(
    b: SeatJson.Booking,
    busy: Boolean,
    onAction: (MineActionKind, SeatJson.Booking) -> Unit
) {
    val kind = BookingKind.kindOf(b.status)
    val actions = actionsOf(kind)
    // 卡片上那一下只做「签到」或「回来」这两件**开始用**的事（取消预约**不挂在整卡点击上**：
    // 手一抖就把位子退了太危险，它只走自己那颗按钮，见下面那一段）。
    val clickKind = when (kind) {
        BookingKind.Kind.BOOKED -> MineActionKind.SIGN_IN
        BookingKind.Kind.LEFT -> MineActionKind.LEAVE_BACK
        else -> null
    }

    // 只在「这一条真要画倒计时」时才起来的计时器：整块离开页面时它自己结束。
    var nowTick by remember(b.id) { mutableStateOf(System.currentTimeMillis()) }
    val countdown = BookingClock.countdownLine(b, nowTick)
    LaunchedEffect(b.id, countdown != null) {
        if (countdown == null) return@LaunchedEffect
        while (true) {
            delay(1000L)
            nowTick = System.currentTimeMillis()
        }
    }

    val line = BookingKind.lineOf(b)
    // 读屏那一句：只多一句「按一下能做什么」，说的就是上面那颗动作，绝不另编一个动作
    val say = if (clickKind != null) {
        line + "，" + clickKind.title + "。" + (countdown ?: "")
    } else {
        line + "。" + (countdown ?: "")
    }

    val body: @Composable ColumnScope.() -> Unit = {
        Text(BookingKind.label(kind), style = MaterialTheme.typography.titleSmall)
        val span = timeSpanOf(b)
        if (span.isNotBlank()) {
            Text(span, style = MaterialTheme.typography.bodyMedium)
        }
        val place = placeLine(b)
        if (place.isNotBlank()) {
            Text(
                place,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (countdown != null) {
            Text(
                countdown,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
                // 这里**故意不带 `liveRegion`**：那一行每秒都在变，带上之后读屏软件会每秒播报一次
                // 剩余时间，比「听不见」更烦人。剩余时间已经拼进卡片的 contentDescription，
                // 聚焦到这张卡时读屏会把它念出来（见上面那个 contentDescription 的拼法）。
            )
        }
        Text(
            BookingClock.pinNoteOf(kind),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (kind == BookingKind.Kind.SIGNED || kind == BookingKind.Kind.BOOKED) {
            // 这一条现在能做的事都摆成按钮（来源与下面列表那一行同一处，见 [actionsOf]）：
            //   · 已签到 ——「临时离开 / 签退」两颗（用户点名要的那两颗），卡片自己不点；
            //   · 已预约 ——「签到 / 取消预约」两颗。**整卡点一下仍然是签到**，这两颗是让
            //     「取消预约」在卡片上看得见 —— 原来它只挂在下面列表那一行，卡片上根本没有这条路。
            // 按钮自己可点，不会被整卡那一下吃掉（点按钮只走按钮那一个动作）。
            // 忙的时候按钮不换字：换成「正在提交」读屏念出来的都一样，用户听不出点的是哪件事
            // （那颗字只在确认框里说，见 LibConfirmOp）。
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions.forEach { a ->
                    TextButton(enabled = !busy, onClick = { onAction(a, b) }) { Text(a.title) }
                }
            }
        }
    }

    if (clickKind == null) {
        GdInfoCard {
            body()
        }
    } else {
        GdInfoCard(
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = say
                role = Role.Button
            },
            onClick = { if (!busy) onAction(clickKind, b) }
        ) {
            body()
        }
    }
}

/**
 * 「违约与封禁」那一块。
 *
 * 三句都要在：**当前次数**、**这是在这一页记录里数出来的**（平台分页给，别的地方还有没有
 * 我们不知道）、以及**平台那条规矩**（开始后 65 分钟内没签到就记一次违约）。
 * 到 3 次时再多一句封禁提示（[BookingClock.banText]），**并且写明以平台为准** ——
 * 读不到封禁状态就不替平台宣布结果。
 */
@Composable
private fun MineViolationBlock(violations: Int, rowsAreEmpty: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            "当前违约次数 $violations",
            style = MaterialTheme.typography.labelLarge
        )
        Text(
            if (rowsAreEmpty) {
                "这一页现在一条记录都没有，所以数出来是 0。平台是分页给的，别的页上还有没有我们不知道。"
            } else {
                "这个数是我在这一页拿到的记录里数出来的（状态码 7 的那几条）。" +
                    "平台是分页给的，别的页上还有没有我们不知道。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "平台的规矩是预约开始后 ${BookingClock.GRACE_MINUTES} 分钟内没签到就记一次违约。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val ban = BookingClock.banText(violations)
        if (ban.isNotBlank()) {
            Text(
                ban,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

/**
 * 卡片里那一行「地点与位置」：**区域 / 楼层 / 馆 + 座位名或房间名**
 * （判据在 [BookingClock.placeLineOf]，两样都空时回空串、这一段整段不画）。
 */
private fun placeLine(b: SeatJson.Booking): String {
    val place = BookingClock.placeLineOf(b)
    if (place.isNotBlank()) return place
    return if (b.isRoom) "研讨间（这条记录没写是哪一间）" else "座位（这条记录没写是哪一个）"
}

/**
 * 卡片里那一行「时间段」。
 *
 * 与 `BookingKind.lineOf` 的第二段是同一个口径（`19:55–22:00` 这种，跨天那种退回
 * `Booking.timeText` 的带日期写法），只是这里**单独画一行**，所以另写一遍取法 ——
 * 用的还是那几个现成的件（[SeatWindow.dateOf] / [SeatWindow.minutesOf] / [SeatWindow.hhmm]），
 * 不另立一套时间解析。两头都认不出时回空串（这一段不出现）。
 */
private fun timeSpanOf(b: SeatJson.Booking): String {
    val a = clockOf(b.start)
    val z = clockOf(b.end)
    if (a.isBlank() && z.isBlank()) return ""
    if (a.isNotBlank() && z.isNotBlank()) {
        // 跨天只写时刻会看成倒着走，退回 Booking 自己那句带日期的写法
        if (SeatWindow.dateOf(b.start) != SeatWindow.dateOf(b.end)) return b.timeText
        return "$a–$z"
    }
    return if (a.isNotBlank()) a else "到 $z"
}

/** `2026-10-15 19:55:00` → `19:55`；认不出回空串（那一段就不画）。与 `BookingKind` 同一口径。 */
private fun clockOf(stamp: String): String {
    val s = stamp.trim()
    if (s.isBlank()) return ""
    val day = SeatWindow.dateOf(s)
    val rest = if (day.isBlank()) s else s.substring(day.length).trim()
    val mins = SeatWindow.minutesOf(rest)
    return if (mins < 0) "" else SeatWindow.hhmm(mins)
}

/**
 * 「我的」这一页这一次要取的三样东西。
 *
 * @param rows      这一页的分组列表（座位 + 空间合起来，与下面那块列表逐字同一份口径）
 * @param pinned    卡片要摆的那一条（[BookingClock.pinnedOf] 说了算）
 * @param fallback  退回去用的那些（`mybooking` 里已经结束的），违约次数要把它们也数上
 */
private data class MinePlan(
    val rows: List<SeatJson.Booking>?,
    val pinned: SeatJson.Booking?,
    val fallback: List<SeatJson.Booking>?
)

/**
 * 取「最新一次预约」与「这一页有哪些记录」。
 *
 * 顺序（用户 2026-10-15 的原话）：**先 `mybookingInProgress`**（正在用的那一趟）；
 * **一条都没有时**退到 `mybooking?bookingstatus=0` 里**最近结束**的那一条，
 * 卡片上如实标注「这是最近一次（已经结束）」。`mybookingInProgress` 读不到（要登录 /
 * 连不上）就整块如实说读不到 —— 不拿一份空表冒充「你没有预约」。
 *
 * 两条如实：① 这一趟真拿到的那些才进 [MinePlan]（违约次数照它数，平台分页给，
 * 所以界面上写明「这是在这一页记录里数出来的」）；② 退回去的那一份里**只挑已经结束的**
 * （还占着座位的四种不许冒充「最近一次已经结束」，判据在 [BookingClock.pinnedOf]）。
 */
private fun minePlan(vm: RootViewModel): NetResult<MinePlan> {
    val live = vm.lib.wslib.mySeatBookingsInProgress(0).valueOrNull()
        ?: return NetResult.Failed("没读到正在用的预约", null)
    // 正在用的一条都没有时才去要历史那份：多问一次网络，但不问就没得退
    // （退回去的那一份就是历史那份，所以那一次也顺手把空间那一半省了）。
    val fallback = if (live.isEmpty()) vm.lib.wslib.mySeatBookings(0).valueOrNull().orEmpty() else emptyList()
    val tail = if (fallback.isEmpty()) vm.lib.wslib.myRoomBookings().valueOrNull().orEmpty() else emptyList()
    return NetResult.Ok(
        MinePlan(
            rows = live + fallback + tail,
            pinned = BookingClock.pinnedOf(live, fallback),
            fallback = fallback
        )
    )
}

// ------------------------------------------------------------ 违约提示那一位（本机偏好）

/**
 * 读「已经提示过第 3 次违约」那一位（本机偏好，文件名与键名在 [BookingClock]）。
 *
 * 为什么不去改 `data/prefs/Prefs.kt`：那是别人这一批在动的文件。按 `SeatReminder.PREF`
 * 那套办法自己开一个偏好文件，只放这一位，谁也不影响。
 *
 * 这一位**整台手机一份、不按账号分**：换个账号登录时不会各自记一份。取舍写在前面 ——
 * 分不出账号的后果是「换了账号、次数又到 3 次却不再提示一次」，比反过来（换个账号就把
 * 提示重置、每次登录都弹一遍）轻，而且这一页本来就只在登录后才画得出来。
 */
private fun banWarned(ctx: Context): Boolean =
    banPrefs(ctx).getBoolean(BookingClock.BAN_WARNED_KEY, false)

/** 点过「我已知晓」之后落盘（读法见 [banWarned]）。 */
private fun markBanWarned(ctx: Context) {
    banPrefs(ctx).edit().putBoolean(BookingClock.BAN_WARNED_KEY, true).apply()
}

/** 违约次数掉回 3 次以下时把这一位清掉：这样下一次再攒到 3 次还会再提示一次。 */
private fun unmarkBanWarned(ctx: Context) {
    banPrefs(ctx).edit().putBoolean(BookingClock.BAN_WARNED_KEY, false).apply()
}

private fun banPrefs(ctx: Context) =
    ctx.applicationContext.getSharedPreferences(BookingClock.BAN_WARNED_PREF, Context.MODE_PRIVATE)

// ------------------------------------------------------------ 我的预约：分组、每行、按钮

/**
 * 底部那格「我的」自己在做的那几件事（[LibMinePane] 里那几颗按钮）。
 *
 * 名字就是按钮上那颗字，[title] 同时当弹窗标题 —— 少一份映射就少一处走样。
 */
private enum class MineActionKind(val title: String) {
    SIGN_IN("签到"),
    LEAVE_SHORT("临时离开"),
    LEAVE_BACK("回到座位"),
    SIGN_OFF("签退"),
    CANCEL("取消预约")
}

/**
 * 一条预约在这一页上给哪几颗按钮。
 *
 * 状态 → 按钮的对应关系是**固定的**：
 *   · [BookingKind.Kind.BOOKED] 已预约 → 签到、**取消预约**
 *   · [BookingKind.Kind.SIGNED] 已签到 → 临时离开、签退
 *   · [BookingKind.Kind.LEFT] 临时离开 → 回到座位、签退
 *   · [BookingKind.Kind.BACK] 已返回 → 临时离开、签退
 * 其余（[BookingKind.Kind.SIGNED_OUT] / [BookingKind.Kind.VIOLATED] /
 * [BookingKind.Kind.CANCELED] / [BookingKind.Kind.UNKNOWN]）**一颗都不给** ——
 * 已经收场的再点也是白点，状态认不出的更不该由我们替它挑一个动作。
 *
 * ## 「取消预约」为什么只挂在 [BookingKind.Kind.BOOKED] 上
 * 只有**还没签到**（也就是还没开始用）的那一条才有这一步：已签到的再取消，平台自己会回一句
 * 「已开始不能取消」，那是它的事，我们不给这颗按钮（给了就是让用户白点一次）。
 * 座位与研讨间走两个接口，按 [SeatJson.Booking.isRoom] 分，见 [callOp]。
 */
private fun actionsOf(kind: BookingKind.Kind): List<MineActionKind> = when (kind) {
    BookingKind.Kind.BOOKED -> listOf(MineActionKind.SIGN_IN, MineActionKind.CANCEL)
    BookingKind.Kind.SIGNED -> listOf(MineActionKind.LEAVE_SHORT, MineActionKind.SIGN_OFF)
    BookingKind.Kind.LEFT -> listOf(MineActionKind.LEAVE_BACK, MineActionKind.SIGN_OFF)
    BookingKind.Kind.BACK -> listOf(MineActionKind.LEAVE_SHORT, MineActionKind.SIGN_OFF)
    else -> emptyList()
}

/**
 * 没有按钮的那些行要说一句实话。
 *
 * 分两种：已经收场（已签退 / 已违约 / 已取消）说「这条已经收场了，不用再操作」；
 * 认不出的状态说「状态认不出，先别在这儿动手」—— 两者不许混，
 * 用户看到第二句才知道该去平台上核对，而不是以为自己没事了。
 */
private fun idleLine(kind: BookingKind.Kind): String = when (kind) {
    BookingKind.Kind.SIGNED_OUT, BookingKind.Kind.VIOLATED, BookingKind.Kind.CANCELED ->
        "这条已经收场了，不用再操作"
    else -> "状态认不出，先别在这儿动手"
}

/** 折叠块的一行标题（只在内容里出现，标题由 [LibFold] 自己画） */
private data class MineFold(val group: BookingKind.Group, val count: Int, val open: Boolean)

/** 一条预约画成的一行：正文 + 这一条当前该给哪几颗按钮 */
private data class MineRow(
    val b: SeatJson.Booking,
    val actions: List<MineActionKind>
)

/** 列表里每一行都要一个稳定的 key：同一条预约只由平台给的那个编号认 */
private fun rowKey(b: SeatJson.Booking): String = b.id.ifBlank { b.what + b.start }

/**
 * 把分组摊平成一串可画的段：**每组的标题块永远画**（空组不算数，[BookingKind.groupOfBookings]
 * 已经把空组丢掉了），展开的那一组下面跟着它的行。
 *
 * @param folds 用户手动折过的那几组（`null` = 没碰过 → 只有「进行中」默认展开）
 */
private fun foldRows(
    grouped: Map<BookingKind.Group, List<SeatJson.Booking>>,
    folds: Map<BookingKind.Group, Boolean?>
): List<Any> {
    val out = ArrayList<Any>()
    for (g in BookingKind.groupOrder()) {
        val list = grouped[g] ?: continue
        val open = folds[g] ?: (g == BookingKind.Group.RUNNING)
        out.add(MineFold(g, list.size, open))
        if (!open) continue
        for (b in list) out.add(MineRow(b, actionsOf(BookingKind.kindOf(b.status))))
    }
    return out
}

/** 一条预约的正文那一行；平台什么都没写时照实说，不留空白（[BookingKind.lineOf] 也不编） */
private fun lineOf(b: SeatJson.Booking): String {
    val line = BookingKind.lineOf(b)
    return line.ifBlank { "这条记录没写约的是什么" }
}

/**
 * 「我的预约」这一次要拉的清单：**座位与研讨间各拉一次再合起来**。
 *
 * 分组的四组标题同时要装得下座位与空间两种预约，只拉座位那一半会让研讨间从这一页消失。
 * 空间那一半**拉失败不算整体失败**（它的接口还没在真账号上验过）：座位那一半照常显示，
 * 少的那几间由用户下一次刷新再看 —— 不拿一个假空表冒充「你没有研讨间预约」。
 */
private fun loadMine(vm: RootViewModel): NetResult<List<SeatJson.Booking>> {
    val seat = vm.lib.wslib.mySeatBookings(status = 0)
    val seatRows = seat.valueOrNull() ?: return seat.castFailure()
    val roomRows = vm.lib.wslib.myRoomBookings().valueOrNull().orEmpty()
    return NetResult.Ok(seatRows + roomRows)
}

/**
 * 点了确认之后真正发出去的那一个请求；接口签名见 `WslibApi`。
 *
 * 为什么整条 [SeatJson.Booking] 都要传进来（而不是只给一个编号）：**取消要分座位与研讨间**
 * 两个接口（`cancelSeat` / `cancelRoom`），判据是平台在 `seatName`/`roomName` 里给的那个
 * 差别 —— [SeatJson.Booking.isRoom] 就是按这个算的（见 `SeatJson.bookings` 的解析）。
 * 签到 / 签退 / 临时离开那一组只有座位有，研讨间那半边不给这几颗按钮（见 [actionsOf]）。
 */
private fun callOp(vm: RootViewModel, kind: MineActionKind, b: SeatJson.Booking): NetResult<String> =
    when (kind) {
        MineActionKind.SIGN_IN -> vm.lib.wslib.signIn(b.id)
        MineActionKind.SIGN_OFF -> vm.lib.wslib.signOff(b.id)
        MineActionKind.LEAVE_SHORT -> vm.lib.wslib.leaveShort(b.id)
        MineActionKind.LEAVE_BACK -> vm.lib.wslib.leaveBack(b.id)
        MineActionKind.CANCEL ->
            if (b.isRoom) vm.lib.wslib.cancelRoom(b.id) else vm.lib.wslib.cancelSeat(b.id)
    }

/**
 * 一次写操作之后给用户看的那一句，形如 `签到 · 成功`。
 *
 * **一个字都不自己编**（工程硬约定）：成功就显示服务器给的那句话（`Ok.data`），
 * 失败显示它的 `message`，认不出的那句英文 i18n 兜底串交给 [LibText.serverSaid]
 * 抠出错误码来转述。前面那个动作名只是「用户点了哪一颗按钮」，
 * 不是对结果的解释；真正的结果一律是平台的原话。
 */
private fun opLine(kind: MineActionKind, r: NetResult<String>): String = when (r) {
    is NetResult.Ok -> kind.title + " · " + LibText.serverSaid(r.data)
    is NetResult.NeedLogin -> kind.title + " · " + r.message(LibText.needLogin("做这一步"))
    is NetResult.Rejected -> kind.title + " · " + LibText.serverSaid(r.message)
    is NetResult.Failed -> kind.title + " · " + r.message("连不上智慧空间")
}

/** 确认框正文里指清是哪一条预约：座位名与时间都用 [BookingKind.lineOf] 那一行 */
private fun opTargetOf(b: SeatJson.Booking): String = "这一条是 " + lineOf(b)

/**
 * 点完按钮、还没发出去的那一步：**先问一句再动手**（用户点名要确认弹窗）。
 *
 * 为什么会弹一个框：用户点名要「先确认再动手」，而这一页的行本来就挤（一行里可能
 * 同时有「临时离开」和「签退」两颗），点错一颗的代价是座位被平台收走。提交期间
 * 确认与取消两颗都灰着 —— 把弹窗半路关掉、请求还在飞，是这一页最容易出的账。
 * 正文里那一行与列表里那一行是同一个 [BookingKind.lineOf]，两处说法不会打架。
 */
@Composable
private fun LibConfirmOp(
    kind: MineActionKind,
    b: SeatJson.Booking,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("确认" + kind.title) },
        text = {
            Column {
                Text(opTargetOf(b))
                Text(
                    confirmAsk(kind),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (busy) {
                    Text(
                        "正在提交，先别退出这一页",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) {
                Text(if (busy) "正在提交" else "确定")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 确认框里问的那一句话（按动作不同，别把「签退」问成「签到」） */
private fun confirmAsk(kind: MineActionKind): String = when (kind) {
    MineActionKind.SIGN_IN -> "签到之后这条座位才算真的坐上了。确定现在签到吗？"
    MineActionKind.SIGN_OFF -> "签退之后这次使用就结束了，位子会被平台收回去。确定现在签退吗？"
    MineActionKind.LEAVE_SHORT -> "临时离开会把座位留着，回来之后记得点一次回到座位。确定现在离开吗？"
    MineActionKind.LEAVE_BACK -> "回到座位之后这条预约继续算着。确定已经回来了吗？"
    // 与「删除」那句必须分清：删除只动这台手机上的记录，取消是去平台上把预约撤掉
    MineActionKind.CANCEL ->
        "这是取消平台上的预约，不是从本机记录里删掉 —— 撤销之后这个位子就放给别人了，" +
            "平台上那条会变成「已取消」留在记录里。确定现在取消吗？"
}

/**
 * 「我的预约」里的一行。
 *
 * 左边是 [BookingKind.lineOf] 那一行（位置 + 时段 + 状态），右边是这一条当前能做的事：
 * 有动作就给那几颗按钮（点了走 [onAction] → 确认框），已经收场的就写一句实话
 * （[idleLine]）。已经结束的记录还多一颗「删除」或「恢复」—— 那是**本机**的记录，
 * 判据在 [BookingArchive]，与平台上的预约是两回事（KDoc 在 `data/prefs/Prefs.kt`）。
 *
 * 按钮只画文字，不画图标：读屏软件念的就是这几颗字，图标反而把「临」这种短字挤没了。
 */
@Composable
private fun MineBookingRow(
    b: SeatJson.Booking,
    line: String,
    actions: List<MineActionKind>,
    canDelete: Boolean,
    hidden: Boolean,
    busy: Boolean,
    onAction: (MineActionKind) -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit
) {
    val kind = BookingKind.kindOf(b.status)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(line, style = MaterialTheme.typography.bodyMedium)
        Text(
            BookingKind.label(kind),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (actions.isEmpty()) {
                Text(
                    idleLine(kind),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            } else {
                actions.forEach { a ->
                    // 忙着的时候按钮不变字：五颗都写成「正在提交」的话，
                    // 读屏软件念出来的是同一句话，用户听不出自己点的是哪一件事。
                    // 那颗字只在确认框里说（见 LibConfirmOp 的 busy 分支）。
                    TextButton(enabled = !busy, onClick = { onAction(a) }) { Text(a.title) }
                }
            }
            // 结束了的记录才允许在本机删掉；删掉的那些给一颗「恢复」把它找回来
            if (hidden) {
                TextButton(enabled = !busy, onClick = onRestore) { Text("恢复") }
            } else if (canDelete) {
                TextButton(enabled = !busy, onClick = onDelete) { Text("删除") }
            }
        }
    }
}

/** 已删除的那一条：只留一句「哪条 + 什么时候」，右边一颗「恢复」。 */
@Composable
private fun HiddenBookingRow(b: SeatJson.Booking, onRestore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            listOf(b.what.ifBlank { if (b.isRoom) "研讨间" else "座位" }, b.where, b.timeText)
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onRestore) { Text("恢复") }
    }
}

/** 一小节标题（在 LazyColumn 里用，所以不是 GdSection） */
@Composable
private fun LibSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
