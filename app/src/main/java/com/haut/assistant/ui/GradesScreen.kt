package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.data.repo.Mappers
import com.haut.assistant.export.DocBuild
import com.haut.assistant.export.ExportWriter
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.GradeApi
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

/**
 * 一页拉多少门。**必须与 GradeApi.query 的默认 pageSize 一致**，
 * 否则「这一页装满了没有」的判断会偏 —— 而那是本页唯一能拿到「可能还有下一页」的依据。
 */
private const val PAGE_SIZE = 100

/**
 * 标记的三态循环。空串 = 没有标记（GradeRepo.setMark 的约定：传空串等于取消标记）。
 */
private val MARK_CYCLE = listOf("", "待复核", "已复核")

/**
 * 成绩查询页。
 *
 * ## 为什么本地收的是实体（GradeEntity）而不是 Grade
 * 用户自己打的「已复核 / 待复核」标记只存在数据库实体上（`data.db.GradeEntity.mark`），
 * 而 `data.repo.Mappers.grade` 把它丢掉了 —— 收 Grade 的话标记列会永远看不见。
 * 所以这里收 `GradeRepo.observeAll`，需要算绩点/挂科的地方再逐行 `Mappers.grade` 还原。
 *
 * ## 改筛选**不打**教务接口
 * 教务对高频请求很敏感，而且用户多半只是在几个学期之间翻看。所以筛选
 * 只过滤本机已经缓存的成绩，真要拉新数据必须点「刷新」或筛选区那颗「从教务拉取这一学期」。
 *
 * ## 分页
 * 教务的回包**没有总条数**（GradeApi.parse 只回一个列表），所以唯一能判断
 * 「可能还有下一页」的依据是「这一页是不是装满了 PAGE_SIZE 门」。
 * 装满了就显示「继续加载第 N 页」并说明这个依据；没装满就如实说应该是全部了。
 * 累积到 `acc` 之后再整term替换，否则第 2 页会把第 1 页冲掉。
 *
 * ## 汇总口径必须让用户看见
 * 汇总卡用的是 `data.repo.GpaStat.compute`，它把「这一句话按什么算的」
 * 放在 `Result.formula` 里（教务给了绩点就按教务的，否则按本校常见的 (成绩-50)/10 换算）。
 * 这个必须原样显示出来：不说口径的绩点数字，用户没法判断能不能信。
 */
