package com.haut.assistant.seat

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * 图书馆座位预约的「提前 N 分钟提醒」：纯逻辑（有单测）与闹钟排程两层都在这里。
 *
 * 与课前提醒（reminder 包）是**两套互不相干的账**：那边由课表算出来、按教务账号分份，
 * 这边是用户在图书馆里点出来的几条预约，只落在 [PREF] 这个偏好文件里，绝不与
 * `gongda_reminders` 混用（两个功能的用户预期完全不同，混在一份账里谁也说不清哪条该响）。
 * 两边共用的只有做法（精确闹钟、先全撤再全排、记账），一行代码都不共用。
 *
 * ## 为什么账本里存整条 [Item]，而不是只存编号
 * 闹钟响的时候进程多半已经被系统回收，[SeatReminderReceiver] 手里只有一个预约编号，
 * 通知里的座位名与「还剩多久」只能从账本里找回来。那一刻再查一次图书馆接口是走不通的
 * （要登录、要网络，任何一步失败就等于这条提醒丢了），所以账本里存的就是通知要用的那几个字段。
 *
 * ## 为什么先全撤再全排
 * 新增一条预约、撤掉一条、改了提前分钟数，任何一样变动都会让已排的闹钟不再对。
 * 逐条 diff 需要一套「哪条变了」的判据，而判错的后果是**旧闹钟留在系统里、到点响一条
 * 早就撤掉的预约**。全撤全排最多白排一遍（一个人手里就几条预约，开销可以忽略）。
 * 撤的时候逐个 `AlarmManager.cancel(pendingIntent)`（没有 cancelAll 这种 API），
 * 依据是记在 [PREF] 里的 requestCode 清单。
 *
 * ## 精确闹钟
 * API 31+ 起 `setExactAndAllowWhileIdle` 要 `SCHEDULE_EXACT_ALARM`。先用
 * `canScheduleExactAlarms()` 问一次，没权限就降级成 `setAndAllowWhileIdle`
 * （可能晚几分钟，但一定响、一定不崩）；问了之后系统仍然拒绝（个别 ROM 会），
 * 再兜一层 [SecurityException]。
 *
 * ## 两次提醒（开始前一次、结束前一次）
 * 一条预约最多排两个闹钟：**开始前** [Item.aheadMinutes] 分钟响一次（[triggerAt]），
 * **结束前** [Item.endAheadMinutes] 分钟再响一次（[endTriggerAt]；结束时刻不知道
 * `endAt = 0`、或者结束提前量是 0，都表示这一条不排结束提醒）。
 * 两次的 requestCode 由两套哈希算出来（[requestCodeOf] 与 [endRequestCodeOf]），
 * 所以两条闹钟能同时躺在系统里、互不覆盖，通知也各发各的（通知 id 就是各自的码）。
 *
 * **开始那一次响完不摘账本**：结束提醒还得响，摘了的话一条预约就只剩一次提醒了
 * （老版本没有结束提醒，所以是响完直接摘的）。代价是「开始这一响已经消费过」必须单独记一笔：
 * 不记的话下一次 [schedule] 重排会把它再排一次，用户立刻又收到一条同样的通知
 * （[sync] 每次进图书馆页都会重排，而开始时刻那一刻还在未来）。这一笔记在 [KEY_STARTED] 里，
 * 由 [consumeStart] 写、由 [schedule] 读并清理；结束那一次响完才 [remove] 整条。
 *
 * ## 这一层做不到的事（写在前面，免得界面承诺得比实现多）
 * 签到**只能在「云上工大」做**：本工程的图书馆接口没有签到这条路，所以通知里
 * 只提醒「去云上工大签到」，绝不写成在这里点一下就签上了。另外通知到点响不响
 * 最终由系统说了算（省电策略、被强行停止、精确闹钟权限都会影响它）。
 */
object SeatReminder {

    private const val TAG = "SeatReminder"

    /** 自己的账本文件。**只放这个功能的两个键**，绝不与 `gongda_reminders` 混用。 */
    const val PREF = "gongda_seat_reminders"

    /** 提前分钟数不合法时的兜底值。 */
    const val DEFAULT_AHEAD_MINUTES = 15

    /** 提前分钟数的合法区间：早于 1 分钟没有意义，超过 2 小时不算「快到点了」。 */
    const val MIN_AHEAD_MINUTES = 1
    const val MAX_AHEAD_MINUTES = 120

    /** 界面上的可选档位。**默认值必须在里面**，否则界面第一屏显示的就是一个用户选不出来的数。 */
    val AHEAD_CHOICES = listOf(5, 10, 15, 30, 60)

    /** 结束提醒的可选档位（比 [AHEAD_CHOICES] 少一档：结束提醒没必要提前一小时）。 */
    val END_AHEAD_CHOICES = listOf(5, 10, 15, 30)

    /** 结束提醒的默认提前量。 */
    const val DEFAULT_END_AHEAD_MINUTES = 10

    /**
     * 结束提醒的合法区间。**下限与 [MIN_AHEAD_MINUTES] 不同**：这里有一个 0，表示「关掉」，
     * 见 [saneEndAhead]。
     */
    const val MIN_END_AHEAD_MINUTES = 1
    const val MAX_END_AHEAD_MINUTES = 120

    /** 结束提前量取这个值表示**这一条不排结束提醒**（是一个有意义的选择，不是越界）。 */
    const val END_AHEAD_OFF = 0

    /** 闹钟 Intent 里带的那一个 extra：**只有预约编号**，整条预约不进 Intent。 */
    const val EXTRA_BOOKING_ID = "com.haut.assistant.extra.SEAT_BOOKING_ID"

