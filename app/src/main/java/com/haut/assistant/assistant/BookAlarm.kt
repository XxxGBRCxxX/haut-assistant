package com.haut.assistant.assistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.lib.LibClients
import com.haut.assistant.lib.SeatJson
import com.haut.assistant.net.NetResult
import com.haut.assistant.seat.SeatReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「到点自动执行」那一层里的排闹钟：**任务 / 续约 / 到点没来就取消**三种闹钟全在这里排。
 *
 * ## 三种闹钟分别在什么时候响
 *   · [KIND_TASK] —— 某条自动预约任务的动手时刻，由 [BookPlan.nextTriggerAt] 算。**只排
 *     [BookPlan.Task.enabled] 的**（关着的那几条是用户暂停了它，不是要删）。
 *     算出来的时刻若落在**开馆时段之外**，先由 [BookPlan.intoWindow] 顺延到窗口内的那一刻
 *     （平台只在开馆时段给约，见下面「开馆时段」那段）。
 *   · [KIND_RENEW] —— 一条正在进行中的预约快到点时，由 [BookPlan.renewPlan] 算（结束前
 *     [BookPlan.DEFAULT_LEAD_MINUTES] 分钟）。**只有开着「自动续约」的任务**才排 ——
 *     续约是任务上的一个开关，用户没勾就不该替他续。
 *   · [KIND_AUTOCANCEL] —— 「开始时刻 + 用户选的那一档」由 [BookWatch.cancelAt] 算。
 *     **只给状态明确是「已预约」的预约排**（[BookWatch.decide] 说了算），关着（那一档是 0）时不排。
 *
 * ## 为什么先全撤再全排
 * 与 [com.haut.assistant.reminder.ClassReminder]、`SeatReminder` 同一个口径：账本、开关、
 * 用户选的分钟数任何一样变了，旧闹钟就都是错的；逐条 diff 要一套「哪条变了」的判据，
 * 判错的后果是**旧闹钟留在系统里、到点去干一件用户早就撤销的事**。全撤全排最多白排一遍。
 * 撤的依据是记在 [PREF_FILE] 里的 requestCode 清单（逐个 `AlarmManager.cancel`，
 * 没有 `cancelAll` 这种 API）。
 *
 * ## 续约与自动取消要知道「当前有哪些预约」
 * 那两件事的触发时刻是**平台数据算出来的**（某条预约几点结束），偏好里没有。所以
 * [syncNow] 会拉一次 `mybookingInProgress`。**拉不到就只排任务那一类**，并且**不因此崩** ——
 * 任务闹钟是账本自己算得出来的，没有理由让一次网络失败把它一起拖下水。
 *
 * 反过来，**这两类一条都没开时一次网都不出**（出厂状态就是这样：没有自动续约的任务、
 * 「到点没来就取消」也是 0）：冷启动路径上不该为一件用户没开的功能去打平台接口。
 *
 * ## [syncNow] 是「发起一次重排」，不是「排完了才返回」
 * 形参只有一个 `Context`、返回 `Unit`（调用方 —— 启动、开机、每次跑完之后 —— 要的就是
 * 「顺手重排一下」这几个字）。真正的活儿在内部 `CoroutineScope(Dispatchers.IO)` 上跑：
 * 它要读偏好、要发一次网络请求、要调 `AlarmManager`，**一样都不该在主线程做**。
 * 也就是说这个函数**返回的时候闹钟很可能还没排完**；需要「排完了再往下走」的调用方
 * 请用 [syncNowAndWait]。
 *
 * ## 精确闹钟
 * API 31+ 起 `setExactAndAllowWhileIdle` 要 `SCHEDULE_EXACT_ALARM`：先问
 * `canScheduleExactAlarms()`，没权限就降级成 `setAndAllowWhileIdle`（可能晚几分钟，但一定响、
 * 一定不崩），问了之后系统仍然拒绝（个别 ROM 会）再兜一层 `SecurityException`。
 * 与 `SeatReminder` 逐字同一个办法，**故意不发明第二种写法**。
 *
 * ## 开馆时段（07:30–22:00）
 * 平台只在开馆时段给约：`_work/lib/API_NOTES.md` 里座位那几张实测表写着
 * `regionList[].openDate` / `closeDate` 是 `07:30` / `22:00`，`getDefaultTime` 回的
 * `startTime` / `endTime` 也是 `07:30` / `22:00`（示例接口见 `seat.10081` 那一带的量）。
 * 所以任务类闹钟**不会排在闭馆时段**：算出来的时刻过一遍 [BookPlan.intoWindow]，
 * 落在窗口外就顺延到窗口内那一刻（23:10 → 次日 07:30）。这一条实现在
 * [BookPlan] 那一侧，这里只是调用它，**不另算一套**。
 *
 * ## 这一层做不到的事（如实写在前面）
 * 闹钟**不跨重启**：手机重启、应用被更新、或者在设置里被「强行停止」之后，系统里的闹钟会没，
 * 靠的是 `GongdaApp.onCreate` 与 `reminder/ReminderBoot` 各重排一次。省电策略（各家 ROM 的
 * 后台限制）也会让闹钟晚响甚至不响；`AlarmManager` 对**已经过去**的时刻会立刻响一次，
 * 但那是在进程还能被拉起来的前提下。这些都由系统说了算，不是这一层能承诺的。
 */
