package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.db.GrabLogEntity
import com.haut.assistant.data.db.GrabTaskEntity
import com.haut.assistant.data.repo.GrabRepo
import com.haut.assistant.data.repo.GrabStatus
import com.haut.assistant.grab.GrabDecision
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 每个任务最多画多少条日志。与 `GrabRepo.logsOf` 的默认 limit 相同。 */
private const val LOG_LIMIT = 50

/**
 * 抢课任务管理：看进度、**按账号开关**、暂停、删任务、翻过程日志。
 *
 * ## 为什么一个任务下面还要按账号逐行列出来
 * 一门课可以同时用好几个账号抢（见 `GrabRepo.startQueue`），而这些账号的进度是**各自独立**的：
 * 甲可能已经抢到了、乙还在试第三次、丙被用户临时关掉了。任务级只有一个状态字段，
 * 把它当唯一显示会让「甲抢到了」这句话把乙和丙的进度全部盖掉 —— 用户会以为整件事结束了，
 * 而引擎其实还在替乙抢。所以任务行上先给一句汇总（`grab_task.status` / `lastMessage`，
 * 由 `GrabDecision.rollupStatus` / `rollupMessage` 算出来），下面再逐账号列真实进度，
 * 每一行配一个开关：**关掉的账号一秒钟都不许再碰**（判据在 SQL 的 `enabled = 1` 与
 * `GrabDecision.tickPlan` 里，两处都挡）。
 *
 * ## 为什么按「任务归谁」取账号行
 * 任务列表是按当前账号列任务的（`grab_task.accountId` 是**主账号**），
 * 但一个任务下面挂着的账号可能不止当前这个。若按「账号是我」去查关联行，
 * 用户就只看得到自己那一行，既不知道还有谁在抢、也关不掉别人。
 * 所以取的是「任务归我」的全部关联行（`GrabRepo.observeLinkRows`）。
 *
 * ## 为什么分成「进行中」与「已结束」两块
 * 抢课任务只有两种命运：还在等 / 已经出结果。混在一个列表里按时间排，
 * 用户每次进来都要自己一行行找「哪几个还在跑」。分成两块之后，
 * 「还在跑的有几个」一眼可见，而且两块的可用操作本来就不同
 * （跑着的能暂停，结束了的暂停没有意义）。
 *
 * ## 为什么日志是「展开才查」
 * 任务表与日志表是两张表，一次把全部任务的日志都读出来，在任务积了几十条
 * 之后就是一次无用的全表扫。所以只在用户点开某几行时才查那几行（[GrabRepo.logsOf]）。
 *
 * ## 空列表与未登录是两种不同的空
 * 没有账号时看到的空是因为**看不到**（任务列表按 accountId 存），
 * 这时给的是「去登录」；有账号但没有任务才是真的没有，这时给的是「去哪建任务」。
 * 二者混成一句「暂无数据」会让没登录的人一直等一个永远不会出现的任务。
 */
