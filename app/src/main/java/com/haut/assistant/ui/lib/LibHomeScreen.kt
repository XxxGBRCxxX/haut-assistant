package com.haut.assistant.ui.lib

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List as AutoMirroredList
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.lib.LibNav
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.OpacApi
import com.haut.assistant.lib.OpacJson
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.PageScrollHost
import com.haut.assistant.ui.common.gdPressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 图书馆（底部第三个标签页）。
 *
 * ## 里面这五格为什么摆在底部
 * 用户 2026-10-15 的原话是「将智慧图书馆 图书检索 预约页放在底部导航栏中；同时增加
 * 预约助手页面放在我的左方 预约页右方」。所以这一页的子导航从「顶上一排 TabRow」改成
 * **底下一条五格**，顺序逐字是 [SUB_TITLES]：智慧图书馆 / 图书检索 / 预约 / 预约助手 / 我的。
 * 五格正好卡在 Material 的硬上限上（超过五格 Material 自己会退回成不摆栏），
 * 所以这里就用 [NavigationBar] 那一条，不另造一套。
 *
 * ## 状态与三层的关系
 * 停在哪一格存在 `UiState.libSub` 里（不是 `remember` —— 进「一本书详情」会压一层路由，
 * 返回时 `LibHomeScreen` 是重新进组合的，`remember` 存的那份会丢）。切换一律走
 * `vm.libOpenSub(index)`，**不压路由**：这几个子页不是路由，压进返回栈会让「返回」
 * 一次只退半层。位置常量在 [LibNav]（SMART=0 … MINE=4）。
 *
 * ## 顶栏那颗箭头
 * 顶上仍然是 [GdPage] 那条「图书馆 + 返回上级」。返回口径全在 `vm.libUp()` 里
 * （判据是纯逻辑 [LibNav.back]）：任何非 [LibNav.SMART] 的一格上都回智慧图书馆，
 * 已经在智慧图书馆上再返回才交出整页。这一页只负责转调，不自己算层级。
 *
 * ## 「预约」里那两格去哪了
 * 用户 m19225 那批曾经把「预约 / 我的」摆成「预约」页里的一条两格栏；2026-10-15
 * 「我的」提成了**底部独立一格**（[LibNav.MINE]），所以那条两格栏（原来这个文件里的
 * `BookNavBar`）整块删掉了 —— 顶上底下一人一套的话，用户分不清哪一套算数。
 * 「预约」那一格里**只留「座位 / 空间」那一组切换**（见 `LibBookPane.kt`）。
 */
@Composable
fun LibHomeScreen(vm: RootViewModel) {
    val sub = LibNav.saneSub(vm.ui.libSub)
    // 五格注入到标题栏下面（2026-12-01 用户要求：顶部、居中、单独一行）
    androidx.compose.runtime.CompositionLocalProvider(
        com.haut.assistant.ui.common.LocalSubBar provides {
            LibSubBar(selected = sub, onPick = { vm.libOpenSub(it) })
        }
    ) {
    GdPage(title = "图书馆", onBack = { vm.libUp() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Box(Modifier.weight(1f)) {
                when (sub) {
                    LibNav.SMART -> LibSmartPane(vm)
                    LibNav.SEARCH -> LibSearchPane(vm)
                    LibNav.BOOK -> LibBookPane(vm)
                    LibNav.ASSISTANT -> BookAssistantPane(vm)
                    else -> LibMinePane(vm)
                }
            }
        }
    }
    }
}

/**
 * 底部那条五格导航（智慧图书馆 / 图书检索 / 预约 / 预约助手 / 我的）。
 *
 * 图标一列五颗都从 `material-icons-extended` 里取：读屏软件念的是下面那个 `label`，
 * 图标只帮忙用眼睛认位置。选中状态与点击一律由调用方给，这一层自己不存任何状态。
 */
@Composable
private fun LibSubBar(selected: Int, onPick: (Int) -> Unit) {
    // 2026-12-01 用户要求：顶部分页（像浏览器），不再用子底部导航栏
    com.haut.assistant.ui.common.TopTabBar(
        labels = SUB_TITLES,
        selected = selected,
        onPick = onPick,
        title = "图书馆分页"
    )
}

/**
 * 底部五格的标题，**顺序必须与 [LibNav] 的常量一一对应**
 * （SMART=0 / SEARCH=1 / BOOK=2 / ASSISTANT=3 / MINE=4）。
 */
private val SUB_TITLES = listOf("智慧图书馆", "图书检索", "预约", "预约助手", "我的")

