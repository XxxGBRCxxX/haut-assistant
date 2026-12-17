package com.haut.assistant.ui.lib

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.OpacJson
import com.haut.assistant.lib.OpacQuery
import com.haut.assistant.lib.QrImage
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.PageScrollHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 书目详情：基本信息、书目简介、纸本馆藏（含导航）、借阅趋势、相关资源、电子版二维码。
 *
 * ## 「纸本馆藏」那一块里那颗按钮现在叫「预约座位」（用户 2026-10-16 的要求）
 * 它原来叫「委托预约」（走 `OpacApi.itemCopies` + `preg` 让馆员从架上取书），而那条路
 * 被图书馆自己拒了（界面上的原话是「图书馆没接受这次委托（回包码 -1）」）。现在点它弹的是
 * [LibBookSeatDialog]：先说清这本书在哪儿（馆藏地与索书号照 [OpacJson.Holding] 原样），
 * 再在智慧空间里给用户约一个座位。**那两条接口本身留着不删**（见 `lib/OpacApi.kt`），
 * 只是这一页不再调它们。
 *
 * ## 为什么每一块各发一次自己的请求
 * 图书馆把这六件事拆成六个接口（`infos` / `holdings` / `trend` / `qr` / `search_related`），
 * 而且**详情页里最想先看到的是「在哪儿、能不能借」**，把六次请求串成一次加载会让
 * 首屏白等：现在每块各自加载、谁先回来谁先显示，某一块挂了也不影响别的块。
 */
