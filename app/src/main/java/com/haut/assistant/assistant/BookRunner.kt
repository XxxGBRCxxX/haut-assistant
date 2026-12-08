package com.haut.assistant.assistant

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.lib.BookingKind
import com.haut.assistant.lib.LibClients
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.SeatJson
import com.haut.assistant.lib.SeatWindow
import com.haut.assistant.lib.WslibApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.seat.SeatReminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「到点自动执行」那一层里**真去干活**的那一环：预约 / 续约 / 到点没来就取消。
 *
 * ## 三件事，各自的入口
 *   · [runTask] —— 到点跑某一条自动预约任务（[BookAlarm] 排的 [BookAlarm.KIND_TASK] 响时调）。
 *   · [renew] —— 把当前进行中的预约往后续（[BookAlarm.KIND_RENEW]）。
 *   · [autoCancel] —— 到点没来就取消（[BookAlarm.KIND_AUTOCANCEL]）。
 *
 * 三个都是 `suspend`，**所有网络调用都在 [Dispatchers.IO] 上**（`withContext` 包住了整段），
 * 调用方（[BookAlarmReceiver]）负责挑一个能等的地方调它们。
 *
 * ## 约哪个馆区由任务自己说了算（[BookPlan.Task.campus]）
 * 平台里没有「校区」字段（实测见 [BookPlan.Campus] 的 KDoc），只有「馆舍 → 层 → 区域」三级，
 * 所以「只用这个馆区里能约的区域」这件事是 [planRegions] 干出来的：按实测的 buildingId 对应表
 * 取那一栋的层，**再拿层名把馆区认一遍**（[BookPlan.campusMatchesLayers]），认不出就
 * **一个座位都不约**并如实说「认不出这个馆区」。区域级的闸门一条都不能省：区域自己 `can` 为真、
 * 它挂的那一层 `isOpen` 不为 0、而且它在任务要的那个馆区里。
 * **这条路上一次 `randomSeat`（平台那个随机选座接口）都不用**：挑座位走的是
 * 「问座位图 + `addbooking`」，与「预约」那一页是同一条路，随机只体现在挑哪一颗座位上。
 *
 * ## 绝不许拿请求里的东西冒充结果
 * 这是全工程的一条硬约定，在这一层尤其要紧：`addbooking` 的回包里给不给预约编号、
 * 给不给座位名**没有实证**（见 `WslibApi.bookSeat` 的 KDoc）。所以每一次预约成功之后
 * **必须再读一次「我的预约」**，把真的 `bookingid` 与座位名读回来；读不回来就在通知正文里
 * 照实说「约上了，但预约编号还没读到」，**绝不拿请求里的座位号冒充预约编号**。
 *
 * ## 失败一律说话，而且说的就是服务器那句话
 * `NetResult` 四个分支一个都不放过：[NetResult.Ok] 走成功那条路；[NetResult.Rejected] 的正文
 * 用 `LibText.serverSaid` 把服务器原话（i18n 兜底串会被转成「它只给了错误码 …」）放进去；
 * [NetResult.NeedLogin] 明说要去 App 里重新登录智慧空间；[NetResult.Failed] 明说是没连上。
 * **一个字的失败都不许静默** —— 用户开的是「自动预约」，跑没跑、成没成必须能看见。
 *
 * ## 通知渠道
 * 一律走 [Notifications.CHANNEL_BOOK]（「自动预约」），由 [Notifications.ensureChannels]
 * 保证它存在；**不在这里新建渠道**（渠道 id 一变，用户已经调过的偏好就全没了）。
 */
object BookRunner {

    private const val TAG = "BookRunner"

    /** 默认约多久（分钟）：任务的 [BookPlan.Task.durationMinutes] 不合法时兜底用。 */
    private val FALLBACK_DURATION = BookPlan.DEFAULT_DURATION_MINUTES

    /** 一分钟的毫秒数（续约算新结束时刻时用）。 */
    private const val MILLIS_PER_MINUTE = 60_000L

    /**
     * 取候选座位时固定传 `true`（只看能约的）。
     *
     * 写成常量而不是「让它当默认参数」：这个值决定了我们**会不会把不可约的座位送上去撞一次墙**，
     * 是这一层的一个判断，不该藏在默认参数里。
     */
    private const val ONLY_BOOKABLE = true

    // ------------------------------------------------------------------ 一、到点跑任务

    /**
     * 跑一条自动预约任务。
     *
     * ## 顺序（每一步都可能是「今天就到这儿」）
     * ① 登录态 —— 没登录就发一条说清的通知，结束；
     * ② 先把任务的开关再核对一遍（[BookPlan.Task.enabled]）—— 闹钟排下去之后用户可能已经把它关了；
     * ③ **按任务选的馆区算出这一轮能约的区域**（[planRegions]）—— 认不出馆区、或者这个馆区
     *    一个能约的区域都没有时，**一个座位都不提交**并如实说一句；
     * ④ 问平台的默认时段（[WslibApi.defaultTime]，问的是第 ③ 步要**先试的那个区域**），算出 `start` 与 `end`；
     * ⑤ 按 [BookPlan.Mode] 在第 ③ 步那串区域里挑座位（下单那一层**不再二次过滤**，见 [submit]）；
     * ⑥ 提交；
     * ⑦ 成功之后**再读一次「我的预约」**把真编号与座位名读回来，并写回账本；
     * ⑧ 按需续约（排一条续约闹钟）与签到（只试一次，服务器怎么说就怎么说）。
     *
     * @param task 要跑的那一条。**只在账本里找不到同编号的那一条时才用传入的这份**
     *   （账本是权威：闹钟排下去之后用户可能改过它的时间、时长或开关）。
     */
    suspend fun runTask(ctx: Context, task: BookPlan.Task) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val latest = BookPlan.parse(Prefs.bookTasks(app)).firstOrNull { it.id == task.id } ?: task
        if (!latest.enabled) {
            Log.i(TAG, "任务 ${latest.id} 到点时已经是关着的，这一轮不跑")
            return@withContext
        }

        val lib = login(app) ?: return@withContext
        val wslib = lib.wslib

        // ---- 先定「这一轮能在哪些区域里找座位」：按任务选的那个馆区筛一遍（见 planRegions）。
        // 认不出馆区、或者这个馆区一个能约的区域都没有时**什么都不提交**，如实说一句 ——
        // 这是「不许瞎约」那一条的落点：宁可不约，也不要把人送到另一个校区去。
        val regions = when (val plan = planRegions(wslib, latest)) {
            is RegionPlan.Ready -> plan.regions
            is RegionPlan.Stop -> {
                notifyNow(app, idOf("region", latest.id), "预约助手今天没能预约", plan.reason)
                return@withContext
            }
        }