object BookAlarm {

    private const val TAG = "BookAlarm"

    /**
     * 已排闹钟的账本文件。**只放这一个功能的东西**，用户偏好仍归 [Prefs]（与
     * `SeatReminder.PREF` 同一套分工：那边记「平台给我的预约、到点提醒我一声」，
     * 这边记「我让 App 到点去替我干一件事」，两份账不混）。
     */
    const val PREF_FILE = "gongda_book_alarms"

    /** 账上记着的 requestCode，逗号分隔，每一项形如 `t123`（见 [Slot]）。 */
    private const val KEY_PENDING_CODES = "pending_codes"

    /** 账上记着的「任务编号 → 那一格的 requestCode」，一行一条，形如 `T1\t12345`。 */
    private const val KEY_TASK_CODES = "task_codes"

    /** 账上记着的「预约编号 → 续约那一格的 requestCode」，形如 `9063423\t67890`。 */
    private const val KEY_RENEW_CODES = "renew_codes"

    /** 账上记着的「预约编号 → 自动取消那一格的 requestCode」，形如 `9063423\t67891`。 */
    private const val KEY_CANCEL_CODES = "cancel_codes"

    /**
     * 闹钟 Intent 里带的那一项：**这一响是三类里的哪一类**（取值为 [KIND_TASK] /
     * [KIND_RENEW] / [KIND_AUTOCANCEL]）。整条任务 / 整条预约都不进 Intent
     * （除了 [EXTRA_TASK_ID]，它只是一个编号）：内容从账本与平台现读，
     * 免得系统里躺着一份会过期的复印件。
     */
    const val EXTRA_KIND = "com.haut.assistant.extra.BOOK_KIND"

    /**
     * 任务那一类闹钟额外带的**任务编号**（只有 [KIND_TASK] 那一响有这一项）。
     *
     * 为什么非带不可：`requestCode` 是哈希出来的，**回推不出原编号**；不带它的话，
     * 接收器只能靠「下一个动手时刻最早的那条任务」去猜是哪一条 —— 同一个时刻排了两条任务时
     * 猜错就是「替用户约了一个他没打算要的座位」。带上编号之后按编号回账本查，
     * 查得到就用账本里那份（**账本是权威**：闹钟排下去之后用户可能改过时间、时长或开关），
     * 查不到（用户删了）就什么都不做。
     */
    const val EXTRA_TASK_ID = "com.haut.assistant.extra.BOOK_TASK_ID"

    /** 到点跑某条自动预约任务（[BookRunner.runTask]） */
    const val KIND_TASK = "task"

    /** 快到期去续约（[BookRunner.renew]） */
    const val KIND_RENEW = "renew"

    /** 到点没来就取消（[BookRunner.autoCancel]） */
    const val KIND_AUTOCANCEL = "autocancel"

    /**
     * [Slot] 的类别字母，与上面三个 [EXTRA_KIND] 取值一一对应，另外多一个内部用的
     * [SLOT_TASK]（任务按编号分格，写账本时要能看出这一格是任务；广播的 extra 仍然用
     * [KIND_TASK]，两者**故意分开**：extra 是对外承诺，账本字母是内部记账格式）。
     */
    private const val SLOT_TASK = 't'
    private const val SLOT_RENEW = 'r'
    private const val SLOT_CANCEL = 'c'