@Composable
fun GradesScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId
    val session = vm.sessions.current()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    // 本机缓存：收实体才拿得到用户自己的标记；remember 住 Flow，免得每次重组都重启查询
    val entityFlow = remember(accountId) { vm.repo.grades.observeAll(accountId) }
    val cached by entityFlow.collectAsState(initial = null)

    // 筛选：null 表示还没手动选过，回落当前学期（vm.ui.semester）
    var pickedXnm by remember(accountId) { mutableStateOf<String?>(null) }
    var pickedXqm by remember(accountId) { mutableStateOf<String?>(null) }
    val xnm = pickedXnm ?: vm.ui.semester.xnm
    val xqm = pickedXqm ?: vm.ui.semester.xqm

    var showFilter by remember { mutableStateOf(false) }
    var pulling by remember { mutableStateOf(false) }
    var pullNote by remember { mutableStateOf("") }
    // 这次拉成绩失败后该给哪颗按钮（2026-12-14，9.78.20）
    var pullAction by remember { mutableStateOf(FailureAction.Action.RETRY) }
    var pullBad by remember { mutableStateOf(false) }
    var loginHint by remember { mutableStateOf("") }
    // 导出：一句话交代「导出了什么文件、去哪了」，失败时把原因原样说出来
    var showExport by remember { mutableStateOf(false) }
    var exportNote by remember { mutableStateOf("") }
    var exportBad by remember { mutableStateOf(false) }
    // 分页：acc 是本次累积拉到的（第 2 页起要用它拼），nextPage=0 表示没有下一页了
    var acc by remember { mutableStateOf<List<Grade>>(emptyList()) }
    var pagesLoaded by remember { mutableStateOf(0) }
    var nextPage by remember { mutableStateOf(0) }

    // 换学年学期 = 上一轮的拉取结果作废（累积的分页数据不能跨学期拼）
    LaunchedEffect(xnm, xqm) {
        acc = emptyList()
        pagesLoaded = 0
        nextPage = 0
        pullNote = ""
        pullBad = false
        loginHint = ""
    }

    val all = cached.orEmpty()
    // 空的那一项按「不按这一项过滤」处理：正常有账号时 vm.ui.semester 两项都非空
    val visible = all.filter { e ->
        (xnm.isBlank() || e.xnm == xnm) && (xqm.isBlank() || e.xqm == xqm)
    }
    // 一行要两样东西：实体（标记）+ 领域模型（挂科/计不计入绩点）；这里配一次，别在每行里再配
    val rows = visible.map { it to Mappers.grade(it) }
    val stat = GpaStat.compute(rows.map { it.second })

    // 候选：当前值排最前（保证当前选择一定在列表里），再加近几个学年与缓存里出现过的值
    val yearOptions = (
        listOf(xnm) + Semester.recentYears() +
            listOfNotNull(vm.ui.semester.xnm.takeIf { it.isNotBlank() }) +
            all.map { it.xnm }
        ).filter { it.isNotBlank() }.distinct()
    val termOptions = (
        listOf(xqm) + Semester.TERMS.map { it.first } + all.map { it.xqm }
        ).filter { it.isNotBlank() }.distinct()

    val filterLabel = termLabel(xnm, xqm)

    /**
     * 真的去打教务接口。[page] 从 1 开始；第 2 页起是「继续加载」。
     */
    suspend fun pull(page: Int) {
        val s = vm.sessions.current()
        if (s == null) {
            pullBad = true
            pullAction = FailureAction.Action.LOGIN
            pullNote = "还没有登录教务系统，先登录再拉成绩"
            return
        }
        pulling = true
        pullBad = false
        pullNote = ""
        pullAction = FailureAction.Action.RETRY
        loginHint = ""
        val outcome = withContext(Dispatchers.IO) { GradeApi(s).query(xnm, xqm, page = page) }
        pulling = false
        when (outcome) {
            is NetResult.Ok -> {
                // Ok 的 data 在编译期只当 Any 看，统一走 valueOrNull 拿强类型的列表
                val got = outcome.valueOrNull().orEmpty()
                vm.markLoggedIn()
                val merged = if (page <= 1) got else acc + got
                acc = merged
                pagesLoaded = page
                nextPage = if (got.size >= PAGE_SIZE) page + 1 else 0
                if (xnm.isBlank() || xqm.isBlank()) {
                    // 没限定学期时回包里混着好几个学期，按「哪一学期」替换是不对的，宁可不写
                    pullBad = true
                    pullNote = "筛选没限定到具体学期，这次拉到的 ${got.size} 门没有写进本机缓存"
                } else {
                    withContext(Dispatchers.IO) {
                        vm.repo.grades.replaceTerm(accountId, xnm, xqm, merged)
                    }
                    pullNote = when {
                        got.isEmpty() ->
                            "教务说 $filterLabel 没有成绩（第 $page 页是空的）"
                        got.size >= PAGE_SIZE ->
                            "第 $page 页拉到 ${got.size} 门，这一页装满了，可能还有下一页；" +
                                "已存进本机，本次共 ${merged.size} 门"
                        else ->
                            "第 $page 页拉到 ${got.size} 门（没装满，应该是全部了）；" +
                                "已存进本机，本次共 ${merged.size} 门"
                    }
                }
            }
            is NetResult.NeedLogin -> {
                vm.onNeedLogin(outcome.hint)
                val hint = outcome.hint.ifBlank { "登录已过期，请重新登录" }
                loginHint = hint
                pullBad = true
                pullNote = hint
            }
            is NetResult.Rejected -> {
                pullBad = true
                pullAction = FailureAction.of(outcome)
                pullNote = outcome.message("教务拒绝了这次查询")
            }
            is NetResult.Failed -> {
                pullBad = true
                pullAction = FailureAction.of(outcome)
                pullNote = outcome.message("拉取成绩失败")
            }
        }
    }

    /**
     * 导出这一屏看到的成绩。
     *
     * 导出的是**本机缓存里当前筛选出来的这些**，不是「教务那边的全部」——
     * 这一点必须让用户知道，所以导出完成那句话里带着门数。
     * 选「导出 PDF」时若 PDF 没能生成会**自动改成图片**并把原因写出来
     * （需求第 5 条要求的降级），绝不静默换个格式。
     */
    fun export(pdf: Boolean) {
        val list = rows.map { it.second }
        if (list.isEmpty()) {
            exportBad = true
            exportNote = "本机还没有 $filterLabel 的成绩，先点右上角刷新从教务拉一次。"
            return
        }
        val who = vm.ui.accountName.ifBlank { vm.ui.studentNo }
        val label = listOf(who, vm.ui.studentNo, filterLabel)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("　")
        val doc = DocBuild.grades(list, stat, label)
        exportNote = "正在导出…"
        exportBad = false
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                if (pdf) ExportWriter.writeDoc(ctx, doc, "成绩单")
                else ExportWriter.writeImage(ctx, doc, "成绩单")
            }
            when (outcome) {
                is ExportWriter.Outcome.Ok -> {
                    val f = outcome.file
                    val extra = if (outcome.note.isBlank()) "" else outcome.note
                    var note = "已经导出${outcome.what}（${list.size} 门，${ExportWriter.sizeText(f.length())}）：" +
                        "${f.name}。$extra"
                    val mime = if (outcome.what == "PDF") ExportWriter.MIME_PDF else ExportWriter.MIME_PNG
                    val intent = ExportWriter.shareIntent(ctx, f, mime)
                    if (intent == null) {
                        exportBad = true
                        note += " 但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                    } else {
                        val opened = runCatching { ctx.startActivity(intent) }.isSuccess
                        if (!opened) {
                            exportBad = true
                            note += " 但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                        } else {
                            note += " 分享面板里可以存到「文件」或直接发给别人。"
                        }
                    }
                    exportNote = note
                }
                is ExportWriter.Outcome.Fail -> {
                    exportBad = true
                    exportNote = "导出失败：${outcome.message}"
                }
            }
        }
    }

    GdBackPage(
        nav = nav,
        title = "成绩查询",
        actions = {
            IconButton(onClick = { showFilter = !showFilter }) {
                Icon(
                    imageVector = Icons.Filled.FilterList,
                    contentDescription = if (showFilter) "收起筛选" else "展开筛选"
                )
            }
            Box {
                IconButton(onClick = { showExport = true }) {
                    Icon(imageVector = Icons.Filled.Share, contentDescription = "导出与分享")
                }
                DropdownMenu(expanded = showExport, onDismissRequest = { showExport = false }) {
                    DropdownMenuItem(
                        text = { Text("导出 PDF") },
                        onClick = {
                            showExport = false
                            export(pdf = true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导出图片") },
                        onClick = {
                            showExport = false
                            export(pdf = false)
                        }
                    )
                }
            }
            if (pulling) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { scope.launch { pull(1) } }) {
                    Icon(imageVector = Icons.Filled.Refresh, contentDescription = "刷新")
                }
            }
        }
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
        ) {
            if (showFilter) {
                FilterPanel(
                    yearText = if (xnm.isBlank()) "未选" else Semester.yearLabel(xnm),
                    termText = if (xqm.isBlank()) "未选" else Semester.termLabel(xqm),
                    yearOptions = yearOptions.map { it to Semester.yearLabel(it) },
                    termOptions = termOptions.map { it to Semester.termLabel(it) },
                    onPickYear = { pickedXnm = it },
                    onPickTerm = { pickedXqm = it },
                    pulling = pulling,
                    onPull = { scope.launch { pull(1) } }
                )
            }
            // 失败且手里一条都没有时，下面那个整屏 GdError 会显示同一句话，这里就不再重复一遍
            if (pullNote.isNotBlank() && !pulling && loginHint.isBlank() &&
                !(pullBad && rows.isEmpty())
            ) {
                NoteLine(text = pullNote, bad = pullBad)
            }
            if (exportNote.isNotBlank()) {
                NoteLine(text = exportNote, bad = exportBad)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    session == null -> GdEmpty(
                        title = "还没有登录教务系统",
                        hint = "成绩要登录之后才能查。用的是学校统一身份认证的学号和密码。",
                        action = {
                            OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                        }
                    )

                    cached == null -> GdLoading("正在读本机缓存的成绩")

                    pulling -> GdLoading("正在拉取成绩")

                    loginHint.isNotBlank() -> GdEmpty(
                        title = "登录已过期",
                        hint = loginHint,
                        action = {
                            OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                        }
                    )

                    pullBad && rows.isEmpty() -> GdError(
                        message = pullNote,
                        // 会话没了给「去统一登录」，协议变了给「看协议账本」—— 这两类不给重试（9.78.20）
                        retry = if (pullAction == FailureAction.Action.RETRY) {
                            { scope.launch { pull(1) } }
                        } else {
                            null
                        },
                        actionLabel = FailureAction.label(pullAction),
                        onAction = when (pullAction) {
                            FailureAction.Action.LOGIN -> ({ nav.push(Route.UnifiedLogin) })
                            FailureAction.Action.CHECK_SPEC -> ({ nav.push(Route.ProtocolStatus) })
                            else -> null
                        }
                    )

                    rows.isEmpty() -> if (all.isEmpty()) {
                        GdEmpty(
                            title = "还没有成绩",
                            hint = "点右上角刷新，从教务系统拉取当前学期的成绩",
                            action = {
                                OutlinedButton(onClick = { scope.launch { pull(1) } }) {
                                    Text("从教务拉取 $filterLabel")
                                }
                            }
                        )
                    } else {
                        GdEmpty(
                            title = "这个学期还没有成绩",
                            hint = "本机缓存里没有 $filterLabel 的成绩。" +
                                "点右上角的筛选换个学期，或者点下面这颗按钮只拉这一学期。",
                            action = {
                                OutlinedButton(onClick = { scope.launch { pull(1) } }) {
                                    Text("从教务拉取 $filterLabel")
                                }
                            }
                        )
                    }

                    else -> Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        SummaryCard(stat)
                        // **绩点目标反推**（2026-11-30）：想拿多少、剩下学分要考多少
                        GpaTargetBlock(all.map { Mappers.grade(it) })
                        // **最新成绩**（2026-11-30 用户要求）：先看最近出的几门，
                        // 不用往下翻整张表。按「学期新的在前 + 教务给的顺序」取前 5 门。
                        LatestGradesBlock(rows.map { it.second })
                        // **各学期绩点折线**：成绩页也能看到趋势，不用跳到「学习统计」。
                        // 口径与学习统计那页完全一致（同一个 StatsChart.gpaByTerm）。
                        val gpaSeries = com.haut.assistant.ui.StatsChart.gpaByTerm(all.map { Mappers.grade(it) })
                        if (!com.haut.assistant.ui.StatsChart.isEmptySeries(gpaSeries)) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                com.haut.assistant.ui.common.GdLineChart(gpaSeries)
                            }
                        }
                        val groups = rows.groupBy { it.second.xnm to it.second.xqm }
                        for ((key, items) in groups) {
                            val groupStat = GpaStat.compute(items.map { it.second })
                            GradeGroupHeader(
                                xnm = key.first,
                                xqm = key.second,
                                stat = groupStat
                            )
                            for ((entity, grade) in items) {
                                GdInfoCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    GradeRow(
                                        grade = grade,
                                        mark = entity.mark,
                                        onToggleMark = {
                                            val next = nextMark(entity.mark)
                                            scope.launch {
                                                // 参数顺序就是 accountId, kch, xnm, xqm, mark；
                                                // 用这一行自己的三键，不是上面筛选的值
                                                vm.repo.grades.setMark(
                                                    accountId = entity.accountId,
                                                    kch = entity.kch,
                                                    xnm = entity.xnm,
                                                    xqm = entity.xqm,
                                                    mark = next
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        if (nextPage > 0) {
                            LoadMoreRow(nextPage = nextPage) { scope.launch { pull(nextPage) } }
                        } else if (pagesLoaded > 1) {
                            Text(
                                text = "已经加载到第 $pagesLoaded 页，这一页没装满，应该是全部了。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            ExportNote()
        }
    }
}

/** 筛选区。**只筛本机缓存**，改筛选绝不打教务接口 —— 这句话要写在界面上，不能只写在注释里。 */
@Composable
private fun FilterPanel(
    yearText: String,
    termText: String,
    yearOptions: List<Pair<String, String>>,
    termOptions: List<Pair<String, String>>,
    onPickYear: (String) -> Unit,
    onPickTerm: (String) -> Unit,
    pulling: Boolean,
    onPull: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = "这里只筛本机已经缓存的成绩，改筛选不会去打教务接口；" +
                "要拉新数据点下面的按钮。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Picker(
                label = "学年",
                currentText = yearText,
                options = yearOptions,
                onPick = onPickYear,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Picker(
                label = "学期",
                currentText = termText,
                options = termOptions,
                onPick = onPickTerm,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onPull, enabled = !pulling) {
            Text(if (pulling) "正在拉取" else "从教务拉取这一学期")
        }
    }
    HorizontalDivider()
}

/** 一个下拉选择。Material3 的 ExposedDropdownMenuBox 还是实验 API，这里用按钮 + 菜单。 */
@Composable
private fun Picker(
    label: String,
    currentText: String,
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(onClick = { open = true }) {
                Text(currentText, maxLines = 1)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(option.second, maxLines = 1) },
                        onClick = {
                            onPick(option.first)
                            open = false
                        }
                    )
                }
            }
        }
    }
}