@Composable
fun LibDetailScreen(vm: RootViewModel, route: Route.LibDetail) {
    val ctx = LocalContext.current
    var navTarget by remember { mutableStateOf<OpacJson.Holding?>(null) }
    // 点了「预约座位」的那一处馆藏：非空就把那个弹窗摆出来（弹窗自己管两条路，见 LibBookSeatDialog）
    var seatHolding by remember { mutableStateOf<OpacJson.Holding?>(null) }
    var message by remember { mutableStateOf("") }

    GdBackPage(nav = vm.nav, title = route.title.ifBlank { "书目详情" }) { inner ->
        // 这一页自己的滚动位置（见 ui/common/PageScroll.kt 的 KDoc）
        com.haut.assistant.ui.common.PageScrollHost("图书馆.书目详情") {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                if (message.isNotBlank()) {
                    Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                }

                // ---------------------------------------------------- 基本信息 + 简介
                LibAsync(key = "det-${route.bibId}", note = "正在取书目信息", load = {
                    withContext(Dispatchers.IO) { vm.lib.opac.detail(route.bibId) }
                },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { d ->
                    Column(Modifier.fillMaxWidth()) {
                        LibBlock("基本信息") {
                            Column(Modifier.fillMaxWidth()) {
                                // 键名一律过 LibText.fieldLabel / docTypeText：图书馆回的是
                                // title/author/pubYear 这类原始键名与 doc.01 这种代码，直接铺出来
                                // 是一列英文（设备上真出现过）。
                                d.base.forEach { (k, v) ->
                                    val text = if (k.trim() == "docType" || k.trim() == "doc_type") {
                                        LibText.docTypeText(v)
                                    } else {
                                        OpacJson.plain(v)
                                    }
                                    LibPair(LibText.fieldLabel(k), text)
                                }
                            }
                        }
                        val brief = d.detail.filter { it.first.contains("提要") || it.first.contains("文摘") || it.first.contains("简介") }
                        val rest = d.detail.filterNot { it in brief }
                        if (brief.isNotEmpty()) {
                            LibBlock("书目简介") {
                                Column(Modifier.fillMaxWidth()) {
                                    brief.forEach { (_, v) -> Text(OpacJson.plain(v), style = MaterialTheme.typography.bodyMedium) }
                                }
                            }
                        }
                        if (rest.isNotEmpty()) {
                            LibBlock("编目信息") {
                                Column(Modifier.fillMaxWidth()) {
                                    rest.forEach { (k, v) -> LibPair(k, OpacJson.plain(v)) }
                                }
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- 纸本馆藏
                LibAsync(key = "hold-${route.bibId}", note = "正在取纸本馆藏", load = {
                    withContext(Dispatchers.IO) { vm.lib.opac.holdings(route.bibId) }
                },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { holds ->
                    LibBlock("纸本馆藏（${holds.size} 处）") {
                        Column(Modifier.fillMaxWidth()) {
                            if (holds.isEmpty()) {
                                Text("图书馆没给这本的纸本馆藏。", style = MaterialTheme.typography.bodyMedium)
                            }
                            holds.forEach { h ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        LibText.holdingLine(h),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (LibText.canNavigate(h)) {
                                        TextButton(onClick = { navTarget = h }) { Text("带我去找") }
                                    }
                                }
                            }
                            // 预约座位：从这一册的真馆藏拿馆藏地与索书号，弹窗里照原样显示，
                            // 然后在智慧空间里给用户约一个座位（用户 2026-10-16 的要求）
                            if (holds.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    Button(onClick = { seatHolding = LibText.bookHolding(holds) }) { Text("预约座位") }
                                }
                                Text(
                                    "「带我去找」会在这页把书架上的位置与索书号说清楚（要用图书馆那张导航网页，弹窗里也有入口）；「预约座位」是在智慧空间里给你约一个座位，不是让馆员从架上取这本书 —— 书一直在书架上，约上座位之后你自己去取。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- 借阅趋势
                LibAsync(key = "trend-${route.bibId}", note = "正在取借阅趋势", load = {
                    withContext(Dispatchers.IO) { vm.lib.opac.trend(route.bibId) }
                },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { trend ->
                    LibBlock("借阅趋势") {
                        Column(Modifier.fillMaxWidth()) {
                            Text(LibText.trendLine(trend), style = MaterialTheme.typography.bodyMedium)
                            if (trend.isNotEmpty()) LibTrendBars(trend, LibText.trendMax(trend))
                            Row(Modifier.fillMaxWidth()) {
                                trend.forEach { (k, _) ->
                                    Text(
                                        LibText.shortMonth(k),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- 二维码
                LibAsync(key = "qr-${route.bibId}", note = "正在取二维码内容", load = {
                    withContext(Dispatchers.IO) { vm.lib.opac.qrText(route.bibId) }
                },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { text ->
                    LibBlock("电子版二维码") {
                        Column(Modifier.fillMaxWidth()) {
                            if (text.isBlank()) {
                                Text("图书馆没给这本的二维码内容。", style = MaterialTheme.typography.bodyMedium)
                            } else {
                                val bmp = remember(text) { QrImage.bitmap(text, 560) }
                                if (bmp == null) {
                                    Text("二维码没画出来（内容太长或格式不对）。下面这些字就是码里的内容。", style = MaterialTheme.typography.bodyMedium)
                                } else {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "这本馆藏的二维码",
                                        modifier = Modifier.size(220.dp)
                                    )
                                }
                                Text(text, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "扫这个码能拿到题名、责任者与馆藏位置（图书馆给的原话，一个字没改）。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- 相关资源
                LibAsync(key = "rel-${route.bibId}", note = "正在找相关资源", load = {
                    withContext(Dispatchers.IO) { vm.lib.opac.related(route.bibId, route.title) }
                },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { list ->
                    LibBlock("相关资源（${list.size} 条）") {
                        Column(Modifier.fillMaxWidth()) {
                            if (list.isEmpty()) {
                                Text("图书馆没给相关资源。", style = MaterialTheme.typography.bodyMedium)
                            }
                            list.take(10).forEach { b ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        b.title + if (b.author.isBlank()) "" else " / ${b.author}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { vm.nav.push(Route.LibDetail(b.bibId, b.title)) }) { Text("看这本") }
                                }
                            }
                        }
                    }
                }

                Text("", modifier = Modifier.height(12.dp))
            }
        }
    }

    // 「带我去找」：先在软件里把书架信息说清楚（用户要求别再直接跳浏览器），
    // 想用图书馆那张取书导航网页的，再点第二颗按钮。
    val nav = navTarget
    if (nav != null) {
        AlertDialog(
            onDismissRequest = { navTarget = null },
            title = { Text("带我去找") },
            text = { Text(LibText.shelfGuide(route.title, nav)) },
            confirmButton = { TextButton(onClick = { navTarget = null }) { Text("知道了") } },
            dismissButton = {
                TextButton(onClick = {
                    navTarget = null
                    libOpen(ctx, OpacQuery.navUrl(nav.barCode))
                }) { Text("打开图书馆导航") }
            }
        )
    }

    // 「预约座位」：不再走图书馆的委托（那条路被图书馆自己拒了），改成在智慧空间里约一个座位。
    // 弹窗里先说清这本书在哪儿、再说清这次约的是座位，选中就提交一次，结果照实呈服务器原话。
    val seat = seatHolding
    if (seat != null) {
        LibBookSeatDialog(
            vm = vm,
            placeLine = LibText.bookSeatWhere(route.title, seat),
            holding = seat,
            onDismiss = { seatHolding = null },
            onResult = { message = it }
        )
    }
}
