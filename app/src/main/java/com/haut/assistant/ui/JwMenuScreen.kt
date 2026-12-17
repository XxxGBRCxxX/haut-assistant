package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.export.ExtraImages
import com.haut.assistant.export.ExtraWriter
import com.haut.assistant.export.ExportUi
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.net.api.MenuIndex
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「教务里的页面」：把**该账号在教务首页上真实存在的那份菜单**列出来，点进去就是那一页。
 *
 * ## 为什么要有这一页
 *
 * 教务首页的 `clickMenu(gnmkdm, path, label)` 才是「这个账号到底能看什么」的唯一真相：
 * 项数与名字随年级、学期、账号变，写死在代码里的清单一定会过期。所以这里从
 * [InfoApi.fetchRaw] 拉教务首页的 HTML，交给 [MenuIndex.parse] 解出真菜单。
 *
 * ## 为什么不复用 `InfoListScreen`
 *
 * 那一页列的是**代码里固定的 16 项**（`InfoPages.ALL`），且它是另一个同事的文件。
 * 这一页只做「菜单 → 可点条目」这一层转换，点进去走的是**同一个**
 * [Route.InfoDetail] 与 [InfoDetailScreen] —— 不造第二套详情页。
 *
 * ## 「没拿到」与「确实没有」
 *
 * 拉失败时把教务/网络给的原话说出来（[JwMenuText.failureNote]），解析出 0 项时明说
 * 「菜单上真的一个入口都没有」，**两者都不许写成「暂无数据」**。
 */
