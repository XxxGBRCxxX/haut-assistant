package com.haut.assistant.ui.lib

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haut.assistant.lib.OpacJson
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 图书馆几个页面共用的小东西。
 *
 * ## 加载状态只有一套
 * [LibAsync] 把「正在加载 / 出错（能重试）/ 有数据」收在一处。图书馆有六七个取数点
 * （检索、详情、馆藏、趋势、房间、座位图…），每个页面各写一遍必然走样 ——
 * 最容易出的错是**把失败当成功、显示一片空白**，而这个工程的硬规矩是
 * 「失败路径必须说失败」。
 */
sealed interface LibState<out T> {
    data object Loading : LibState<Nothing>

    /**
     * 失败。除了那句话，还记住**是哪一种失败**。
     *
     * [needLogin] 为真表示这一支是 `NetResult.NeedLogin`（服务端要我们重新登录 / 把我们带去了
     * 登录页）。界面靠它决定多画一颗「去登录图书馆」的按钮：用户 2026-10-16 报的那张截图上
     * 只有一颗「重试」，点一百次还是同一页登录页，**而图书馆登录页就在应用里**，只是没有入口。
     */
    data class Fail(
        val text: String,
        val needLogin: Boolean = false,
        // 失败后该给哪颗按钮（2026-12-14，9.78.20）：由 FailureAction.of 判
        val action: FailureAction.Action = FailureAction.Action.RETRY
    ) : LibState<Nothing>

    data class Done<T>(val data: T) : LibState<T>
}

/**
 * 图书馆这一批页面共用的「加载 / 失败 / 有数据」壳。
 *
 * @param key 换一个值就重新取数（检索词、bibId 这些）。
 * @param note 正在加载时那句「在等什么」。
 * @param load 真正取数的挂起函数（调用方自己 `withContext(Dispatchers.IO)`）。
 * @param onLogin **可选**：这一次失败是 `NetResult.NeedLogin` 时，除了「重试」再画的那颗按钮
 *   该去哪儿。不传（默认）就只画「重试」—— 别的失败（网络不通、格式认不出）重试是对的，
 *   而「要登录」重试一万次也还是同一页，必须给一条真能往下走的路。
 *   ⚠️ 只有 `NeedLogin` 才画它：[LibAsync] 内部拿 [LibState.Fail.needLogin] 把这一支记下来了，
 *   不给别的失败顺手画一颗看着一样的按钮。
 * @param loginText 那颗按钮上的字。默认「去登录图书馆」（图书馆登录页就跑在应用里的 WebView 上）。
 * @param onBrowse **可选**：失败态里再画一颗「逃生的按钮」该去哪儿 —— 调用点接的是
 *   **在系统浏览器里打开图书馆首页**（`libOpen(ctx, …)`）。它是给
 *   **「这个网络到不了它的接口」**那种失败用的退路（用户 2026-10-16 那台手机上，
 *   服务器回的是图书馆前端的网页外壳，见 `OpacJson.looksLikeHtmlShell`）：
 *   浏览器里打开的是同一个站，**能搜就说明接口那条路被挡了**（换网络/开校园网有救），
 *   **搜不了就说明是网络本身的问题** —— 两头都能给用户一个确定的答案，
 *   而不是让他对着「重试」干点一百次。
 *   ⚠️ 与 [onLogin] 不同，**任意失败态都画它**（网络不通、格式认不出、要登录都能去浏览器看一眼），
 *   位置在 [onLogin] 后面（`onLogin` 在前）。
 * @param browseText 那颗按钮上的字，默认「在浏览器里打开图书馆」。
 * @param content 取到数据之后画什么。
 */
