package com.haut.assistant.ui.lib

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.haut.assistant.assistant.BookPlan
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.lib.SeatWindow
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 预约助手：自动预约任务的新建 / 修改 / 删除 / 落盘 / 展示。
 *
 * ## 这一页只管「计划」，不管「执行」
 * 一条任务存下来只是**一份计划** ——「每天 07:20 自动预约上一次的座位」这个意思。
 * 到点真去提交预约、续约、签到的那一步**不在这个文件里**（那一步由本机的自动预约执行器
 * 发起），所以这里只敢说「计划」与「下一次什么时候跑」，绝不写成「已经帮你约好了」。
 * 真约不约得上、签不签得上，要看那一刻平台怎么回话；失败会照实说，见页面顶上那段说明。
 *
 * ## 一条任务约「哪天」由 [BookPlan.Repeat] 说了算，四档的算法在 [BookPlan] 里
 * 每天 / 每周哪几天 / 每月哪几号 / 仅某一天。这一页只负责把规则画出来（chips 与多选）与
 * 说成人话（[BookPlan.describe]），**下一次什么时候跑不问这一页** —— 一律问
 * [BookPlan.nextTriggerAt]（它已经含了「7:30 之前、22:00 之后顺延进开馆时段」那条闸门）。
 *
 * ## 一条任务约「哪个馆区」由 [BookPlan.Task.campus] 说了算
 * 三档 —— 都行 / 莲花街 / 嵩山路，**每条任务各选各的**（同一个人可以一条约莲花街、
 * 另一条约嵩山路）。到点只用那个馆区里能约的区域；认不出馆区时**不做任何提交**并如实说一句。
 * 平台的叫法与那两个校区名的来历写在 [BookPlan.Campus] 的 KDoc 里，表单底下那句小字也说了。
 *
 * ## 界面改了：表单从「列表里的折叠块」挪进「右下角 + 打开的弹窗」
 * 老版是一条任务一张卡、底下挂一个 `LibFold` 表单。这一版：
 *   · 任务列表还是 [LazyColumn]，右下角叠一颗 [FloatingActionButton]（[Box] 对齐到
 *     `BottomEnd`），列表最后留一块空白，免得那颗按钮盖住最后一条的「删」；
 *   · 点 + 打开 [Dialog] 里的表单，**新建与修改是同一个表单**（改的时候把那条填进去）；
 *   · 弹窗里点「创建」/「保存」才落盘并 `BookAlarm.syncNow`，点「取消」或按返回键**什么都不写**。
 *
 * 为什么用 [Dialog] 而不是 [androidx.compose.material3.AlertDialog]：这个表单要放的东西
 * 比 AlertDialog 宽（八颗 chips、两排多选、两个数字框、三个开关、还有「记下当前座位」那一格
 * 与它的一句结果），AlertDialog 的正文区一窄就得到处换行，chips 还得横着滑；
 * 全屏 [Dialog] 的正文自己 `verticalScroll`，一页看得下多少就是多少，读屏顺序也跟视觉一致。
 * 代价是它不再有 AlertDialog 那套自动的标题/按钮排布，所以关闭按钮得自己画一颗（右上角 ×）。
 *
 * ## 账本在偏好里，编解码在 [BookPlan]
 * 读写走 [Prefs.bookTasks] / [Prefs.setBookTasks] 存原文，认不认得出交给 [BookPlan.parse]
 * （偏好层不解释内容、解析层不碰磁盘，与 `Prefs.hiddenBookings` 同一套分工）。
 * 所有改动（拨开关、删一条、保存表单）都**整份写回**：这一层没有「只改一个字段」的增量接口，
 * 整份写回也就不会出现「只写进去一半」的账本。
 *
 * ## 界面上三件必须说实话的事
 * 1. 「自动签到」现在只是一份意愿 —— 平台闭馆前后连座位图都不给查，这条还没在开馆时段验过；
 * 2. 到点跑不跑得起来最终由系统说了算（省电策略、被强行停止都会影响它）；
 * 3. 「上一次的座位」记的全是**预约记录里真有的东西**：座位号（`seatId`）与区域号读得出来就照填，
 *    读不出来（回包里没有、或者这条记录没写）就**如实说没读到**，绝不拿座位名去凑一个号；
 *    一条能用的都挑不出来时，界面分得清「真没有预约」「有记录但读不出座位号」「这一次问失败了」。
 *
 * ## 与 `SeatReminder` 是两套账，故意不合并
 * 这里记的是「我让 App 到点去替我约一个座位」，`seat/SeatReminder` 记的是「平台给我的预约、
 * 到点提醒我一声」—— 用户预期完全不同（见 [BookPlan] 的 KDoc），所以各存各的偏好，互不影响。
 */
