package com.haut.assistant.ui.lib

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.haut.assistant.assistant.BookPlan
import com.haut.assistant.lib.LibNav
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.OpacJson
import com.haut.assistant.lib.SeatDraw
import com.haut.assistant.lib.SeatFilter
import com.haut.assistant.lib.SeatJson
import com.haut.assistant.lib.SeatPick
import com.haut.assistant.lib.SeatWindow
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdInfoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「预约」那颗按钮弹出来的窗 —— **在智慧空间里给用户约一个座位**，不是约这本书
 * （用户 2026-10-16 的要求；原来那条走图书馆委托的路已经被图书馆自己拒了，
 * 界面上的原话是「图书馆没接受这次委托（回包码 -1）」）。
 *
 * ## 弹窗里有三样东西，顺序不许换
 *  ① **这本书在哪儿**（[placeLine]，由调用方用 `LibText.bookSeatWhere` 拼好）——
 *    馆藏地、索书号、状态照图书馆回包的原样写，一个字都不编；
 *  ② **诚实口径**（`LibText.BOOK_SEAT_HONEST`，摆在 [GdInfoCard] 里最显眼的位置）——
 *    这一次约的是座位，书要用户自己去架上取。**这一句是硬要求，不许省**；
 *  ③ **两条路**（用户点名的两种）：
 *     · [LibText.BOOK_SEAT_RANDOM] —— 随机挑一个现在空着的座位，挑到就提交；
 *     · [LibText.BOOK_SEAT_MANUAL] —— 在同一弹窗里展开座位图，点哪一格就约哪一格。
 *
 * ## 按「书所在的书库」优先（用户 2026-10-17 的要求）
 * 用户看的是真机截图：弹窗写着「高等数学在六楼东书库」，可随机却可能约到别的楼层去。
 * 现在两条路都先认这本书的馆藏地（`holding.where`，由 [SeatDraw.placeOf] 解析成
 * [SeatDraw.ShelfPlace]，**纯逻辑、单测钉着**），再把**与它同层同方位同书库的区域排在候选最前**：
 *  · 随机那条路 —— 按 [SeatDraw.rank] 的先后逐处问座位图，拿到座位图之后**只在该书同书库的
 *    那几个区域的座位里抽**（[SeatDraw.pick] 的那个参数就是这几个区域 id）；那一处满员时
 *    回 `null`、接着问下一处区域；
 *  · 展开那条路 —— 座位图那一批区域的先后也把匹配的排前面（[SeatDraw.rank]），
 *    座位图里的座位点哪一格就约哪一格（用户自己点的，不替他挑）。
 *
 * **一处都没对上就退回现在的行为**（[SeatDraw.rank] 原样把候选还回去、[SeatDraw.pick] 收到
 * 空集时按老办法在整个候选里抽），**认不出就不猜**（不许默认成某一层）。这一点在界面上照实说清：
 * 认得出时摆 [LibText.bookSeatPreferNote]，认不出时摆 [LibText.bookSeatNoPlaceNote]，
 * 一处都没对上时摆 [LibText.bookSeatNoMatchNote] —— 三句话都比「反正是随机」诚实。
 *
 * ## 「更多」那颗按钮（用户 2026-10-17 的要求）
 * 摆在诚实口径那一张卡片下面（[LibText.BOOK_SEAT_MORE]），**点了去图书馆页底部五格里的
 * 「预约」那一格** —— 也就是现在那个能自己挑楼层、挑区域、挑连座的「全部座位预约」界面
 * （`Route.Lib` + `LibNav.BOOK` → `ui/lib/LibBookPane.kt` 的 `LibSeatSection`）。
 * **不新建路由**：那一格是图书馆这一页的页内状态（见 [LibNav] 的说明），所以走
 * `vm.nav.push(Route.Lib)` + `vm.libOpenSub(LibNav.BOOK)`，先关掉这个弹窗。
 *
 * ## 嵩山路校区的书：不给两条路（用户 2026-10-17 的要求）
 * 馆藏地里出现 `嵩山路` 时（真数据里长这样 —— `总馆 - 01 嵩山路流通库`，判据是
 * [SeatDraw.sameBuildingLocked]），弹窗里**一条路都不给**：不画随机、不画展开、
 * **一次请求都不发**（连区域表都不去问），只摆 [LibText.BOOK_SEAT_SONGSHAN] 那段说明，
 * 但保留 [LibText.BOOK_SEAT_MORE] 那颗按钮让用户还能自己去「预约」那一格看看。
 *
 * 背后的实情（如实写在这里，不是免责）：嵩山路＝平台里的「东区图书馆」（`buildingId` 2，
 * 见 `assistant/BookPlan.Campus.SONGSHAN`），它那一层的 `isOpen` 实测是 0、座位图接口回
 * **`code 1111`**、正文是空的 ⇒ **现在真约不上**，所以这里不是我们不给路。
 *
 * ## 复用的是哪一套（一处都不另写）
 *   · 区域表与「能约」的判据 —— `seatPlan(vm)`（`ui/lib/LibBookPane.kt`，与「预约」那一格
 *     同一份）→ [BookPlan.bookableRegions]（区域的 `can` + 它挂的那层 `isOpen`）
 *     → [BookPlan.regionOrder]（可约座位多的排前面）→ [SeatDraw.rank]（同书库的提前）；
 *   · 筛选 —— [SeatFilter]（方位 / 区域多选，`pick` 与 `MAX_MERGE_REGIONS` 都是它那一套）；
 *   · 座位格与配色 —— [SeatCell] + [SEAT_COLUMNS]（一行四个，与「预约」那一格逐字同一个形态）；
 *   · 时段 —— 平台的 `getDefaultTime`（`WslibApi.defaultTime`），时长取「预约」那一格的默认档
 *     [SEAT_HOURS] 小时、不超过它给的闭馆时间（[SeatWindow.endOf]）；
 *   · 提交 —— [com.haut.assistant.lib.WslibApi.bookSeat]（`channel=1001` + 时间带秒，
 *     与「预约」那一格、与预约助手走的是同一条已经跑通过的提交）；
 *   · 挑座位与「按书库优先」—— [SeatDraw]（纯逻辑，单测钉着）。
 *
 * ## 提交只有一次
 * 选中就提交（用户要求「选择后自动提交」），**一次只发一枪**：先显示
 * [LibText.bookSeatPicked]（正在提交哪个座位、哪一处、哪一段时间），结果照实呈服务器原话
 * （成功/失败都不自己编话）。成功之后那个 `done` 会把两条路收起来，不再让用户点第二次
 * （再点就是替用户多提交一次）。
 *
 * ## ⚠️ 没验到的那一步（如实写在这里）
 * **座位预约这条写操作从来没有在真机上成功验证过**：仓库里记着的那一次「真约上了」是
 * **模拟器 + 真账号**（第七批，`channel=1001` + 时间带秒），真机一次都没有；而**这一段代码
 * 本身交付时也没在任何设备上跑过**（只过了编译与单测）。所以这里的成功提示照抄服务器的原话，
 * **不承诺一定约得上**。
 *
 * @param placeLine 这本书在哪儿那一段（调用方用 `LibText.bookSeatWhere` 拼，书名已经在里面）
 * @param holding **这一册的真馆藏**（调用方那边就是传给 `bookSeatWhere` 的那一处）。
 *   这一层只从它读馆藏地（`holding.where`）来认「这本书在哪一片」与「是不是嵩山路」，
 *   别的一概不管；**认不出就是无偏好**（[SeatDraw.placeOf] 回 [SeatDraw.NO_PLACE]）。
 *   `null` = 调用方没给（这一册馆藏没读到），这时一律按无偏好走。
 * @param onDismiss 关掉弹窗（点 ×、点「知道了」、按返回键都走它）
 * @param onResult 有结果要带回页面上那一行时走它（**没提交过就不带话回去**）
 */