/**
 * 与 [SUB_TITLES] 同序的五颗图标。
 *
 * 第一颗走 AutoMirrored 那一份（`Icons.AutoMirrored.Filled.List`，不是 `Icons.Filled.List`）：
 * 后者是旧的那一份、编出来会有一条 deprecation 警告，工程里 `ui/common/GdUi.kt` 的
 * `ArrowBack` 就是 AutoMirrored 这一套，跟着它写。
 *
 * 为什么 import 带了 `as AutoMirroredList` 这个别名：那颗图标在 Kotlin 里是一个
 * **扩展属性**（`Icons.AutoMirrored.Filled` 上的 `List`，见
 * `androidx/compose/material/icons/automirrored/filled/ListKt`），而扩展属性**只能用
 * import 带进来**，不像普通类型那样写着 `androidx.compose.material.icons.automirrored.filled.List`
 * 就能解析。偏偏这个名字与 `kotlin.collections.List` 重名 —— 不加别名的话，这个文件里
 * 所有 `List<…>` 都会被它遮住（那才是真正的坑）。所以只给这一颗起个别名。
 */
private val SUB_ICONS = listOf(
    Icons.AutoMirrored.Filled.AutoMirroredList,
    Icons.Filled.Search,
    Icons.Filled.DateRange,
    Icons.Filled.SupportAgent,
    Icons.Filled.Face
)

/**
 * 智能图书馆：一键搜索 + 一键约座位。
 *
 * 列表里**只留封面、作者、位置**（用户要求的那个样子），点一行进详情页看简介、
 * 馆藏、趋势、相关资源与电子版二维码。
 *
 * ## 「预约」那颗按钮现在约的是**座位**（用户 2026-10-16 的要求）
 * 原来它走的是图书馆的**委托**（让馆员从架上取书），而那条路被图书馆自己拒了 ——
 * 界面上的原话是「图书馆没接受这次委托（回包码 -1）」。现在点它弹的是
 * [LibBookSeatDialog]：把这本书的馆藏地与索书号照实说清，然后在**智慧空间里约一个座位**
 * （随机挑一个空位、或者展开座位图自己点一格）。诚实口径那一句由弹窗负责写死：
 * **这一次约的是座位，不是这本书**。
 *
 * 所以这一页里**不再有** `itemCopies` / `preg` 那条路（那两条接口本身留着不删，
 * 见 `lib/OpacApi.kt` 的 KDoc）。
 */