@Composable
fun BookAssistantPane(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // 账本进这一页读一次，之后所有改动都从内存这一份出发写回（与「预约 → 我的」读提前量同一套路）。
    var tasks by remember { mutableStateOf(BookPlan.parse(Prefs.bookTasks(ctx))) }
    // 正在改的那一条；null = 弹窗在新建。新建的编号由 [BookPlan.nextId] 给，不拿时间戳当编号。
    var editing by remember { mutableStateOf<BookPlan.Task?>(null) }
    var formOpen by remember { mutableStateOf(false) }
    // 「到点没来就取消」是设置页在管，这里**只显示现状**，一个字都不改它。
    val cancelMinutes = remember { Prefs.autoCancelMinutes(ctx) }

    /**
     * 内存里先改（界面立刻对），磁盘那一份交给 IO 线程落盘，落完**重排闹钟**。
     *
     * 闹钟是按账本排的（`assistant/BookAlarm.kt`）：**改完账本不重排，新加的那条要等到
     * 下次冷启动 / 开机才会被排上**，用户会以为「明明保存了却不到点跑」。新建、删除、
     * 拨开关三条路都走这一个函数，所以重排只在这一处调一次就够 —— 它是「先全撤再全排」，
     * 多调一次不致命，但没有必要。
     */
    fun persist(next: List<BookPlan.Task>) {
        tasks = next
        scope.launch {
            withContext(Dispatchers.IO) {
                Prefs.setBookTasks(ctx, BookPlan.encode(next))
                // 必须排在写偏好**之后**：syncNow 自己起 IO 协程去读账本，读到的得是新账本
                // （Prefs 用的是 apply，内存那一份在这里已经换了）。它立刻返回，不阻塞这里。
                com.haut.assistant.assistant.BookAlarm.syncNow(ctx)
            }
        }
    }

    /** 弹窗里那一份草稿（新建时是 [BookPlan.Task] 的默认值 + 一个新编号）。 */
    val draft = editing ?: BookPlan.Task(id = BookPlan.nextId(tasks))

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item {
                Text(
                    HONEST_NOTE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            item {
                Text(
                    WINDOW_NOTE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            item {
                Text(
                    "到点没来就取消 · ${autoCancelText(cancelMinutes)}（在「设置」里改）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            item { GdSection("自动预约任务") }
            if (tasks.isEmpty()) {
                item {
                    LibHint(
                        "现在一条自动预约都没有。点右下角那颗 +，设一条「每天几点约哪个座位」，" +
                            "就有第一条了。",
                        Modifier.fillMaxWidth().height(120.dp)
                    )
                }
            } else {
                // 故意不传 key：偏好文件万一被人手改出两个相同编号，LazyColumn 会因为键撞了直接崩，
                // 而每张卡自己没有任何本地状态（开关、文字全从 task 现算），拿位置当键就够。
                items(tasks) { task ->
                    BookTaskCard(
                        task = task,
                        onToggle = { on ->
                            persist(tasks.map { if (it.id == task.id) it.copy(enabled = on) else it })
                        },
                        onEdit = {
                            editing = task
                            formOpen = true
                        },
                        onDelete = { persist(tasks.filterNot { it.id == task.id }) }
                    )
                }
            }
            item {
                Text(
                    PLAN_NOTE,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            // 给右下角那颗 + 留地方：不留的话它会盖住最后一条的「删」。
            item { Box(Modifier.fillMaxWidth().height(FAB_ROOM)) }
        }

        FloatingActionButton(
            onClick = {
                editing = null
                formOpen = true
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = "新建一条自动预约")
        }
    }

    if (formOpen) {
        TaskDialog(
            vm = vm,
            initial = draft,
            isNew = editing == null,
            onDismiss = {
                formOpen = false
                editing = null
            },
            onSave = { saved ->
                val fixed = if (saved.id.isBlank()) saved.copy(id = BookPlan.nextId(tasks)) else saved
                val next =
                    if (tasks.any { it.id == fixed.id }) {
                        tasks.map { if (it.id == fixed.id) fixed else it }
                    } else {
                        tasks + fixed
                    }
                persist(next)
                formOpen = false
                editing = null
            }
        )
    }
}

/** + 按钮占的高度加上一点余量（见页面上那句话：别盖住最后一条的「删」） */
private val FAB_ROOM = 88.dp

// ------------------------------------------------------------------ 一张任务卡

/**
 * 一条任务一张卡：正文是 [BookPlan.describe] 那句话（开头那半句就是「哪天约」），
 * 下面一行是「下一次什么时候跑」，右侧是总开关与「改」「删」。
 *
 * 为什么要显示「下一次什么时候跑」：只写「每天 07:20」时，一个刚把时间设成已经过去的点的人
 * 会以为马上会跑一次 —— [BookPlan.nextTriggerAt] 算的是**严格在将来**的那一刻，这里照它说；
 * 时间落在开馆时段之外时再说一句真会跑的那一刻（见 [windowShiftText]）。
 */
@Composable
private fun BookTaskCard(
    task: BookPlan.Task,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val now = System.currentTimeMillis()
    GdInfoCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(BookPlan.describe(task), style = MaterialTheme.typography.bodyMedium)
                Text(
                    nextRunText(task, now),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
                val shift = windowShiftText(task)
                if (shift.isNotBlank()) {
                    Text(
                        shift,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (task.mode == BookPlan.Mode.LAST_SEAT) {
                    Text(
                        seatSavedText(task),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                GdSwitch(checked = task.enabled, onCheckedChange = onToggle)
                LibLink("改") { onEdit() }
                LibLink("删") { onDelete() }
            }
        }
    }
}

// ------------------------------------------------------------------ 弹窗

/**
 * 新建 / 修改那个弹窗：**全屏 [Dialog] + 一列可滚的正文**。
 *
 * `remember(initial.id)` 是刻意的：从「改 A」切到「改 B」时编号变了，表单里的草稿与
 * 三个数字框必须跟着换成 B 的，不能留着 A 的值（留着就会把 A 的时间写进 B）。
 * 弹窗是「点 + 打开 / 点取消关掉」的，所以每一次打开都是一份新状态。
 *
 * @param initial 要填进表单的那一条（新建时是默认值 + 一个新编号）
 * @param isNew 只影响标题与那句小字，**不改落盘行为**（落盘由调用方的 [onSave] 做）
 * @param onDismiss 点 ×、点取消、按返回键、点弹窗外都走它 —— **一个字都不写盘**
 * @param onSave 点「创建」/「保存」时把过完 `sane*` 的草稿交出去
 */
@Composable
private fun TaskDialog(
    vm: RootViewModel,
    initial: BookPlan.Task,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (BookPlan.Task) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        // 全屏：表单比 AlertDialog 的正文区宽（chips 与多选都要摊开），一页看得下多少算多少
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isNew) "新建预约任务" else "改任务 ${initial.id}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关掉这个弹窗，什么都不改")
                    }
                }
                BookTaskForm(
                    vm = vm,
                    initial = initial,
                    isNew = isNew,
                    onSave = onSave,
                    onCancel = onDismiss,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 新建 / 编辑表单

/**
 * 新建与修改**同一个表单**：模式二选一、馆区三选一、「哪天约」四档与它对应的多选、时间两个数字、
 * 时长、三个开关，外加「上一次的座位」那一格（只在「上一次的座位」这一档下出现）。
 *
 * ## 「约哪个馆区」是怎么画的
 * 平台里**没有「校区」这一层字段**（实测见 [BookPlan.Campus] 的 KDoc：只有「馆舍 → 层 → 区域」
 * 三级，整个座位回包里「嵩山」两个字一次都没出现过），所以那三颗 chips 的字
 * （「都行」/「莲花街」/「嵩山路」）来自 [BookPlan.campusLabel]，而 chips 底下那句小字
 * **如实写出平台的叫法**（「莲花街图书馆」与「东区图书馆」），别让用户以为平台里真有个
 * 「嵩山路图书馆」。这一项是**每条任务自己的选择**，落在 [BookPlan.Task.campus] 上。
 *
 * ⚠️ 「记下当前座位」那一格记的是用户**手上那条预约**（座位号 + 区域号），它跟这里选的馆区
 * 不一定是一处：两边对不上时到点会照实说「上次那个座位不在这个馆区能约的区域里」，
 * 不会顺手替他换一个座位（那是骗他）。
 *
 * ## 「哪天约」是怎么画的
 *  · 四档 chips 一行（[BookPlan.repeatLabel] 给的说法）；
 *  · [BookPlan.Repeat.WEEKLY] 摊开七个「周一…周日」的可多选 chips；
 *  · [BookPlan.Repeat.MONTHLY] 摊开 1..31 的可多选 chips（`LibChips` 本来就横着能滑）；
 *  · [BookPlan.Repeat.ONCE] 只留一个日期输入框，写法与账本里存的一模一样（`yyyy-MM-dd`），
 *    这样用户在这个框里看到的字就是存下去的字。
 *
 * 星期几与号数用 `Set<Int>`（1 = 周一 … 7 = 周日；1..31），与 [BookPlan.Task] 一致；
 * 一个都没选时**照实提示**（那种任务现在一个日子都跑不了，卡上也会这么说）。
 */
@Composable
private fun BookTaskForm(
    vm: RootViewModel,
    initial: BookPlan.Task,
    isNew: Boolean,
    onSave: (BookPlan.Task) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var draft by remember(initial.id) { mutableStateOf(initial) }
    // 三个数字与那个日期各自一份文本状态：用户正在敲的时候不能拿草稿里的值把他敲了一半的内容顶掉
    var hourText by remember(initial.id) { mutableStateOf(initial.atHour.toString()) }
    var minuteText by remember(initial.id) { mutableStateOf(initial.atMinute.toString()) }
    var durationText by remember(initial.id) { mutableStateOf(initial.durationMinutes.toString()) }
    var dateText by remember(initial.id) { mutableStateOf(initial.onceDate) }
    var note by remember(initial.id) { mutableStateOf("") }
    var needLogin by remember(initial.id) { mutableStateOf(false) }
    var busy by remember(initial.id) { mutableStateOf(false) }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            if (isNew) {
                "填好之后点「创建」，它就出现在列表里。"
            } else {
                "正在改已经存下来的那一条，点「保存」才会覆盖它。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )

        // ---- 模式：上一次的座位 / 随机空位
        FormLabel("约哪个座位")
        LibChips {
            BookPlan.Mode.values().forEach { m ->
                FilterChip(
                    selected = draft.mode == m,
                    onClick = { draft = draft.copy(mode = m) },
                    label = { Text(BookPlan.modeLabel(m)) }
                )
            }
        }

        // ---- 馆区：这一条任务约哪个馆区（每一条任务自己的选择，见 BookPlan.Campus）
        FormLabel("约哪个馆区")
        LibChips {
            BookPlan.Campus.values().forEach { c ->
                FilterChip(
                    selected = draft.campus == c,
                    onClick = { draft = draft.copy(campus = c) },
                    label = { Text(BookPlan.campusLabel(c)) }
                )
            }
        }
        FormHint(
            "平台里这两个馆区叫「莲花街图书馆」和「东区图书馆」，选「嵩山路」用的就是「东区图书馆」那一栋。" +
                "到点只用你选的那个馆区里能约的区域；认不出馆区的时候不会瞎约，会照实告诉你。"
        )

        // ---- 哪天约：四档，各自带自己的多选 / 日期
        FormLabel("重复规则（哪天约）")
        LibChips {
            BookPlan.Repeat.values().forEach { r ->
                FilterChip(
                    selected = draft.repeat == r,
                    onClick = { draft = draft.copy(repeat = r) },
                    label = { Text(BookPlan.repeatLabel(r)) }
                )
            }
        }
        when (draft.repeat) {
            BookPlan.Repeat.DAILY -> Text(
                "每天都排一次",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
            )

            BookPlan.Repeat.WEEKLY -> {
                FormLabel("每周哪几天（可以多选）")
                LibChips {
                    for (d in 1..7) {
                        FilterChip(
                            selected = d in draft.weekdays,
                            onClick = { draft = draft.copy(weekdays = toggle(draft.weekdays, d)) },
                            label = { Text(BookPlan.weekdayLabel(d)) }
                        )
                    }
                }
                if (draft.weekdays.isEmpty()) {
                    FormHint("一天都没选，这条任务现在一个日子都不会跑。")
                }
            }

            BookPlan.Repeat.MONTHLY -> {
                FormLabel("每月哪几号（可以多选）")
                LibChips {
                    for (d in 1..31) {
                        FilterChip(
                            selected = d in draft.monthDays,
                            onClick = { draft = draft.copy(monthDays = toggle(draft.monthDays, d)) },
                            label = { Text("$d") }
                        )
                    }
                }
                if (draft.monthDays.isEmpty()) {
                    FormHint("一号都没选，这条任务现在一个日子都不会跑。")
                } else {
                    FormHint("小月里没有那一天的那个月就不排（比如选了 31 号，4 月就没有它）。")
                }
            }

            BookPlan.Repeat.ONCE -> {
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = digitsAndDashOf(it) },
                    label = { Text("哪一天（写成 2026-11-01 这样）") },
                    singleLine = true,
                    isError = dateText.isNotBlank() && !onceDateOk(dateText, System.currentTimeMillis()),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
                FormHint(
                    "这一条约成功之后会自动删掉（仅这一次，不用再管它）。" +
                        if (dateText.isBlank()) " 还没填日子的时候这条任务不会跑。" else ""
                )
            }
        }

        // ---- 时间两个数字：边敲边过 saneHour / saneMinute 收进区间
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "几点动手",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            NumberField(
                text = hourText,
                label = "时",
                modifier = Modifier.width(76.dp),
                onChange = { hourText = typedHour(it) }
            )
            NumberField(
                text = minuteText,
                label = "分",
                modifier = Modifier.width(76.dp),
                onChange = { minuteText = typedMinute(it) }
            )
        }
        FormHint("开馆时段是 07:30 到 22:00，填在外面的时间会顺延到最近的那一头。")

        // ---- 时长（分钟）：填出去的数字按 saneDuration 收，这里先说实话再收
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "这一次约多久",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            NumberField(
                text = durationText,
                label = "分钟",
                modifier = Modifier.width(96.dp),
                isError = durationOutOfRange(durationText),
                onChange = { durationText = digitsOf(it, 4) }
            )
        }
        FormHint(
            "能给的是 ${BookPlan.MIN_DURATION_MINUTES} 到 ${BookPlan.MAX_DURATION_MINUTES} 分钟，" +
                "填出去的按最近的一头算。"
        )

        // ---- 三个开关
        SwitchRow(
            label = "被占了就随机找一个空位",
            checked = draft.fallbackRandom,
            enabled = draft.mode == BookPlan.Mode.LAST_SEAT,
            sub = if (draft.mode == BookPlan.Mode.LAST_SEAT) {
                ""
            } else {
                "这一档本来就是随机空位，这个开关用不上"
            },
            onChange = { draft = draft.copy(fallbackRandom = it) }
        )
        SwitchRow(
            label = "自动续约",
            checked = draft.autoRenew,
            sub = "座位快到点了自己续一次（续不续得上要看平台那一刻怎么说）",
            onChange = { draft = draft.copy(autoRenew = it) }
        )
        SwitchRow(
            label = "自动签到",
            checked = draft.autoSignIn,
            sub = "只是一份意愿 —— 签到这条还没在开馆时段验证过，失败会照实告诉你",
            onChange = { draft = draft.copy(autoSignIn = it) }
        )

        // ---- 「上一次的座位」那一格
        if (draft.mode == BookPlan.Mode.LAST_SEAT) {
            val name = draft.lastSeatName.trim()
            FormLabel(if (name.isEmpty()) "上一次的座位 · 还没记下是哪个座位" else "上一次的座位 · $name")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        note = ""
                        needLogin = false
                        scope.launch {
                            when (val pick = pickSeatForTask(vm)) {
                                is SeatPick.Found -> {
                                    // 读到了就照填；区域号读不出来时是 0，那就**不写它**（0 不是合法区域号）
                                    draft = draft.copy(
                                        lastSeatName = pick.seatName,
                                        lastSeatId = pick.seatId,
                                        lastRegionId = pick.regionId
                                    )
                                    val who = if (pick.seatName.isBlank()) {
                                        "座位号 ${pick.seatId}"
                                    } else {
                                        "「${pick.seatName}」，座位号 ${pick.seatId}"
                                    }
                                    val area = if (pick.regionId > 0) {
                                        "，区域号 ${pick.regionId}"
                                    } else {
                                        "（区域号那份记录里没读到，先不写它）"
                                    }
                                    note = "记下了 $who$area。点「创建」或「保存」才写进这条任务。"
                                }
                                is SeatPick.Empty -> {
                                    note = if (pick.sawAnyRow) {
                                        "问到了预约，但那条记录里没读到座位号（或者那些不是座位），记不下来。"
                                    } else {
                                        "现在没有生效中的预约，等你约上一次再点这里。"
                                    }
                                }
                                is SeatPick.Failed -> {
                                    note = pick.text
                                    needLogin = pick.needLogin
                                }
                            }
                            busy = false
                        }
                    }
                ) { Text(if (busy) "正在问智慧空间" else "记下当前座位") }
                if (needLogin) {
                    LibLink("去登录智慧空间") { vm.nav.push(Route.UnifiedLogin) }
                }
            }
            FormHint(
                "「记下当前座位」先看智慧空间里进行中的预约，一条能用的都没有时再退回看「已预约」那一档。" +
                    "只挑座位，不挑研讨间。"
            )
        }

        if (note.isNotBlank()) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // ---- 创建 / 保存 / 取消
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    // 四个输入在这里各过一遍 sane* / 校验再落草稿：框里可能有空串或越界值
                    onSave(
                        draft.copy(
                            atHour = BookPlan.saneHour(hourText.toIntOrNull() ?: draft.atHour),
                            atMinute = BookPlan.saneMinute(minuteText.toIntOrNull() ?: draft.atMinute),
                            durationMinutes = BookPlan.saneDuration(
                                durationText.toIntOrNull() ?: draft.durationMinutes
                            ),
                            onceDate = if (draft.repeat == BookPlan.Repeat.ONCE) dateText.trim() else ""
                        )
                    )
                }
            ) { Text(if (isNew) "创建" else "保存") }
            LibLink("取消") { onCancel() }
        }
    }
}

