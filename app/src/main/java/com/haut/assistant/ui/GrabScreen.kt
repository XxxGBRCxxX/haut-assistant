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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.GrabRepo
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.GrabApi
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.grab.GrabDecision
import com.haut.assistant.grab.GrabEngine
import com.haut.assistant.grab.GrabWindow
import com.haut.assistant.data.repo.QueueEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 报出来的「建议的最短间隔」。与 `GrabRulesScreen.RISK_NOTE` 里那句 3 秒是同一个数，
 * 也是 `GrabRulesScreen.RECOMMENDED_MIN_INTERVAL_MS` 的值 —— 那边是 private，
 * 所以这里各写一份；改的时候两处一起改。
 */
private const val SUGGESTED_MIN_INTERVAL_MS = 3000L

/** 一次轮询间隔调整的步进 */
private const val INTERVAL_STEP_MS = 500L
private const val INTERVAL_MAX_MS = 30000L

/** 最大尝试次数的调整上限，与抢课设置页同量级 */
private const val ATTEMPTS_MAX = 1000

/**
 * 抢课主页（一级 Tab）。
 *
 * ## 这一页只做两件事
 *   1. **看**：从教务把待选教学班列出来（[GrabApi.fetchCourses]，**一次请求**，只读）。
 *   2. **发起**：要么手工抢一门（先 [GrabApi.prepare] 再 [GrabApi.submit]），
 *      要么建一条自动抢课任务交给后台轮询。
 *
 * ## 为什么「抢这一门」要点两次
 * 教务的 `do_jxb_id` 是**按当前会话 + 教学班 + 当前时刻现算的加密串**，每次请求都不一样，
 * 拿旧的去提交只会换回一句语焉不详的错误（[GrabApi] 类注释第 1 条）。
 * 所以 `GrabClass` 故意不带可提交的 id，界面上也就无法「点一下直接提交」：
 * 第一次确认之后去展开教学班详情并跑前置探针（这可能要两三秒），
 * 拿到 `Prepared` 之后再让用户确认一次**要提交的到底是哪一门**，才真的提交。
 * 这两次确认不是啰嗦，是把「哪一门、第几周、用哪一组动态参数」说清楚之后才动手 ——
 * 这个动作会真的改教务里的选课数据。
 *
 * ## 空、没请求、失败、不开放是四种不同的空
 * 没登录 → [GdEmpty] 引导去登录；登录了但还没点过刷新 → 说「还没请求过」；
 * 请求成功但教务一个待选教学班都没有 → 说「这次请求成功，但一个待选教学班都没有」；
 * 被拒 / 断网 / 会话过期 → 一律 [GdError] 把原文显示出来，**绝不拿空列表冒充「真的没有」**。
 *
 * 第四种是**教务说现在不在选课时间段**（第 2 项）：它既不是「我们没查到」，
 * 也不是「教务没有可选课程」，而是「教务这个时间段不让选」。判据与话术都在
 * [GrabWindow] 里（纯逻辑、单测钉着），凡是它判真的地方这一页都说准：
 * 拉列表失败、探针不放行、提交被拒三处都走同一段话。
 * 还有一句实情必须一起给 —— **本应用读不到教务的选课时间表**（[GrabWindow.isSelectionOpenKnown]
 * 现在回 false），所以界面上只说「要看你学校教务的通知」，**绝不猜一个时间段写上去**；
 * 现在建的抢课任务会怎么样，也照实写在 [GrabWindow.taskLine] 里 ——
 * 不写做不到的承诺（「等开放了它会自己抢」），也不写我们没把握的
 * （它到底会停下、还是一直重试到次数用完，取决于教务那句话出现在哪一步）。
 */