@Composable
fun LibSmartPane(vm: RootViewModel) {
    // 「在浏览器里打开图书馆」那颗退路按钮要用它（见下面 LibAsync 的 onBrowse）
    val ctx = LocalContext.current
    var keyword by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    // 点了「预约」的那本书：非空就把那个弹窗摆出来（弹窗自己管「随机 / 展开」两条路）
    var seatFor by remember { mutableStateOf<OpacJson.Book?>(null) }
    var message by remember { mutableStateOf("") }

        // 这一格自己的滚动位置：换格回来要还在（见 ui/common/PageScroll.kt 的 KDoc）
        com.haut.assistant.ui.common.PageScrollHost("图书馆.智能图书馆") {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("书名 / 作者 / ISBN") }
                )
                Button(onClick = { submitted = keyword.trim() }, enabled = keyword.isNotBlank()) { Text("一键搜索") }
            }

            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (submitted.isBlank()) {
                LibHint("在上面输入书名、作者或者 ISBN，点「一键搜索」。\n\n" + loginLine(vm))
            } else {
                // onLogin 只在「失败要重新登录」那一支才画出来（见 LibAsync 的 KDoc）：
                // 图书馆登录页（WebView 里的 CAS + 自动登录）就在应用里，别让用户对着同一页干点重试。
                // 失败正文里那句已经带上服务器回来的原文开头一段（OpacJson.loginExpiredText），
                // 用户截图给别人看就能认出是哪一页。
                // onBrowse 是**任意失败态**都画的那条退路（用户 2026-10-16 的要求）：在系统浏览器里
                // 打开同一个站 —— 能搜就说明接口那条路被挡了，搜不了就说明是网络问题，两头都有答案。
                LibAsync(
                    key = "smart-$submitted",
                    note = "正在找《$submitted》",
                    load = {
                        withContext(Dispatchers.IO) { vm.lib.opac.search(submitted, pageSize = 20) }
                    },
                    onLogin = { vm.nav.push(Route.UnifiedLogin) },
                    onBrowse = { libOpen(ctx, OpacApi.HOME_URL) },
                    onSpec = { vm.nav.push(Route.ProtocolStatus) }
                ) { page ->
                    val covers = rememberCovers(vm, page.books)
                    Column(Modifier.fillMaxSize()) {
                        Text(
                            LibText.totalLine(page),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        if (page.books.isEmpty()) {
                            LibHint("没有找到。换个词，或者去「图书检索」里用高级检索与筛选")
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(page.books, key = { it.bibId + it.title }) { b ->
                                    LibSmartRow(
                                        book = b,
                                        cover = covers[b.bibId].orEmpty(),
                                        onOpen = { vm.nav.push(Route.LibDetail(b.bibId, b.title)) },
                                        onBook = { seatFor = b }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

    val target = seatFor
    if (target != null) {
        // 「预约」不再走图书馆的委托，而是在智慧空间里给用户约一个座位（用户 2026-10-16 的要求）：
        // 弹窗自己管「随机挑一个空位 / 展开座位图自己点」两条路，选中就提交一次，
        // 结果（服务器原话）带回来写在上面那一行 message 里。
        LibBookSeatDialog(
            vm = vm,
            placeLine = LibText.bookSeatWhere(target.title, LibText.bookHolding(target)),
            holding = LibText.bookHolding(target),
            onDismiss = { seatFor = null },
            onResult = { message = it }
        )
    }
}

/**
 * 一行：封面 + 作者 + 位置 + 两个动作。
 *
 * 位置那一行是**用户真要去取书的那一处**（[OpacJson.Book.locationText]），
 * 不是把三处馆藏都摊开 —— 用户要的是「能不能约、在哪儿」。
 *
 * `busy` 这个参数随委托那条路一起去掉了：现在那颗「预约」只负责把弹窗打开（不发请求），
 * 提交在弹窗里发生（那里有自己的 busy）。
 *
 * ## 整行现在也可点（2026-10-18 这批）
 * 原来这一行只有下面两颗按钮能点，手指按在书名、作者、位置上什么都不发生 ——
 * 而一行的 90% 面积都在那三段字上。现在整行走 [gdPressable]（按下去缩到 0.97）
 * **点哪儿都进这一本的详情页**，与那颗「详情」按钮是同一个去处，不新增第二条路。
 *
 * 两颗按钮**原样保留**（它们的涟漪与触控目标都不动），也不与整行打架：
 * Compose 的指针事件先给最里层的节点，点按钮时整行那层收不到，所以不会「按一次走两步」。
 */
@Composable
private fun LibSmartRow(
    book: OpacJson.Book,
    cover: String,
    onOpen: () -> Unit,
    onBook: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .gdPressable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LibCover(book, Modifier.size(width = 52.dp, height = 72.dp), url = cover)
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                book.author.ifBlank { "责任者没写" },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                book.locationText.ifBlank { "位置还没拉到" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = onBook) { Text("预约") }
                TextButton(onClick = onOpen) { Text("详情") }
            }
        }
    }
}

/**
 * 「本机还留没留着图书馆的 Cookie」那一行，三个子页都要用。
 *
 * ⚠️ **措辞刻意不说「已登录」**（2026-10-16 用户那两张截图就是被这句话害的）：
 * `hasSession()` 只表示本机罐里有那个 Cookie，**服务端认不认要等下一次请求才知道** ——
 * 用户那次就是「卡上写着已登录、一搜就说过期」。宁可说清判据，不许把 Cookie 在说成已登录。
 *
 * 下半句这一批重新核过（用户 2026-10-16 的截图里，失败页上其实有两条路）：失败时除了「重试」
 * 还会有两颗按钮 —— **真被要求登录**才给「去登录图书馆」，而**这条网络到不了接口**时
 * （服务器回的是网页外壳，见 `OpacJson.looksLikeHtmlShell`）给的是「在浏览器里打开图书馆」。
 *
 * 没有 Cookie 那一支说的是**查书**：这一页的预约已经改去智慧空间约座位（见 [LibSmartPane]），
 * 不再需要书目系统的会话；而「查书不用登录」这句本来就写在图书馆登录页上。
 */
@Composable
fun loginLine(vm: RootViewModel): String =
    if (vm.lib.opac.hasSession()) {
        "本机还留着图书馆的登录 Cookie。服务端认不认要等下一次请求。这一页失败时会给两条路 —— 真被要求登录时给「去登录图书馆」，这条网络到不了接口时给「在浏览器里打开图书馆」。"
    } else {
        "本机没留着图书馆的登录 Cookie。查书多数时候不用登录，真被要求登录时这一页会给一颗「去登录图书馆」。"
    }