/** 汇总卡：四个数 + **绩点口径那句话**（不给口径的绩点数字用户没法判断能不能信）。 */
@Composable
private fun SummaryCard(stat: GpaStat.Result) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        GdSection("汇总（当前筛选到的成绩）")
        GdInfoCard {
            GdField("课程门数", "${stat.count} 门")
            GdField("总学分", GradeText.creditText(stat.totalCredit))
            GdField("已得学分", GradeText.creditText(stat.earnedCredit))
            GdField("平均绩点", GradeText.gpaText(stat.gpa))
            GdField("挂科门数", "${stat.failedCount} 门")
        }
        Text(
            text = "绩点口径：${stat.formula}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = if (stat.caliber.isEmpty()) 6.dp else 2.dp)
        )
        // 两种口径都有货时再说一句：教务给的绩点算一个、本地换算的算一个，
        // 上面那个「平均绩点」是两者混算的，单独看这一个数字说不清来源。
        if (stat.caliber.isNotEmpty()) {
            Text(
                text = stat.caliber,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
    }
}

/** 学期组头：按用户要求写 Semester(xnm, xqm).label，下面补一句这一学期自己的概括。 */
@Composable
private fun GradeGroupHeader(xnm: String, xqm: String, stat: GpaStat.Result) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        GdSection(termLabel(xnm, xqm))
        Text(
            text = GradeText.termSummary(stat.count, stat.totalCredit, stat.gpa, stat.failedCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 一行成绩：学期 / 课程名 / 学分 / 成绩 / 绩点 / 课程性质与类别 / 标记。
 *
 * 挂科的分数用错误色；`Grade.countsInGpa` 为 false 的课要明写「不计入绩点」
 * —— 不然用户会拿一个没进绩点的「通过」去质疑汇总卡上的平均绩点。
 */
@Composable
private fun GradeRow(grade: Grade, mark: String, onToggleMark: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // 标记的小色条（角标）：颜色之外还有下面的按钮文字，不靠颜色单独表达信息
        Box(
            Modifier
                .width(4.dp)
                .height(44.dp)
                .background(markColor(mark))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = grade.kcmc.ifBlank { "课程名教务没给" },
                style = MaterialTheme.typography.bodyLarge
            )
            val meta = ArrayList<String>(3)
            meta.add("学分 " + GradeText.creditText(GpaStat.creditOf(grade)))
            meta.add("绩点 " + GradeText.pointText(grade.jd))
            val kind = listOf(grade.kcxz, grade.kclb)
                .filter { it.isNotBlank() }
                .joinToString(" / ")
            if (kind.isNotBlank()) meta.add(kind)
            Text(
                text = meta.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!grade.countsInGpa) {
                Text(
                    text = "不计入绩点",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = GradeText.scoreText(grade.cj),
                style = MaterialTheme.typography.titleMedium,
                color = if (grade.failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            TextButton(onClick = onToggleMark) {
                Text(if (mark.isBlank()) "标记" else mark)
            }
        }
    }
}

/** 继续加载下一页：把「为什么觉得还有下一页」的依据也说出来，别让用户猜。 */
@Composable
private fun LoadMoreRow(nextPage: Int, onLoad: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text(
            text = "教务没告诉我们一共多少门成绩，只能按每页 $PAGE_SIZE 门判断：" +
                "这一页装满了，所以可能还有下一页。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onLoad) { Text("继续加载第 $nextPage 页") }
    }
}

/**
 * 页面底部那行小字：说清导出的到底是哪一份数据。
 *
 * 这里必须写「本机缓存的」而不是「全部成绩」—— 用户刚刚可能只拉了一页，
 * 导出物要发给老师，口径写错了比不写更糟。
 */
@Composable
private fun ExportNote() {
    Text(
        text = "导出的是本机已存的成绩（上面筛出来的这些）。右上角的分享按钮可以导出 PDF 或图片，" +
            "导完会直接叫起分享面板，可以存到「文件」或发给别人。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

/** 拉取结果那一行提示（成功也提示，让用户知道刚才发生了什么）。 */
@Composable
private fun NoteLine(text: String, bad: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/**
 * 组头文字。正常就是 `Semester(xnm, xqm).label`；
 * 只有教务连学年学期都没给（两个都是空）时才换一句人话，不然会显示成「 学年 学期()」。
 */
private fun termLabel(xnm: String, xqm: String): String =
    if (xnm.isBlank() && xqm.isBlank()) "学年学期没给" else Semester(xnm, xqm).label

/**
 * 下一档标记：没标记 → 待复核 → 已复核 → 没标记。
 *
 * 认不出的标记（老版本或别处写进去的）当作「没标记」开头，
 * 点一下先进「待复核」——**不会**一上来就把用户原来的标记清成空串。
 */
private fun nextMark(mark: String): String {
    val i = MARK_CYCLE.indexOf(mark)
    return if (i < 0) MARK_CYCLE[1] else MARK_CYCLE[(i + 1) % MARK_CYCLE.size]
}

/** 标记对应的色条颜色。文字上还有一份，颜色只是辅助。 */
@Composable
private fun markColor(mark: String) = when (mark) {
    "待复核" -> MaterialTheme.colorScheme.tertiary
    "已复核" -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outlineVariant
}


/**
 * **最新成绩**（2026-11-30）：最近出的那几门，横着排，一眼看到分数。
 *
 * 排序用「学期新的在前」，同一学期里保持教务给的原顺序 ——
 * 教务那页通常也是新出的在最上面，直接沿用它的顺序比我们自己猜「哪门最新」稳。
 */
@androidx.compose.runtime.Composable
private fun LatestGradesBlock(grades: List<Grade>) {
    if (grades.isEmpty()) return
    val latest = grades
        .sortedWith(compareByDescending<Grade> { it.xnm }.thenByDescending { it.xqm })
        .take(5)
    Column(Modifier.padding(horizontal = 16.dp)) {
        GdSection("最新成绩")
        for (g in latest) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text(g.kcmc.ifBlank { "（课程名没给）" }, modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(
                    g.xf.ifBlank { "?" } + " 学分",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 10.dp)
                )
                Text(
                    g.cj.ifBlank { "—" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}


/**
 * **绩点目标反推**（2026-11-30）。
 *
 * 算式与全部文案在纯逻辑 `GpaTarget`（有单测）：剩下 N 学分平均要多少才够目标。
 * 这里只负责两个输入框与一行结论。
 *
 * **剩余学分必须自己填**：本机没有培养方案总学分，猜一个数字算出来的
 * 「需要 2.9」是假的 —— 那种数字会让用户按错的预期去选课。
 */
@androidx.compose.runtime.Composable
private fun GpaTargetBlock(grades: List<Grade>) {
    var targetText by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("3.5") }
    var remainText by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val target = targetText.trim().toDoubleOrNull()
    val remain = remainText.trim().toDoubleOrNull()
    val need = androidx.compose.runtime.remember(grades, target, remain) {
        if (target == null || target <= 0.0) null
        else com.haut.assistant.data.repo.GpaTarget.compute(target, grades, remain)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        GdSection("绩点目标反推")
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.OutlinedTextField(
                value = targetText,
                onValueChange = { targetText = it.filter { c -> c.isDigit() || c == '.' }.take(4) },
                label = { androidx.compose.material3.Text("目标绩点") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                ),
                modifier = Modifier.weight(1f)
            )
            androidx.compose.material3.OutlinedTextField(
                value = remainText,
                onValueChange = { remainText = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                label = { androidx.compose.material3.Text("剩余学分") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                ),
                modifier = Modifier.weight(1f)
            )
        }
        if (need != null && need.text.isNotBlank()) {
            androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
            androidx.compose.material3.Text(
                need.text,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    need.impossible -> MaterialTheme.colorScheme.error
                    need.alreadyEnough -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