@Composable
fun GrabScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    val week = vm.ui.week
    val session = vm.sessions.current()

    var fetch by remember { mutableStateOf<FetchState>(FetchState.Idle) }
    var tick by remember { mutableStateOf(0) }
    var taskCount by remember { mutableStateOf<Int?>(null) }
    var running by remember { mutableStateOf(false) }

    // 手工抢课的三步状态：① 问要不要去展开 ② 正在展开 ③ 拿到了，等确认提交 / 出错了
    var grabAsking by remember { mutableStateOf<GrabApi.GrabClass?>(null) }
    var grabPreparing by remember { mutableStateOf<GrabApi.GrabClass?>(null) }
    var grabSubmit by remember { mutableStateOf<GrabApi.Prepared?>(null) }
    var grabProbeFail by remember { mutableStateOf<Pair<GrabApi.GrabClass, String>?>(null) }
    var grabError by remember { mutableStateOf<Pair<GrabApi.GrabClass, String>?>(null) }
    var submitBusy by remember { mutableStateOf(false) }
    var submitNotice by remember { mutableStateOf<SubmitNotice?>(null) }

    // 自动抢课的建任务对话框。间隔与次数的状态挂在外面（不在对话框的 text lambda 里）——
    // 那个 lambda 与 confirmButton 是两个不同的组合作用域，写在里面按钮读不到。
    var autoAsking by remember { mutableStateOf<GrabApi.GrabClass?>(null) }
    var autoIntervalMs by remember { mutableStateOf(Prefs.grabIntervalMs(ctx)) }
    var autoAttempts by remember { mutableStateOf(Prefs.grabMaxAttempts(ctx)) }
    // 抖动与自动接抢是**这一页新加的三项参数**，同样从偏好读、允许在对话框里临时改；
    // 确认时才写回偏好（见下面 onConfirm 的最后一段）。
    var autoJitterMs by remember { mutableStateOf(Prefs.grabJitterMs(ctx)) }
    var autoNext by remember { mutableStateOf(Prefs.grabAutoNext(ctx)) }
    var autoRounds by remember { mutableStateOf(Prefs.grabAutoNextRounds(ctx)) }
    // 建队列是好几条写库 + 一条日志，正在写的时候别让按钮能再点一次。
    var autoBusy by remember { mutableStateOf(false) }

    // 多账号抢同一门课：本机有哪些账号、这一次勾了哪几个、哪些账号存着密码。
    // 账号列表在**进页面时读一次**就够 —— 这一页不是账号管理页，不会边看边加账号。
    var accounts by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
    var chosen by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var hasPassword by remember { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }

    // 哪些账号能自己登进去（保险柜里存着密码，key 由 RootViewModel.credentialKey 定）。
    // 没存密码的账号照样可以勾：它建完任务会停在「等登录」，那时界面会说实话；
    // 但**必须在这里就标出来**，否则用户以为它在后台抢，白等。
    LaunchedEffect(accountId) {
        val (list, pw) = withContext(Dispatchers.IO) {
            val l = runCatching { vm.repo.accounts.all() }.getOrElse { emptyList() }
            val m = runCatching {
                l.associate {
                    it.id to runCatching {
                        CredentialVault.load(ctx, RootViewModel.credentialKey(it.id)) != null
                    }.getOrDefault(false)
                }
            }.getOrElse { emptyMap() }
            l to m
        }
        accounts = list
        hasPassword = pw
        // 默认只勾当前账号（老用户看到的行为与以前一样：按一下就是拿自己这个账号抢）。
        // 当前账号读不到时**退回空集**而不是随便挑一个：替用户勾上别的账号去抢，
        // 比让他自己勾一下危险得多。
        chosen = if (list.any { it.id == accountId }) setOf(accountId) else emptySet()
    }

    // 第一次进来先拉一次；tick 变化（用户点刷新 / 抢完之后）再拉一次。
    LaunchedEffect(session, tick) {
        if (session == null) {
            fetch = FetchState.Idle
        } else {
            fetch = FetchState.Loading
            val result = withContext(Dispatchers.IO) {
                runCatching { GrabApi(session).fetchCourses() }
                    .getOrElse { NetResult.Failed("拉取待选列表时出了意外：" + it.message, it) }
            }
            // 用 valueOrNull 读数据，不要写 `is NetResult.Ok -> r.data`：
            // `is` 检查不细化泛型实参，r.data 会退化成 Any（见 net/NetMap.kt 的注释）。
            val data: List<GrabApi.GrabClass>? = result.valueOrNull()
            if (data != null) {
                vm.markLoggedIn()
                fetch = FetchState.Loaded(data)
            } else {
                if (result is NetResult.NeedLogin) vm.onNeedLogin(result.hint)
                fetch = FetchState.Error(result.message("未知原因"))
            }
        }
    }

    // 这个账号一共有几条抢课任务 —— 用来决定要不要给「停下后台抢课」那颗按钮。
    // 读不出（库出问题）时保持 null：宁可不给按钮，也不谎报「你没有任务」。
    LaunchedEffect(accountId, tick) {
        if (accountId <= 0L) {
            taskCount = null
            return@LaunchedEffect
        }
        taskCount = withContext(Dispatchers.IO) {
            runCatching { vm.repo.grab.tasks(accountId).size }.getOrElse { null }
        }
    }

    // 进页面时对一次账：后台到底在不在跑。只在进这一页时读，不做轮询 ——
    // 起停是异步的（给 Service 发 Intent），这里如实显示的是「上次读到的状态」。
    LaunchedEffect(Unit) {
        running = withContext(Dispatchers.IO) { GrabEngine.isRunning(ctx) }
    }

    // ---------------------------------------------------------------- 对话框

    val asking = grabAsking
    if (asking != null) {
        ConfirmDialog(
            title = "抢「${asking.name}」？",
            message = "接下来会先去教务展开这个教学班的详情、拿这一次请求专用的动态参数，" +
                "并跑一遍前置校验（人数、时间冲突、选课资格）。" +
                "这一趟只是去问，不会改动你的选课数据。\n\n" +
                "教学班：${asking.teacher.ifBlank { "教师未知" }}\n" +
                "课号：${asking.kchId.ifBlank { "教务没给" }}",
            confirmText = "去展开并校验",
            onConfirm = {
                grabAsking = null
                grabError = null
                grabProbeFail = null
                grabPreparing = asking
                val s = session
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        if (s == null) {
                            NetResult.NeedLogin("会话已经没了")
                        } else {
                            runCatching { GrabApi(s).prepare(asking) }
                                .getOrElse { NetResult.Failed("展开教学班详情时出了意外：" + it.message, it) }
                        }
                    }
                    grabPreparing = null
                    val prepared: GrabApi.Prepared? = result.valueOrNull()
                    if (prepared == null) {
                        if (result is NetResult.NeedLogin) vm.onNeedLogin(result.hint)
                        grabError = asking to result.message("未知原因")
                    } else if (!prepared.submittable) {
                        // 探针不允许 / 没拿到凭证：把教务的原话给用户，不要改写成「抢课失败」。
                        val why = prepared.probeReason.ifBlank {
                            if (prepared.doJxbId.isBlank()) {
                                "教务这次没有给这个教学班可提交的凭证（可能是选课时间没开始，或者这个教学班已经不能选了）。"
                            } else {
                                "教务没有给出不允许选的原因原文。"
                            }
                        }
                        grabProbeFail = asking to why
                    } else {
                        grabSubmit = prepared
                    }
                }
            },
            onDismiss = { grabAsking = null }
        )
    }

    val preparing = grabPreparing
    if (preparing != null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在展开教学班详情并做前置校验…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("「${preparing.name}」这一次的动态参数正在向教务现取，不要退出这一页。")
                }
            },
            confirmButton = { }
        )
    }

    // 提交进行中：确认框已经收掉，但请求还在飞。这一步不能什么都不显示 ——
    // 用户会以为点了没反应又去点第二次（那就是两次改教务数据）。
    if (submitBusy) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在提交这一次选课…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("教务那边正在处理，等它回话；不要重复提交。")
                }
            },
            confirmButton = { }
        )
    }

    val probeFail = grabProbeFail
    if (probeFail != null) {
        // 教务的原话里只要写着「不在选课时间」这一类，就把话说准（判据在 GrabWindow 里，
        // 纯逻辑、单测钉着）：现在不是这门课本身不能选，是教务这个时间段不让选。
        // 整段话由 GrabWindow.closedNotice 给全 —— 一句实话 + 教务原话 + 时间表的实话 + 任务会怎么样，
        // 四句永远一起出现，免得这一页出现「说了不在选课时间却不说我们不知道时间表」的半句话。
        val closed = GrabWindow.looksClosed(probeFail.second)
        AlertDialog(
            onDismissRequest = { grabProbeFail = null },
            title = { Text(if (closed) "现在不在选课时间段" else "教务没有放行这一门") },
            text = {
                Text(
                    if (closed) {
                        "「" + probeFail.first.name + "」的前置校验没通过，所以没有走到提交那一步。" +
                            "这一趟只是去问，没有改动你的选课数据。\n\n" +
                            GrabWindow.closedNotice(probeFail.second)
                    } else {
                        "「" + probeFail.first.name + "」的前置校验没通过，所以没有走到提交那一步。" +
                            "下面是教务的原话：\n\n" +
                            probeFail.second + "\n\n" +
                            "（这一趟只是去问，没有改动你的选课数据。）"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { grabProbeFail = null }) { Text("知道了") } }
        )
    }

    val failed = grabError
    if (failed != null) {
        // 这里同样是「教务的原文说没开放」与「这一次请求没走通」两件事，不许混。
        // 后面那一支从前写的是「常见原因是选课时间还没开始…」—— 那是我们自己的猜测；
        // 现在改成 GrabWindow.honestLine：照抄原文，并明说这句话说明不了时间段的开关。
        val closed = GrabWindow.looksClosed(failed.second)
        AlertDialog(
            onDismissRequest = { grabError = null },
            title = { Text(if (closed) "现在不在选课时间段" else "这一步没拿到可提交的凭证") },
            text = {
                Text(
                    if (closed) {
                        "「" + failed.first.name + "」没走到提交那一步。这不是「选课被拒」，是提交根本没发生。\n\n" +
                            GrabWindow.closedNotice(failed.second)
                    } else {
                        "「" + failed.first.name + "」没走到提交那一步。这不是「选课被拒」，是提交根本没发生。\n\n" +
                            GrabWindow.honestLine(failed.second) + "\n\n" +
                            "下一步可以先去教务网页点一次「进入选课」，再回来刷新；也可以换一门再试。"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { grabError = null }) { Text("知道了") } }
        )
    }

    val prepared = grabSubmit
    if (prepared != null && !submitBusy) {
        val item = currentItem(fetch, prepared.jxbId)
        AlertDialog(
            onDismissRequest = { grabSubmit = null },
            title = { Text("确认提交这一次选课？") },
            text = {
                Text(
                    "要提交的是：" + (item?.name ?: "教学班 " + prepared.jxbId) + "\n" +
                        "教师：" + (item?.teacher?.ifBlank { "教务没给" } ?: "教务没给") + "\n" +
                        "周次：" + weekText(week) + "\n" +
                        "教学班号：" + prepared.jxbId + "\n\n" +
                        "这一次请求拿到的动态参数（do_jxb_id）：\n" + prepared.doJxbId + "\n" +
                        "选课控制参数（xkkz_id）：" + prepared.xkkzId.ifBlank { "教务没给" } + "\n\n" +
                        "这组参数是刚取到的、只能用这一次；确认之后本机不再复用它。" +
                        "提交会真的改动教务里的选课数据。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    submitBusy = true
                    val s = session
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            if (s == null) {
                                GrabApi.SubmitOutcome.NeedLogin
                            } else {
                                runCatching { GrabApi(s).submit(prepared) }
                                    .getOrElse {
                                        GrabApi.SubmitOutcome.Failed("提交时出了意外：" + it.message)
                                    }
                            }
                        }
                        submitBusy = false
                        grabSubmit = null
                        when (outcome) {
                            is GrabApi.SubmitOutcome.Ok -> {
                                submitNotice = SubmitNotice(
                                    kind = NoticeKind.OK,
                                    text = "教务接受了这一次选课。教务的原话：" + outcome.message
                                )
                            }

                            is GrabApi.SubmitOutcome.Rejected -> {
                                // 需求第 10 条第 2 款：客户端不做冲突预判，只把服务端原文交给用户。
                                // 其中「不在选课时间」这一类要说得更准：教务不是拒绝了这门课，
                                // 是这个时间段压根不让选（判据在 GrabWindow，纯逻辑、单测钉着）。
                                submitNotice = if (GrabWindow.looksClosed(outcome.reason)) {
                                    SubmitNotice(
                                        NoticeKind.CLOSED,
                                        GrabWindow.closedNotice(outcome.reason)
                                    )
                                } else {
                                    SubmitNotice(NoticeKind.REJECTED, outcome.reason)
                                }
                            }

                            is GrabApi.SubmitOutcome.Failed -> {
                                submitNotice = SubmitNotice(
                                    NoticeKind.FAILED,
                                    "提交没有完成（不是教务拒绝，是这次请求本身没走通）：" + outcome.message
                                )
                            }

                            GrabApi.SubmitOutcome.NeedLogin -> {
                                // SubmitOutcome.NeedLogin 是 data object、**不带教务那边的原文**，
                                // 所以这一句是我们自己写的，不冒充教务的话。
                                vm.onNeedLogin("教务说这次会话不认了，需要重新登录。")
                                submitNotice = SubmitNotice(
                                    NoticeKind.NEED_LOGIN,
                                    "教务说这次会话不认了，需要重新登录。登录之后再点一次「抢这一门」。"
                                )
                            }
                        }
                    }
                }) { Text("确认提交") }
            },
            dismissButton = {
                TextButton(onClick = { grabSubmit = null }) { Text("先不提交") }
            }
        )
    }

    val notice = submitNotice
    if (notice != null) {
        AlertDialog(
            onDismissRequest = { submitNotice = null },
            title = { Text(noticeTitle(notice.kind)) },
            text = {
                Column {
                    Text(notice.text, color = noticeColor(notice.kind))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = noticeHint(notice.kind),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    submitNotice = null
                    tick += 1
                }) { Text("知道了") }
            }
        )
    }

    val auto = autoAsking
    if (auto != null) {
        // 后面要自动接着抢的那几门：取当前列表里在它**后面**的行，与真实队列同一套判据。
        // 列表没加载成功时就是空列表 —— 那表示「现在挑不出下一门」，在对话框里如实说明。
        val items = (fetch as? FetchState.Loaded)?.items.orEmpty()
        val autoQueue = queueTailOf(items, auto.jxbId, autoRounds, autoNext)
        // 勾选列表的数据在纯逻辑那一层组好（叫什么、是不是当前账号、有没有存密码），
        // 对话框只负责画 —— Compose 这一层没法单测，判断就别写在这儿。
        val choices = accounts.map {
            GrabDecision.accountChoice(
                accountId = it.id,
                studentNo = it.studentNo,
                realName = it.realName,
                displayName = it.displayName,
                currentAccountId = accountId,
                canAutoLogin = hasPassword[it.id] == true
            )
        }
        AutoGrabDialog(
            item = auto,
            intervalMs = autoIntervalMs,
            jitterMs = autoJitterMs,
            attempts = autoAttempts,
            autoNext = autoNext,
            rounds = autoRounds,
            queue = autoQueue,
            choices = choices,
            chosen = chosen,
            busy = autoBusy,
            onIntervalChange = { autoIntervalMs = it },
            onJitterChange = { autoJitterMs = it },
            onAttemptsChange = { autoAttempts = it },
            onAutoNextChange = { autoNext = it },
            onRoundsChange = { autoRounds = it },
            onToggleAccount = { id ->
                chosen = if (id in chosen) chosen - id else chosen + id
            },
            onDismiss = { if (!autoBusy) autoAsking = null },
            onConfirm = {
                val ms = autoIntervalMs
                val max = autoAttempts
                val jitter = autoJitterMs
                val rounds = autoRounds
                val chain = if (autoNext) autoQueue else emptyList()
                // 当前账号排第一：它是这条任务的主账号（任务列表按它归属），
                // 勾选集合的遍历顺序不能拿来决定这件事（见 GrabDecision.orderAccounts）。
                val owners = GrabDecision.orderAccounts(chosen, accountId)
                val picked = owners.mapNotNull { id -> choices.firstOrNull { it.accountId == id } }
                if (owners.isEmpty()) {
                    // 理论上按钮是禁用的，走不到这儿；真走到了也照实说，不静默什么都不做。
                    submitNotice = SubmitNotice(NoticeKind.TASK_FAILED, GrabDecision.noAccountChosenText())
                    return@AutoGrabDialog
                }
                autoBusy = true
                scope.launch {
                    val attempt = withContext(Dispatchers.IO) {
                        // 队列里每一门都各建一条任务：**只有第一门是 PENDING，后面的都是 PAUSED**，
                        // 引擎判定第一门没抢到之后才把下一门推进 PENDING（见 GrabRepo.startQueue）。
                        val entries = ArrayList<QueueEntry>(chain.size + 1)
                        entries.add(
                            QueueEntry(
                                jxbId = auto.jxbId,
                                courseName = auto.name,
                                teacher = auto.teacher,
                                timeText = auto.time
                            )
                        )
                        for (c in chain) {
                            entries.add(
                                QueueEntry(
                                    jxbId = c.jxbId,
                                    courseName = c.name,
                                    teacher = c.teacher,
                                    timeText = c.time
                                )
                            )
                        }
                        runCatching {
                            val ids = vm.repo.grab.startQueue(
                                accountIds = owners,
                                entries = entries,
                                intervalMs = ms,
                                maxAttempts = max
                            )
                            // 队列顺序**只写在这一行日志里**（任务表没有也不该有这一列）：
                            // 建任务那一刻写、引擎从日志里读回来，中间不经过任何缓存。
                            val plan = GrabDecision.QueuePlan(
                                startRank = 1,
                                courses = entries.map { GrabDecision.QueueCourse(it.courseName, it.teacher, it.timeText) },
                                more = rounds
                            )
                            vm.repo.grab.appendLog(
                                ids[0],
                                GrabRepo.LEVEL_INFO,
                                GrabDecision.queueLogText(plan) + "；" +
                                    GrabText.waitLogText(ms, jitter, max)
                            )
                            ids
                        }.getOrElse { emptyList() }
                    }
                    autoBusy = false
                    if (attempt.isEmpty()) {
                        submitNotice = SubmitNotice(
                            NoticeKind.TASK_FAILED,
                            GrabText.AUTO_CREATE_FAILED
                        )
                        // 这一条**不关对话框**：用户改一下参数就能立刻再点一次建任务。
                        return@launch
                    }
                    // 五项参数以对话框里最后的样子为准，也写回偏好，下次进来就是这一组。
                    Prefs.setGrabIntervalMs(ctx, ms)
                    Prefs.setGrabMaxAttempts(ctx, max)
                    Prefs.setGrabJitterMs(ctx, jitter)
                    Prefs.setGrabAutoNext(ctx, autoNext)
                    Prefs.setGrabAutoNextRounds(ctx, rounds)
                    autoAsking = null
                    // 让后台轮询去跑所有 PENDING 任务。重复调用无害。
                    val started = withContext(Dispatchers.IO) {
                        runCatching { GrabEngine.start(ctx) }.isSuccess
                    }
                    running = withContext(Dispatchers.IO) {
                        runCatching { GrabEngine.isRunning(ctx) }.getOrDefault(false)
                    }
                    taskCount = withContext(Dispatchers.IO) {
                        runCatching { vm.repo.grab.tasks(accountId).size }.getOrElse { null }
                    }
                    // 建完之后那句「哪几个账号在抢」必须逐字列出账号：勾了三个只回一句「任务已建」，
                    // 用户没法确认第三个人到底勾上没有（见 GrabDecision.multiAccountNoticeText）。
                    val who = GrabDecision.multiAccountNoticeText(picked.map { it.label })
                    submitNotice = SubmitNotice(
                        kind = if (started) NoticeKind.TASK_OK else NoticeKind.TASK_FAILED,
                        text = if (started) {
                            val one = if (chain.isEmpty()) {
                                GrabText.autoTaskNoticeText(attempt[0], ms, max)
                            } else {
                                GrabText.autoQueueNoticeText(
                                    auto.name,
                                    chain.map { GrabDecision.QueueCourse(it.name, it.teacher, it.time) },
                                    ms,
                                    max
                                )
                            }
                            if (who.isEmpty()) one else who + one
                        } else {
                            "任务已经建好，但拉起后台抢课的时候出了错。" +
                                "去「抢课任务」里看一眼，或者重进这一页再建一次。"
                        }
                    )
                }
            }
        )
    }

    // ---------------------------------------------------------------- 页面

    GdPage(
        title = "抢课",
        // 一级 Tab 页：没有「上一页」可回，所以不画返回箭头。
        onBack = null,
        actions = {
            TextButton(onClick = { vm.nav.push(Route.GrabTasks) }) { Text("抢课任务") }
            TextButton(onClick = { vm.nav.push(Route.GrabRules) }) { Text("抢课设置") }
        }
    ) { pad ->
        val f = fetch
        if (session == null) {
            // 没登录就只说没登录：这里**不画假的待选列表**，也不假装请求过了。
            Box(Modifier.fillMaxSize().padding(pad)) {
                GdEmpty(
                    title = "还没有登录",
                    hint = "抢课要拿教务的会话去请求，先登录。",
                    action = {
                        Button(onClick = { vm.nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                    }
                )
            }
        } else when (f) {
            FetchState.Idle -> Box(Modifier.fillMaxSize().padding(pad)) {
                GdEmpty(
                    title = "还没请求过",
                    hint = "待选教学班要在教务那边现查。点下面的按钮去拉一次。",
                    action = {
                        Button(onClick = { tick += 1 }) { Text("去查待选教学班") }
                    }
                )
            }

            FetchState.Loading -> Box(Modifier.fillMaxSize().padding(pad)) {
                GdLoading("正在拉待选教学班")
            }

            is FetchState.Error -> Box(Modifier.fillMaxSize().padding(pad)) {
                // 教务明说现在不在选课时间段时**不许画成一句失败就算了**：
                // 用户会以为「这次没查到」，接着一遍遍点重试。这里把话说明白
                // （判据与话术都在 GrabWindow 里，纯逻辑、单测钉着）。
                if (GrabWindow.looksClosed(f.message)) {
                    ClosedWindowBox(raw = f.message, onRetry = { tick += 1 })
                } else {
                    GdError(f.message, retry = { tick += 1 })
                }
            }

            is FetchState.Loaded -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                text = "后台抢课：" + if (running) "运行中" else "没在跑",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "这一行读的是上次进页面时的状态；后台起停是异步的，" +
                                    "去「抢课任务」里能看到每一个任务真正在做什么。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (taskCount == 0) {
                                Spacer(Modifier.height(4.dp))
                                TextButton(onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            runCatching { GrabEngine.stop(ctx) }
                                        }
                                        running = withContext(Dispatchers.IO) {
                                            GrabEngine.isRunning(ctx)
                                        }
                                    }
                                }) { Text("停下后台抢课") }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "待选教学班（${f.items.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }

                if (f.items.isEmpty()) {
                    item {
                        Text(
                            text = "这次请求成功了，但教务一个待选教学班都没有。\n\n" +
                                "教务这一页是空的，可能是现在不在选课时间段，也可能是这个学期已经选完了，" +
                                "或者需要在教务网页上先点一次「进入选课」再回来刷新。" +
                                "这一次的回包里没有写原因，所以本机不替它下结论。\n\n" +
                                GrabWindow.scheduleLine() + "\n" +
                                "这不是拉取失败 —— 失败的话这里会显示失败的原因。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(f.items, key = { it.jxbId + "#" + it.kchId }) { item ->
                        GrabRow(
                            item = item,
                            onGrab = {
                                grabAsking = item
                                grabError = null
                                grabProbeFail = null
                            },
                            onAuto = {
                                // 每次打开都按偏好里的当前值重新起，别把上一次对话框里改了一半的值带进来。
                                autoIntervalMs = Prefs.grabIntervalMs(ctx)
                                autoAttempts = Prefs.grabMaxAttempts(ctx)
                                autoJitterMs = Prefs.grabJitterMs(ctx)
                                autoNext = Prefs.grabAutoNext(ctx)
                                autoRounds = Prefs.grabAutoNextRounds(ctx)
                                autoAsking = item
                            }
                        )
                    }
                }

                item { HowItWorksCard() }
            }
        }
    }
}