@Composable
fun <T> LibAsync(
    key: Any?,
    note: String,
    load: suspend () -> NetResult<T>,
    onLogin: (() -> Unit)? = null,
    loginText: String = "去登录图书馆",
    onBrowse: (() -> Unit)? = null,
    browseText: String = "在浏览器里打开图书馆",
    // 协议对不上（Rejected 非 5xx / 没有 cause 的 Failed）时那颗「看协议账本」去哪儿（9.78.20）
    onSpec: (() -> Unit)? = null,
    content: @Composable (T) -> Unit
) {
    var nonce by remember { mutableStateOf(0) }
    var state by remember(key) { mutableStateOf<LibState<T>>(LibState.Loading) }
    LaunchedEffect(key, nonce) {
        state = LibState.Loading
        state = try {
            when (val r = load()) {
                is NetResult.Ok -> LibState.Done(r.data)
                is NetResult.NeedLogin ->
                    LibState.Fail(r.message("登录已过期"), needLogin = true, action = FailureAction.of(r))
                is NetResult.Rejected ->
                    LibState.Fail(r.message("图书馆拒绝了这次请求"), action = FailureAction.of(r))
                is NetResult.Failed ->
                    LibState.Fail(r.message("连不上图书馆"), action = FailureAction.of(r))
            }
        } catch (e: Exception) {
            LibState.Fail("取数据时出错了（${e.javaClass.simpleName}）")
        }
    }
    when (val s = state) {
        is LibState.Loading -> GdLoading(note)
        is LibState.Fail -> Column(Modifier.fillMaxSize()) {
            // 登录没了 / 协议对不上就不给「重试」（2026-12-14，9.78.20）；没接登录路由的老调用仍保重试
            val act = s.action
            val canRetry = act == FailureAction.Action.RETRY ||
                (act == FailureAction.Action.LOGIN && onLogin == null) ||
                (act == FailureAction.Action.CHECK_SPEC && onSpec == null)
            val spec = act == FailureAction.Action.CHECK_SPEC && onSpec != null
            Box(Modifier.weight(1f)) {
                GdError(
                    message = s.text,
                    retry = if (canRetry) ({ nonce++ }) else null,
                    actionLabel = if (spec) FailureAction.label(act) else null,
                    onAction = if (spec) onSpec else null
                )
            }
            // 两颗按钮都**只在失败态**画；`onLogin` 在前（它是「这一次失败有明确的下一步」），
            // `onBrowse` 在后（它是「这条网络大概到不了接口」时那条退路）。
            // 先把「这一支到底画不画」落成两个局部变量：参数是可空的函数类型，
            // 直接写 `if (s.needLogin && onLogin != null) Button(onClick = onLogin)` 编译器不认那个智能转换。
            val loginAt = if (s.needLogin) onLogin else null
            val browseAt = onBrowse
            if (loginAt != null || browseAt != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    if (loginAt != null) {
                        Button(onClick = loginAt) { Text(loginText) }
                    }
                    if (browseAt != null) {
                        Button(onClick = browseAt) { Text(browseText) }
                    }
                }
            }
        }
        is LibState.Done -> content(s.data)
    }
}

/** 失败就说失败；成功回 null（给「不顺带渲染失败态」的调用点用） */
fun libFail(r: NetResult<*>): String? = if (r.isOk) null else r.message("图书馆那边没成功")

/** 需要登录时的提示卡（图书馆的写操作都要智慧空间的登录） */
@Composable
fun LibNeedLogin(text: String, onLogin: () -> Unit) {
    GdInfoCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = onLogin) { Text("去登录") }
            }
        }
    }
}