        // ---- 平台的默认时段：开始时间与结束时间都以它为准，绝不自己拼整点。
        // 问的是**这一轮要先试的那个区域**：实测 `regionid=0` 回 `code 500`（见 WslibApi.defaultTime），
        // 拿 0 去问等于白跑一趟。
        val window = windowFor(wslib, latest, regions.first().id)
        if (window == null) {
            notifyNow(app, idOf("win", latest.id), "预约助手今天没能预约", WINDOW_FAILED_BODY)
            return@withContext
        }

        // ---- 挑座位
        val pick = chooseSeat(wslib, latest, regions, window)
        if (pick is PickResult.Failed) {
            notifyNow(app, idOf("seat", latest.id), "预约助手今天没能预约", pick.reason)
            return@withContext
        }
        val seat = pick as PickResult.Found

        // ---- 提交
        val outcome = submit(wslib, seat.seatId, window)
        if (!outcome.isDone()) {
            notifyNow(app, idOf("fail", latest.id), "预约助手没约上", outcome.text())
            return@withContext
        }

        // ---- 再读一次「我的预约」：真编号与座位名只能从这里来。
        val confirmed = confirmBooking(wslib, seat.seatId)
        val seatName = confirmed?.booking?.what?.trim().orEmpty().ifBlank { seat.seatName }
        val display = seatName.ifBlank { "座位 ${seat.seatId}" }
        val updated = if (confirmed?.booking != null) {
            latest.copy(
                lastSeatId = if (confirmed.booking.seatId > 0) confirmed.booking.seatId else seat.seatId,
                lastSeatName = seatName,
                lastRegionId = if (confirmed.booking.regionId > 0) confirmed.booking.regionId else seat.regionId
            )
        } else {
            latest.copy(lastSeatId = seat.seatId, lastSeatName = seatName, lastRegionId = seat.regionId)
        }
        writeBack(app, updated)

        // 「仅 xxxx 那天约一次」的任务约成之后就撤掉自己：留着重排等于明天还去约。
        // **顺序必须在 [writeBack] 之后** —— 它整份写回账本，先删后写会把刚删掉的那条又添回去；
        // 删完还要 `syncNow` 重排（系统里那条一次性闹钟还在）。
        // 这一步失败不许带崩这次预约：服务器那边已经约上了，通知照发。
        runCatching {
            val next = BookPlan.afterSuccess(
                BookPlan.parse(Prefs.bookTasks(app)),
                latest.id,
                System.currentTimeMillis()
            )
            Prefs.setBookTasks(app, BookPlan.encode(next))
            BookAlarm.syncNow(app)
        }.onFailure { Log.w(TAG, "一次性任务的收尾没跑成：" + (it.message ?: it.javaClass.simpleName)) }

        val bookingId = confirmed?.booking?.id?.trim().orEmpty()
        val span = spanText(window.start, window.end)
        val said = outcome.said()
        Log.i(TAG, "预约 $display 提交成功，服务器说「$said」；时段 $span，预约编号「$bookingId」")
        val remind = if (bookingId.isEmpty()) {
            "再读「我的预约」时没能读出这条预约的编号，所以自动续约与自动签到这一步都没做" +
                "（到「预约 · 我的」里能看到它）"
        } else {
            "这条预约的编号是 $bookingId"
        }
        notifyNow(app, idOf("ok", latest.id), "预约助手替你约上了 $display", "$span $remind。")

        // ---- 签到：只试一次，服务器怎么说就怎么说（这个能力还没在开馆时段验证过）。
        if (latest.autoSignIn) {
            notifyNow(
                app,
                idOf("sign", latest.id),
                "自动签到试了一次",
                // 自动跑的时候**没法弹那个「允许打开蓝牙」的框**（用户可能在别的页面、屏幕黑着），
                // 所以这里如实报蓝牙当时的状态（见 BluetoothGate.autoText），不假装替用户开过了。
                trySignIn(wslib, bookingId) + "  " + BluetoothGate.autoText(app)
            )
        }