/**
 * 教务明说「现在不在选课时间段」时，这一页的正文。
 *
 * ## 为什么不能继续画 GdError
 * [GdError] 只有一个大标题加一句原文，用户读到的意思是「这次没查到，重试一下」——
 * 于是他会一遍遍点重试，而这期间教务根本不会开。这里把三件事一次说清：
 * 现在不在选课时间段（教务的原话照抄）、本应用读不到教务的选课时间表（要看学校通知）、
 * 以及现在建的抢课任务会怎么样（见 [GrabWindow.taskLine]，只写我们真知道的那部分）。
 *
 * ## 「没有可选课程」与「现在不让选」是两件事
 * 前者是教务这一页真的有内容而本机没查到（那才该去查登录、查接口），
 * 后者是教务自己说的「不开放」。这一块专门用来把后者说准，
 * 所以底下还留一句「这一页不会把不开放说成没有可选课程」。
 */
@Composable
private fun ClosedWindowBox(raw: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "现在不在选课时间段",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = GrabWindow.closedNotice(raw),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            Button(onClick = onRetry) { Text("再向教务问一次") }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "这一页不会把教务说的「不开放」说成「没有可选课程」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * 页面最下面那块「抢课是怎么工作的」。
 *
 * 六条，与 `ui\GrabRulesScreen.kt` 的口径一致：不吹能力、不隐瞒做不到的事，
 * 也不在这里编第二条「会自动帮你挑不冲突的课」这种这一版根本没做的事。
 * 第 3 条讲随机延迟、第 4 条讲自动接抢 —— 这两句是这次需求点名要写清的
 * （抖动是「别让自己看起来像机器」，不是「偷偷多试几次」）。
 */
@Composable
private fun HowItWorksCard() {
    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = "抢课是怎么工作的",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            HowItWorksLine(
                "1. 动态参数每次当场重取，本机不缓存",
                "提交要的 do_jxb_id 是教务按当前会话现算的，每请求一次就变一个。" +
                    "所以每抢一次都要先展开一次教学班详情、再跑一遍前置校验；" +
                    "把上一轮拿到的参数留着复用，教务一定不认。"
            )
            HowItWorksLine(
                "2. 能不能选上，取决于服务端的冲突校验与实时人数",
                "时间冲突、人数已满、选课资格这些判断都在教务那边做。" +
                    "本机只把服务端的原话转述给你，不替你预判，也不把拒绝改写成别的原因。"
            )
            HowItWorksLine(
                "3. 随机延迟是为了不让自己看起来像机器",
                GrabText.JITTER_WHY +
                    "它只改「下一次请求什么时候发出去」，既不提前也不拖后提交本身，也不会多试几次。"
            )
            HowItWorksLine(
                "4. 没抢到可以自动接着抢下一门",
                "在「抢课设置」里打开自动接抢、并定好最多再抢几门之后，" +
                    "新建的任务会在这一门判定为没抢到之后，按待选列表的顺序把下一门接着排上。" +
                    "判定用的是教务的原话，本机不自己发明「算不算没抢到」。"
            )
            HowItWorksLine(
                "5. 会话过期就停下，提示你重新登录",
                "教务的会话有有效期。会话一过期，手工抢和后台抢都会停下来等你重新登录，" +
                    "本机不会拿空密码或旧 Cookie 硬试 —— 那样只会让教务把 IP 拉黑。"
            )
            HowItWorksLine(
                "6. 后台轮询间隔别调太短",
                "间隔太短容易被教务判定为异常请求，可能封掉你的 IP；建议 3 秒以上。" +
                    "间隔、随机延迟与最大次数都可以在「抢课设置」里改，对新建的任务生效。"
            )
        }
    }
}