    /**
     * 闹钟 Intent 里带的第二个 extra：这一响是**哪一次**提醒（[KIND_START] 或 [KIND_END]）。
     * 老版本排出去的闹钟没有这一项，[SeatReminderReceiver] 按 [KIND_START] 认 ——
     * 升级前躺在系统里的那些本来就都是「快到点了」那一次。
     */
    const val EXTRA_KIND = "com.haut.assistant.extra.SEAT_REMINDER_KIND"

    /** [EXTRA_KIND] 的两个取值：开始前那一次、结束前那一次。 */
    const val KIND_START = "start"
    const val KIND_END = "end"

    /** 账本本体（[encode] 出来的那种文本）。 */
    private const val KEY_ITEMS = "items"

    /** 已排闹钟的 requestCode，逗号分隔。撤旧闹钟全靠它。 */
    private const val KEY_PENDING_CODES = "pending_codes"

    /** 用户选的「提前多少分钟」（[AHEAD_CHOICES] 里的一档，落账前过 [saneAhead]）。 */
    private const val KEY_AHEAD = "ahead"

    /** 用户选的「结束前多少分钟」（[END_AHEAD_CHOICES] 里的一档，0 = 关掉结束提醒）。 */
    const val KEY_END_AHEAD = "ahead_end"

    /**
     * 「开始那一次已经响过了」的开始 requestCode，逗号分隔（[consumeStart] 写、[schedule] 读）。
     *
     * 为什么单开一个键、不并进 [KEY_PENDING_CODES]：那个键记的是**系统里还排着的**闹钟，
     * 撤旧闹钟时要按它逐个 cancel，日志里「撤了几条」也是照它数；已经响过的那一响不在系统里了，
     * 混在一起会让这两件事都说不清。
     */
    private const val KEY_STARTED = "started_codes"

    /** [endRequestCodeOf] 用的前缀。**改一个字，系统里已经排好的结束闹钟就再也撤不掉了。** */
    private const val END_PREFIX = "end:"

    private const val MINUTE_MS = 60_000L

    /**
     * 平台给的时刻一律按**东八区**（学校所在地）理解，见 [startAtOf]。
     *
     * 固定成常量而不是取 `TimeZone.getDefault()`：手机时区不是东八区时（模拟器用 UTC、
     * 或者用户出国玩），平台的「19:07」仍然指的是中国的 19:07，按本机时区换算会整体偏一截。
     */
    private val PLATFORM_ZONE: java.util.TimeZone = java.util.TimeZone.getTimeZone("GMT+08:00")

    /** [encode] 的字段分隔符。制表符与换行在真实数据里不会出现，见 [parse]。 */
    private const val FIELD_SEP = '\t'

    /**
     * 一条要提醒的座位预约。
     *
     * @param bookingId 平台给的预约编号，**同时也是提醒编号的来源**（见 [requestCodeOf]）
     * @param seatName 座位名（形如「五层中区 01桌 A座」），通知标题与正文都要用它
     * @param startAt 预约开始时刻（epoch 毫秒）
     * @param aheadMinutes 提前多少分钟提醒；落账前一律过一遍 [saneAhead]
     * @param endAt 预约结束时刻（epoch 毫秒）。**0 = 不知道**，这时不排结束提醒
     * @param endAheadMinutes 结束前多少分钟提醒；**0 或负数 = 这一条不排结束提醒**。
     *   落账前一律过一遍 [saneEndAhead]（注意它对 0 的处理与 [saneAhead] 不一样）
     */
    data class Item(
        val bookingId: String,
        val seatName: String,
        val startAt: Long,
        val aheadMinutes: Int,
        val endAt: Long = 0L,
        val endAheadMinutes: Int = 0
    )

    /**
     * 把提前分钟数夹进 [MIN_AHEAD_MINUTES]..[MAX_AHEAD_MINUTES]：0 或负数抬到 1 分钟
     * （提前量落在这个预约开始之后没有意义），超过 2 小时的压到 120 分钟。
     *
     * 越界不丢提醒、只挪数字：丢掉的后果是用户以为开着提醒、却永远收不到。
     * 「没设过 / 存坏了」那一层由调用方回 [DEFAULT_AHEAD_MINUTES]（见 [aheadMinutes]）。
     */
    fun saneAhead(minutes: Int): Int = when {
        minutes < MIN_AHEAD_MINUTES -> MIN_AHEAD_MINUTES
        minutes > MAX_AHEAD_MINUTES -> MAX_AHEAD_MINUTES
        else -> minutes
    }

    /**
     * 把**结束**提醒的提前量夹进 0..[MAX_END_AHEAD_MINUTES]：0 与负数都落回 [END_AHEAD_OFF]
     * （这一条关掉结束提醒），超过 2 小时的压到 120 分钟。
     *
     * 为什么这里与 [saneAhead] 不一样（那边 0 会被抬到 1 分钟）：结束提醒里的 0 是一个
     * **有意义的选择** ——「这条不要再提醒我了，我只要开始那一次」；而开始提醒没有「不提醒」
     * 这一档，那等于这条预约压根不用落账，界面上一开始就不该写进账本。
     * 把 0 抬到 1 的后果很具体：用户明明关掉了结束提醒，却还在结束前 1 分钟收到一条通知。
     *
     * 「没设过 / 存坏了」那一层由调用方回 [DEFAULT_END_AHEAD_MINUTES]（见 [endAheadMinutes]）。
     */
    fun saneEndAhead(minutes: Int): Int = when {
        minutes <= END_AHEAD_OFF -> END_AHEAD_OFF
        minutes > MAX_END_AHEAD_MINUTES -> MAX_END_AHEAD_MINUTES
        else -> minutes
    }