    /**
     * requestCode 的域前缀。三类闹钟各自加一段前缀再喂 FNV-1a，
     * 这样「任务 T1」「预约 123」这种不同东西算出来的号不会互相顶掉。
     * **改一个字母，系统里已经排好的那一类闹钟就再也撤不掉了**（与
     * `SeatReminder.END_PREFIX` 同一个道理），所以这三个串写死不许改。
     */
    private const val DOMAIN_TASK = "book-task:"
    private const val DOMAIN_RENEW = "book-renew:"
    private const val DOMAIN_CANCEL = "book-cancel:"

    /**
     * 一条闹钟的默认提前量（分钟）：续约在结束前这么多分钟动手。
     *
     * 取 [BookPlan.DEFAULT_LEAD_MINUTES]，**不另立一个数** —— 续约这件事的「提前多久」
     * 在 [BookPlan.renewPlan] 那边已经定过一份默认值了。
     */
    private const val RENEW_LEAD_MINUTES = BookPlan.DEFAULT_LEAD_MINUTES

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * **发起**一次重排：先全撤、再按偏好重排三类闹钟。返回时活儿多半还没干完（见类头说明）。
     *
     * 谁调它：`GongdaApp.onCreate`（每次启动）、`reminder/ReminderBoot`（开机 / 覆盖安装）、
     * 以及 [BookAlarmReceiver] 干完一件活之后（不重排的话每一类都只响一次）。
     */
    fun syncNow(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            try {
                syncNowAndWait(app)
            } catch (t: Throwable) {
                // 广播 / 启动路径上一律不许把异常抛出去（会变成用户看不懂的崩溃框）。
                Log.w(TAG, "重排自动预约闹钟失败：${t.message}", t)
            }
        }
    }

    /**
     * 挂起版：**排完了才返回**，可以 `await` 它（开机重排要 `goAsync().finish()` 时就得用这个）。
     *
     * 顺序是「先全撤，再按偏好重排」：撤旧闹钟不依赖任何网络，所以放在最前面 ——
     * 万一后面读平台数据时抛了，系统里也不会留着上一批过期的闹钟。
     */
    suspend fun syncNowAndWait(ctx: Context) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        cancelAll(app)
        val now = System.currentTimeMillis()
        var taskCount = 0
        var renewCount = 0
        var cancelCount = 0
        val slots = ArrayList<Slot>()
        val taskCodes = HashMap<String, Int>()
        val renewCodes = HashMap<String, Int>()
        val cancelSlotCodes = HashMap<String, Int>()

        val tasks = BookPlan.parse(Prefs.bookTasks(app))

        // ---- 第一类：自动预约任务。只排开着的，只排还没到点的。
        for (task in tasks) {
            if (!task.enabled) continue
            val id = task.id.trim()
            if (id.isEmpty()) continue
            // 开馆时段闸门（**只有这一条**，别的逻辑一个字没动）：任务类闹钟的触发时刻算出来
            // 之后，若落在 [07:30, 22:00) 之外就顺延到窗口内的那一刻。平台只在开馆时段给约
            // （`_work/lib/API_NOTES.md` 里 seat.10081 那一行附近的实测：`getDefaultTime` 回的
            // `startTime` / `endTime` 就是 07:30 / 22:00，闭馆时段提交会被拒），白排一次闹钟
            // 只会多一条失败通知。算法**不在这里另算一套** —— 用的是 BookPlan.intoWindow，
            // 与 BookPlan.nextTriggerAt 是同一份实现。
            val at = BookPlan.intoWindow(BookPlan.nextTriggerAt(task, now))
            if (at <= 0L) continue
            if (at <= now) continue
            val code = requestCode(DOMAIN_TASK, id)
            if (slotTaken(slots, code)) {
                Log.w(TAG, "任务 $id 的闹钟编号（$code）跟前面那一条撞了，只排先到的那一条")
                continue
            }
            val armed = arm(app, at, code, KIND_TASK, id)
            if (!armed.armed) {
                Log.w(TAG, "任务 $id 的闹钟没能排上（系统拒绝了）")
                continue
            }
            slots.add(Slot(SLOT_TASK, code))
            taskCodes[id] = code
            taskCount += 1
        }

        // ---- 第二、三类要知道当前有哪些预约：拉一次。拉不到就只排任务那一类。
        //
        // 但在那之前先看一眼**这两类到底有没有可能需要**：一条开着的任务都没有、
        // 「到点没来就取消」也关着（出厂状态就是这样）时，**一次网都不出** ——
        // 每次冷启动都为一件用户根本没开的功能打一次平台接口，是白耗流量、也白等首屏。
        val minutes = Prefs.autoCancelMinutes(app)
        val anyRenew = tasks.any { it.autoRenew && it.enabled }
        val needBookings = anyRenew || BookWatch.wanted(minutes) > 0
        if (!needBookings) {
            saveSlots(app, slots)
            saveTaskCodes(app, taskCodes)
            saveBookingCodes(app, KEY_RENEW_CODES, renewCodes)
            saveBookingCodes(app, KEY_CANCEL_CODES, cancelSlotCodes)
            Log.i(TAG, "自动预约闹钟重排完成：任务 $taskCount 条、续约 0 条、自动取消 0 条（后两类都没开，不必问平台）")
            return@withContext
        }

        val live = liveBookings(app)
        if (live == null) {
            Log.w(TAG, "这一轮没读到进行中的预约，续约与自动取消都不排（任务那 $taskCount 条照排）")
        } else {
            val renewWanted = tasks.filter { it.autoRenew && it.enabled }
            for (booking in live) {
                val id = booking.id.trim()
                if (id.isEmpty()) continue

                // 续约：任务的开关说了算；关着自动续约时这一条不排。
                if (renewWanted.isNotEmpty()) {
                    val end = SeatReminder.startAtOf(booking.end)
                    val at = BookPlan.renewPlan(end, now, RENEW_LEAD_MINUTES)
                    if (at != null) {
                        val code = requestCode(DOMAIN_RENEW, id)
                        if (slotTaken(slots, code)) {
                            Log.w(TAG, "预约 $id 的续约闹钟编号（$code）跟前面那一条撞了，只排先到的那一条")
                        } else if (arm(app, at, code, KIND_RENEW).armed) {
                            slots.add(Slot(SLOT_RENEW, code))
                            renewCodes[id] = code
                            renewCount += 1
                        } else {
                            Log.w(TAG, "预约 $id 的续约闹钟没能排上（系统拒绝了）")
                        }
                    }
                }

                // 自动取消：判据全在 BookWatch 里，这里只负责「该排就排」。
                val want = BookWatch.wanted(minutes)
                if (want <= 0) continue
                val startAt = SeatReminder.startAtOf(booking.start)
                if (BookWatch.decide(booking.status, startAt, now, want) != BookWatch.Decision.WAIT) {
                    // CANCEL 是「已经过了动手时刻」（那一响该由用户刚打开 App 时的那次对账处理，
                    // 见 BookRunner.autoCancel；这里排一个过去的时刻只会立刻响一条谁也说不清的取消），
                    // SKIP 是「状态不该动它」。两者都不排。
                    continue
                }
                val at = BookWatch.cancelAt(startAt, want)
                val code = requestCode(DOMAIN_CANCEL, id)
                if (slotTaken(slots, code)) {
                    Log.w(TAG, "预约 $id 的自动取消闹钟编号（$code）跟前面那一条撞了，只排先到的那一条")
                } else if (arm(app, at, code, KIND_AUTOCANCEL).armed) {
                    slots.add(Slot(SLOT_CANCEL, code))
                    cancelSlotCodes[id] = code
                    cancelCount += 1
                } else {
                    Log.w(TAG, "预约 $id 的自动取消闹钟没能排上（系统拒绝了）")
                }
            }
        }

        saveSlots(app, slots)
        saveTaskCodes(app, taskCodes)
        saveBookingCodes(app, KEY_RENEW_CODES, renewCodes)
        saveBookingCodes(app, KEY_CANCEL_CODES, cancelSlotCodes)
        Log.i(
            TAG,
            "自动预约闹钟重排完成：任务 $taskCount 条、续约 $renewCount 条、自动取消 $cancelCount 条" +
                "（自动取消这一档现在是 $minutes 分钟）"
        )
    }

    /**
     * 撤掉**这个功能排的全部闹钟**，并清空账。返回真正撤掉的条数。
     *
     * 「全撤」是按 [KEY_PENDING_CODES] 里记着的编号逐个 `cancel`（没有 `cancelAll` 这种 API）。
     * 三个阶段各自的键、以及「任务编号 / 预约编号 → 编号」那两张映射表一起清掉：
     * 留着它们只会让下一次重排读到一堆已经不在系统里的号。
     */
    fun cancelAll(ctx: Context): Int {
        val app = ctx.applicationContext
        val slots = readSlots(app)
        val n = cancelCodes(app, slots)
        saveSlots(app, emptyList())
        saveTaskCodes(app, emptyMap())
        saveBookingCodes(app, KEY_RENEW_CODES, emptyMap())
        saveBookingCodes(app, KEY_CANCEL_CODES, emptyMap())
        if (n > 0) Log.i(TAG, "已撤掉 $n 条自动预约闹钟")
        return n
    }

    /**
     * 某个任务这一格的 requestCode。**同一个任务编号每次必须同一个号** ——
     * 撤销时靠它去找那个 `PendingIntent`，换算法就等于把已经排进系统里的闹钟永远留在那儿。
     *
     * 算法是 FNV-1a 32 位（喂进去的字节依次是域名前缀与编号本身），最后 `and 0x7FFFFFFF`
     * 保证非负（负数 requestCode 在部分厂商 ROM 上行为不一致）。与
     * `SeatReminder.requestCodeOf` 是同一套哈希，只是喂的字节不同。
     */
    fun taskRequestCode(taskId: String): Int = requestCode(DOMAIN_TASK, taskId)

    /** 某条预约的续约闹钟 requestCode（同 [taskRequestCode] 的算法，换一段域前缀）。 */
    fun renewRequestCode(bookingId: String): Int = requestCode(DOMAIN_RENEW, bookingId)

    /** 某条预约的自动取消闹钟 requestCode（同 [taskRequestCode] 的算法，换一段域前缀）。 */
    fun autoCancelRequestCode(bookingId: String): Int = requestCode(DOMAIN_CANCEL, bookingId)

    // ---------------------------------------------------------------- 内部：排与撤

    private data class Arming(val armed: Boolean)

    /**
     * 账上记着的一条闹钟：类别字母 + 编号。
     *
     * 为什么要类别：三类闹钟的域前缀本来就不同、号也几乎不会撞，但撤的时候
     * 只需要「组件 + 编号」，类别只是为了让日志与排查说得清「撤掉的是哪一类」。
     */
    private data class Slot(val kind: Char, val code: Int)

    private fun slotTaken(slots: List<Slot>, code: Int): Boolean = slots.any { it.code == code }

    /**
     * 一条闹钟的落点。extras 里只有**类别**（任务那一类再加上任务编号，见 [EXTRA_TASK_ID]）：
     * 整条任务与整条预约的去处是账本与平台，不是 Intent（Intent 里放的东西会跟着系统躺很久，
     * 改一次格式就得兼容两代）。
     */
    private fun pendingIntent(ctx: Context, code: Int, kind: String, taskId: String = ""): PendingIntent {
        val intent = Intent(ctx, BookAlarmReceiver::class.java).apply {
            putExtra(EXTRA_KIND, kind)
            if (taskId.isNotEmpty()) putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 排一条闹钟。API 31+ 没给精确闹钟权限时降级，**任何情况都不抛给调用方**。 */
    private fun arm(ctx: Context, at: Long, code: Int, kind: String, taskId: String = ""): Arming {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am == null) {
            Log.w(TAG, "拿不到 AlarmManager，这一条（$kind / $code）排不上")
            return Arming(false)
        }
        val pi = pendingIntent(ctx, code, kind, taskId)
        if (canScheduleExact(am)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return Arming(true)
            } catch (e: SecurityException) {
                Log.w(TAG, "系统拒绝了精确闹钟（多半是没给 SCHEDULE_EXACT_ALARM 权限），降级成不精确闹钟：$kind / $code", e)
            } catch (e: Exception) {
                Log.w(TAG, "setExactAndAllowWhileIdle 失败，改试不精确闹钟：$kind / $code", e)
            }
        }
        return try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            Arming(true)
        } catch (e: Exception) {
            Log.w(TAG, "闹钟排不上：$kind / $code（${e.message}）", e)
            Arming(false)
        }
    }

    private fun canScheduleExact(am: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    /** 按账上记着的编号逐个撤，返回真正撤掉的条数。 */
    private fun cancelCodes(ctx: Context, slots: List<Slot>): Int {
        if (slots.isEmpty()) return 0
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return 0
        var n = 0
        for (slot in slots) {
            // FLAG_NO_CREATE：系统里没有这一条就回 null，不会顺手新建一个空闹钟。
            // 比对的只是组件与 action/filterEquals，extras 不参与，所以这里不必重放 extras。
            val pi = PendingIntent.getBroadcast(
                ctx,
                slot.code,
                Intent(ctx, BookAlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi == null) continue
            try {
                am.cancel(pi)
                pi.cancel()
                n += 1
            } catch (e: Exception) {
                Log.w(TAG, "撤不掉编号 ${slot.code} 的闹钟（${e.message}）", e)
            }
        }
        return n
    }

    /**
     * 读一次「进行中的预约」。**回 `null` 就是「这一轮真没读到」**（需要登录 / 对面拒绝 /
     * 连不上），调用方据此只排任务那一类；回空列表才是「真的一条都没有」。
     *
     * 只挑座位（[SeatJson.Booking.isRoom] 为假）：续约与「到点没来就取消」都只对座位有意义，
     * 研讨间是另一套接口、另一套规矩。
     */
    private suspend fun liveBookings(ctx: Context): List<SeatJson.Booking>? {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0L) {
            Log.i(TAG, "还没有登录的账号（curAccountId = $id），这一轮读不到进行中的预约")
            return null
        }
        val lib = LibClients(ctx)
        return try {
            lib.restore(id)
            if (!lib.wslib.isLoggedIn()) {
                Log.w(TAG, "智慧空间没登录（账号 $id），这一轮读不到进行中的预约")
                null
            } else {
                when (val r = lib.wslib.mySeatBookingsInProgress()) {
                    is NetResult.Ok -> r.data.filter { !it.isRoom }
                    is NetResult.NeedLogin -> {
                        Log.w(TAG, "读进行中的预约时平台说登录态没了（${r.hint}）")
                        null
                    }
                    is NetResult.Rejected -> {
                        Log.w(TAG, "读进行中的预约被拒绝（${r.code} / ${r.message}）")
                        null
                    }
                    is NetResult.Failed -> {
                        Log.w(TAG, "读进行中的预约失败（${r.message}）")
                        null
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "读进行中的预约时抛了异常，这一轮跳过续约与自动取消：${t.message}", t)
            null
        }
    }

    // ---------------------------------------------------------------- 内部：账本与哈希
    //
    // 账本分三份记（各是一个字符串键，见类头「先全撤再全排」）：
    //   · KEY_PENDING_CODES 是**唯一权威** —— 撤闹钟只按它。格式 `t123,c456,r789`。
    //   · 另外两份是「编号 → 编号」的映射，给排查与以后想「只撤一条」时用；
    //     认不出的行一律丢掉（宁可撤不掉一条，也不要用一个错的号去撤别人的闹钟）。
    // 三份都写在这里，是因为它们一起写、一起清，分散到两处迟早有一处忘了清。

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    /**
     * 读账上的编号清单。**认不出的项一律丢掉**（与 `SeatReminder.readPendingCodes` 一个口径）：
     * 写坏一项不该把其余几条闹钟也连带撤不掉。
     */
    private fun readSlots(ctx: Context): List<Slot> {
        val raw = prefs(ctx).getString(KEY_PENDING_CODES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Slot>()
        for (piece in raw.split(',')) {
            val text = piece.trim()
            if (text.length < 2) continue
            val code = text.substring(1).toIntOrNull() ?: continue
            out.add(Slot(text[0], code))
        }
        return out
    }

    private fun saveSlots(ctx: Context, slots: List<Slot>) {
        prefs(ctx).edit()
            .putString(KEY_PENDING_CODES, slots.joinToString(",") { "${it.kind}${it.code}" })
            .apply()
    }

    private fun saveTaskCodes(ctx: Context, map: Map<String, Int>) {
        prefs(ctx).edit().putString(KEY_TASK_CODES, encodeMap(map)).apply()
    }

    private fun saveBookingCodes(ctx: Context, key: String, map: Map<String, Int>) {
        prefs(ctx).edit().putString(key, encodeMap(map)).apply()
    }

    private fun encodeMap(map: Map<String, Int>): String =
        map.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    /**
     * 域名 + 编号 → 稳定非负的 requestCode（FNV-1a 32 位，见 [taskRequestCode]）。
     *
     * **不许改用 `String.hashCode()`** —— 它没有跨版本承诺，而这条算法的全部价值就是
     * 「换个版本、换台手机，同一个编号算出来还是同一个号」，撤闹钟时才找得回那个
     * `PendingIntent`。
     */
    private fun requestCode(domain: String, key: String): Int {
        var hash = 0x811C9DC5.toInt()
        val bytes = domain.toByteArray(Charsets.UTF_8) + key.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }
}