@Composable
private fun HowItWorksLine(title: String, body: String) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** [GrabScreen] 这一次请求的四种状态。「还没请求过」与「请求成功但没有」是两件事。 */
private sealed interface FetchState {
    data object Idle : FetchState

    data object Loading : FetchState

    data class Loaded(val items: List<GrabApi.GrabClass>) : FetchState

    data class Error(val message: String) : FetchState
}

/**
 * 提交结果的提示。四态分开画：成功 / 教务拒绝 / 这次请求没走通 / 需要重新登录。
 * 混成一句「抢课失败」会让用户分不清该重试还是该改课。
 */
private data class SubmitNotice(val kind: NoticeKind, val text: String)

private enum class NoticeKind { OK, REJECTED, CLOSED, FAILED, NEED_LOGIN, TASK_OK, TASK_FAILED }

private fun noticeTitle(kind: NoticeKind): String = when (kind) {
    NoticeKind.OK -> "提交成功"
    NoticeKind.REJECTED -> "教务拒绝了这一次选课"
    NoticeKind.CLOSED -> "现在不在选课时间段"
    NoticeKind.FAILED -> "这一次提交没有完成"
    NoticeKind.NEED_LOGIN -> "需要重新登录"
    NoticeKind.TASK_OK -> "自动抢课任务已经建好"
    NoticeKind.TASK_FAILED -> "自动抢课任务没建成"
}