@Composable
fun LibBookSeatDialog(
    vm: RootViewModel,
    placeLine: String,
    holding: OpacJson.Holding? = null,
    onDismiss: () -> Unit,
    onResult: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    // 这本书在哪一片（纯逻辑认出来的；认不出＝无偏好，退回现在的行为）。
    // 从 holding 算，认不出再退回调用方拼好的那句馆藏地原文（调用方没传 holding 时也能用）。
    val where = holding?.where.orEmpty().ifBlank { placeLine }
    val place = remember(where) { SeatDraw.place(where) }

    // 嵩山路那一片平台没开放（层 isOpen=0、座位图回 code 1111）：一条路都不给、一次请求都不发。
    val locked = remember(where) { SeatDraw.sameBuildingLocked(where) }

    // 区域表（与「预约」那一格同一份，见 seatPlan 的 KDoc）
    var plan by remember { mutableStateOf<SeatPlan?>(null) }
    var planLoading by remember { mutableStateOf(true) }
    var planFail by remember { mutableStateOf("") }
    var nonce by remember { mutableStateOf(0) }

    // 提交
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }

    // 展开那条路
    var gridOpen by remember { mutableStateOf(false) }
    var onlyCan by remember { mutableStateOf(true) }
    var dirs by remember { mutableStateOf(emptySet<String>()) }
    var pickedRegions by remember { mutableStateOf(emptySet<Int>()) }
    var gridNonce by remember { mutableStateOf(0) }
    var gridLoading by remember { mutableStateOf(false) }
    var gridFail by remember { mutableStateOf("") }
    var gridPages by remember { mutableStateOf<List<DialogRegion>>(emptyList()) }

    /** 关掉：**提交过就把结果带回页面上那一行**，没提交过就一个字都不带 */
    val finish: () -> Unit = {
        if (result.isNotBlank()) onResult(result)
        onDismiss()
    }

    LaunchedEffect(nonce, locked) {
        // 嵩山路那一片平台没开放：**一次请求都不发**（连区域表都不问），只如实说明
        if (locked) {
            planLoading = false
            return@LaunchedEffect
        }
        planLoading = true
        planFail = ""
        when (val r = withContext(Dispatchers.IO) { seatPlan(vm) }) {
            is NetResult.Ok -> plan = r.data
            is NetResult.NeedLogin -> {
                planFail = r.message("登录已过期")
                needLogin = true
            }
            is NetResult.Rejected -> planFail = r.message("智慧空间没给区域列表")
            is NetResult.Failed -> planFail = r.message("连不上智慧空间")
        }
        planLoading = false
    }

    val query = SeatFilter.Query(dirs = dirs, regions = pickedRegions, want = 1)

    // 展开座位图：按现成的筛选挑出能约的区域（最多 SeatFilter.MAX_MERGE_REGIONS 个），
    // 逐处问一次默认时段、再按那一处的时段取座位图（与 LibSeatSection 同一套顺序）。
    // 那一批区域的**先后**过一遍 SeatDraw.rank：与书所在书库匹配的排最前面（用户 2026-10-17）。
    LaunchedEffect(gridOpen, onlyCan, query, gridNonce, plan, place) {
        if (!gridOpen) return@LaunchedEffect
        val p = plan ?: return@LaunchedEffect
        gridLoading = true
        gridFail = ""
        gridPages = emptyList()
        val hits = SeatFilter.pick(p.regions, p.layers, query)
        val open = BookPlan.bookableRegions(hits, p.layers)
        val shown = SeatDraw.rank(BookPlan.regionOrder(open, 0), place).take(SeatFilter.MAX_MERGE_REGIONS)
        val out = ArrayList<DialogRegion>()
        for (region in shown) {
            val slot = withContext(Dispatchers.IO) { slotOf(vm, region) } ?: continue
            val r = withContext(Dispatchers.IO) {
                vm.lib.wslib.seats(region.id, slot.stampStart, slot.stampEnd, onlyCan)
            }
            out.add(
                when (r) {
                    is NetResult.Ok -> DialogRegion(slot, r.data, "")
                    is NetResult.NeedLogin -> {
                        needLogin = true
                        DialogRegion(slot, null, r.message("登录已过期"))
                    }
                    is NetResult.Rejected -> DialogRegion(slot, null, r.message("这一处的座位没取到"))
                    is NetResult.Failed -> DialogRegion(slot, null, r.message("这一处的座位没取到"))
                }
            )
        }
        gridPages = out
        // 分三种如实说，**别混成一句**：
        //  · 一个能约的区域都没筛出来（区域表空了，或者这些区域今天都不能约）；
        //  · 区域筛出来了、但一处都没拿到时段（闭馆前后平台不给）；
        //  · 拿到时段了、某一处的座位图没取到 —— 那一处自己带一句失败原因（在 out 里）。
        if (shown.isEmpty()) {
            gridFail = LibText.BOOK_SEAT_NO_REGION
        } else if (out.isEmpty()) {
            gridFail = LibText.BOOK_SEAT_NO_WINDOW
        }
        gridLoading = false
    }

    /** 区域 chips 的候选：先过方位筛（与「预约」那一格的「区域」那一块同一条口径） */
    val regionChoices = plan?.let {
        SeatDraw.rank(
            SeatFilter.pick(it.regions, it.layers, SeatFilter.Query(dirs = dirs, want = 1)),
            place
        )
    }.orEmpty()

    /**
     * 这一批能约的区域里，与书所在书库**对得上**的那几处（[SeatDraw.matching]）。
     *
     * 只用来写说明句与排画图的先后（[LibText.bookSeatPreferNote] / [LibText.bookSeatNoMatchNote]）：
     * 「先在哪儿找、找不到再去哪儿」这句话要说得出来，用户才知道这一步到底做了什么。
     */
    val preferHits = plan?.let { p ->
        SeatDraw.matching(BookPlan.bookableRegions(p.regions, p.layers), place).map { it.id }.toSet()
    }.orEmpty()

    /** 认出了楼层方位、却一处都没匹配上时的那句里要写的去处（前几处，与随机那条路同一个数） */
    val willTry = BookPlan.regionOrder(BookPlan.bookableRegions(plan?.regions.orEmpty(), plan?.layers.orEmpty()), 0)
        .take(BookPlan.MAX_REGION_TRIES)
        .map { it.name }

    /**
     * 点「更多」：**去图书馆页底部五格里的「预约」那一格** —— 也就是现在那个「全部座位预约」
     * 的界面（`Route.Lib` + `LibNav.BOOK`，见 `ui/lib/LibBookPane.kt` 的 `LibSeatSection`）。
     *
     * 两步都要。`switchTab` 管一级标签（图书馆那一摊会收起底部主导航，必须真的切过去），
     * `libOpenSub` 管这一页里的子页（那几格**不是路由**，见 `LibNav` 的 KDoc，所以没有
     * `Route.LibBook` 这种路由，**也不许新建一个**）。先摆好子页再 [finish]，
     * 用户从弹窗出来看到的就是「预约」那一格，而不是弹窗底下那块原页面。
     */
    val showMore: () -> Unit = {
        vm.nav.push(Route.Lib)
        vm.libOpenSub(LibNav.BOOK)
        finish()
    }

    Dialog(
        onDismissRequest = { if (!busy) finish() },
        // 全屏：座位图比 AlertDialog 的正文区宽得多（一行四个格子，还有多选筛选）
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("预约座位", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (!busy) finish() }, enabled = !busy) {
                        Icon(Icons.Filled.Close, contentDescription = "关掉这个弹窗，什么都不提交")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    // ---- ① 这本书在哪儿（照图书馆给的原样）
                    Text(
                        placeLine,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    )

                    // ---- ② 诚实口径（这一句是硬要求，摆在最显眼的位置）
                    GdInfoCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(LibText.BOOK_SEAT_HONEST, style = MaterialTheme.typography.bodyMedium)
                    }

                    // ---- ②b 「更多」：去图书馆页底部那格「预约」（现在那个全部座位预约的界面）。
                    // 两条路都在时它摆在诚实口径下面（用户 2026-10-17 要求的那一颗），
                    // 嵩山路那一支里也留着它 —— 那时用户只剩这一条路可走。
                    MoreButton(onClick = showMore, enabled = !busy)

                    // ---- ②c 嵩山路校区：那一片平台没开放（层 isOpen=0、座位图回 code 1111）。
                    // 一条路都不给、一次请求都不发：只如实说明 + 上面那颗「更多」。
                    // 写成「locked 且不再加载中」是为了不让那句「正在问智慧空间…」跟着露出来
                    // —— 这一支压根不问。
                    if (locked && !planLoading) {
                        Text(
                            LibText.BOOK_SEAT_SONGSHAN,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }

                    // ---- ③ 两条路（结果出来之前才给点）
                    if (!locked) {
                        Text(
                            if (done) "这一次已经提交过了，下面是服务器回的话。" else LibText.BOOK_SEAT_PATHS,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }

                    if (busy) {
                        Text(
                            "正在提交，先别退出这一页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (result.isNotBlank()) {
                        Text(
                            result,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    if (planLoading && !locked) {
                        Text(
                            "正在问智慧空间今天有哪些区域能约…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (planFail.isNotBlank() && !locked) {
                        Text(
                            planFail,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = { nonce++ }) { Text("重试") }
                        }
                    }

                    val p = plan
                    if (p != null && !done && !locked) {
                        // 这一步到底先在哪儿找、找不到再去哪儿：三句话照实说（认不出／一处都没对上
                        // ／认出了也对上了），三者只出现一句 —— 含糊的「反正是随机」不算说明。
                        val preferNote = if (!place.unknown && preferHits.isEmpty()) {
                            LibText.bookSeatNoMatchNote(LibText.bookSeatShortPlace(place), willTry)
                        } else {
                            ""
                        }
                        Text(
                            if (place.unknown) {
                                LibText.bookSeatNoPlaceNote()
                            } else if (preferNote.isNotEmpty()) {
                                preferNote
                            } else {
                                LibText.bookSeatPreferNote(LibText.bookSeatShortPlace(place))
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    result = ""
                                    scope.launch {
                                        val r = drawAndSubmit(vm, ctx, p, System.currentTimeMillis(), place)
                                        result = r.text
                                        needLogin = r.needLogin
                                        done = r.ok
                                        busy = false
                                    }
                                }
                            ) { Text(LibText.BOOK_SEAT_RANDOM) }
                        }
                        Text(
                            LibText.BOOK_SEAT_RANDOM_NOTE,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                        )
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            TextButton(enabled = !busy, onClick = { gridOpen = !gridOpen }) {
                                Text(if (gridOpen) "收起座位图" else LibText.BOOK_SEAT_MANUAL)
                            }
                        }
                        Text(
                            LibText.bookSeatHours(SEAT_HOURS),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                        )

                        if (gridOpen) {
                            Text(
                                LibText.BOOK_SEAT_MANUAL_NOTE,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            // 筛选：方位与区域，多选口径照 SeatFilter（同一维度里「或」）
                            LibChips {
                                Text("方位", style = MaterialTheme.typography.bodySmall)
                                SeatFilter.DIRECTIONS.forEach { d ->
                                    FilterChip(
                                        selected = d in dirs,
                                        onClick = { dirs = flip(dirs, d) },
                                        label = { Text(d) }
                                    )
                                }
                            }
                            LibChips {
                                Text("区域", style = MaterialTheme.typography.bodySmall)
                                regionChoices.sortedByDescending { it.available }.forEach { r ->
                                    FilterChip(
                                        selected = r.id in pickedRegions,
                                        onClick = { pickedRegions = flip(pickedRegions, r.id) },
                                        label = { Text("${r.name}（${r.available}）") }
                                    )
                                }
                                if (regionChoices.isEmpty()) {
                                    Text("这几个条件凑不出区域，去掉一两个再试。", style = MaterialTheme.typography.labelSmall)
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
                            Text(
                                LibText.bookSeatGridNote(SeatFilter.MAX_MERGE_REGIONS),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            if (gridLoading) {
                                Text(
                                    "正在取座位图…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                            if (gridFail.isNotBlank()) {
                                Text(
                                    gridFail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                                    TextButton(onClick = { gridNonce++ }) { Text("重试") }
                                }
                            }
                            // 画的先后再排一次：与书所在书库匹配的那几处排最前面（用户 2026-10-17）。
                            // 排序是稳的，所以别的那几处维持加载顺序（可约座位多的先画）。
                            val pages = gridPages.sortedByDescending { page ->
                                page.slot.region.id in preferHits
                            }
                            pages.forEach { page ->
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                val layout = page.layout
                                if (layout == null) {
                                    Text(
                                        "${page.slot.region.name} —— 没取到",
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                    Text(
                                        page.fail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                                    )
                                } else {
                                    Text(
                                        seatHead(page.slot, layout, 1),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                    // 一行四个、不足的补空位（与 LibSeatSection 的座位图同一个形态；
                                    // 这里在外面那层 verticalScroll 里，所以手工分行，不用 LazyVerticalGrid）
                                    SeatPick.order(layout.seats).chunked(SEAT_COLUMNS).forEach { chunk ->
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                            chunk.forEach { s ->
                                                Box(Modifier.weight(1f)) {
                                                    SeatCell(s) {
                                                        if (!busy) {
                                                            busy = true
                                                            result = LibText.bookSeatPicked(
                                                                s.name,
                                                                page.slot.region.name,
                                                                page.slot.stampStart,
                                                                page.slot.stampEnd
                                                            )
                                                            scope.launch {
                                                                // 手动挑的这一格若正好在书所在书库那一片上，
                                                                // 结果后面补一句（与随机那条路同一个口径）
                                                                val r = withPreferNote(
                                                                    submitSeat(vm, ctx, s, page.slot),
                                                                    page.slot.region.id,
                                                                    preferHits
                                                                )
                                                                result = r.text
                                                                needLogin = r.needLogin
                                                                done = r.ok
                                                                busy = false
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            repeat(SEAT_COLUMNS - chunk.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 被要求重新登录：**不管这一枪是谁引起的**都给一条真能往下走的路
                    // （`LibAsync` 的 onLogin 是同一条口径：重试一万次也还是那一条过期会话）
                    if (needLogin) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            Button(onClick = {
                                vm.nav.push(Route.UnifiedLogin)
                                finish()
                            }) { Text("去登录智慧空间") }
                        }
                    }
                    if (result.isNotBlank()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            Button(enabled = !busy, onClick = { finish() }) { Text("知道了") }
                        }
                    }
                    Spacer(Modifier.size(16.dp))
                }
            }
        }
    }
}

/**
 * 弹窗里那颗「更多」（[LibText.BOOK_SEAT_MORE]）：**去图书馆页底部那格「预约」**。
 *
 * 单独一个私有 composable 只为一件事：这颗按钮**在两条路上都要有**（能约的书摆在诚实口径
 * 下面，嵩山路那一支只剩它一条路），两处各写一遍迟早会一边改了另一边没改。
 * 说明句跟着按钮走（[LibText.BOOK_SEAT_MORE_NOTE]）—— 用户点了会被带离这一页，
 * 不说清去哪儿他会以为弹窗坏了。
 */
@Composable
private fun MoreButton(onClick: () -> Unit, enabled: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(onClick = onClick, enabled = enabled) { Text(LibText.BOOK_SEAT_MORE) }
        Text(
            LibText.BOOK_SEAT_MORE_NOTE,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 「预约」那一格的默认时长（小时）—— 与 `ui/lib/LibBookPane.kt` 里 `hours` 的默认值同一个数 */
private const val SEAT_HOURS = 2

/** 一处区域画出来要用的一整套：时段 + 座位图（取不到座位图时 [layout] 为空、[fail] 是那句话） */
private data class DialogRegion(
    val slot: SeatSlot,
    val layout: SeatJson.SeatLayout?,
    val fail: String
)

/**
 * 一次提交的结果：给用户看的那句话 + 要不要带他去登录 + 是不是真约上了。
 *
 * 「约在哪一处」不在这里：那一处是调用方手里就有的（`slot.region.id`），
 * 补说明那一句（[withPreferNote]）在调用点跟着区域一起判断。
 */
private data class SeatSubmit(
    val text: String,
    val needLogin: Boolean = false,
    val ok: Boolean = false
)

/**
 * 一处区域的时段：平台的 `getDefaultTime` 给日期与开始时刻，时长取预约页那个默认档。
 *
 * **拿不到时段就回 `null`**（调用方据此不提交、如实说）：编一个时间窗出来，后果是提交一个
 * 用户没打算要的时段，或者干脆被平台拒掉。
 *
 * 这里的算法与 `ui/lib/LibBookPane.kt` 的 `LibSeatSection` 里那一段逐条对应
 * （`dateOf(startDate)` + `startTime` + `closeTime.ifBlank { endTime }` + `SeatWindow.endOf`），
 * 一处改了另一处也要跟着改。
 */
private fun slotOf(vm: RootViewModel, region: SeatJson.Region): SeatSlot? {
    val d = vm.lib.wslib.defaultTime(region.id).valueOrNull() ?: return null
    val date = SeatWindow.dateOf(d.startDate)
    val start = d.startTime
    val close = region.closeTime.ifBlank { d.endTime }
    val end = SeatWindow.endOf(start, SEAT_HOURS, close)
    if (SeatWindow.stamp(date, start).isBlank() || SeatWindow.stamp(date, end).isBlank()) return null
    return SeatSlot(region, date, start, close, end, false)
}

/**
 * 随机那条路：按现成的区域顺序**逐处问座位图**，第一个有空位的区域里随机挑一个，挑到就提交
 * （与 `assistant/BookRunner.kt` 的 `chooseSeat` 是同一条做法：最多问
 * [BookPlan.MAX_REGION_TRIES] 处，可约座位多的先问）。
 *
 * ## 顺序上多了一步（用户 2026-10-17 的要求）
 * 试的**还是那几个区域**（数目不变，仍然是 [BookPlan.MAX_REGION_TRIES]），但先后过了
 * 一遍 [SeatDraw.rank]：与书所在书库（[preferred]）完全对得上的排最前面，所以「先问的这几处」
 * 就是那一片。一处都没匹配上时 [SeatDraw.rank] 原样还回来，于是**退回现在的行为**。
 *
 * ## 抽签只在「书那一片」里（[LibText.BOOK_SEAT_PREFER_NOTE] 说的就是这件事）
 * [SeatDraw.matching] 先算出与书同书库的那几处区域 id，交给 [SeatDraw.pick]：**只在那些区域
 * 的座位里抽**。那一处今天满员时 [SeatDraw.pick] 回 `null`，于是接着问下一处区域
 * （这就是「那一带里没有空位时再往别的区域找」）；要是整个馆里都对不上（`hits` 是空集），
 * [SeatDraw.pick] 退回老行为、一个座位都不少。
 *
 * 一处都没问通时把**第一句失败原因**原样说出来（不冒充「没有空位」）；问通了但处处都满，
 * 才是 [LibText.BOOK_SEAT_NO_SEAT]。
 */
private suspend fun drawAndSubmit(
    vm: RootViewModel,
    ctx: Context,
    plan: SeatPlan,
    seed: Long,
    preferred: SeatDraw.ShelfPlace
): SeatSubmit {
    val all = BookPlan.bookableRegions(plan.regions, plan.layers)
    val ordered = SeatDraw.rank(BookPlan.regionOrder(all, 0), preferred)
    val regions = ordered.take(BookPlan.MAX_REGION_TRIES)
    if (regions.isEmpty()) return SeatSubmit(LibText.BOOK_SEAT_NO_REGION)
    // 与书同书库的那几处（完全对得上的）：抽签只在这些区域里，约上之后也靠它决定要不要补说明。
    // 认不出（无偏好）时这里是空集 —— 那时一个字都不许提「同书库那一片」，pick 也走老行为。
    val hits = SeatDraw.matching(all, preferred).map { it.id }.toSet()
    val fails = ArrayList<String>()
    var asked = 0
    for (region in regions) {
        val slot = withContext(Dispatchers.IO) { slotOf(vm, region) } ?: continue
        asked += 1
        val r = withContext(Dispatchers.IO) {
            vm.lib.wslib.seats(region.id, slot.stampStart, slot.stampEnd, true)
        }
        when (r) {
            is NetResult.Ok -> {
                // 座位只在**书那一片**里挑：这一处满员就回 null，接着问下一处区域；
                // 一处都没对上（hits 空）时它退回老行为，整个候选里抽
                val pick = SeatDraw.pick(r.data.seats, seed, hits)
                if (pick != null) {
                    return withPreferNote(submitSeat(vm, ctx, pick, slot), region.id, hits)
                }
            }
            is NetResult.NeedLogin -> return SeatSubmit(LibText.needLogin("约座位"), needLogin = true)
            is NetResult.Rejected -> fails.add(r.message("这一处的座位没取到"))
            is NetResult.Failed -> fails.add(r.message("这一处的座位没取到"))
        }
    }
    return if (asked > 0 && fails.size == asked) {
        SeatSubmit(fails.first())
    } else {
        SeatSubmit(LibText.BOOK_SEAT_NO_SEAT)
    }
}

/**
 * 约上之后，如果这一枪**打在书所在书库那一片**上，就在结果后面补一句说明。
 *
 * 补的只有「正好在那一片」这一种情况：没匹配上的时候不许提它（编一句「已经在六楼东书库
 * 给你找过了」而实际约在七楼，比不说更坏）。
 */
private fun withPreferNote(r: SeatSubmit, regionId: Int, hits: Set<Int>): SeatSubmit =
    if (r.ok && regionId in hits) r.copy(text = r.text + "\n\n这一枪是在与这本书同书库的那一片里挑的。") else r

/**
 * 提交一次座位预约（**一次只发一枪**），四种回包一种都不许漏。
 *
 * 参数形状与「预约」那一格完全相同：`WslibApi.bookSeat` 自己带 `channel=1001` 并把时间补成
 * `yyyy-MM-dd HH:mm:00`（少任何一个条件服务器会回 HTTP 200 + `code 500`）。
 * 成功之后**再读一次「我的预约」**把编号与座位名读回来（[afterSeatBooked]，与那一页同一套），
 * 顺便把这台手机的座位提醒排上；读不回来时不许说「会提前叫你一声」。
 */
private suspend fun submitSeat(
    vm: RootViewModel,
    ctx: Context,
    seat: SeatJson.Seat,
    slot: SeatSlot
): SeatSubmit {
    val r = withContext(Dispatchers.IO) { vm.lib.wslib.bookSeat(seat.id, slot.stampStart, slot.stampEnd) }
    return when (r) {
        is NetResult.Ok -> {
            val n = runCatching { afterSeatBooked(vm, ctx, seat.name) }.getOrDefault(0)
            SeatSubmit(LibText.bookSeatDone(seat.name, n), ok = true)
        }
        is NetResult.NeedLogin -> SeatSubmit(LibText.needLogin("约座位"), needLogin = true)
        is NetResult.Rejected -> SeatSubmit(r.message(LibText.BOOK_SEAT_REJECTED))
        is NetResult.Failed -> SeatSubmit(r.message("连不上智慧空间"))
    }
}

/** 多选 chips 都用这一颗：选着的再点一下就取消（与「预约」那一格同一套做法）。 */
private fun <T> flip(set: Set<T>, v: T): Set<T> = if (v in set) set - v else set + v