        // ---- 续约：约上之后按结束时刻排一条闹钟（真正动手在 [renew] 里）。
        if (latest.autoRenew) {
            val plan = BookPlan.renewPlan(SeatReminder.startAtOf(window.end), System.currentTimeMillis())
            val body = if (plan == null) {
                "这一次的结束时刻已经不适合再排续约了（太近或者算不出来），所以没排"
            } else {
                "按结束时刻排在 ${stampText(plan)} 去续一次，到那一步会照实告诉你结果"
            }
            notifyNow(app, idOf("renew", latest.id), "自动续约已经排上", body)
        }
    }

    // ------------------------------------------------------------------ 二、续约

    /**
     * 把当前进行中的座位预约往后续一次。
     *
     * 判据：**预约还活着**（[BookingKind] 给的是「已预约 / 已签到 / 临时离开 / 已返回」，
     * 也就是人还在用这个座位），并且 [BookPlan.renewPlan] 说现在正是动手的时候
     * （结束前 [BookPlan.DEFAULT_LEAD_MINUTES] 分钟以内）。到点前就响了的那些一并办掉 ——
     * 早一点续上比因为闹钟晚响几分钟而没续上要好。
     *
     * **新的结束时刻取不到就不发请求**（平台默认时段问不到、或者那条预约的结束时刻读不出来）：
     * 续约请求里那个 `endtime` 是必须的，编一个出来等于把用户的座位改成一个谁也说不准的时间。
     */
    suspend fun renew(ctx: Context) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val lib = login(app) ?: return@withContext
        val wslib = lib.wslib
        val now = System.currentTimeMillis()

        val live = loadLiveBookings(app) ?: return@withContext
        if (live.isEmpty()) {
            Log.i(TAG, "现在没有进行中的座位预约，续约这一步没什么可做的")
            return@withContext
        }

        val tasks = BookPlan.parse(Prefs.bookTasks(app))
        for (booking in live) {
            val id = booking.id.trim()
            if (id.isEmpty()) continue
            val kind = BookingKind.kindOf(booking.status)
            if (!ALIVE_KINDS.contains(kind)) {
                Log.i(TAG, "预约 $id 的状态是「${BookingKind.label(kind)}」，不是进行中的，跳过续约")
                continue
            }
            val end = SeatReminder.startAtOf(booking.end)
            if (BookPlan.renewPlan(end, now) == null) continue

            val task = tasks.firstOrNull { it.autoRenew && it.enabled }
                ?: BookPlan.Task(durationMinutes = FALLBACK_DURATION)
            val nextEnd = nextEndOf(wslib, task, end)
            if (nextEnd.isEmpty()) {
                notifyNow(app, idOf("renewfail", id), "这次续约没做成", RENEW_NO_WINDOW_BODY)
                continue
            }
            val seat = booking.what.trim().ifBlank { "座位 ${booking.seatId}" }
            when (val r = wslib.keepOn(id, nextEnd)) {
                is NetResult.Ok -> notifyNow(
                    app,
                    idOf("renewok", id),
                    "续约成功了 $seat",
                    "${LibText.serverSaid(r.data)}，新的结束时刻是 $nextEnd。"
                )
                is NetResult.Rejected -> notifyNow(
                    app,
                    idOf("renewfail", id),
                    "这次续约没做成 $seat",
                    "服务器说 ${LibText.serverSaid(r.message)}"
                )
                is NetResult.NeedLogin -> notifyNow(app, idOf("needlogin", id), LOGIN_TITLE, loginBody(r.hint))
                is NetResult.Failed -> notifyNow(
                    app,
                    idOf("renewfail", id),
                    "这次续约没做成 $seat",
                    "连不上服务器（${r.message}），这一条过一会儿再试"
                )
            }
        }
    }

    // ------------------------------------------------------------------ 三、到点没来就取消

    /**
     * 到点没来就取消：对每一条进行中的座位预约走一遍 [BookWatch.decide]。
     *
     *   · [BookWatch.Decision.CANCEL] —— 真发一次 `cancel`，然后发通知（文案全在 [BookWatch] 里）；
     *   · [BookWatch.Decision.WAIT] —— 还没到动手时刻，什么都不做（闹钟由这一轮跑完之后的
     *     [BookAlarm.syncNow] 统一重排一遍，见 [BookAlarmReceiver]）；
     *   · [BookWatch.Decision.SKIP] —— 什么都不做（功能关着、人已经到了、或者这一条已经收场）。
     *
     * **一条都不许「猜着取消」**：只有状态明确是「已预约」的才会走到 `cancel` 那一步，
     * 判据在 [BookWatch.decide] 里（它复用 [BookingKind.kindOf]，不另抄一张状态码表）。
     */
    suspend fun autoCancel(ctx: Context) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val minutes = Prefs.autoCancelMinutes(app)
        if (minutes <= 0) {
            Log.i(TAG, "「到点没来就取消」现在是关着的，这一轮不做事")
            return@withContext
        }
        val lib = login(app) ?: return@withContext
        val wslib = lib.wslib
        val now = System.currentTimeMillis()

        val live = loadLiveBookings(app) ?: return@withContext
        if (live.isEmpty()) {
            Log.i(TAG, "现在没有进行中的座位预约，「到点没来就取消」没什么可做的")
            return@withContext
        }

        for (booking in live) {
            val id = booking.id.trim()
            if (id.isEmpty()) continue
            val start = SeatReminder.startAtOf(booking.start)
            val seat = booking.what.trim()
            when (BookWatch.decide(booking.status, start, now, minutes)) {
                BookWatch.Decision.CANCEL -> {
                    val fail = cancelAndReport(wslib, app, id, seat, minutes)
                    if (fail.isNotBlank()) Log.w(TAG, "预约 $id 的自动取消没做成（$fail）")
                }
                BookWatch.Decision.WAIT -> {
                    // 还没到动手时刻：这一条的闹钟要么还在系统里、要么被上一轮重排撤掉了，
                    // 整批重排会把三样都摆平。单条重排没有意义（重排本来就是全撤再全排）。
                    Log.i(TAG, "预约 $id 还没到动手时刻，闹钟等这一批重排再排一次")
                }
                BookWatch.Decision.SKIP -> Log.i(
                    TAG,
                    "预约 $id 跳过自动取消（${BookWatch.skipReason(booking.status, minutes)}）"
                )
            }
        }
    }

    /**
     * 发一次取消请求并如实报告。回空串表示**取消成功了**（通知已经发出去）；
     * 回一句非空的表示没做成，那句话同时也是发给用户看的（调用方只拿来写日志也行）。
     */
    private fun cancelAndReport(
        wslib: WslibApi,
        app: Context,
        bookingId: String,
        seat: String,
        minutes: Int
    ): String = when (val r = wslib.cancelSeat(bookingId)) {
        is NetResult.Ok -> {
            notifyNow(
                app,
                idOf("cancelok", bookingId),
                BookWatch.cancelNotice(seat, minutes),
                BookWatch.cancelBody(seat)
            )
            ""
        }
        is NetResult.Rejected -> {
            val said = "服务器说 ${LibText.serverSaid(r.message)}"
            notifyNow(app, idOf("cancelfail", bookingId), "这次自动取消没做成", said)
            said
        }
        is NetResult.NeedLogin -> {
            notifyNow(app, idOf("needlogin", bookingId), LOGIN_TITLE, loginBody(r.hint))
            LOGIN_TITLE
        }
        is NetResult.Failed -> {
            val said = "连不上服务器（${r.message}），这一条过一会儿再试"
            notifyNow(app, idOf("cancelfail", bookingId), "这次自动取消没做成", said)
            said
        }
    }

    // ------------------------------------------------------------------ 挑座位与提交

    /**
     * 挑座位的两种结果。
     *
     * 为什么不是「回一个座位号、失败回 0」：`0` 可能是一个真的座位号，
     * 而且失败**必须带一句能对用户说清的话**（是座位被占了、还是根本没空位、还是接口没问通）。
     */
    private sealed interface PickResult {
        /** 挑到了。[regionId] 为 0 表示座位图里没读到区域号（那就按这一轮问的那个区域走）。 */
        data class Found(val seatId: Int, val seatName: String, val regionId: Int) : PickResult

        /** 没挑到。[reason] 是给用户看的一句话（**已经是完整的一句话**，不含冒号）。 */
        data class Failed(val reason: String) : PickResult
    }

    /**
     * 「这一轮能在哪些区域里找座位」的两种结果（**按任务选的馆区筛过**）。
     *
     * [Stop] 是「一个座位都不许约」那一支：认不出馆区、这个馆区没有能约的区域、
     * 或者问区域表的时候就没问通。三种都要如实说，见 [planRegions]。
     */
    private sealed interface RegionPlan {
        /** 能约的区域，已经按「先试哪个」排好序（见 [BookPlan.regionOrder]）。至少一个。 */
        data class Ready(val regions: List<SeatJson.Region>) : RegionPlan

        /** 这一轮不能约。[reason] 是给用户看的一句话（**已经是完整的一句话**，不含冒号）。 */
        data class Stop(val reason: String) : RegionPlan
    }

    /**
     * 一次座位图查询的结果（**区域级**，不是整轮）：要么这个区域的可约座位，要么问不通的原因。
     *
     * 为什么带原因而不是回空表：一个区域问不通（对面拒绝 / 连不上）与「这个区域一个空位都没有」
     * 是两件事，前者要照实把服务器的话说出来，后者才是「现在没有空位」。
     */
    private sealed interface SeatQuery {
        data class Ok(val available: List<SeatJson.Seat>) : SeatQuery
        data class Failed(val reason: String) : SeatQuery
    }

    /**
     * 按任务选的馆区，算出这一轮**能约的区域**。
     *
     * ## 顺序（每一步都可能是「这一轮到此为止」）
     * ① 问全部区域（`layout/region`，一次拿回来，在本地按层筛）；
     * ② 定要哪几栋馆舍的层 —— 指定馆区就那一栋（[BookPlan.campusBuildingIds]，实测表），
     *    [BookPlan.Campus.ANY] 就按服务器给的馆舍列表全要（「哪个有座约哪个」）；
     * ③ 逐栋问层（`layout/layer?buildingid=`）；
     * ④ **认馆区**：指定馆区时层名里得出现这个馆区的字（[BookPlan.campusMatchesLayers]），
     *    对不上就回 [RegionPlan.Stop] —— 平台的馆舍编号换了、或者这批层其实是别的馆的，
     *    凭那张表硬约就是把用户送到另一个校区去；
     * ⑤ 从区域里挑出**能约的**（[BookPlan.bookableRegions]：区域自己 `can` 为真、
     *    而且它挂的那一层 `isOpen` 不为 0），一个都没有就回 [RegionPlan.Stop]；
     * ⑥ 用 [BookPlan.regionOrder] 排序（上一次那个区域优先，再按可约座位从多到少）。
     *
     * ## 为什么「层关着」也算不能约
     * 实测（2026-10-16）：东区图书馆那一层（`id=23`）与它上面那两个区域的 `isOpen` 都是 0，
     * 而区域自己的 `can` 写着 `true`、`cannum` 写着 168 —— 光看 `can` 会以为它能约；
     * 真去打座位图接口，它回 `code 1111`、正文是空串。所以这一层闸门不能省。
     */
    private fun planRegions(wslib: WslibApi, task: BookPlan.Task): RegionPlan {
        val all = when (val r = wslib.regions()) {
            is NetResult.Ok -> r.data
            is NetResult.Rejected -> return RegionPlan.Stop(seatQueryFailed(r.message))
            is NetResult.NeedLogin -> return RegionPlan.Stop(LOGIN_BODY)
            is NetResult.Failed -> return RegionPlan.Stop(seatQueryFailed(r.message))
        }

        val buildingIds = ArrayList<Int>()
        if (task.campus == BookPlan.Campus.ANY) {
            when (val b = wslib.buildings()) {
                is NetResult.Ok -> buildingIds.addAll(b.data.map { it.id })
                is NetResult.Rejected -> return RegionPlan.Stop(seatQueryFailed(b.message))
                is NetResult.NeedLogin -> return RegionPlan.Stop(LOGIN_BODY)
                is NetResult.Failed -> return RegionPlan.Stop(seatQueryFailed(b.message))
            }
        } else {
            buildingIds.addAll(BookPlan.campusBuildingIds(task.campus))
        }

        val layers = ArrayList<SeatJson.Layer>()
        for (id in buildingIds) {
            when (val r = wslib.layers(id)) {
                is NetResult.Ok -> layers.addAll(r.data)
                // 「都行」时某一栋问不到就跳过它（另一栋还可能能约）；**指定馆区时不许跳**：
                // 跳过就等于把这个馆区当成「没有能约的区域」，那不是真话。
                is NetResult.Rejected ->
                    if (task.campus != BookPlan.Campus.ANY) return RegionPlan.Stop(layerFailed(task, r.message))
                is NetResult.NeedLogin -> return RegionPlan.Stop(LOGIN_BODY)
                is NetResult.Failed ->
                    if (task.campus != BookPlan.Campus.ANY) return RegionPlan.Stop(layerFailed(task, r.message))
            }
        }

        // 认馆区：层名里一个字都对不上就不认（见 planRegions 的 KDoc 第 ④ 步）
        if (!BookPlan.campusMatchesLayers(task.campus, layers)) {
            return RegionPlan.Stop(CAMPUS_UNKNOWN_BODY)
        }

        val open = BookPlan.bookableRegions(all, layers)
        if (open.isEmpty()) return RegionPlan.Stop(noRegionBody(task.campus))
        return RegionPlan.Ready(BookPlan.regionOrder(open, task.lastRegionId))
    }

    /**
     * 按 [BookPlan.Mode] 挑一个座位。**只在 [regions] 这几个区域里找** —— 它们已经按任务的馆区
     * 筛过、也排好了先试哪个（见 [planRegions]），最多试 [BookPlan.MAX_REGION_TRIES] 个。
     *
     *   · [BookPlan.Mode.LAST_SEAT] 且关着「被占了就随机找一个空位」：**只要那一个座位**
     *     （先查它那个区域在不在这一轮的候选里），找不到就如实说约不上，绝不顺手换一个；
     *   · [BookPlan.Mode.LAST_SEAT] 且开着那个开关：先按区域顺序找，在**上一次那个区域**里
     *     认上一次那个座位号；认到了就约它，没认到（被占了 / 那个区域不能约了）就从这个馆区
     *     能约的区域里随机挑一个；
     *   · [BookPlan.Mode.RANDOM_SEAT]：第一个有可约座位的区域里，交给
     *     [BookPlan.pickCandidate] 挑一个（种子仍然是任务编号：同一个任务每次挑到同一个座位，
     *     而且与候选表的先后顺序无关）。
     *   · 一个区域都没能问通、或者问到了但一个可约座位都没有：如实说，**不拿一个不可约的座位去撞**。
     */
    private fun chooseSeat(
        wslib: WslibApi,
        task: BookPlan.Task,
        regions: List<SeatJson.Region>,
        window: Window
    ): PickResult {
        val last = task.lastSeatId

        // 「上一次的座位」+ 关着「改成随机空位」:这一轮只认那一个座位。
        if (task.mode == BookPlan.Mode.LAST_SEAT && last > 0 && !task.fallbackRandom) {
            // 它那个区域没记住：我们连去哪儿找都不知道，如实说，不猜一个区域试
            if (task.lastRegionId <= 0) return PickResult.Failed(NO_LAST_REGION_BODY)
            val region = regions.firstOrNull { it.id == task.lastRegionId }
                ?: return PickResult.Failed(LAST_SEAT_ELSEWHERE_BODY)
            return when (val got = seatsOf(wslib, region, window)) {
                is SeatQuery.Failed -> PickResult.Failed(got.reason)
                is SeatQuery.Ok -> {
                    val hit = got.available.firstOrNull { it.id == last }
                    if (hit == null) {
                        val name = task.lastSeatName.trim().ifBlank { "座位 $last" }
                        Log.i(
                            TAG,
                            "任务 ${task.id} 的 $name 不在区域 ${region.id} 的可约列表里，" +
                                "而且关着「改成随机空位」，这一轮放弃"
                        )
                        PickResult.Failed(LAST_SEAT_TAKEN_BODY)
                    } else {
                        PickResult.Found(hit.id, hit.name.trim(), regionIdOf(hit, region.id))
                    }
                }
            }
        }

        val failures = ArrayList<String>()
        var tried = 0
        for (region in regions) {
            if (tried >= BookPlan.MAX_REGION_TRIES) break
            tried += 1
            when (val got = seatsOf(wslib, region, window)) {
                is SeatQuery.Failed -> failures.add(got.reason)
                is SeatQuery.Ok -> {
                    // 上一次那个座位：只在它自己那个区域里认那个座位号（别处同号的座位是另一个座位）
                    if (task.mode == BookPlan.Mode.LAST_SEAT && last > 0 && region.id == task.lastRegionId) {
                        val hit = got.available.firstOrNull { it.id == last }
                        if (hit != null) {
                            return PickResult.Found(hit.id, hit.name.trim(), regionIdOf(hit, region.id))
                        }
                        Log.i(TAG, "任务 ${task.id} 记的座位 $last 不在可约列表里，按设置改成随机空位")
                    }
                    // 随机空位：候选按座位号升序之后交给 pickCandidate（种子取任务编号，
                    // 同一个任务每次算出来是同一个座位，换任务就是另一场抽签）。
                    val ids = got.available.map { it.id }.sorted()
                    val picked = BookPlan.pickCandidate(ids, seedOf(task.id)) ?: continue
                    val seat = got.available.firstOrNull { it.id == picked } ?: continue
                    return PickResult.Found(seat.id, seat.name.trim(), regionIdOf(seat, region.id))
                }
            }
        }

        // 一个都没挑到：**全是问不通**就把第一句失败原因报出去（用户要知道服务器说了什么），
        // 只要有一个区域是「问到了、但没空位」，那就是真的没有空位。
        return if (tried > 0 && failures.size == tried) {
            PickResult.Failed(failures.first())
        } else {
            PickResult.Failed(NO_SEAT_BODY)
        }
    }

    /**
     * 问一个区域的可约座位（`isCan=1`，见 [ONLY_BOOKABLE]）。
     *
     * 失败一律回 [SeatQuery.Failed] 而不抛：调用方要么接着试下一个区域，要么把这句话说给用户。
     * 登录态没了也走这条路（[LOGIN_BODY]）—— 与整轮收口时报的是同一句话。
     */
    private fun seatsOf(
        wslib: WslibApi,
        region: SeatJson.Region,
        window: Window
    ): SeatQuery = when (val r = wslib.seats(region.id, window.start, window.end, ONLY_BOOKABLE)) {
        is NetResult.Ok -> SeatQuery.Ok(r.data.seats.filter { it.can })
        is NetResult.Rejected -> SeatQuery.Failed(seatQueryFailed(r.message))
        is NetResult.NeedLogin -> SeatQuery.Failed(LOGIN_BODY)
        is NetResult.Failed -> SeatQuery.Failed(seatQueryFailed(r.message))
    }

    /**
     * 这颗座位记哪个区域：座位图里自己写了区域号就用它，没写才退回**这一轮问的那个区域**。
     *
     * 写回账本的 `lastRegionId` 就是从这里来的 —— 它决定了下一轮先试哪个区域，
     * 所以宁可退回「我们真问过的那个」，也不要留一个 0。
     */
    private fun regionIdOf(seat: SeatJson.Seat, askedRegionId: Int): Int =
        if (seat.regionId > 0) seat.regionId else askedRegionId

    /**
     * 提交那一枪的结果。
     *
     * [Done.said] 是**服务器自己的那句话**（`WslibApi.bookSeat` 已经过 `LibText.serverSaid`，
     * 所以它永远是中文、永远不是空串）；[Stop] 是要放进通知正文的那句话。
     */
    private sealed interface Outcome {
        data class Done(val said: String) : Outcome

        /** 对面明确拒绝 / 连不上 / 需要重新登录。 */
        data class Stop(val text: String) : Outcome
    }

    private fun Outcome.isDone(): Boolean = this is Outcome.Done

    /** 只有 [Outcome.Done] 才有服务器那句话；没成的时候回空串（调用方不会用到它）。 */
    private fun Outcome.said(): String = if (this is Outcome.Done) said else ""

    /** 没成的时候那句话（成功时回空串，调用方只在 `isDone` 为假时才用它）。 */
    private fun Outcome.text(): String = if (this is Outcome.Stop) text else ""

    /**
     * 把一次预约提交出去，并把四种回包收成 [Outcome]。
     *
     * @param seatId 挑好的座位号（**已经是可约列表里的那一个**，这里不再二次过滤 ——
     *   临门一脚再去查一次座位图，查到的那一刻它可能就被人约走了，那一步的真相只有
     *   服务器的拒绝回包说得清）。
     */
    private fun submit(wslib: WslibApi, seatId: Int, window: Window): Outcome =
        when (val r = wslib.bookSeat(seatId, window.start, window.end)) {
            is NetResult.Ok -> Outcome.Done(r.data)
            is NetResult.Rejected -> Outcome.Stop("服务器说 ${LibText.serverSaid(r.message)}")
            is NetResult.NeedLogin -> Outcome.Stop(LOGIN_BODY)
            is NetResult.Failed -> Outcome.Stop("连不上服务器（${r.message}），这一条过一会儿会再试")
        }

    /** 一次成功的预约（**从「我的预约」读回来的**，不是请求里那份）。 */
    private data class Confirmed(val booking: SeatJson.Booking)

    /**
     * 提交成功之后**再读一次「我的预约」**，把真的预约编号与座位名读回来。
     *
     * 先问进行中那一档（`mybookingInProgress`）—— 刚约上的座位就在里面；那一档一条都没匹配
     * 或者这条路失败时，退回 [WslibApi.mySeatBookings] 问「已预约」那一档。
     *
     * 匹配规则只认两条：**座位号相同**、**不是研讨间**。座位号在一条预约里是唯一的，
     * 而且刚提交的那一条必然是时间上最近的那一条（列表本来按时间倒序）。**不按开始时刻去猜**：
     * 平台回包的字段写法在这一层不该再解释一遍（[SeatJson.Booking] 与 `SeatReminder.startAtOf`
     * 各有一份自己的解析，多一份就多一处会错的地方）。
     *
     * 回 `null` 就是「这一轮没读到编号」，调用方据此在通知里照实说 ——
     * **绝不拿请求里的座位号冒充预约编号**。
     */
    private fun confirmBooking(
        wslib: WslibApi,
        seatId: Int
    ): Confirmed? {
        val live = wslib.mySeatBookingsInProgress()
        val liveRows = live.valueOrNull()
        val hit = liveRows?.firstOrNull { !it.isRoom && it.seatId == seatId }
        if (hit != null) return Confirmed(hit)
        // 进行中那一档里没有：退回「已预约」那一档再问一次（刚提交的座位状态就是「已预约」）。
        val booked = wslib.mySeatBookings(1)
        val bookedRows = booked.valueOrNull()
        val bookedHit = bookedRows?.firstOrNull { !it.isRoom && it.seatId == seatId }
        if (bookedHit != null) return Confirmed(bookedHit)
        val why = if (liveRows != null && bookedRows != null) {
            "两条路都问成了，但没有一条的座位号是 $seatId"
        } else {
            val bad = if (liveRows == null) live else booked
            bad.message("没能读到刚约上的那一条")
        }
        Log.w(TAG, "预约提交成功了，但没能从「我的预约」里读回这条（$why）")
        return null
    }

    /**
     * 签到**试一次**。回一句给用户看的话。
     *
     * **这个能力还没在开馆时段验证过**（平台闭馆前后连座位图都不给查，见 `WslibApi.signIn` 的
     * KDoc），所以这里只敢说「试了一次，服务器回话是 …」，**绝不说「已签到成功」** ——
     * 服务器自己说了「成功」才叫成功，那时正文里写的就是它那句原话。
     *
     * [NetResult.Ok] 的 `data` 已经被 `WslibApi.plain` 处理过：服务器没多说话时它是
     * 「服务器说成功了（它没多说别的）」，所以这里直接照抄。
     */
    private fun trySignIn(wslib: WslibApi, bookingId: String): String {
        if (bookingId.isEmpty()) return "没能读出这次预约的编号，签到这一步没做"
        return try {
            when (val r = wslib.signIn(bookingId)) {
                is NetResult.Ok -> "服务器回话是「${r.data}」（这条能力还没在开馆时段验证过）"
                is NetResult.Rejected -> "服务器说 ${LibText.serverSaid(r.message)}"
                is NetResult.NeedLogin -> LOGIN_BODY
                is NetResult.Failed -> "连不上服务器（${r.message}），签到这一步没做成"
            }
        } catch (t: Throwable) {
            Log.w(TAG, "签到这一步抛了异常：${t.message}", t)
            "签到这一步出错了（${t.message}），没签上"
        }
    }

    // ------------------------------------------------------------------ 时间窗

    /** 这一次真要提交的时间窗。 */
    private data class Window(val start: String, val end: String, val close: String)

    /**
     * 按平台给的默认时段算这次预约的窗口。
     *
     *   · `start` —— **平台给的开始时刻**（[SeatJson.DefaultTime.startTime]，实测是「当前时刻」，
     *     不是整点，所以绝不自己拼一个整点出来）；
     *   · `end` —— `start + task.durationMinutes` 分钟，**但不许超过平台给的结束时刻**
     *     （[SeatJson.DefaultTime.endTime]，也就是闭馆）。
     *
     * 开始时刻、结束时刻、时长任何一样读不出来就回 `null`（调用方据此如实说「没能预约」）：
     * 编一个时间窗出来，后果是提交一个用户没打算要的时段，或者干脆被平台拒掉。
     *
     * @param regionId **必须是这一轮真要试的那个区域**（[planRegions] 给的那一串里的第一个），
     *   不传 0：实测 `getDefaultTime?regionid=0` 回 `code 500`（见 [WslibApi.defaultTime]），
     *   拿 0 去问只会让这一轮白白收在「没能预约」上。
     */
    private fun windowFor(wslib: WslibApi, task: BookPlan.Task, regionId: Int): Window? {
        val def = when (val r = wslib.defaultTime(regionId)) {
            is NetResult.Ok -> r.data
            is NetResult.Rejected -> {
                Log.w(TAG, "问平台的默认时段被拒绝（${r.code} ${r.message}）")
                return null
            }
            is NetResult.NeedLogin -> {
                Log.w(TAG, "问平台的默认时段时说登录态没了（${r.hint}）")
                return null
            }
            is NetResult.Failed -> {
                Log.w(TAG, "问平台的默认时段失败（${r.message}）")
                return null
            }
        }
        val date = SeatWindow.dateOf(def.startTime)
        val startMinutes = SeatWindow.minutesOf(def.startTime.substringAfter(" ", ""))
        val closeMinutes = SeatWindow.minutesOf(def.endTime.substringAfter(" ", ""))
        if (date.isBlank() || startMinutes < 0 || closeMinutes < 0) {
            Log.w(TAG, "平台的默认时段读不懂（开始「${def.startTime}」结束「${def.endTime}」），这一轮不提交")
            return null
        }
        val want = startMinutes + BookPlan.saneDuration(task.durationMinutes)
        val endMinutes = if (want > closeMinutes) closeMinutes else want
        if (endMinutes <= startMinutes) {
            Log.w(TAG, "平台给的窗口只剩不到一分钟（$startMinutes 到 $closeMinutes），这一轮不提交")
            return null
        }
        val start = SeatWindow.stamp(date, SeatWindow.hhmm(startMinutes))
        val end = SeatWindow.stamp(date, SeatWindow.hhmm(endMinutes))
        if (start.isBlank() || end.isBlank()) return null
        return Window(start, end, SeatWindow.hhmm(closeMinutes))
    }

    /**
     * 续约要提交的新结束时刻。
     *
     * 两步：**先按「这条预约自己的结束时刻 + 任务的时长」** 算（用户设的时长说了算），
     * 再拿平台默认时段里那个结束时刻（闭馆）夹一次 —— 超过闭馆的续约必然被平台拒掉，
     * 不如直接提交到闭馆那一刻。平台默认时段问不到时，**退回直接用第一步那个时刻**
     * （那仍然是「比现在晚」的一刻，是用户自己设的时长）；连第一步都算不出来（结束时刻读不出来）
     * 就回空串，调用方据此**不发请求**。
     */
    private fun nextEndOf(
        wslib: WslibApi,
        task: BookPlan.Task,
        currentEnd: Long
    ): String {
        if (currentEnd <= 0L) return ""
        val stamp = stampText(currentEnd + BookPlan.saneDuration(task.durationMinutes) * MILLIS_PER_MINUTE)
        if (stamp.isBlank()) return ""
        val def = wslib.defaultTime(if (task.lastRegionId > 0) task.lastRegionId else 0)
        val close = def.valueOrNull()?.endTime.orEmpty()
        val closeMinutes = SeatWindow.minutesOf(close.substringAfter(" ", ""))
        val wantMinutes = SeatWindow.minutesOf(stamp.substringAfter(" ", ""))
        val date = SeatWindow.dateOf(stamp)
        if (closeMinutes < 0 || wantMinutes < 0 || date.isBlank()) return stamp
        if (wantMinutes <= closeMinutes) return stamp
        val capped = SeatWindow.stamp(date, SeatWindow.hhmm(closeMinutes))
        return capped.ifBlank { stamp }
    }

    // ------------------------------------------------------------------ 登录与账本

    /** 进行中那几种状态（[BookingKind] 给的分组判据，不另抄一张表）。 */
    private val ALIVE_KINDS = setOf(
        BookingKind.Kind.BOOKED,
        BookingKind.Kind.SIGNED,
        BookingKind.Kind.LEFT,
        BookingKind.Kind.BACK
    )

    /**
     * 备好登录态：**回 `null` 就是「这一轮不能干活」**，并且已经发过一条说明白的通知。
     *
     * 三种情形：还没有登录过的账号（`curAccountId <= 0`）、智慧空间的 token 不在盘上
     * （[com.haut.assistant.lib.LibClients.restore] 装回来之后 [WslibApi.isLoggedIn]
     * 仍然是假）、以及装登录态时抛了异常。**一种都不许静默** —— 用户开着「自动预约」，
     * 到点什么都没发生却收不到一句话，是最糟的那种失败。
     */
    private fun login(app: Context): LibClients? {
        val id = Prefs.curAccountId(app)
        if (id <= 0L) {
            Log.w(TAG, "还没有登录的账号（curAccountId = $id），这一轮什么都干不了")
            notifyNow(app, ID_LOGIN, LOGIN_TITLE, "这台手机还没有登录智慧空间（先在 App 里登录一次）")
            return null
        }
        return try {
            val lib = LibClients(app)
            lib.restore(id)
            if (!lib.wslib.isLoggedIn()) {
                Log.w(TAG, "智慧空间没登录（账号 $id），这一轮什么都干不了")
                notifyNow(app, ID_LOGIN, LOGIN_TITLE, "智慧空间没登录，自动预约没跑（在 App 里重新登录一次）")
                null
            } else {
                lib
            }
        } catch (t: Throwable) {
            Log.w(TAG, "装回登录态时抛了异常：${t.message}", t)
            notifyNow(app, ID_LOGIN, LOGIN_TITLE, "读本机的登录态时出错了（${t.message}），自动预约没跑")
            null
        }
    }

    /**
     * 读一次进行中的座位预约。**回 `null` 就是「没读到」**（已经发过通知），
     * 回空列表才是「真的一条都没有」。
     */
    private fun loadLiveBookings(app: Context): List<SeatJson.Booking>? {
        val id = Prefs.curAccountId(app)
        val lib = LibClients(app)
        return try {
            lib.restore(id)
            when (val r = lib.wslib.mySeatBookingsInProgress()) {
                is NetResult.Ok -> r.data.filter { !it.isRoom }
                is NetResult.Rejected -> {
                    notifyNow(app, ID_READ, "预约助手没读到当前预约", "服务器说 ${LibText.serverSaid(r.message)}")
                    null
                }
                is NetResult.NeedLogin -> {
                    notifyNow(app, ID_READ, LOGIN_TITLE, loginBody(r.hint))
                    null
                }
                is NetResult.Failed -> {
                    notifyNow(app, ID_READ, "预约助手没读到当前预约", "连不上服务器（${r.message}）")
                    null
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "读进行中的预约时抛了异常：${t.message}", t)
            notifyNow(app, ID_READ, "预约助手没读到当前预约", "读的时候出错了（${t.message}）")
            null
        }
    }

    /**
     * 把改过的那一条写回账本（**整份写回**，与界面那边同一套做法）。
     *
     * 账本里已经没有这个编号时**什么都不写**：那说明用户在我们干活这会儿把它删了，
     * 这时候添回去就成了「删掉的任务自己长回来」。
     */
    private fun writeBack(app: Context, task: BookPlan.Task) {
        try {
            val all = BookPlan.parse(Prefs.bookTasks(app))
            if (all.none { it.id == task.id }) {
                Log.i(TAG, "账本里已经没有任务 ${task.id} 了（用户删了），这一次的座位记录就不写回去了")
                return
            }
            val next = all.map { if (it.id == task.id) task else it }
            Prefs.setBookTasks(app, BookPlan.encode(next))
        } catch (t: Throwable) {
            Log.w(TAG, "把座位记录写回账本时出错：${t.message}", t)
        }
    }

    // ------------------------------------------------------------------ 文案与小工具

    private const val LOGIN_TITLE = "智慧空间没登录"

    private const val LOGIN_BODY = "智慧空间没登录，自动预约没跑（在 App 里重新登录一次）"

    private const val WINDOW_FAILED_BODY =
        "智慧空间今天没给出可以预约的时段（闭馆前后它连座位图都不给查），这一轮什么都没提交"

    private const val NO_SEAT_BODY = "现在没有可约的空位，这一轮什么都没提交"

    /**
     * 认不出馆区那一道闸门的话（见 [planRegions] 第 ④ 步）。
     *
     * 为什么宁可一个字都不约：平台的馆舍编号换了、或者拉回来的那批层其实是别的馆的，
     * 这时凭「buildingId 2 = 嵩山路」那张实测表硬约，就是**把用户送到另一个校区去**。
     */
    private const val CAMPUS_UNKNOWN_BODY =
        "认不出这个馆区（服务器给的楼层名跟这个馆区的名字对不上），这一轮什么都没提交"

    /** 「上一次的座位」那一支：关着「改成随机空位」时，找不到那个座位就**不换**。 */
    private const val NO_LAST_REGION_BODY =
        "上次那个座位没记住是哪个区域，这条任务设的是不换座位，所以这一轮什么都没提交"

    private const val LAST_SEAT_ELSEWHERE_BODY =
        "上次那个座位不在这个馆区能约的区域里，这条任务设的是不换座位"

    private const val LAST_SEAT_TAKEN_BODY = "上次那个座位被占了，这条任务设的是不换座位"

    private const val RENEW_NO_WINDOW_BODY =
        "这条预约的结束时刻读不出来，续约要的时间算不出来，所以这一次没有发请求"

    /**
     * 「这个馆区没读到可约区域」那句话（指定馆区时点名说出来，都行时不点名）。
     *
     * 两种情形都归这一句：这一批区域里一个 `can` 为真、层也开着的都没有；或者区域表本身是空的。
     * **不编一个区域出来**（比如硬拿第一个区域去试）—— 那正是「瞎约」。
     */
    private fun noRegionBody(campus: BookPlan.Campus): String {
        val name = BookPlan.campusName(campus)
        return if (name.isEmpty()) {
            "现在没有可约的区域，这一轮什么都没提交"
        } else {
            "这个馆区没读到可约区域（$name），这一轮什么都没提交"
        }
    }

    /** 指定馆区时连楼层都没问到：说清是哪一步没通，不把它说成「这个馆区没有能约的区域」。 */
    private fun layerFailed(task: BookPlan.Task, message: String): String {
        val name = BookPlan.campusName(task.campus).ifBlank { "这个馆区" }
        return "没能问到${name}的楼层（${LibText.serverSaid(message)}），这一轮什么都没提交"
    }

    private fun loginBody(hint: String): String =
        if (hint.isBlank()) LOGIN_BODY else "$LOGIN_BODY（平台说 ${hint.trim()}）"

    private fun seatQueryFailed(message: String): String = "没能问到座位图（${LibText.serverSaid(message)}）"

    /**
     * `2026-10-16 07:20` 这种时刻串。
     *
     * 用 `java.text.SimpleDateFormat`（本工程不用 `java.time`，见 [BookPlan.nextTriggerAt] 里
     * 关于脱糖的那段说明），而且**按本机时区** —— 与 [BookPlan.nextTriggerAt] 同一套口径
     * （这条预约是本机到点去约的，用户看到的时刻应该就是他手机上那个时刻）。
     */
    private fun stampText(at: Long): String =
        if (at <= 0L) "" else SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(at))

    /** `07:20–09:20`（两头的日期不写，通知正文里那一天的日期没有意义）。 */
    private fun spanText(start: String, end: String): String {
        val a = clockOf(start)
        val b = clockOf(end)
        return when {
            a.isEmpty() && b.isEmpty() -> "时间还没定"
            b.isEmpty() -> a
            a.isEmpty() -> "到 $b"
            else -> "$a–$b"
        }
    }

    /** `2026-10-16 07:20:00` → `07:20`；认不出回空串。 */
    private fun clockOf(stamp: String): String {
        val minutes = SeatWindow.minutesOf(stamp.trim().substringAfter(" ", ""))
        return if (minutes < 0) "" else SeatWindow.hhmm(minutes)
    }

    /**
     * 抽签的种子：任务编号的稳定哈希。
     *
     * 为什么不用 `System.currentTimeMillis()`：那会让同一个任务每次挑到不同座位，
     * 用户没法预期，出事也复现不了。[BookPlan.pickCandidate] 要的就是「同样输入必给同样输出」，
     * 种子也得是稳定的 —— 换个任务编号就是另一场抽签。
     */
    private fun seedOf(taskId: String): Long {
        var hash = 0x811C9DC5.toInt()
        for (b in taskId.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return (hash and 0x7FFFFFFF).toLong()
    }

    /**
     * 通知编号：按「做什么 + 谁」算一个稳定的号，同一个对象的两条通知互相顶掉，不堆一屏。
     *
     * 拼中间那个分隔符用的是**空格**而不是冒号 —— 冒号是工程里要躲开的字符
     * （见 [BookWatch] 的 KDoc），而且这个串在这一层只当哈希的输入用，用什么分隔都一样。
     */
    private fun idOf(tag: String, key: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (b in "$tag $key".toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    /** 「登录态没了」这一类通知固定一个编号（同一时刻只该看见一条）。 */
    private val ID_LOGIN = idOf("login", "login")

    /** 「没读到当前预约」这一类通知固定一个编号。 */
    private val ID_READ = idOf("read", "read")

    // ------------------------------------------------------------------ 发通知

    /**
     * 发一条「自动预约」渠道的通知。
     *
     * 权限：API 33+ 没有 `POST_NOTIFICATIONS` 时**什么都不发、也不崩**，只写 logcat
     * （与 `SeatReminderReceiver` 同一个口径）。渠道由 [Notifications.ensureChannels] 保证存在。
     *
     * @param id 通知编号（同号的两条会互相顶掉，见 [idOf]）
     * @param title 标题。**不许出现冒号**（工程硬约定，见 [BookWatch] 的 KDoc）
     * @param body 正文。我们写的那几句不含冒号；**服务器原话原样放进来**（它自带的冒号是它的事）
     */
    private fun notifyNow(app: Context, id: Int, title: String, body: String) {
        Notifications.ensureChannels(app)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "没有通知权限（POST_NOTIFICATIONS 未授予），这一条发不出去 —— $title / $body")
            return
        }
        val notification = NotificationCompat.Builder(app, Notifications.CHANNEL_BOOK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(app, id))
            .build()
        try {
            NotificationManagerCompat.from(app).notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "发自动预约通知时被系统拒绝（$title）：${e.message}", e)
        }
    }

    /**
     * 点通知进 App。这里**只开首页、不带路由 extra**：图书馆那几页没有登记路由名
     * （与 `SeatReminderReceiver.openApp` 同一个理由），硬编一个不存在的名字只会让点击落到
     * 「认不出的路由」上；带不了就老老实实把 App 打开。
     */
    private fun openApp(app: Context, requestCode: Int): PendingIntent {
        val open = Intent(app, MainActivity::class.java)
        return PendingIntent.getActivity(
            app,
            requestCode,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