private fun noticeHint(kind: NoticeKind): String = when (kind) {
    NoticeKind.OK -> "教务已经落库。它是不是你要的那一门，去教务网页或课表上核一遍。"
    NoticeKind.REJECTED -> "上面是教务的原话。本机不做冲突预判，也不会替你改成别的原因。"
    NoticeKind.CLOSED -> "这不是网络问题，也不是登录过期，是教务这个时间段不让选。" +
        "上面是教务的原话照抄，一个字都没有改写。"
    NoticeKind.FAILED -> "这种情况可以再试一次；每次提交都要重新展开教学班拿新的动态参数。"
    NoticeKind.NEED_LOGIN -> "会话过期之后，后台的抢课任务也会停下来等你重新登录。"
    NoticeKind.TASK_OK -> "去「抢课任务」里能看到每一次尝试的经过和结果，也可以在那里停下它。"
    NoticeKind.TASK_FAILED -> "这一条没有写进本机数据库，教务那边一个字节都没动。"
}

/**
 * 自动接着抢里的下一门：课名 + 教学班号 + 教师 + 上课时间。
 *
 * **只带界面上真用得上的四个字段**，不直接把 `GrabApi.GrabClass` 传下去 ——
 * 队列最终要落成 [QueueEntry]，多带无关字段只会让「到底哪几个值进了库」变得难查。
 */