@Composable
fun GrabTasksScreen(vm: RootViewModel) {
    val accountId = vm.ui.accountId
    val session = vm.sessions.current()

    // 把 Flow 记住而不是每次重组都 new 一个：collectAsState 的 key 是 Flow 实例本身，
    // 传新建的 Flow 进去会让每次重组都重新收集一遍数据库。
    val taskFlow = remember(accountId) { vm.repo.grab.observeTasks(accountId) }
    val tasks by taskFlow.collectAsState(initial = emptyList())

    // 任务下面每个账号各自那一行（含被关掉的）。它必须也是 Flow：
    // 引擎在后台改的是关联行，不跟着刷的话用户盯着这一页永远看不到「已试 3 次」变成 4 次。
    val linkFlow = remember(accountId) { vm.repo.grab.observeLinkRows(accountId) }
    val linkRows by linkFlow.collectAsState(initial = emptyList())

    val scope = rememberCoroutineScope()

    // 哪些任务的日志是展开的。任务列表是 LazyColumn，滚出屏幕的行会被回收，
    // 所以这份状态必须活在列表之外，不能放在行内部。
    var expanded by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var logs by remember { mutableStateOf<Map<Long, List<GrabLogEntity>>>(emptyMap()) }
    var pendingDelete by remember { mutableStateOf<GrabTaskEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    // 关联行 → 判据用的视图（账号名、上限都在里面，界面不用再查第二张表）。
    // 分组顺序由 SQL 定（taskId, accountId），所以同一批数据每次画出来顺序都一样。
    val viewsOf = remember(linkRows) {
        linkRows.groupBy { it.taskId }
            .mapValues { (_, rows) -> rows.map { GrabDecision.viewOf(it) } }
    }

    val running = tasks.filter { !GrabStatus.isTerminal(it.status) }
    val finished = tasks.filter { GrabStatus.isTerminal(it.status) }

    // 队列里还没轮到的那几门。它们的状态也是 PAUSED，跟用户自己按的暂停长得一样，
    // 靠 `GrabDecision.isQueuedWaiting` 分开（判据只有一处，不在这页另判一次）。
    val queued = running.count { isQueued(it) }

    // 展开集合一变就重查一次；收起的那几行直接从结果里消失（不必再查）。
    LaunchedEffect(expanded) {
        logs = if (expanded.isEmpty()) {
            emptyMap()
        } else {
            withContext(Dispatchers.IO) { vm.repo.grab.logsOf(expanded.toList(), LOG_LIMIT) }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这个任务？") },
            text = {
                Text(
                    "「${taskTitle(toDelete)}」和它的全部过程日志都会被删掉，" +
                        "这个任务下所有账号的抢课记录也一起没了，删了找不回来。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    expanded = expanded - toDelete.id
                    scope.launch {
                        withContext(Dispatchers.IO) { vm.repo.grab.deleteTask(toDelete.id) }
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空已结束的任务？") },
            text = {
                Text("${finished.size} 个已结束的任务和它们的日志都会被删掉，删了找不回来。正在进行的任务不受影响。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    expanded = emptySet()
                    scope.launch {
                        withContext(Dispatchers.IO) { vm.repo.grab.clearFinished(accountId) }
                    }
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }

    GdBackPage(
        nav = vm.nav,
        title = "抢课任务",
        actions = {
            TextButton(
                onClick = { confirmClear = true },
                enabled = finished.isNotEmpty()
            ) { Text("清空已结束") }
        }
    ) { pad ->
        com.haut.assistant.ui.common.PageScrollHost("抢课任务") {
        when {
            session == null -> Box(Modifier.fillMaxSize().padding(pad)) {
                GdEmpty(
                    title = "还没有登录",
                    hint = "抢课任务记在建它的那个账号名下，登录教务之后才看得到自己的任务"
                ) {
                    Button(onClick = { vm.nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                }
            }

            tasks.isEmpty() -> Box(Modifier.fillMaxSize().padding(pad)) {
                GdEmpty(
                    title = "还没有抢课任务",
                    hint = "去抢课页选一门课再选账号，点「开始自动抢」"
                )
            }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(pad),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (running.isNotEmpty()) {
                        item { GdSection("进行中（${running.size}）") }
                        if (queued > 0) {
                            item {
                                Text(
                                    text = "其中 $queued 门在排队：前一门判定为没抢到之后会自动轮到它，" +
                                        "抢到了就把后面排的取消掉。队列顺序在「抢课设置」里定，建任务时写死。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        items(running, key = { it.id }) { t ->
                            TaskRow(
                                task = t,
                                views = viewsOf[t.id].orEmpty(),
                                expanded = t.id in expanded,
                                logs = logs[t.id].orEmpty(),
                                onToggleLogs = {
                                    expanded = if (t.id in expanded) expanded - t.id else expanded + t.id
                                },
                                // 全被关掉时「暂停 / 恢复」没有意义（改的是「还在跑的账号」，
                                // 而一个都没在跑），这时按钮根本不画，改由下面那句话说明怎么恢复。
                                onTogglePause = if (viewsOf[t.id].orEmpty().any { it.enabled }) {
                                    {
                                        val next = if (isPaused(t.status)) GrabStatus.PENDING else GrabStatus.PAUSED
                                        scope.launch {
                                            withContext(Dispatchers.IO) { vm.repo.grab.setStatus(t.id, next) }
                                        }
                                    }
                                } else {
                                    null
                                },
                                onToggleAccount = { accId, on ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { vm.repo.grab.setLinkEnabled(t.id, accId, on) }
                                    }
                                },
                                onDelete = { pendingDelete = t }
                            )
                        }
                    }

                    if (finished.isNotEmpty()) {
                        item { GdSection("已结束（${finished.size}）") }
                        items(finished, key = { it.id }) { t ->
                            TaskRow(
                                task = t,
                                views = viewsOf[t.id].orEmpty(),
                                expanded = t.id in expanded,
                                logs = logs[t.id].orEmpty(),
                                onToggleLogs = {
                                    expanded = if (t.id in expanded) expanded - t.id else expanded + t.id
                                },
                                onTogglePause = null,
                                // 已结束的任务也能开关账号：用户想拿这个任务里的某个账号再抢一次
                                // （关掉再打开会把它放回队列，见 GrabRepo.setLinkEnabled 的说明）。
                                onToggleAccount = { accId, on ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { vm.repo.grab.setLinkEnabled(t.id, accId, on) }
                                    }
                                },
                                onDelete = { pendingDelete = t }
                            )
                        }
                    }
                }
            }
        }
        }
}

/**
 * 一行任务。
 *
 * @param views 这个任务下面每个账号各自那一行（含被关掉的）。空列表是**异常**情况
 *   （关联行随任务一起建，正常情况下至少有一条），照实画一句解释而不是假装它在跑。
 * @param onTogglePause 传 null 表示这一行不给暂停/恢复（已结束的任务，或账号全被关掉了）。
 *   不是「按钮禁用」而是**根本不画** —— 一个永远点不动的按钮会让人以为界面卡了。
 * @param onToggleAccount 某个账号那一行的开关（true = 放进队列）。
 */
@Composable
private fun TaskRow(
    task: GrabTaskEntity,
    views: List<GrabDecision.AccountTaskView>,
    expanded: Boolean,
    logs: List<GrabLogEntity>,
    onToggleLogs: () -> Unit,
    onTogglePause: (() -> Unit)?,
    onToggleAccount: (Long, Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.US) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = taskTitle(task),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText(task),
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor(task.status)
                )
            }

            // 队列里还没轮到的那几门状态也是 PAUSED。**必须把这件事说清**，
            // 否则用户看到一行「已暂停」会以为卡住了、手工去点「恢复」，把顺序打乱。
            if (isQueued(task)) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = QUEUED_HINT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val sub = listOf(task.teacher, task.timeText)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(6.dp))
            if (views.isEmpty()) {
                // 老库回填理论上不会漏，但一旦漏了就照实说，不拿任务级的汇总句冒充某个账号的进度。
                Text(
                    text = NO_ACCOUNT_ROW,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                for (v in views) {
                    AccountRow(v, onToggle = { on -> onToggleAccount(v.accountId, on) })
                }
                if (views.none { it.enabled }) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = GrabDecision.allAccountsOffText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = "更新于 ${relativeTime(task.updatedAt, System.currentTimeMillis())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onTogglePause != null) {
                    TextButton(onClick = onTogglePause) {
                        // 排队中的这一门，按钮说「现在就开始抢」而不是「恢复」：
                        // 它本来就没被用户停过，按下去的真实后果是**插到队首前面抢**。
                        // 文案必须讲这个后果，不能拿「恢复」两个字糊过去。
                        Text(if (isQueued(task)) "不等了，现在抢" else if (isPaused(task.status)) "恢复" else "暂停")
                    }
                }
                TextButton(onClick = onDelete) { Text("删除") }
                TextButton(onClick = onToggleLogs) {
                    Text(if (expanded) "收起日志" else "查看日志")
                }
            }

            if (expanded) {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                if (logs.isEmpty()) {
                    Text(
                        text = "这个任务还没有过程日志",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // GrabRepo 回的就是「新的在前」，直接从上往下画
                    for (g in logs.take(LOG_LIMIT)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = timeFormat.format(Date(g.at)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = g.level,
                                style = MaterialTheme.typography.labelSmall,
                                color = logLevelColor(g.level)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = g.message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (logs.size >= LOG_LIMIT) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "只显示最近 $LOG_LIMIT 条",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * 一个任务下面、某个账号自己那一行：左边一句进度，右边一个开关。
 *
 * 开关是**整行唯一可点的东西**（整行不设点击）：这一行的文字有几十个字，
 * 点哪儿都算切换的话，用户想滑动看文字时会误关账号 —— 而误关的后果是
 * 这个账号**从此不再抢**，且界面上只少了一行「已关掉」，很容易看不见。
 *
 * 关掉的那一行文字用次要色，与「开着但在排队」区分开。
 */
@Composable
private fun AccountRow(
    view: GrabDecision.AccountTaskView,
    onToggle: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = GrabDecision.rowLineText(view),
            style = MaterialTheme.typography.bodySmall,
            color = if (view.enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        GdSwitch(checked = view.enabled, onCheckedChange = onToggle)
    }
}

/**
 * 任务叫什么都得有个东西画在标题上。
 *
 * 课程名是教务给的，可能为空（比如从教学班号直接建的临时任务），
 * 这时退回显示教学班号 —— 它至少能把两个任务区分开。两个都空才承认没名字，
 * 而**不编一个「未知课程」假装它是课程名**。
 */
private fun taskTitle(t: GrabTaskEntity): String {
    val named = t.courseName.ifBlank { t.jxbId }
    return named.ifBlank { "（教学班信息为空）" }
}

/**
 * 这一门是「排队中、还没轮到」，还是用户自己按下的暂停？
 *
 * 判据全套在 [GrabDecision.isQueuedWaiting] 里（状态是 `PAUSED` **且**最近一条消息
 * 以「排队中」那个标记开头），这里一个字都不自己判断 —— 两边各判一次就一定有一天不一样。
 */
private fun isQueued(t: GrabTaskEntity): Boolean =
    GrabDecision.isQueuedWaiting(t.status, t.lastMessage)

/**
 * 行上那个状态词。
 *
 * 排队中的任务不写「已暂停」：它的 `PAUSED` 是**引擎写的**（轮不到它，谁都不许动它），
 * 与用户自己按下的暂停是两件事。说成「已暂停」会让用户以为队列死了。
 */
private fun statusText(t: GrabTaskEntity): String =
    if (isQueued(t)) "排队中" else GrabStatus.label(t.status)

/** 排队中那一行的补充说明。与 `GrabRepo.startQueue` 写进 `lastMessage` 的话是同一件事。 */
private const val QUEUED_HINT =
    "轮到它才会开始抢。点「不等了，现在抢」会插到前面去，两门会同时抢 —— 一般不需要这么做。"

/** 一条关联行都没有时的说明（异常情况，照实说）。 */
private const val NO_ACCOUNT_ROW =
    "这个任务没有记下任何账号，没法替谁抢。删掉它，回抢课页重新建一个。"

/** 暂停判定走的就是状态值本身，与 `GrabRepo.setStatus` 写进去的是同一套字面量 */
private fun isPaused(status: String): Boolean =
    status.trim().uppercase(Locale.US) == GrabStatus.PAUSED

/**
 * 中文相对时间。
 *
 * 只说「多久以前」不说具体时刻：任务是**对时**的东西，用户关心的是
 * 「这个结果是不是刚刚刷出来的」，而不是 14:23:07 这种要他心算的数字。
 * 时间戳为 0（实体默认值，从没写过）时说「时间未知」而不是「1970 年」。
 */
private fun relativeTime(at: Long, now: Long): String {
    if (at <= 0L) return "时间未知"
    val d = now - at
    if (d < 0L) return "刚刚"
    val sec = d / 1000L
    return when {
        sec < 10L -> "刚刚"
        sec < 60L -> "$sec 秒前"
        sec < 3600L -> "${sec / 60L} 分钟前"
        sec < 86400L -> "${sec / 3600L} 小时前"
        else -> "${sec / 86400L} 天前"
    }
}

/**
 * 状态标签的颜色。
 *
 * 认不出的状态用普通正文色 —— 它可能承载着新版本写的含义，
 * 拿主色或灰色去暗示「正常 / 无关」都是在替用户下结论。
 * 绿色与橙色是主题色板里没有的语义色，所以按当前配色是深是浅各挑一档。
 */
@Composable
private fun statusColor(status: String): Color = when (status.trim().uppercase(Locale.US)) {
    GrabStatus.SUCCESS -> toneColor(Color(0xFF2E7D32), Color(0xFF81C784))
    GrabStatus.FAILED -> MaterialTheme.colorScheme.error
    GrabStatus.CANCELLED, GrabStatus.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
    GrabStatus.PENDING, GrabStatus.RUNNING -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurface
}

/** 日志等级：这四个常量来自 [GrabRepo]，不认识的一律按普通信息画 */
@Composable
private fun logLevelColor(level: String): Color = when (level.trim().uppercase(Locale.US)) {
    GrabRepo.LEVEL_SUCCESS -> toneColor(Color(0xFF2E7D32), Color(0xFF81C784))
    GrabRepo.LEVEL_ERROR -> MaterialTheme.colorScheme.error
    GrabRepo.LEVEL_CONFLICT -> toneColor(Color(0xFFE65100), Color(0xFFFFB74D))
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * 按**当前实际生效的配色**挑一档语义色。
 *
 * 用配色的背景亮度判断深浅，而不是 `isSystemInDarkTheme()`：主题偏好看
 * 「跟随系统 / 强制浅色 / 强制深色」三种，强制浅色时系统是深色的话，
 * 后者会拿深色档去画在浅色背景上。
 */
@Composable
private fun toneColor(light: Color, dark: Color): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) dark else light