// ------------------------------------------------------------------ 小零件

/** 表单里那一行标题（与 [LibSection] 同一个字号，只是左边距跟着表单走） */
@Composable
private fun FormLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

/** 表单里那一行小字说明。**一个冒号都不写**（工程硬约定，见 [HONEST_NOTE]） */
@Composable
private fun FormHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
    )
}

/** 一行「左边一句话 + 右边一个开关」，开关下面可以带一句小字说明 */
@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    sub: String = ""
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        GdSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** 一个只收数字的小输入框（时 / 分 / 分钟都用它） */
@Composable
private fun NumberField(
    text: String,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

// ------------------------------- 「记下当前座位」要用的那一条预约（走网络，不在组合里直接调）

/**
 * 「记下当前座位」这一次问回来的三种结果。
 *
 * 为什么不是回一个 `Booking?`：这三种在界面上说的话完全不同 —— 挑到了要说清挑到的是什么；
 * 两条路都问成了却挑不出，要说「真没有预约」或者「读不出座位号」；有一条路真失败了，
 * **必须说失败**（拿失败去冒充「你没有预约」是这个工程最不能犯的一类错）。
 */
private sealed interface SeatPick {

    /**
     * 挑到了。[seatName] 可能是空的（平台有的记录就是不写座位名）—— 那是照实收下，
     * 因为**能复现同一个座位的是号，不是名字**。[regionId] 为 0 表示回包里没读到区域号，
     * 界面就不写它（0 不是合法区域号）。
     */
    data class Found(val seatName: String, val seatId: Int, val regionId: Int) : SeatPick

    /** 两条路都问成了、却没有一条能用。[sawAnyRow] 为 false 才是「真的一条预约都没有」 */
    data class Empty(val sawAnyRow: Boolean) : SeatPick

    /** 至少一条路失败了。[text] 是失败原话，[needLogin] 为真时界面还给一个去登录的入口 */
    data class Failed(val text: String, val needLogin: Boolean) : SeatPick
}

/**
 * 挑一条「上一次的座位」要用的预约。两条路依次试：
 * ① `WslibApi.mySeatBookingsInProgress()`（`mybookingInProgress`，默认 `bookingstatus=0`
 *    拿**全部进行中**的 —— 已预约、已签到、临时离开都在里面，比只看「已预约」那一档全）；
 * ② ①里一条都没挑出来时，**再退回** `WslibApi.mySeatBookings(1)`（只看「已预约」）问一次。
 *
 * 判据两条，缺一不可：**不是研讨间**（`!isRoom` —— 把房间名记成座位名是骗自己）、
 * **座位号读得出来**（`seatId != 0`；0 不是合法座位号，读不出来就不许拿座位名去凑一个）。
 *
 * 什么时候**不**退回 ②：①本身**失败**（对面拒绝 / 连不上）时不退 —— 同一个域名、同一个 token，
 * 紧接着再打一次结果一样，退回去只是多花一次请求；这时照实把失败说出来。
 *
 * 第一路先问再退回这件事是有意的：进行中那一档才包含「签到过的座位」，而只看「已预约」时
 * 一个已经签到的座位就永远记不下来（用户会以为这个功能坏了）。
 */
private suspend fun pickSeatForTask(vm: RootViewModel): SeatPick {
    val live = withContext(Dispatchers.IO) { vm.lib.wslib.mySeatBookingsInProgress() }
    val liveRows = live.valueOrNull()
    val liveHit = liveRows?.firstOrNull { !it.isRoom && it.seatId != 0 }
    if (liveHit != null) return SeatPick.Found(liveHit.what.trim(), liveHit.seatId, liveHit.regionId)

    val booked = withContext(Dispatchers.IO) { vm.lib.wslib.mySeatBookings(1) }
    val bookedRows = booked.valueOrNull()
    val bookedHit = bookedRows?.firstOrNull { !it.isRoom && it.seatId != 0 }
    if (bookedHit != null) {
        return SeatPick.Found(bookedHit.what.trim(), bookedHit.seatId, bookedHit.regionId)
    }

    // 两条路都没挑出来。有失败的就照实说失败（两条都失败时算先说出来的那一条），
    // 只有两条都问成了，才敢说「没有预约」或者「读不出座位号」。
    if (liveRows == null || bookedRows == null) {
        val failed = if (liveRows == null) live else booked
        return SeatPick.Failed(
            failed.message("没问到你现在的预约"),
            live is NetResult.NeedLogin || booked is NetResult.NeedLogin
        )
    }
    return SeatPick.Empty(liveRows.isNotEmpty() || bookedRows.isNotEmpty())
}

// ------------------------------------------------------------------ 文案与换算（纯函数）

/**
 * 页面顶上那段诚实说明。**必须有**，而且三句话缺一不可：
 * 计划是本机到点自己跑的、「签到」这条还没验过、失败了会照实说。
 *
 * 这里一个冒号都不写（工程硬约定，说明句带冒号会被渲染成一个假栏目），
 * 也不写「保证」「一定」这类话 —— 到点跑不跑得起来最终由系统说了算。
 */
private const val HONEST_NOTE =
    "这里的计划存在这台手机上，到点由本机的自动预约执行器去发起，不用你守着屏幕。\n\n" +
        "「签到」能不能真签上，还没有在开馆时段验证过 —— 平台闭馆前后连座位图都不给查，" +
        "所以「自动签到」这个开关现在只是一份意愿。真跑起来的时候，签到失败会照实告诉你，" +
        "不会假装签上了。"

/** 开馆时段那一条（新加的，与 [BookPlan.intoWindow] 是同一句话） */
private const val WINDOW_NOTE =
    "平台只在开馆时段给约，所以 07:30 到 22:00 之外的时间不会按你填的那一刻跑 —— " +
        "它会顺延到窗口内的那一刻（比如填 23:10，跑的是次日 07:30；填 07:00，跑的是当天 07:30）。"

/** 页面底上那段：把「谁在跑」和「什么时候可能不跑」讲清楚 */
private const val PLAN_NOTE =
    "到点那一下是本机发起的（不是云上代跑），所以手机被系统强行停掉、或者省电策略" +
        "压着它的时候，可能会晚一点或者干脆没跑。计划本身只是这台手机上的一份记录，" +
        "它不能替平台答应任何事。"

/**
 * 「到点没来就取消」的现状。**只显示，不给改** —— 这个档位在「设置」里（设置页是另一处写的）。
 *
 * 认不出的数字（0 与 1/5/10 之外的）照实写成分钟数，不硬凑成某一档：写「5 分钟」而实际不是 5
 * 分钟比写「12 分钟」更坏。
 */
private fun autoCancelText(minutes: Int): String = when {
    minutes <= 0 -> "现在关着"
    minutes == 1 -> "等 1 分钟"
    else -> "等 $minutes 分钟"
}

/**
 * 一条任务的「下一次什么时候跑」。
 *
 * 三种情形分得清：**关着的**说关着；[BookPlan.nextTriggerAt] 回 `0`（仅一次那条的日子已经
 * 过去、或者星期几/号数一个都没选）说「不会再跑」—— 那时候卡上那句 [BookPlan.describe]
 * 已经说了「哪天」，这里再补一句「这条不会再跑了」，用户才知道它是个死任务；
 * 剩下的照实报那一刻（顺延过开馆时段之后的那一个）。
 */
private fun nextRunText(task: BookPlan.Task, now: Long): String {
    if (!task.enabled) return "这一条关着，到点不会跑（把右边的开关打开才开始算）"
    val at = BookPlan.nextTriggerAt(task, now)
    if (at <= 0L) return "这条不会再跑了（约成功之后仅一次的那条会被自动删掉）"
    val stamp = stampOf(at)
    if (at - now < BookPlan.GRACE_MS) {
        return "按说下一次是 $stamp，但那一刻离现在不到 1 分钟，这一轮不跑了"
    }
    return "下一次 $stamp 自动跑"
}

/**
 * 「填的那一刻在开馆时段之外，真会跑的是另一个时刻」这一句。在窗口里就回空串（不说不占地方）。
 *
 * 为什么要单独说：卡上第一行写的是**账本里那一刻**（[BookPlan.describe] 的口径），
 * 而真动手的是顺延之后那一刻。两者不一样时不说清，用户会以为 23:10 真的 23:10 跑。
 */
private fun windowShiftText(task: BookPlan.Task): String {
    val at = BookPlan.nextTriggerAt(task, System.currentTimeMillis())
    if (at <= 0L) return ""
    val raw = clockOfDate(task.onceDate, task.atHour, task.atMinute)
    if (raw == null) return ""
    if (BookPlan.intoWindow(raw) == raw) return ""
    return "${SeatWindow.hhmm(BookPlan.saneHour(task.atHour) * 60 + BookPlan.saneMinute(task.atMinute))}" +
        " 在开馆时段之外，真会跑的是上面的那一刻（窗口是 07:30 到 22:00）"
}

/**
 * 账本里那一刻的绝对时刻（**ONCE 用它的日期，别的档用今天**）。
 *
 * 只为了「填的那一刻落在窗口里吗」这一个判断（见 [windowShiftText]）；认不出的日期回 `null`
 * （那时什么都不说，而不是拿今天顶上）—— 口径与 [BookPlan.repeatText] 对空日期那句一致。
 */
private fun clockOfDate(onceDate: String, hour: Int, minute: Int): Long? {
    val cal = Calendar.getInstance()
    if (onceDate.isNotBlank()) {
        val t = onceDate.trim()
        if (t.length != 10) return null
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.isLenient = false
        val d = try {
            fmt.parse(t)
        } catch (e: Exception) {
            null
        } ?: return null
        cal.time = d
    }
    cal.set(Calendar.HOUR_OF_DAY, BookPlan.saneHour(hour))
    cal.set(Calendar.MINUTE, BookPlan.saneMinute(minute))
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/** 卡片上那一行「上一次的座位记的是谁」。没记下就如实说，不编一个具体座位 */
private fun seatSavedText(task: BookPlan.Task): String {
    val name = task.lastSeatName.trim()
    if (name.isEmpty()) return "还没记下是哪个座位，进「改」里点一次「记下当前座位」"
    val id = if (task.lastSeatId > 0) "，座位号 ${task.lastSeatId}" else ""
    return "上一次的座位是 $name$id"
}

/**
 * `10-16 07:20`。用 `java.text.SimpleDateFormat` 这一套（本工程不用 `java.time`，
 * 见 [BookPlan.nextTriggerAt] 里关于脱糖的那段说明）。带上月日，跨天的那一次就不会看错。
 */
private fun stampOf(at: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(at))

/** 只留数字，最多 [max] 位（用户可能粘进来一整串别的东西） */
private fun digitsOf(raw: String, max: Int): String =
    raw.filter { it in '0'..'9' }.take(max)

/** 日期框只收数字与减号（`2026-11-01`），最多 10 个字 */
private fun digitsAndDashOf(raw: String): String =
    raw.filter { it in '0'..'9' || it == '-' }.take(10)

/** 小时输入：边敲边过 [BookPlan.saneHour]；空串留着（用户正在删掉重打） */
private fun typedHour(raw: String): String {
    val d = digitsOf(raw, 2)
    return if (d.isEmpty()) "" else BookPlan.saneHour(d.toInt()).toString()
}

/** 分钟输入：边敲边过 [BookPlan.saneMinute] */
private fun typedMinute(raw: String): String {
    val d = digitsOf(raw, 2)
    return if (d.isEmpty()) "" else BookPlan.saneMinute(d.toInt()).toString()
}

/**
 * 时长填出去了没有。**不在用户敲的时候就改他的数字**：把「1」立刻夹成 30，
 * 用户就再也打不出「120」（这是 0..23 那种两位数区间不会有的麻烦），所以只提示、保存时才收。
 */
private fun durationOutOfRange(text: String): Boolean {
    val n = text.trim().toIntOrNull() ?: return false
    return n < BookPlan.MIN_DURATION_MINUTES || n > BookPlan.MAX_DURATION_MINUTES
}

/**
 * 日期框里那几个字是不是一个**能用的日子**（`yyyy-MM-dd`、日历上真有这一天、而且不早于今天）。
 *
 * 「不早于今天」是刻意的：仅一次的任务日子已经过去时它一次都不会跑（[BookPlan.nextTriggerAt]
 * 回 `0`），而用户填一个昨天的日子多半是想填明天 —— 这里先变红提醒他，别等保存完才发现
 * 「这条任务怎么从来不跑」。清空（还没填）不算错。
 */
private fun onceDateOk(text: String, now: Long): Boolean {
    val t = text.trim()
    if (t.length != 10) return false
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    fmt.isLenient = false
    val d = try {
        fmt.parse(t)
    } catch (e: Exception) {
        null
    } ?: return false
    val today = Calendar.getInstance()
    today.timeInMillis = now
    today.set(Calendar.HOUR_OF_DAY, 0)
    today.set(Calendar.MINUTE, 0)
    today.set(Calendar.SECOND, 0)
    today.set(Calendar.MILLISECOND, 0)
    return d.time >= today.timeInMillis
}

/** 多选里点一下：选中就摘掉、没选中就加进去（集合是不可变的，每次都换一份新的） */
private fun toggle(set: Set<Int>, value: Int): Set<Int> =
    if (value in set) set - value else set + value