    /**
     * 账本的行格式：**一行一条，六个字段用制表符隔开**，依次是
     * 预约编号、座位名、开始时刻（epoch 毫秒）、提前分钟数、结束时刻（epoch 毫秒）、
     * 结束前多少分钟提醒。
     *
     * 为什么后两栏要落账：结束提醒响的时候进程多半已经没了，而结束时刻只有平台知道
     * （要登录、要网络），那一刻再查一次是走不通的 —— 与开始时刻一样，通知要用的字段就得存着。
     *
     * 为什么用手写文本而不是 JSON：这一层要能在 JVM 单测里跑，不能碰 `org.json`
     * （单测里那是桩实现）。制表符与换行在真实数据里不会出现，万一某个座位名里真有，
     * [parse] 会把那一条整条丢掉，而不是读出一半错的数据。
     */
    fun encode(list: List<Item>): String = list.joinToString("\n") { item ->
        listOf(
            item.bookingId,
            item.seatName,
            item.startAt.toString(),
            item.aheadMinutes.toString(),
            item.endAt.toString(),
            item.endAheadMinutes.toString()
        ).joinToString(FIELD_SEP.toString())
    }

    /**
     * 读回账本。**认不出的整条丢、不猜**（与 `DownloadDone` 一个口径）：字段数不是四或六、
     * 预约编号或座位名为空、开始时刻认不出或不是正数、提前分钟数根本不是数字 —— 一律丢掉，
     * 宁少一条提醒也不要编出一条假的。
     *
     * 两处不丢的：
     * ① 「提前分钟数认得出但是越界」（0、999 之类）：那是我们自己写坏的数字，
     * 按 [saneAhead] / [saneEndAhead] 夹进区间收下这一条 —— 与
     * [com.haut.assistant.reminder.ReminderPlan] 第 1 条是同一个取舍
     * （不因为一个数字不合法就让用户永远收不到提醒），只是它越界回默认值、我们夹到区间端点。
     * ② **老账本那种四个字段的行**（还没有结束提醒那会儿写下的）：按「结束时刻不知道、
     * 不排结束提醒」收下（[Item.endAt] = 0、[Item.endAheadMinutes] = 0）。整条丢掉是不行的 ——
     * 用户会以为那条提醒还开着，却再也收不到；开始那一次本来也跟以前一样该响。
     */
    fun parse(raw: String): List<Item> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Item>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split(FIELD_SEP)
            if (parts.size != 4 && parts.size != 6) continue
            val bookingId = parts[0].trim()
            val seatName = parts[1].trim()
            if (bookingId.isEmpty() || seatName.isEmpty()) continue
            val startAt = parts[2].trim().toLongOrNull() ?: continue
            if (startAt <= 0L) continue
            val ahead = parts[3].trim().toIntOrNull() ?: continue
            // 只有六字段的行才带结束那两栏；老账本缺的就是「不排结束提醒」。
            val endAt = if (parts.size == 6) parts[4].trim().toLongOrNull() ?: continue else 0L
            val endAhead = if (parts.size == 6) parts[5].trim().toIntOrNull() ?: continue else 0
            out.add(
                Item(bookingId, seatName, startAt, saneAhead(ahead), endAt, saneEndAhead(endAhead))
            )
        }
        return out
    }

    /**
     * 只留开始时刻**还在未来**的，按开始时刻升序（同一时刻按预约编号排，
     * 保证同样的输入算两遍结果完全一样）。
     *
     * 边界写死成 `startAt > now`：**正好等于 now 的那一条不算未来**，会被丢掉 ——
     * 到点了再提醒一次没有意义（通知里只能说「已经过了 0 分钟」），
     * 而签到晚了平台会把座位收回去，那时候要说的也不是这一句。
     */
    fun upcoming(list: List<Item>, now: Long): List<Item> =
        list.filter { it.startAt > now }
            .sortedWith(compareBy({ it.startAt }, { it.bookingId }))

    /**
     * 该在什么时刻响：开始时刻减去提前分钟数。提前分钟数在这里过一遍 [saneAhead]，
     * 所以 `aheadMinutes = 0` 这类越界值会被抬到 1 分钟，而不是「开始时刻一到就响」
     * （提醒时刻永远不会等于开始时刻，最晚的一句是「还有 1 分钟」）。
     */
    fun triggerAt(item: Item): Long =
        item.startAt - saneAhead(item.aheadMinutes).toLong() * MINUTE_MS

    /**
     * 结束提醒该在什么时刻响：结束时刻减去结束提前量。**回 0 表示这一条压根不排结束提醒** ——
     * 结束时刻不知道（[Item.endAt] 不是正数）、或者用户把结束提醒关掉了
     * （[saneEndAhead] 回 [END_AHEAD_OFF]）都是这个结果。
     *
     * 「回 0」与「算出来已经过去」是两件事，调用方要分清：已经过去的那种照旧要排
     * （与 [triggerAt] 同一个道理，`AlarmManager` 会立刻响一次，正文说的是真话），
     * 回 0 这一种是真的不该排 —— 排了就会在系统里留一条永远不会响的闹钟，
     * 还会让「这一轮重排了几条」这个数对不上。
     */
    fun endTriggerAt(item: Item): Long {
        if (item.endAt <= 0L) return 0L
        val ahead = saneEndAhead(item.endAheadMinutes)
        if (ahead == END_AHEAD_OFF) return 0L
        return item.endAt - ahead.toLong() * MINUTE_MS
    }

    /**
     * 平台那种时刻写法（`2026-10-15 13:13`、带秒也认）→ epoch 毫秒。**认不出回 0**。
     *
     * 用 `java.util.Calendar` **按学校所在时区（东八区）**换算，而不是按本机时区：
     * 平台给的是墙上时间（没有时区标记），它写的「19:07」永远是中国的 19:07，
     * 座位也在中国，所以要响的那一刻是**东八区那个绝对时刻**。
     * 按本机时区换算在手机时区不是东八区时会算错整整一个偏移（模拟器用 UTC 时实测差 8 小时，
     * 提醒会晚一整班）。不用 `java.time`：那套在本工程的 minSdk 上要靠脱糖，为一个换算不值当。
     *
     * 认不出时回 0（而不是「现在」）：调用方拿到 0 就知道这条排不了提醒，
     * 免得拿一个假时刻去排一条会在错误时间响的闹钟。
     */
    fun startAtOf(stamp: String): Long {
        val s = stamp.trim()
        if (s.length < 16) return 0L
        val y = s.substring(0, 4).toIntOrNull() ?: return 0L
        if (s[4] != '-' || s[7] != '-') return 0L
        val mo = s.substring(5, 7).toIntOrNull() ?: return 0L
        val d = s.substring(8, 10).toIntOrNull() ?: return 0L
        if (s[10] != ' ' || s[13] != ':') return 0L
        val h = s.substring(11, 13).toIntOrNull() ?: return 0L
        val mi = s.substring(14, 16).toIntOrNull() ?: return 0L
        if (mo !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59) return 0L
        val cal = java.util.Calendar.getInstance(PLATFORM_ZONE)
        cal.clear()
        cal.set(y, mo - 1, d, h, mi, 0)
        return cal.timeInMillis
    }

    /**
     * 从服务器上「还活着的预约」算出账本该是什么样（纯逻辑，可在单测里钉住）：
     * ① 开始提前量统一换成传进来的当前设置；结束提前量按每条自己的 [Item.endAheadMinutes]
     * 过一遍 [saneEndAhead]（这里没有 Context，**套不上偏好里的全局默认值** —— 调用方要给
     * 每条 [Item] 带上 `endAheadMinutes = endAheadMinutes(ctx)`，不然那一条按 0 处理、
     * 也就是不排结束提醒）；
     * ② **开始提醒还在将来、或结束提醒还在将来、或账本里本来就有它的**才要；
     * ③ **两次提醒都已经过去的**不再排 —— 否则用户每进一次「我的」就会再收一条同样的通知；
     * 但**账本里本来就有它的**要留下：用户刚约上、提前量比剩下的时间还长时，提醒时刻一落账
     * 就已经是过去，这一条正是要让 `AlarmManager` 立刻响一次（见 [schedule]），
     * 不能在紧接着的这一次对齐里被自己清掉；
     * ④ 同一个预约编号只留一条；⑤ 按开始时刻升序，保证两次算出来完全一样。
     *
     * 为什么开始时刻已经过去的那一条也可能留下（见 ② 的后半句）：结束提醒还等着响。
     * 老账本里 `endAt = 0` 的那些在这一点上与新规则完全一致（[endTriggerAt] 回 0，不算未来）。
     *
     * @param known 账本里**当前已经有**的预约编号（[sync] 把现有账本传进来）
     */
    fun wanted(live: List<Item>, ahead: Int, now: Long, known: Set<String> = emptySet()): List<Item> {
        val a = saneAhead(ahead)
        return live
            .map {
                it.copy(
                    bookingId = it.bookingId.trim(),
                    aheadMinutes = a,
                    endAheadMinutes = saneEndAhead(it.endAheadMinutes)
                )
            }
            .filter { it.bookingId.isNotEmpty() }
            .filter { triggerAt(it) > now || endTriggerAt(it) > now || it.bookingId in known }
            .distinctBy { it.bookingId }
            .sortedWith(compareBy({ it.startAt }, { it.bookingId }))
    }

    /**
     * requestCode 的稳定算法：FNV-1a 32 位哈希，最后 `and 0x7FFFFFFF` 保证非负。
     *
     * 与 [com.haut.assistant.reminder.ReminderPlan.requestCodeOf] 同一套（同源同算法，
     * 但**账本各自独立**，所以同一个字符串在两边的号一样也无所谓）。为什么不用
     * `String.hashCode()`：它没有跨版本承诺，而且负数 requestCode 在部分厂商 ROM 上
     * `AlarmManager` 行为不一致（有的干脆不响）。纯函数哈希的代价是同号必然稳定、
     * 不同预约编号有小概率撞码 —— 真撞了由 [schedule] 记一条日志并少排一条，不静默。
     */
    fun requestCodeOf(bookingId: String): Int {
        var hash = 0x811C9DC5.toInt()
        val bytes = bookingId.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    /**
     * 结束提醒的 requestCode：与 [requestCodeOf] **必须不同**（同一个预约编号的两条闹钟
     * 如果共用一个号，后一条会把前一条的 `PendingIntent` 顶掉，用户以为两次提醒都排上了）。
     *
     * 算法与 [requestCodeOf] 是同一套 FNV-1a（32 位、最后 `and 0x7FFFFFFF` 保证非负），
     * 只是**先在编号前面走一遍前缀 `end:` 的字节**，再走编号本身 —— 同一个编号喂进去的两串
     * 字节不同，算出来的两个号也就是两个不同的哈希值。前缀**不许改**：撤结束闹钟时要按同一个号
     * 去 `FLAG_NO_CREATE` 找那个 `PendingIntent`，改了号就等于把已经排进系统里的那一条
     * 永远留在了系统里（用户关掉结束提醒也撤不掉它）。
     *
     * 为什么不用 [requestCodeOf] 加一：那正是**另一个预约编号的开始码**（编号多是流水号，
     * 加一就撞上下一个编号），两条闹钟会顶在一起，而且这种撞法是必然发生的。
     * 换一个前缀只剩哈希自带的小概率碰撞，真撞上由 [schedule] 记一条日志并少排一条，不静默。
     */
    fun endRequestCodeOf(bookingId: String): Int {
        var hash = 0x811C9DC5.toInt()
        val bytes = END_PREFIX.toByteArray(Charsets.UTF_8) + bookingId.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    /**
     * 通知标题，形如「快到点了：五层中区 01桌 A座」。
     * 座位名是空白时用「座位」顶上，**不编一个具体座位**。
     */
    fun titleOf(item: Item): String {
        val name = item.seatName.trim().ifEmpty { "座位" }
        return "快到点了：$name"
    }

    /**
     * 通知正文，形如「还有 14 分钟就到你约的座位了。到了记得去「云上工大」签到，
     * 不签到平台会把座位收回去。」
     *
     * 两句都是实话：① 「还剩多久」由 [Item.startAt] 与 [now] 现算，不是把 aheadMinutes
     * 抄一遍 —— 闹钟晚了几分钟响，说的也仍然是真话；② 签到**只能在「云上工大」做**，
     * 本工程的图书馆接口没有签到这条路，所以这里不写成「点通知去签到」。
     */
    fun textOf(item: Item, now: Long): String {
        val minutes = (item.startAt - now) / MINUTE_MS
        return "${remainingText(minutes)}就到你约的座位了。" +
            "到了记得去「云上工大」签到，不签到平台会把座位收回去。"
    }

    /**
     * 结束提醒的通知标题，形如「快结束了：五层中区 01桌 B座」。
     * 座位名空白时回落到「座位」，与 [titleOf] 同一个口径（不编一个具体座位）。
     */
    fun endTitleOf(item: Item): String {
        val name = item.seatName.trim().ifEmpty { "座位" }
        return "快结束了：$name"
    }

    /**
     * 结束提醒的通知正文，形如「还有 12 分钟就到点了。走之前把东西带走；这个座位到点后
     * 平台会自己释放，需要签退的话现在去「云上工大」签。」
     *
     * 三句都是实话：① 「还剩多久」由 [Item.endAt] 与 [now] 现算，不是把
     * [Item.endAheadMinutes] 抄一遍（同 [textOf] 的道理，闹钟晚响几分钟说的也仍然是真话）；
     * ② 到点之后座位是**平台**收回去的，本应用一个接口都没调；③ 签退**只能在
     * 「云上工大」做**（本工程的图书馆接口没有签到签退这条路），所以只敢说
     * 「需要签退的话现在去云上工大签」，绝不写成「已经帮你签退」。
     */
    fun endTextOf(item: Item, now: Long): String {
        val minutes = (item.endAt - now) / MINUTE_MS
        return "${remainingText(minutes)}就到点了。" +
            "走之前把东西带走；这个座位到点后平台会自己释放，需要签退的话现在去「云上工大」签。"
    }

    /**
     * 通知正文里「还有多久」那一段。只陈述事实，不带命令口吻
     * （无障碍读屏会把命令式的话念得很紧张）。形状照
     * [com.haut.assistant.reminder.ReminderPlan.remainingText]，只是这里算出来的是 Long。
     */
    fun remainingText(minutes: Long): String = when {
        minutes > 0L -> "还有 $minutes 分钟"
        minutes == 0L -> "马上"
        else -> "已经过了 ${-minutes} 分钟"
    }

    // ---------------------------------------------------------------- 读写账本

    /**
     * 账本里**还没开始**的那些预约，按开始时刻升序。界面照着它排「接下来要提醒的几条」。
     *
     * 只是过滤，不改账本 —— 真正把过期条目清掉的是 [syncNow]。
     */
    fun read(ctx: Context): List<Item> = upcoming(readAll(ctx), System.currentTimeMillis())

    /**
     * 按预约编号在账本里找那一条，**不按时间过滤**。
     *
     * 给 [SeatReminderReceiver] 用：闹钟迟到几分钟时开始时刻可能已经过去，走 [read]
     * 会「找不到这条」而把一条本该发的提醒悄悄吞掉；这里只看账本里还有没有它。
     */
    fun find(ctx: Context, bookingId: String): Item? {
        val id = bookingId.trim()
        if (id.isEmpty()) return null
        return readAll(ctx).firstOrNull { it.bookingId == id }
    }

    /**
     * 记下一条预约（同一个 [Item.bookingId] 覆盖旧的那条），然后把闹钟整体重排一遍。
     *
     * 两个提前量都在这里过一遍（[saneAhead] / [saneEndAhead]）再落账：界面传进来的 0 或 999
     * 会被夹成合法数字，免得账本里躺着一个排不出闹钟的数字。
     *
     * **注意 [Item.endAheadMinutes] 的 0 是「这条不排结束提醒」**（[saneEndAhead] 的原话），
     * 所以调用方想用上偏好里的全局值，就得自己填 `endAheadMinutes = endAheadMinutes(ctx)`。
     *
     * 覆盖同一条时顺手清掉「开始那一次已经响过」的记号（见 [consumeStart]）：重新约上、
     * 或改了开始时刻，就该从头提醒一次；不清的话那个记号会让开始提醒再也排不上。
     */
    fun put(ctx: Context, item: Item) {
        val app = ctx.applicationContext
        val bookingId = item.bookingId.trim()
        if (bookingId.isEmpty()) {
            Log.w(TAG, "预约编号是空的，这一条既不记账也不排闹钟")
            return
        }
        val sane = item.copy(
            bookingId = bookingId,
            aheadMinutes = saneAhead(item.aheadMinutes),
            endAheadMinutes = saneEndAhead(item.endAheadMinutes)
        )
        val rest = readAll(app).filterNot { it.bookingId == bookingId }
        saveAll(app, rest + sane)
        saveStarted(app, readStarted(app) - requestCodeOf(bookingId))
        schedule(app)
    }

    /**
     * 摘掉一条预约并撤掉它的**两个**闹钟（开始与结束），然后把剩下的整体重排一遍。
     * 用户主动取消预约、或结束提醒已经发出去之后走这里（[SeatReminderReceiver] 发完就调它）。
     *
     * 为什么两类都撤：[SeatReminderReceiver] 收到开始那一响时**不摘账本**（结束提醒还得响），
     * 所以「这条预约没了」只能靠撤闹钟真撤干净。只撤开始那一个，结束闹钟会留在系统里，
     * 到点还是会响一条说不清来路的通知。
     */
    fun remove(ctx: Context, bookingId: String) {
        val app = ctx.applicationContext
        val id = bookingId.trim()
        if (id.isEmpty()) return
        saveAll(app, readAll(app).filterNot { it.bookingId == id })
        cancelOne(app, requestCodeOf(id))
        cancelOne(app, endRequestCodeOf(id))
        saveStarted(app, readStarted(app) - requestCodeOf(id))
        schedule(app)
    }

    /**
     * 记下「这条预约的开始提醒已经响过了」，由 [SeatReminderReceiver] 在发出「快到点了」
     * 之后立刻调。
     *
     * 为什么要这么一个记号：开始那一响**不能整条摘掉**（结束提醒还得响），可账本里留着它，
     * [sync] 下一次对齐时会按 `known` 把它原样留下，[schedule] 又以一个过去的 [triggerAt]
     * 把它重新排上 —— `AlarmManager` 立刻再响一次，用户每进一次「我的」就多收一条重复通知。
     * 所以记住「这条的开始码已经消费过」，[schedule] 见到记号就不再排它。
     *
     * 只做两件小事，账本内容一个字不动（结束那两栏还要留给结束提醒）：
     * 撤掉开始那个闹钟，并把这个号从账上摘掉（格式见 [readPendingCodes]）。
     */
    fun consumeStart(ctx: Context, bookingId: String) {
        val app = ctx.applicationContext
        val id = bookingId.trim()
        if (id.isEmpty()) return
        val code = requestCodeOf(id)
        cancelOne(app, code)
        saveStarted(app, readStarted(app) + code)
        val slots = readPendingCodes(app)
        if (slots.any { it.kind == KIND_START && it.code == code }) {
            savePendingCodes(app, slots.filterNot { it.kind == KIND_START && it.code == code })
        }
    }

    /**
     * 按账本重排全部闹钟：**先撤掉账上记着的全部旧闹钟，再排未来那些**。
     * 撤与排都是幂等的，可以随时调用（[put]、[remove]、[syncNow] 都走它）。
     *
     * 一条预约最多排两个闹钟：开始前一个（[triggerAt]）、结束前一个（[endTriggerAt]）。
     * 三类不排的：① 开始时刻已经过去的；② [endTriggerAt] 回 0 的（那是「这一条不知道结束
     * 时刻」或「用户把结束提醒关了」，两件都写明不排）；③ 开始那一次已经响过的（见 [consumeStart]）。
     *
     * 到点时刻已经过去、但预约还没开始的条目**照样排**：`AlarmManager` 对过去的时刻
     * 会立刻响一次，而那时候正文说的是真话（确实还剩几分钟）—— 用户刚约上就收到提醒，
     * 比「因为提前量比剩下的时间还长，干脆一声不吭」要好。
     *
     * 同类提醒之间撞成同一个 requestCode 时只排先到的那一条：两条闹钟会共用同一个
     * `PendingIntent`，后一条把前一条顶掉，用户却以为两条都排上了。**开始与结束各用一个
     * 集合**，因为两套哈希本来就不相交（见 [endRequestCodeOf]）。
     */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val cancelled = cancelPending(app)
        val now = System.currentTimeMillis()
        val started = readStarted(app)
        val armed = ArrayList<Slot>()
        val seenStart = HashSet<Int>()
        val seenEnd = HashSet<Int>()
        val keptStarted = HashSet<Int>()
        var startCount = 0
        var endCount = 0
        var exact = true
        for (item in readAll(app)) {
            // 开始那一条：开始时刻已经过去的不排，已经响过一次的也不排。
            if (item.startAt > now) {
                val code = requestCodeOf(item.bookingId)
                if (code in started) {
                    keptStarted.add(code)
                } else if (seenStart.add(code)) {
                    val arming = arm(app, item, code, KIND_START)
                    if (arming.armed) {
                        armed.add(Slot(KIND_START, code))
                        startCount += 1
                        if (!arming.exact) exact = false
                    } else {
                        Log.w(
                            TAG,
                            "预约 ${item.bookingId}（${item.seatName}）的开始提醒没能排上（系统拒绝了）"
                        )
                    }
                } else {
                    Log.w(TAG, collision(item.bookingId, code))
                }
            }
            // 结束那一条：endTriggerAt 回 0 就是「这条不排结束提醒」，已经过去的不排。
            val at = endTriggerAt(item)
            if (at > now) {
                val code = endRequestCodeOf(item.bookingId)
                if (seenEnd.add(code)) {
                    val arming = arm(app, item, code, KIND_END)
                    if (arming.armed) {
                        armed.add(Slot(KIND_END, code))
                        endCount += 1
                        if (!arming.exact) exact = false
                    } else {
                        Log.w(
                            TAG,
                            "预约 ${item.bookingId}（${item.seatName}）的结束提醒没能排上（系统拒绝了）"
                        )
                    }
                } else {
                    Log.w(TAG, collision(item.bookingId, code))
                }
            }
        }
        savePendingCodes(app, armed)
        // 清理记号：开始时刻已过去、或已经不在账本里的那些不必再留（不然偏好里越攒越长）。
        val keep = started.intersect(keptStarted)
        if (keep.size != started.size) saveStarted(app, keep)
        Log.i(
            TAG,
            "座位预约提醒重排完成：开始 $startCount 条、结束 $endCount 条，撤了 $cancelled 条，" +
                "精确闹钟 = $exact"
        )
    }

    /** 同类提醒两条算出了同一个编号时的统一说明：少排一条，但要在日志里说清是哪一条。 */
    private fun collision(bookingId: String, code: Int): String =
        "预约 $bookingId 的提醒编号（$code）跟前面那一条算出来是同一个，" +
            "两条闹钟会互相覆盖，所以只排了先到的那一条"

    /**
     * 开机 / 应用更新之后的重排入口：读账本 -> 清掉**两次提醒都已经过去**的 -> [schedule]。
     *
     * 清账只在这一处做（[read] 只过滤、不改账本）：过期条目留着不会再响，但每次
     * [put] / [remove] 都要把它重新读一遍，攒多了纯属浪费。
     *
     * 「开始过了、结束还在将来」的那一条**不清**：结束提醒还等着响（与 [wanted] 同一条判据）。
     *
     * 同步执行（读偏好 + 几次 AlarmManager 调用，都很便宜），**调用方负责把它放到
     * 非主线程上**（开机重排走的就是 ReminderBoot 的 IO 协程）。
     */
    fun syncNow(ctx: Context) {
        val app = ctx.applicationContext
        val all = readAll(app)
        val now = System.currentTimeMillis()
        val live = all.filter { it.startAt > now || endTriggerAt(it) > now }
        if (live.size != all.size) saveAll(app, live)
        schedule(app)
    }

    // ------------------------------------------------------- 提前量与「对齐到服务器」

    /** 用户选的提前量（没设过回 [DEFAULT_AHEAD_MINUTES]，存坏了按 [saneAhead] 夹进区间）。 */
    fun aheadMinutes(ctx: Context): Int =
        saneAhead(prefs(ctx).getInt(KEY_AHEAD, DEFAULT_AHEAD_MINUTES))

    /**
     * 改提前量：既记住这个数，也把账本里已有的那几条**按新提前量重排一遍** ——
     * 只存偏好不重排的话，用户把 15 分钟改成 60 分钟之后，已经存在的预约仍按 15 分钟响，
     * 界面却显示 60 分钟，又是一处「说的和做的不一样」。
     */
    fun setAheadMinutes(ctx: Context, minutes: Int) {
        val app = ctx.applicationContext
        val a = saneAhead(minutes)
        prefs(app).edit().putInt(KEY_AHEAD, a).apply()
        val all = readAll(app)
        if (all.isNotEmpty()) {
            saveAll(app, all.map { it.copy(aheadMinutes = a) })
        }
        schedule(app)
    }

    /**
     * 用户选的结束提前量（没设过回 [DEFAULT_END_AHEAD_MINUTES]，存坏了按 [saneEndAhead] 夹）。
     * 回 [END_AHEAD_OFF] 就是「结束提醒关着」。
     */
    fun endAheadMinutes(ctx: Context): Int =
        saneEndAhead(prefs(ctx).getInt(KEY_END_AHEAD, DEFAULT_END_AHEAD_MINUTES))

    /**
     * 改结束提前量：既记住这个数，也把账本里已有的那几条按新值重排一遍（与 [setAheadMinutes]
     * 同一个套路，理由也一样 —— 只存偏好不重排，界面显示 30 分钟而闹钟还按 10 分钟响）。
     *
     * **传 0 是「关掉结束提醒」**，所以要先把已经排出去的结束闹钟真撤掉
     * （[cancelPending] 按 [KIND_END] 过滤）再重排：不撤的话用户明明关掉了，
     * 手机还是会在结束前响一条通知。改回正数不用额外做什么，[schedule] 会按新值重新排上。
     */
    fun setEndAheadMinutes(ctx: Context, minutes: Int) {
        val app = ctx.applicationContext
        val a = saneEndAhead(minutes)
        prefs(app).edit().putInt(KEY_END_AHEAD, a).apply()
        val all = readAll(app)
        if (all.isNotEmpty()) {
            saveAll(app, all.map { it.copy(endAheadMinutes = a) })
        }
        if (a == END_AHEAD_OFF) cancelPending(app, KIND_END)
        schedule(app)
    }

    /**
     * 把账本对齐到「服务器上还活着的那几条预约」（界面拿到 `mybooking` 之后调它）。
     *
     * **账本以服务器为准**：服务器上已经没有的预约（取消掉了、或被平台收回了）在这里被摘掉，
     * 它的闹钟也就跟着撤了；服务器上还在、提醒时刻又没过去的，按当前提前量落账。
     * 返回真正排上闹钟的条数（界面照着报数，不许自己算一个数出来）。
     *
     * 同步执行（读偏好 + 几次 `AlarmManager` 调用），**调用方负责放到非主线程上**。
     */
    fun sync(ctx: Context, live: List<Item>): Int {
        val app = ctx.applicationContext
        val known = readAll(app).map { it.bookingId }.toSet()
        val want = wanted(live, aheadMinutes(app), System.currentTimeMillis(), known)
        saveAll(app, want)
        schedule(app)
        return want.size
    }

    // ---------------------------------------------------------------- 内部实现

    private data class Arming(val armed: Boolean, val exact: Boolean)

    /**
     * 账上记着的一条闹钟：类别（[KIND_START] / [KIND_END]）+ 提醒编号。
     * 撤的时候要能一类一类分得开 —— 用户关掉结束提醒时只撤 [KIND_END] 那一半。
     */
    private data class Slot(val kind: String, val code: Int)

    /**
     * 一条闹钟的落点。extras 里只带预约编号与类别（[EXTRA_KIND]）：整条预约的去处是账本，
     * 不是 Intent。类别必须带上 —— 两条闹钟的编号虽然不同、`PendingIntent` 也是两个，
     * 但接收方只看得到 extras，不给类别就分不出该发哪一条通知。
     */
    private fun pendingIntent(ctx: Context, bookingId: String, code: Int, kind: String): PendingIntent {
        val intent = Intent(ctx, SeatReminderReceiver::class.java).apply {
            putExtra(EXTRA_BOOKING_ID, bookingId)
            putExtra(EXTRA_KIND, kind)
        }
        return PendingIntent.getBroadcast(
            ctx,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 排一条闹钟：开始那一类用 [triggerAt]，结束那一类用 [endTriggerAt]。
     * API 31+ 没给精确闹钟权限时降级，**任何情况都不抛给调用方**。
     */
    private fun arm(ctx: Context, item: Item, code: Int, kind: String): Arming {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am == null) {
            Log.w(TAG, "拿不到 AlarmManager，这一条排不上：${item.bookingId}")
            return Arming(false, false)
        }
        val at = if (kind == KIND_END) endTriggerAt(item) else triggerAt(item)
        val pi = pendingIntent(ctx, item.bookingId, code, kind)
        if (canScheduleExact(am)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return Arming(true, true)
            } catch (e: SecurityException) {
                Log.w(
                    TAG,
                    "系统拒绝了精确闹钟（多半是没给 SCHEDULE_EXACT_ALARM 权限），降级成不精确闹钟：" +
                        "${item.bookingId}",
                    e
                )
            } catch (e: Exception) {
                Log.w(TAG, "setExactAndAllowWhileIdle 失败，改试不精确闹钟：${item.bookingId}", e)
            }
        }
        return try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            Arming(true, false)
        } catch (e: Exception) {
            Log.w(TAG, "闹钟排不上：${item.bookingId}（${e.message}）", e)
            Arming(false, false)
        }
    }

    private fun canScheduleExact(am: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    /** 撤掉单独一条（[remove] 用）。系统里没有这一条时什么都不做。 */
    private fun cancelOne(ctx: Context, code: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            ctx,
            code,
            Intent(ctx, SeatReminderReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        try {
            am.cancel(pi)
            pi.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "撤不掉提醒编号 $code 的闹钟：${e.message}", e)
        }
    }

    /**
     * 撤掉账上记着的闹钟，返回真正撤掉的条数。[kind] 不为空时只撤那一类
     * （用户刚把结束提醒关掉时只撤结束那一半）。
     */
    private fun cancelPending(ctx: Context, kind: String? = null): Int {
        val slots = readPendingCodes(ctx).filter { kind == null || it.kind == kind }
        if (slots.isEmpty()) return 0
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return 0
        var n = 0
        for (slot in slots) {
            // FLAG_NO_CREATE：系统里没有这一条就回 null，不会顺手新建一个空闹钟。
            // 比对的只是组件与 action/filterEquals，extras 不参与，所以这里不必重放 extras。
            val pi = PendingIntent.getBroadcast(
                ctx,
                slot.code,
                Intent(ctx, SeatReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi == null) continue
            try {
                am.cancel(pi)
                pi.cancel()
                n += 1
            } catch (e: Exception) {
                Log.w(TAG, "撤不掉提醒编号 ${slot.code} 的闹钟：${e.message}", e)
            }
        }
        return n
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun readAll(ctx: Context): List<Item> =
        parse(prefs(ctx).getString(KEY_ITEMS, "") ?: "")

    private fun saveAll(ctx: Context, list: List<Item>) {
        prefs(ctx).edit().putString(KEY_ITEMS, encode(list)).apply()
    }

    /**
     * 账上记着的闹钟清单。**格式是一个逗号分隔的串，每一项 = 类别字母 + 十进制编号**：
     * `s123` 是开始那一条、`e456` 是结束那一条，例如 `s123,e456,s789`。
     *
     * 为什么这些数字要与账本（[KEY_ITEMS]）分开记：账本记的是**该提醒什么**，这里记的是
     * **系统里真排上了什么** —— 被系统拒绝的那几条不在里面，撤的时候就不会去撤一个
     * 根本不存在的闹钟。
     *
     * 认不出的项一律丢掉（与 [parse] 一个口径：写坏一项不能把其余几条闹钟也连带撤不掉）。
     * **没有类别字母的裸数字按 [KIND_START] 收下**：那是这一版之前的格式，升级上来的用户
     * 账上记的就是光秃秃的编号，而那些正是开始闹钟。
     */
    private fun readPendingCodes(ctx: Context): List<Slot> {
        val raw = prefs(ctx).getString(KEY_PENDING_CODES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Slot>()
        for (piece in raw.split(',')) {
            val text = piece.trim()
            if (text.isEmpty()) continue
            val head = text[0]
            if (head == 'e' || head == 's') {
                val code = text.substring(1).toIntOrNull() ?: continue
                out.add(Slot(if (head == 'e') KIND_END else KIND_START, code))
            } else {
                val code = text.toIntOrNull() ?: continue
                out.add(Slot(KIND_START, code))
            }
        }
        return out
    }

    private fun savePendingCodes(ctx: Context, slots: List<Slot>) {
        val text = slots.joinToString(",") { (if (it.kind == KIND_END) "e" else "s") + it.code }
        prefs(ctx).edit().putString(KEY_PENDING_CODES, text).apply()
    }

    /**
     * 「开始那一次已经响过」的提醒编号集合（逗号分隔的十进制编号，见 [consumeStart]）。
     * 认不出的丢掉：多留一个会让某条开始提醒不再排，丢一个则可能重复响一次；
     * 两者都不好，但**重复响一次用户点掉就完事，永远不响则没法补救**，所以丢。
     */
    private fun readStarted(ctx: Context): Set<Int> {
        val raw = prefs(ctx).getString(KEY_STARTED, "") ?: ""
        if (raw.isBlank()) return emptySet()
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    }

    private fun saveStarted(ctx: Context, codes: Set<Int>) {
        prefs(ctx).edit().putString(KEY_STARTED, codes.joinToString(",")).apply()
    }
}