private data class QueueTail(
    val jxbId: String,
    val name: String,
    val teacher: String,
    val time: String
)

/**
 * 从当前待选列表里挑出「这一门没抢到之后按顺序接着抢的那几门」。
 *
 * 与 `GrabDecision.queuePlanOf` 是同一套判据，这里只是把 `GrabApi.GrabClass` 换成
 * 队列真正要用的四个字段：
 *   - 取的是**列表中位于这一门之后**的行（顺序就是教务给的顺序，本页不重排优先级）；
 *   - 没课号的行不算数（点下去必然失败，不该占队列里一格）；
 *   - 传进来的课号与已经排进去的课号都只留第一次（同一门不排两遍）；
 *   - 最多 [rounds] 门，[rounds] 夹在 `GrabDecision.QUEUE_MIN_MORE..QUEUE_MAX_MORE`。
 *
 * [enabled] 为 false（用户没开自动接抢）时**直接回空** —— 调用方据此建单条任务。
 */
private fun queueTailOf(
    items: List<GrabApi.GrabClass>,
    currentJxbId: String,
    rounds: Int,
    enabled: Boolean
): List<QueueTail> {
    if (!enabled) return emptyList()
    val cap = rounds.coerceIn(GrabDecision.QUEUE_MIN_MORE, GrabDecision.QUEUE_MAX_MORE)
    val at = items.indexOfFirst { it.jxbId == currentJxbId }
    if (at < 0) return emptyList()
    val out = ArrayList<QueueTail>(cap)
    val seen = HashSet<String>()
    seen.add(currentJxbId.trim())
    for (i in (at + 1) until items.size) {
        if (out.size >= cap) break
        val row = items[i]
        val id = row.jxbId.trim()
        if (id.isEmpty()) continue
        if (!seen.add(id)) continue
        out.add(QueueTail(id, row.name, row.teacher, row.time))
    }
    return out
}

/**
 * 一行待选教学班。
 *
 * 人数只显示教务真的给了的那部分：`selected` / `capacity` 是原样的字符串，
 * 空就直说「教务没给人数」，**绝不拿 0 冒充**（0 在教务那边有含义，人是满还是没人选，
 * 跟「这个字段这次没返回」完全是两回事）。
 */
@Composable
private fun GrabRow(    item: GrabApi.GrabClass,
    onGrab: () -> Unit,
    onAuto: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                if (item.stateText.isNotBlank()) {
                    Text(
                        text = item.stateText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = subLine(item),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = countText(item),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.time.isNotBlank()) {
                Text(text = "上课时间：" + item.time, style = MaterialTheme.typography.bodySmall)
            }
            if (item.place.isNotBlank()) {
                Text(text = "地点：" + item.place, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onGrab) { Text("抢这一门") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onAuto) { Text("开始自动抢") }
            }
        }
    }
}

