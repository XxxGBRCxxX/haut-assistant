package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.data.model.WarnLevel
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.api.HtmlPage
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.platform.FailureAction
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** 表头每列固定宽度；长文本换行、不会被截断。 */
private val COL_WIDTH = 96.dp

/** 学生照片的显示尺寸 */
private val PHOTO_SIZE = 120.dp

/**
 * 一个教务信息页的详情：先显示本机缓存，再在后台刷一次。
 *
 * ## 为什么先出缓存
 * 教务那台服务器一次请求要好几秒，点进来先看一片空白很糟。缓存里就是上次拉到的
 * 同一张页面，先把人眼睛填上、新数据回来再顶掉。但**失败时必须说失败**：
 * 刷新失败而缓存还在时，页面上要写清「下面是上次拉的、这次没拉到」，不能让用户
 * 以为这就是最新的。
 *
 * ## 导出功能
 * 右上角那颗分享按钮点开是一个菜单：导出 PNG 或导出 PDF，导出完直接叫起分享面板。
 * 一切走现成的 `export/ExportWriter.writeImage` / `writeDoc`（**没有第二套导出逻辑**）；
 * 没能叫起分享面板时如实说「文件在应用的导出目录里：<真实路径>」，不冒充已经发出去了。
 */
@Composable
fun InfoDetailScreen(vm: RootViewModel, r: Route.InfoDetail) {
    val nav = vm.nav
    val accountId = vm.ui.accountId
    val session = vm.sessions.current()

    var page by remember { mutableStateOf<InfoPage?>(null) }
    var cacheChecked by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // 失败后该给哪颗按钮（2026-12-14，9.78.20）
    var errorAction by remember { mutableStateOf(FailureAction.Action.RETRY) }
    // 照片那里的提示（没照片 / 取不到），画在照片区块的位置
    var photoNote by remember { mutableStateOf("") }
    // 触发抓取。0 = 还没开始，1 = 进页面后的第一次后台刷新，>1 = 用户又点了刷新
    var fetchTick by remember { mutableStateOf(0) }

    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 导出：一句话交代「导出了什么、文件在哪」，失败时把原因原样说出来
    var showExport by remember { mutableStateOf(false) }
    var exportNote by remember { mutableStateOf("") }
    var exportBad by remember { mutableStateOf(false) }

    // 换了一页先清干净，否则上一页的内容会闪一下挂在标题下面
    LaunchedEffect(r.key, accountId) {
        page = null
        cacheChecked = false
        loading = false
        error = ""
        photoNote = ""
        fetchTick = 0
    }

    // 先读缓存（有就先显示），读完把 fetchTick 抬到 1 触发第一次后台刷新。
    // 这里**只挂** r.key / accountId：把 doFetch 写进这个 effect 会让它每帧重跑一遍。
    LaunchedEffect(r.key, accountId) {
        page = withContext(Dispatchers.IO) { vm.repo.info.byKey(accountId, r.key) }
        cacheChecked = true
        fetchTick = 1
    }

    LaunchedEffect(r.key, fetchTick) {
        if (fetchTick < 1) return@LaunchedEffect
        val s = session
        if (s == null) {
            error = "还没登录教务系统，登录之后才能拉这一页"
            errorAction = FailureAction.Action.LOGIN
            return@LaunchedEffect
        }
        loading = true
        error = ""
        errorAction = FailureAction.Action.RETRY
        // 必须切到 IO：ZfHttp 用的是 OkHttp 同步 execute()，在主线程上会抛 NetworkOnMainThreadException
        // （LaunchedEffect 默认跑在主 dispatcher 上，真机上一进这一页就崩，模拟器走查与单测都发现不了）。
        val outcome = withContext(Dispatchers.IO) {
            runCatching { InfoApi(s).fetch(r.key, r.path, r.title) }
                .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
        }
        val got = outcome.valueOrNull()
        if (got != null) {
            vm.markLoggedIn()
            withContext(Dispatchers.IO) { vm.repo.info.save(got, accountId) }
            page = got
            // 这一页是真的从教务拉到的（不是缓存里那份）—— 记一次同步时间
            vm.touchSync()
        } else {
            if (outcome is NetResult.NeedLogin) vm.onNeedLogin(outcome.hint)
            error = outcome.message("这一页没拉到")
            errorAction = FailureAction.of(outcome)
        }
        loading = false
    }

    /**
     * 导出这一页教务信息（需求第 6 条：所有可渲染页面支持导出 PDF，全部页面支持生成图片）。
     *
     * 导的是**本机已经拿到的这一页**：没拉到时按钮虽然能点，但这里会明确说
     * 「还没有内容可导出」，而不是导出一张只有标题的空纸。
     */
    fun export(pdf: Boolean) {
        val p = page
        if (p == null) {
            exportBad = true
            exportNote = "这一页还没有内容可导出，先点右上角刷新拉一次。"
            return
        }
        val who = vm.ui.accountName.ifBlank { vm.ui.studentNo }
        val label = listOf(who, vm.ui.studentNo).filter { it.isNotBlank() }.distinct().joinToString("　")
        val doc = com.haut.assistant.export.DocBuild.infoPage(p, label)
        exportNote = "正在导出…"
        exportBad = false
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                if (pdf) com.haut.assistant.export.ExportWriter.writeDoc(ctx, doc, p.title)
                else com.haut.assistant.export.ExportWriter.writeImage(ctx, doc, p.title)
            }
            when (outcome) {
                is com.haut.assistant.export.ExportWriter.Outcome.Ok -> {
                    val f = outcome.file
                    val extra = if (outcome.note.isBlank()) "" else outcome.note
                    var note = "已经导出${outcome.what}（${com.haut.assistant.export.ExportWriter.sizeText(f.length())}）：${f.name}。$extra"
                    val mime = if (outcome.what == "PDF") {
                        com.haut.assistant.export.ExportWriter.MIME_PDF
                    } else {
                        com.haut.assistant.export.ExportWriter.MIME_PNG
                    }
                    val intent = com.haut.assistant.export.ExportWriter.shareIntent(ctx, f, mime)
                    val opened = intent != null && runCatching { ctx.startActivity(intent) }.isSuccess
                    if (!opened) {
                        exportBad = true
                        note += " 但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                    } else {
                        note += " 分享面板里可以存到「文件」或直接发给别人。"
                    }
                    exportNote = note
                }
                is com.haut.assistant.export.ExportWriter.Outcome.Fail -> {
                    exportBad = true
                    exportNote = "导出失败：${outcome.message}"
                }
            }
        }
    }

    GdBackPage(
        nav = nav,
        title = r.title,
        actions = {
            Box {
                IconButton(onClick = { showExport = true }) {
                    Icon(Icons.Filled.Share, contentDescription = "导出与分享")
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = showExport,
                    onDismissRequest = { showExport = false }
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("导出 PDF") },
                        onClick = {
                            showExport = false
                            export(pdf = true)
                        }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("导出图片") },
                        onClick = {
                            showExport = false
                            export(pdf = false)
                        }
                    )
                }
            }
            if (loading) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { fetchTick++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                }
            }
        }
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            com.haut.assistant.ui.common.PageScrollHost("教务信息详情") {
            val p = page
        when {
                p != null -> Column(Modifier.fillMaxSize()) {
                    if (exportNote.isNotBlank()) {
                        Text(
                            text = exportNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (exportBad) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    Box(Modifier.fillMaxSize()) {
                        PageBody(
                            page = p,
                            loading = loading,
                            error = error,
                            photoNote = photoNote,
                            onPhotoNote = { photoNote = it },
                            session = session,
                            accountId = accountId
                            )
                }
                }

                !cacheChecked -> GdLoading("正在读取" + r.title)

                loading -> GdLoading("正在读取" + r.title)

                // 没登录排在最前面：这种情况下 error 里写的也是「还没登录教务系统」，
                // 把它画成带重试按钮的错误页等于让用户反复按一个永远不会好的按钮。
                session == null -> GdEmpty(
                    title = "还没登录教务系统",
                    hint = "登录之后才能从教务系统拉这一页",
                    action = {
                        OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去登录") }
                    }
                )

                // 「这个账号的教务里没有这一页」既不是成功也不是失败：重试一万次也没用，
                // 所以不给重试按钮，只把「教务菜单上找不到它」说清楚。
                InfoPages.isMissing(error) -> GdEmpty(
                    title = "教务里没有这一页",
                    hint = InfoPages.MISSING_HINT
                )

                error.isNotBlank() -> GdError(
                    message = error,
                    // 登录没了 / 协议对不上就不给重试（9.78.20）
                    retry = if (errorAction == FailureAction.Action.RETRY) ({ fetchTick += 1 }) else null,
                    actionLabel = FailureAction.label(errorAction),
                    onAction = when (errorAction) {
                        FailureAction.Action.LOGIN -> ({ nav.push(Route.UnifiedLogin) })
                        FailureAction.Action.CHECK_SPEC -> ({ nav.push(Route.ProtocolStatus) })
                        else -> null
                    }
                )

                // 登录了、也没报错，但教务那边回来就是个空页 —— 与「读不出内容」分开说
                else -> GdEmpty(
                    title = "教务那边没给内容",
                    hint = ProfileDetailText.emptyReason(true, null)
                )
            }
        }
    }
        }
}