@Composable
fun JwMenuScreen(vm: RootViewModel) {
    val nav = vm.nav
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    val session = vm.sessions.current()

    var items by remember(accountId) { mutableStateOf<List<MenuIndex.Item>?>(null) }
    var loading by remember(accountId) { mutableStateOf(false) }
    var failed by remember(accountId) { mutableStateOf(false) }
    var note by remember(accountId) { mutableStateOf("") }
    var showExport by remember { mutableStateOf(false) }
    // 进页拉一次；点右上角刷新再拉一次
    var tick by remember(accountId) { mutableStateOf(0) }
    // 失败时该给哪颗按钮：登录没了给「去登录」，网络问题给「重试」（2026-12-14，9.78.17）
    var failAction by remember(accountId) { mutableStateOf(FailureAction.Action.RETRY) }
    var lastFetchAt by remember(accountId) { mutableStateOf(0L) }

    // 菜单本身也按账号缓存 10 分钟 —— 与 InfoApi 内部那份菜单缓存同一个时长，
    // 免得用户来回切页面时每次都打教务一次
    fun load(force: Boolean) {
        if (loading) return
        if (!force && items != null && System.currentTimeMillis() - lastFetchAt < MENU_TTL_MS) return
        val s = session
        if (accountId == 0L || s == null) {
            loading = false
            failed = false
            items = null
            note = ""
            return
        }
        loading = true
        failed = false
        note = ""
        scope.launch {
            val got = withContext(Dispatchers.IO) {
                // ZfHttp 用的是 OkHttp 的同步 execute，主线程上直接跑会抛
                // NetworkOnMainThreadException，所以必须切到 IO
                runCatching { InfoApi(s).fetchRaw(InfoPages.MENU_PATH) }
                    .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
            }
            val html = got.valueOrNull()?.html
            if (html == null) {
                items = null
                failed = true
                failAction = FailureAction.of(got)
                note = JwMenuText.failureNote(got.message(""))
            } else {
                val parsed = MenuIndex.parse(html)
                items = parsed
                failed = false
                lastFetchAt = System.currentTimeMillis()
                note = ""
            }
            loading = false
        }
    }

    LaunchedEffect(accountId) { load(force = false) }
    LaunchedEffect(tick) { load(force = true) }

    /**
     * 导出「菜单清单」图片。
     *
     * 拉不到菜单时**不出图**（出一张写着「没拿到」的图没有意义），直接说清原因。
     */
    fun exportImage() {
        val list = items
        if (list.isNullOrEmpty()) {
            note = ExportUi.menuBlocker(JwMenuText.exportGroups(list.orEmpty()))
                ?: "这次没拿到教务菜单，所以没有图可导出。"
            return
        }
        val s = session ?: return
        val label = ExportUi.accountLabel(vm.ui.accountName, vm.ui.studentNo)
        note = "正在生成图片…"
        scope.launch {
            val wrote = withContext(Dispatchers.IO) {
                val outcome = runCatching {
                    InfoApi(s).fetchRaw(InfoPages.MENU_PATH)
                }.getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
                val html = outcome.valueOrNull()?.html ?: return@withContext null
                val fresh = MenuIndex.parse(html)
                if (fresh.isEmpty()) return@withContext null
                val plan = ExtraImages.menuList(
                    subtitle = label,
                    groups = JwMenuText.exportGroups(fresh)
                )
                ExtraWriter.write(ctx, plan, "教务里的页面", "教务菜单图片")
            }
            if (wrote == null) {
                note = "这次没拿到教务菜单，所以没有图可导出。"
                return@launch
            }
            when (wrote) {
                is ExtraWriter.Outcome.Ok -> {
                    val shared = ExtraWriter.share(ctx, wrote.file) == null
                    note = ExportUi.ok(wrote, shared)
                }
                is ExtraWriter.Outcome.Fail -> note = ExportUi.fail(wrote)
            }
        }
    }

    GdBackPage(
        nav = nav,
        title = "教务系统功能",
        actions = {
            IconButton(onClick = { tick++ }) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "重新从教务拉一次菜单"
                )
            }
            IconButton(onClick = { showExport = true }) {
                Icon(imageVector = Icons.Filled.MoreVert, contentDescription = "更多")
            }
            DropdownMenu(expanded = showExport, onDismissRequest = { showExport = false }) {
                DropdownMenuItem(
                    text = { Text("导出菜单图片") },
                    onClick = {
                        showExport = false
                        exportImage()
                    }
                )
            }
        }
    ) { inner ->
        com.haut.assistant.ui.common.PageScrollHost("教务系统功能") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                val list = items
                Text(
                    text = JwMenuText.pageNote(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
                GdSection("固定页面")
                for (page in InfoPages.ALL) {
                    MenuItemRow(page.title, "教务固定页面 · 原生查询") {
                        nav.push(Route.InfoDetail(page.key, page.title, page.path))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                GdSection("教务首页菜单")
                // 拉失败的原因由下面那张 GdError 卡片原话照说，这一行只管导出结果，不重复播报失败
                if (note.isNotBlank() && !failed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (accountId == 0L) {
                    GdSection("教务首页菜单")
                    EmptyCard(title = "还没有登录", body = JwMenuText.emptyLoginNote())
                } else if (loading && list == null) {
                    GdSection("教务首页菜单")
                    GdLoading(JwMenuText.loadingNote())
                } else if (failed) {
                    GdSection("教务首页菜单")
                    GdError(
                        message = note.ifBlank { JwMenuText.failureNote("") },
                        // 登录没了重试一万次也是同一句话，所以这种情况不给重试（2026-12-14，9.78.17）
                        retry = if (failAction == FailureAction.Action.RETRY) {
                            { tick += 1 }
                        } else {
                            null
                        },
                        actionLabel = FailureAction.label(failAction),
                        onAction = if (failAction == FailureAction.Action.LOGIN) {
                            { nav.push(Route.Jw) }
                        } else {
                            null
                        }
                    )
                } else if (list == null) {
                    GdSection("教务首页菜单")
                    // 「还在等」与「确实没有」是两件事：一个该等、一个该换个账号试
                    EmptyCard(title = "正在等菜单", body = JwMenuText.waitingNote())
                } else if (list.isEmpty()) {
                    GdSection("教务首页菜单")
                    // 页面**已经拉到了**，只是菜单是空的 —— 这一支必须说 emptyMenuNote，
                    // 不许拿 emptyNote（那是「没拿到」）冒充
                    EmptyCard(title = "教务的菜单上一个入口都没有", body = JwMenuText.emptyMenuNote())
                } else {
                    // 分组标题用的是教务自己的模块名（见 JwMenuText.groups 的说明）
                    for (g in JwMenuText.groups(list)) {
                        GdSection(g.heading)
                        for (r in g.items) {
                            val item = r.extra
                            MenuItemRow(r.label, r.detail) {
                                nav.push(
                                    Route.InfoDetail(
                                        key = item.gnmkdm,
                                        title = r.label,
                                        path = MenuIndex.requestPath(item)
                                    )
                                )
                            }
                        }
                    }
                    val fetched = JwMenuText.fetchedNote(lastFetchAt, System.currentTimeMillis())
                    if (fetched.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = fetched,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
                Spacer(modifier = Modifier.height(24.dp))
        }
        }
    }
}

/** 菜单项卡片：标题 + 一行小字（教务标识与路径）+ 右箭头，整行可点。 */
@Composable
private fun MenuItemRow(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 说清状态的一张卡片（没登录 / 没拿到 / 真的没有）。 */
@Composable
private fun EmptyCard(title: String, body: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 与 `InfoApi` 里那份菜单缓存同一个时长（10 分钟）。 */
private const val MENU_TTL_MS = 10 * 60 * 1000L