/** 教师 / 学分 / 课号拼一行；都没有就**明说**，不编一个占位课程名。 */
private fun subLine(item: GrabApi.GrabClass): String {
    val parts = ArrayList<String>(3)
    parts.add("教师：${item.teacher.ifBlank { "教务没给" }}")
    if (item.credit.isNotBlank()) parts.add("学分 ${item.credit}")
    if (item.kchId.isNotBlank()) parts.add("课号 ${item.kchId}")
    return parts.joinToString(" · ")
}

/** 人数那一行。见 [GrabRow] 的注释：空就是空，不拿 0 顶。 */
private fun countText(item: GrabApi.GrabClass): String {
    val s = item.selected.trim()
    val c = item.capacity.trim()
    return when {
        s.isNotBlank() && c.isNotBlank() -> "已选 $s / 容量 $c" + if (item.full) "（教务标的已满）" else ""
        s.isNotBlank() -> "已选 $s（教务没给容量）"
        c.isNotBlank() -> "容量 $c（教务没给已选人数）"
        else -> "人数：教务这一次没给"
    }
}

/** 「第 N 周」；没设置周次时如实说没设置，不说是第 1 周。 */
private fun weekText(week: Int): String =
    if (week > 0) "第 $week 周" else "还没设置当前周次（可以先去课表页设一下）"

/** 在当前列表里按教学班号找回那一行（用于把「要提交的是哪一门」写清楚）。 */
private fun currentItem(state: FetchState, jxbId: String): GrabApi.GrabClass? {
    val loaded = state as? FetchState.Loaded ?: return null
    return loaded.items.firstOrNull { it.jxbId == jxbId }
}

/** 「每 3 秒试一次」；不是整秒时保留一位小数，说清楚它不是 4 秒。 */
private fun intervalText(ms: Long): String =
    if (ms % 1000L == 0L) "每 ${ms / 1000} 秒试一次" else "每 ${ms / 1000.0} 秒试一次"

/** 0 或负数在实体里的含义是「不限次数」，如实说出来而不是显示「上限 0 次」。 */
private fun attemptsText(n: Int): String =
    if (n <= 0) "不限次数" else "最多试 $n 次"

/**
 * 抖动滑杆的吸附：每 [GrabText.JITTER_STEP_MS] 一个刻度，并且夹进 `0..上限`。
 *
 * 为什么要吸附：偏好里存的是毫秒整数，滑杆给的是连续浮点，
 * 不吸附会存下 8137 这种用户没打算设过、也没法复现的值。
 */
private fun snapJitter(raw: Float): Long {
    val step = GrabText.JITTER_STEP_MS
    val snapped = ((raw.toLong() + step / 2) / step) * step
    return snapped.coerceIn(0L, GrabText.JITTER_MAX_MS)
}

/**
 * 抖动开关拨到「开」时用哪个值。
 *
 * 现在是关着（值是 0）的时候没有「上次的值」可恢复，就用出厂默认
 * [GrabText.DEFAULT_JITTER_MS]；已经开着则原样保留，拨开关不改变用户调好的数字。
 */
private fun defaultJitterMs(current: Long): Long =
    if (current > 0L) current else GrabText.DEFAULT_JITTER_MS.coerceAtMost(GrabText.JITTER_MAX_MS)

/**
 * 建自动抢课任务的确认框。
 *
 * 间隔 / 抖动 / 次数 / 自动接抢的状态**由调用方持有**（不在这个函数的 `text` lambda 里）：
 * `AlertDialog` 的 `text` 与 `confirmButton` 是两个不同的组合作用域，
 * 写在 `text` 里的 `remember` 按钮读不到 —— 那样点「建任务」写进库的还是旧值。
 *
 * 数值规则：
 *   - 默认值直接读 [Prefs]（间隔 / 次数 / 抖动 / 自动接抢），不在这页另立一套默认；
 *   - 间隔**低于 [Prefs.MIN_GRAB_INTERVAL_MS] 一律夹到下限**，并且**夹了就说**；
 *     低于建议的 3 秒也单独说一句，但不拦着用户用（那是他的选择）；
 *   - 抖动只改「什么时候发下一个请求」，**不改提交时序、也不改次数**（README 四.1/四.2）。
 */