/**
 * 内容区。表格用**普通 Column + horizontalScroll**，行数再多也不换 LazyColumn：
 * 外层已经是 verticalScroll，嵌套一个可纵向滚动的列表会直接测不出高度。
 * 教务这几页最多几十行，一次全画出来没有性能问题。
 */
@Composable
private fun PageBody(
    page: InfoPage,
    loading: Boolean,
    error: String,
    photoNote: String,
    onPhotoNote: (String) -> Unit,
    session: SessionStore.Session?,
    accountId: Long
) {
    val fields = ArrayList<Pair<String, String>>(page.paragraphs.size)
    val texts = ArrayList<String>(page.paragraphs.size)
    for (line in page.paragraphs) {
        val kv = splitField(line)
        if (kv != null) fields.add(kv) else texts.add(line)
    }
    val empty = page.headers.isEmpty() && page.rows.isEmpty() &&
        fields.isEmpty() && texts.isEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // 顶上先说清「这是什么、从哪儿来」：用户点进来第一眼要知道自己看的这一页是什么
        Text(
            text = pageSourceLine(page),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        if (error.isNotBlank()) {
            Text(
                text = "这次刷新没成功：" + error + "。下面是上次拉到的内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (empty) {
            // 页面回来了却一条都没读出来 —— 与「教务那边这一页就是空的」分开说
            GdEmpty("这一页回来了，但没读出内容", ProfileDetailText.emptyReason(true, page))
        } else {
            if (page.key == "student_info") {
                PhotoBlock(session = session, note = photoNote, onNote = onPhotoNote)
            }
            if (fields.isNotEmpty()) {
                // 「栏目」= 教务自己写了栏目名的那些（形如「学号：2021…」）
                GdSection("教务写着栏目名的项")
                GdInfoCard {
                    for ((k, v) in fields) GdField(k, ProfileDetailText.displayValue(v))
                }
            }
            if (texts.isNotEmpty()) {
                GdSection("教务没写栏目名的段落")
                GdInfoCard {
                    for (t in texts) {
                        Text(
                            text = t,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
            if (page.headers.isNotEmpty() && page.rows.isNotEmpty()) {
                GdSection("表格明细")
                GdInfoCard { InfoTable(page.headers, page.rows) }
            }
            CreditLine(page)
        }
        if (loading) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "正在刷新…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (page.fetchedAt > 0L) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "上面的内容" + fetchedAgo(page.fetchedAt, System.currentTimeMillis()) + "从教务拉的。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "右上角那颗分享按钮可以把这一页导出成图片或 PDF，导出完会叫起分享面板（存到「文件」或直接发给别人）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 不碰 accountId 会被判成未使用参数；这里用它表态：换账号时这页要重拉
        if (accountId <= 0L) {
            Text(
                text = "当前没有账号，看到的是别的账号留下的缓存。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

/**
 * 把 [InfoApi] 写进 `paragraphs` 的「标签：值」拆回键值对。
 *
 * 为什么在这一层拆：库里存的就是一串文本（见 [InfoApi.pageText]），
 * 为了显示得好看一点去改实体列、为此多一次迁移不值得。
 * **认不出的一律当普通段落**：「学号：2021…」拆得开，
 * 「详见教务处通知」（没有冒号）、「请注意：选课从周一 8 点开始」（标签太长）
 * 都不会被误当成标签。
 */
private fun splitField(line: String): Pair<String, String>? {
    val idx = line.indexOf('：')
    if (idx <= 0) return null
    val k = line.substring(0, idx).trim()
    val v = line.substring(idx + 1).trim()
    if (k.isEmpty() || k.length > 12 || v.isEmpty()) return null
    return k to v
}

/**
 * 表格：表头一行 + 数据行，整张表横向可滚。
 *
 * 列宽固定 [COL_WIDTH]：教务的单元格里什么都可能塞（课程名、教师名、备注），
 * 按内容自适应会让每行列宽都不一样，看着像错位。固定的代价是长文本要换行，
 * 而 `Text` 默认就会换行，内容不会丢。
 *
 * 有预警等级的行加一层淡底色 + 左侧色条：色条是给色觉障碍用户的第二重信号，
 * 只靠底色深浅传达预警是不合格的。
 */
@Composable
private fun InfoTable(headers: List<String>, rows: List<List<String>>) {
    var cols = headers.size
    for (row in rows) if (row.size > cols) cols = row.size

    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Row(
            Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(vertical = 8.dp)
        ) {
            for (i in 0 until cols) {
                Text(
                    text = headers.getOrNull(i).orEmpty().ifBlank { " " },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(COL_WIDTH).padding(horizontal = 8.dp)
                )
            }
        }
        HorizontalDivider()
        for (row in rows) {
            val level = WarnLevel.of(row.joinToString(" "))
            Row(
                Modifier
                    .height(IntrinsicSize.Min)
                    .background(warnTint(level))
                    .padding(vertical = 8.dp)
            ) {
                if (isRealWarning(level)) {
                    Box(
                        Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(warnColor(level))
                    )
                }
                for (i in 0 until cols) {
                    Text(
                        text = row.getOrNull(i).orEmpty().ifBlank { "—" },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(COL_WIDTH).padding(horizontal = 8.dp)
                    )
                }
            }
            HorizontalDivider()
        }
    }
}

/** 「确实是预警」的三种等级。[WarnLevel.NONE] 与 [WarnLevel.UNKNOWN] 都不算。 */
private fun isRealWarning(level: WarnLevel): Boolean =
    level == WarnLevel.YELLOW || level == WarnLevel.ORANGE || level == WarnLevel.RED

/**
 * 预警等级 → 颜色。
 *
 * [WarnLevel.UNKNOWN] 给中性灰，**绝不给绿色** ——「没识别出来」和「确实没预警」
 * 对用户是两件事，把前者画成绿色等于替教务说了一句它没说过的谎。
 * 颜色不放进主题是有意的：只在这一处用，进主题反而要多一个自己发明的语义槽。
 */
private fun warnColor(level: WarnLevel): Color = when (level) {
    WarnLevel.RED -> Color(0xFFB3261E)
    WarnLevel.ORANGE -> Color(0xFFD97706)
    WarnLevel.YELLOW -> Color(0xFFB58900)
    WarnLevel.NONE -> Color(0xFF2E7D32)
    WarnLevel.UNKNOWN -> Color(0xFF757575)
}

/** 这一行有真预警才给底色；UNKNOWN / NONE 保持透明，不替用户下结论。 */
@Composable
private fun warnTint(level: WarnLevel): Color = when (level) {
    WarnLevel.RED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
    WarnLevel.ORANGE -> Color(0xFFD97706).copy(alpha = 0.12f)
    WarnLevel.YELLOW -> Color(0xFFB58900).copy(alpha = 0.12f)
    else -> Color.Transparent
}

/**
 * 公选课学分：`HtmlPage.sumEarned` 算得出才显示一行合计。
 *
 * **返回 null 就显示「—」，绝不能显示 0** ——「一分没修」和
 * 「这张表的结构变了、认不出已获学分那一列」是完全不同的两件事。
 */
@Composable
private fun CreditLine(page: InfoPage) {
    if (page.key != "elective_credit") return
    if (page.headers.isEmpty() || page.rows.isEmpty()) return
    GdField("已获学分合计", formatCredit(HtmlPage.sumEarned(page.rows, page.headers)))
}

/** null → 「—」。整数不带小数点（「6」而不是「6.0」）。 */
internal fun formatCredit(v: Double?): String {
    if (v == null) return "—"
    return if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
}

/**
 * 学生照片。只有个人信息页有；**取不到就只写一行字、什么都不画** ——
 * 画一个空框或者碎图标等于告诉用户「你有照片但这台手机看不到」，那是错的。
 *
 * 照片地址是教务页面上 `<img>` 给的、带着学生自己的 `xh`，自己拼不出来
 * （见 [InfoApi.fetchStudentPhoto] 的注释），所以必须走它。
 */
@Composable
private fun PhotoBlock(
    session: SessionStore.Session?,
    note: String,
    onNote: (String) -> Unit
) {
    var bytes by remember { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(session) {
        val s = session
        if (s == null) {
            onNote("还没登录，取不到教务上的照片")
            return@LaunchedEffect
        }
        // 同页首那段：网络必须离开主线程，否则真机抛 NetworkOnMainThreadException
        val outcome = withContext(Dispatchers.IO) {
            runCatching { InfoApi(s).fetchStudentPhoto() }
                .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
        }
        val got = outcome.valueOrNull()
        if (got != null && got.isNotEmpty()) {
            bytes = got
            onNote("")
        } else {
            bytes = null
            onNote(outcome.message("教务上的照片没取到"))
        }
    }

    GdSection("学生照片")
    val b = bytes
    if (b != null) {
        AsyncImage(
            model = b,
            contentDescription = "教务系统上的学生照片",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(PHOTO_SIZE)
                .clip(RoundedCornerShape(8.dp))
        )
    } else {
        Text(
            text = note.ifBlank { "正在取教务上的照片…" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(Modifier.height(4.dp))
}