/** 书封：图书馆的 `thumb` 常常是空串（实测三本书都是空的），那就画一个写着一两个字的方法块，不装成图 */
@Composable
fun LibCover(book: OpacJson.Book, modifier: Modifier = Modifier, url: String = "") {
    val shape = RoundedCornerShape(8.dp)
    // 真封面来自 extend3（见 LibCover 的调用方与 rememberCovers），thumb 只是兜底
    val src = url.trim().ifBlank { book.thumb.trim() }
    if (src.isBlank()) {
        Box(
            modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                book.title.take(4),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        AsyncImage(
            model = src,
            contentDescription = null,
            modifier = modifier.clip(shape),
            contentScale = ContentScale.Crop
        )
    }
}

/**
 * 一批书的封面（`bibId → 图片地址`）。
 *
 * 图书馆的检索回包里**没有**封面（`thumb` 是空串），封面要另外问一次
 * `POST /opac/search/extend3`（见 [com.haut.assistant.lib.OpacApi.covers]）。
 * 拿不到就当没有 —— 界面画占位块，**绝不拿别的书的封面顶上**。
 */
@Composable
fun rememberCovers(vm: RootViewModel, books: List<OpacJson.Book>): Map<String, String> {
    val ids = books.map { it.bibId }.filter { it.isNotBlank() }
    val key = ids.joinToString(",")
    var covers by remember(key) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(key) {
        if (ids.isEmpty()) return@LaunchedEffect
        val r = withContext(Dispatchers.IO) { vm.lib.opac.covers(ids) }
        if (r is NetResult.Ok) covers = r.data
    }
    return covers
}

/**
 * 借阅趋势的小柱状图（不引图表库：12 根柱子，画成 Row + 高度比例就够）。
 * [trend] 是「月份 → 借阅次数」，最多 12 条。
 */
@Composable
fun LibTrendBars(trend: List<Pair<String, Int>>, max: Int) {
    val barColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for ((_, v) in trend) {
            val h = (v.coerceAtLeast(0).toFloat() / max.toFloat()) * 72f
            Box(
                Modifier
                    .weight(1f)
                    .height((8f + h).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (v > 0) barColor else emptyColor)
            )
        }
    }
}

/** 用系统浏览器/应用打开一个地址（馆藏导航、电子版下载这类外链） */
fun libOpen(context: Context, url: String): Boolean {
    val u = url.trim()
    if (u.isBlank()) return false
    return runCatching {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(u))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
        true
    }.getOrDefault(false)
}

/** 一张小节标题 + 内容，省得每页都写三行 */
@Composable
fun LibBlock(title: String, content: @Composable () -> Unit) {
    GdSection(title)
    Box(Modifier.fillMaxWidth().padding(bottom = 4.dp)) { content() }
}

/**
 * 可折叠的一小节：整行标题都能点，点一下收起/展开。
 *
 * 为什么不用 [LibBlock] 凑合：预约页的筛选有五六组，全摊开要占满一屏。用户要的是
 * 「子项能折、整块也能折」，所以右侧那颗字直说当前是「收起」还是「展开」——
 * 只画一个小箭头的话，读屏软件念不出状态（本工程是无障碍向的）。
 *
 * 内容那层是 `Column` 不是 `Box`：一折里可能不止一样东西（筛选 chips 加一句说明就是
 * 两样），用 `Box` 会把它们叠在一起画（真机上见过 chips 压在那句说明上）。
 */
@Composable
fun LibFold(
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    sub: String = "",
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { onToggle() }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                if (open) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        if (open) Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) { content() }
    }
}

/** 一行可以横着滑的 chips（筛选组都是这个形状：馆舍、楼层、区域、时长…） */
@Composable
fun LibChips(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** 一行「左标签右值」，用在详情页的信息表 */
@Composable
fun LibPair(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(92.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** 空态：写清「怎么才有内容」，不写「暂无数据」 */
@Composable
fun LibHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/** 一个次要动作（取消、换一个、刷新…） */
@Composable
fun LibLink(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text) }
}

/**
 * 从馆藏里挑一册来「委托预约」（**这条老路 2026-10-16 起已无调用者**，书名旁边那颗「预约」改成去智慧空间约座位了，留着只为记录当时挑册的口径）。
 *
 * 「委托」接口要的就是索书号（`callNo`）与馆藏地代码（`locaCode`）——图书馆自己的前端
 * 也是拿这两个值填的。挑不出可借的那一册就退回第一册；`locaCode` 是空白的册次
 * **不能用来预约**（图书馆会拒），这时回 null 让界面照实说，不硬提交。
 */
fun libCandidate(holdings: List<OpacJson.Holding>, fallbackCallNo: String): OpacJson.PregCandidate? {
    val h = holdings.firstOrNull { it.canBorrow } ?: holdings.firstOrNull() ?: return null
    if (h.locaCode.isBlank()) return null
    return OpacJson.PregCandidate(
        callNo = h.callNo.ifBlank { fallbackCallNo },
        locaCode = h.locaCode,
        serviceLocaCode = h.locaCode,
        place = h.where,
        available = h.itemsAvailable
    )
}