@Composable
private fun AutoGrabDialog(
    item: GrabApi.GrabClass,
    intervalMs: Long,
    jitterMs: Long,
    attempts: Int,
    autoNext: Boolean,
    rounds: Int,
    queue: List<QueueTail>,
    choices: List<GrabDecision.AccountChoice>,
    chosen: Set<Long>,
    busy: Boolean,
    onIntervalChange: (Long) -> Unit,
    onJitterChange: (Long) -> Unit,
    onAttemptsChange: (Int) -> Unit,
    onAutoNextChange: (Boolean) -> Unit,
    onRoundsChange: (Int) -> Unit,
    onToggleAccount: (Long) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val belowMin = intervalMs < Prefs.MIN_GRAB_INTERVAL_MS
    val belowSuggested = intervalMs < SUGGESTED_MIN_INTERVAL_MS
    val jitter = jitterMs.coerceIn(0L, GrabText.JITTER_MAX_MS)
    val picked = choices.filter { it.accountId in chosen }

    val intervalInfo = if (jitter <= 0L) {
        "每一轮都等 " + GrabText.secondsText(intervalMs) + "。"
    } else {
        "每一轮实际等的 = 间隔 + 一个 0 到 " + jitter + " 毫秒之间的随机数，" +
            "也就是 " + GrabText.secondsText(intervalMs) + " 到 " +
            GrabText.secondsText(intervalMs + jitter) + " 之间。"
    }
    val tooFastInfo = "这个提交节奏太快了：再快不是更努力，是更容易被教务当成机器请求、把你的 IP 封掉。"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("给「${item.name}」建自动抢课任务？") },
        text = {
            Column {
                Text(
                    text = "后台会按这个间隔反复重跑同一套流水线：展开教学班详情、前置校验、提交选课。",
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(Modifier.height(14.dp))
                Text("用哪几个账号抢（可多选）", style = MaterialTheme.typography.titleSmall)
                if (choices.isEmpty()) {
                    // 读账号是异步的（库 + 保险柜）。真读不到就说读不到，
                    // **不许在这里替用户勾一个账号开始抢**。
                    Text(
                        text = "正在读这台手机上的账号…读到了才能选。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                for (c in choices) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = c.accountId in chosen,
                            onCheckedChange = { onToggleAccount(c.accountId) }
                        )
                        Column {
                            Text(c.label, style = MaterialTheme.typography.bodyLarge)
                            val hint = GrabDecision.accountChoiceHint(c)
                            if (hint.isNotEmpty()) {
                                Text(
                                    text = hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                // 这一段是需求里点名要写清的：多账号「任务共用」= 一条任务、每个账号各记各的进度，
                // 而**一个账号抢到了别的账号并不停**（甲可能是自己、乙可能是帮抢的人）。
                // 界面不写，用户会以为抢到一次就全停了。逐字取自 GrabDecision.accountSelectionText。
                Text(
                    text = GrabDecision.accountSelectionText(picked),
                    style = MaterialTheme.typography.bodySmall
                )
                if (picked.isEmpty()) {
                    Text(
                        text = GrabDecision.noAccountChosenText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text("轮询间隔", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = intervalText(intervalMs),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        onIntervalChange(
                            (intervalMs - INTERVAL_STEP_MS)
                                .coerceAtLeast(Prefs.MIN_GRAB_INTERVAL_MS)
                        )
                    }) { Text("－0.5 秒") }
                    Text(
                        text = "$intervalMs 毫秒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        onIntervalChange(
                            (intervalMs + INTERVAL_STEP_MS).coerceAtMost(INTERVAL_MAX_MS)
                        )
                    }) { Text("＋0.5 秒") }
                }
                if (belowMin) {
                    Text(
                        text = "已经夹到下限 ${Prefs.MIN_GRAB_INTERVAL_MS} 毫秒了，比这更短的间隔后台不会用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (belowSuggested) {
                    Text(
                        text = "这个间隔比建议的 3 秒短。要不要用由你决定，后台会照这个值请求教务。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                // 这一句是需求里逐字给定的话，不许改写、不许截断。
                Text(
                    text = "间隔太短容易被教务判定为异常请求，可能封掉你的 IP；建议 3 秒以上。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )

                Spacer(Modifier.height(14.dp))
                Text("随机延迟（抖动）", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GdSwitch(
                        // 开关拨到开时**恢复**上次的抖动值（上限是 0 就等于关着）。
                        checked = jitter > 0L,
                        onCheckedChange = { on ->
                            onJitterChange(if (on) defaultJitterMs(jitterMs) else 0L)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = GrabText.jitterText(jitter),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (jitter > 0L) {
                    Text(
                        text = "$jitter 毫秒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = jitter.toFloat(),
                        onValueChange = { raw -> onJitterChange(snapJitter(raw)) },
                        valueRange = 0f..GrabText.JITTER_MAX_MS.toFloat(),
                        steps = (GrabText.JITTER_MAX_MS / GrabText.JITTER_STEP_MS).toInt() - 1
                    )
                }
                // 这一句是这次需求里点名要写清的：抖动是「别让自己看起来像机器」，
                // 不是「把间隔调小一点偷偷多试几次」。逐字取自 GrabText.JITTER_WHY。
                Text(
                    text = GrabText.JITTER_WHY,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(text = intervalInfo, style = MaterialTheme.typography.bodySmall)
                if (belowMin) {
                    Text(
                        text = tooFastInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text("最大尝试次数", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = attemptsText(attempts),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        onAttemptsChange((attempts - 1).coerceAtLeast(0))
                    }) { Text("－1 次") }
                    TextButton(onClick = {
                        onAttemptsChange((attempts + 1).coerceAtMost(ATTEMPTS_MAX))
                    }) { Text("＋1 次") }
                    TextButton(onClick = { onAttemptsChange(0) }) { Text("不限") }
                }
                // 默认值来自 Prefs.grabMaxAttempts：它把小于 1 的值换成出厂默认（100）,
                // 所以偏好里存的永远是正数，只有这个对话框能把 0 传下去。0 与负数在实体里的
                // 含义是「不限次数」——这一条由任务实体与引擎解释，界面上如实说出来。
                if (attempts <= 0) {
                    Text(
                        text = "0 表示不限次数：任务会一直试到成功、被你自己停下、或者会话过期为止。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "要抢的是：" + item.name +
                        "（" + item.teacher.ifBlank { "教务没给教师" } + "）" +
                        "，教学班号 " + item.jxbId.ifBlank { "教务没给" } + "。",
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(Modifier.height(14.dp))
                Text("没抢到就自动接着抢下一门", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GdSwitch(checked = autoNext, onCheckedChange = onAutoNextChange)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (autoNext) "开着" else "关着",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (autoNext) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onRoundsChange(rounds - 1) }) { Text("－1 门") }
                        Text(
                            text = "最多再抢 $rounds 门",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { onRoundsChange(rounds + 1) }) { Text("＋1 门") }
                    }
                    Text(
                        text = GrabText.autoNextSummaryText(
                            queue.map { GrabDecision.QueueCourse(it.name, it.teacher, it.time) },
                            rounds
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (queue.isEmpty()) {
                        Text(
                            text = "这一门后面已经没有别的待选课了：本次只会建它一条任务。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "一门判定为没抢到之后才轮到下一门；一门抢到了，后面排的就不再抢了。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = GrabText.autoNextNoneText(rounds),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            // 一个账号都没勾就不让建：不知道拿谁去抢，建出来的任务在引擎里一行关联账号都没有，
            // 它永远不动，用户却以为已经在抢了。
            TextButton(onClick = onConfirm, enabled = !busy && picked.isNotEmpty()) {
                Text(if (busy) "正在建任务…" else "建任务并开始")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}

/** 一次两按钮的确认弹窗。标题与正文都要说清「要动的是哪一门」。 */
@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/**
 * 提交结果的颜色。
 *
 * 绿色与橙色是主题色板里没有的语义色，所以按**当前实际生效的配色**的背景亮度挑一档，
 * 而不是看 `isSystemInDarkTheme()` —— 主题可以强制浅色，那时系统是深色也不该用深色档。
 */
@Composable
private fun noticeColor(kind: NoticeKind): Color = when (kind) {
    NoticeKind.OK, NoticeKind.TASK_OK -> toneColor(Color(0xFF2E7D32), Color(0xFF81C784))
    NoticeKind.REJECTED, NoticeKind.CLOSED, NoticeKind.NEED_LOGIN -> MaterialTheme.colorScheme.error
    NoticeKind.FAILED, NoticeKind.TASK_FAILED -> toneColor(Color(0xFFE65100), Color(0xFFFFB74D))
}

@Composable
private fun toneColor(light: Color, dark: Color): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) dark else light
