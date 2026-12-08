package com.haut.assistant.assistant

import com.haut.assistant.lib.BookingClock
import com.haut.assistant.lib.BookingKind

/**
 * 「到点没来就取消」的判据与文案（**纯逻辑，零 android import**，JVM 单测里跑得动）。
 *
 * ## 这是什么
 * 用户开了这一档之后，[BookAlarm] 会排一条闹钟；到点那一刻 [BookRunner.autoCancel] 拿这一层
 * 算出来的 [Decision] 决定动不动手。这一层只管**判据与怎么说**，不联网、不排闹钟、不写偏好。
 *
 * ## 这一档是什么意思（2026-10-15 这一批改了口径）
 * 原来是「**开始后** N 分钟没来就取消」，现在是「**离违约还剩** N 分钟就取消」。
 * 两个口径在平台上不是一回事：平台给的是「**开始后 65 分钟内没签到就记一次违约**」
 * （[BookingClock.GRACE_MINUTES]）。用户要的是后一种 —— 他不关心自己迟到多久，
 * 他关心的是**别白记一次违约**，所以这一档现在说的是「提前多久动手」，越靠后越晚取消。
 *
 * 于是 [cancelAt] 的公式也跟着倒过来了（见它自己的 KDoc）：`开始 + (65 - N) 分钟`。
 *
 * ## [CHOICES] 为什么从 1 / 5 / 10 换成 5 / 10 / 30
 * 老的三档是「开始后多久」的意思，1 分钟那一档尤其不成立：**开始后 1 分钟就取消**，
 * 用户只要走慢一点就白丢了座位，而 65 分钟的宽限期根本还没用上。改成「提前多久」之后：
 *   · `5`  —— 离违约只剩 5 分钟，已经没多少余地了，早一点收手（**最保守**的那一档，
 *     也正是原来那个「5 分钟」在用户心里的意思）；
 *   · `10` —— 留一点缓冲，够从门口走到座位；
 *   · `30` —— 用掉半个宽限期，给「路上堵了、还没到」留出时间。
 * 三档都**比 65 分钟早**，也就是说这一档永远是「比平台更早动手」，不会出现
 * 「离违约还剩 70 分钟就把座位退了」这种把自己坑了的事。
 *
 * ## 三种结论，一个都不许猜
 * [Decision] 只有三种，每一种都对应一句能对用户说清的话：
 *   · [Decision.CANCEL] —— 状态**明确是「已预约」**（[BookingKind.Kind.BOOKED]，也就是状态码 `1`）
 *     且已经过了动手时刻。**只有这一种才会真去取消**。
 *   · [Decision.WAIT] —— 状态仍是「已预约」，但还没到动手时刻。调用方据此重排一次闹钟。
 *   · [Decision.SKIP] —— 这一条现在不该由我们动。三种情形：用户把这个功能关着（`minutes <= 0`）、
 *     状态已经不是「已预约」（人到了、或者这条已经收场）、状态认不出。
 *
 * **判据复用 [BookingKind.kindOf]，不另抄一张状态码表**：同一份状态码在同一个工程里只该有
 * 一处解释，抄第二张的后果是「我的预约」那一页说「已签到」、这里却还去把人家的座位取消掉。
 *
 * ## 为什么「已签到 / 临时离开 / 已返回」也是 SKIP
 * 那三个码说明**人已经到了**（签到过、或者中途出去又回来了）。这时候去取消，是把一个正在用的
 * 座位从人屁股底下撤掉 —— 比「没取消」坏得多。已取消 / 已签退 / 已违约则已经收场，
 * 再去取消一次只会拿到平台的一句拒绝。
 *
 * ## 文案里的冒号
 * 这个工程有一条硬约定：**给用户看的说明句里不写冒号**（半角与全角都不写），否则详情页会按
 * 冒号切出一个假栏目。本文件那几个文案函数一个冒号都不加（[countdownText] 除外 ——
 * 它写出来的 `38:05` 是**值本身**，不是说明句的冒号；单测断言前先把 `数字:数字` 抠掉）。
 */
object BookWatch {

    /**
     * 设置页里可选的三档（分钟）。这一档说的是「**离违约还剩**多少分钟就动手」，
     * 不是「开始后多少分钟」（见类头）。**`0` 不在这里**，它是「关着」那个档位，
     * 由偏好（`Prefs.autoCancelMinutes`，0..60）与 [wanted] 分别表达。
     *
     * 顺序从小到大就是界面上的排列顺序，只在这里定一份 —— 界面别再抄一遍（抄了迟早分叉）。
     */
    val CHOICES: List<Int> = listOf(5, 10, 30)

    /**
     * 把偏好里读出来的分钟数收进「能用」的取值。
     *
     * 口径（**越界不丢功能、只挪数字**，与 [BookPlan.saneHour]、`SeatReminder.saneAhead` 同一个取舍）：
     *   · `0` 与负数一律回 `0` = 关着。负数不是「更早取消」，它只会算出一个在过去或者
     *     在开始之前的时刻；
     *   · [CHOICES] 里的一档原样回（`5` / `10` / `30`）；
     *   · 别的正数（偏好被人手改过、以后加了档位又退回老版本、老版本写下的 1）：
     *     **取 [CHOICES] 里最接近的一档**，差值相同时取**小的那一档**
     *     （提前量小 = 更晚动手 = 更接近平台那条线，宁可晚一点也别把座位白退掉）；
     *   · 只有 [CHOICES] 为空这类不可能的情形，才回 `0`。
     *
     * 为什么要留这一层：老版本（这一批之前）存进偏好的是 1 / 5 / 10，语义完全不同。
     * 读回来必须收成新三档里的一档，不然一个 `1` 会被当成「离违约还剩 1 分钟」——
     * 那一条闹钟实际上排在开始后 64 分钟，用户看到的却是另一个意思。
     */
    fun wanted(minutes: Int): Int {
        if (minutes <= 0) return 0
        if (CHOICES.contains(minutes)) return minutes
        var best = 0
        var bestGap = Int.MAX_VALUE
        for (choice in CHOICES) {
            val gap = if (choice >= minutes) choice - minutes else minutes - choice
            if (gap < bestGap) {
                best = choice
                bestGap = gap
            }
        }
        return best
    }

    /**
     * 这一刻该拿这一条预约怎么办。
     *
     * [WAIT] 与 [CANCEL] 的分界是**闭区间**：`now` 正好等于 [cancelAt] 那一刻算 [CANCEL]
     * （与 `SeatReminder` 的 `startAt > now` 那条边界是同一类约定 —— 到点那一下就该动手，
     * 判成 WAIT 会让闹钟重排到同一个时刻、原地打转）。
     */
    enum class Decision { WAIT, CANCEL, SKIP }

    /**
     * 这一刻该拿这一条预约怎么办。
     *
     * 顺序是刻意的：**先看用户开没开**（关着就是 [Decision.SKIP]，不是错误，也不该发通知），
     * 再看状态（不是「已预约」一律 [Decision.SKIP]），最后才比时刻。写成别的顺序会出现
     * 「功能关着、却因为状态认不出而报错」这种莫名其妙的结果。
     *
     * @param status 平台给的状态码（`bookingStatus`，如 `1` / `5` / `1000`）。**带空白也认**
     *   （[BookingKind.kindOf] 会先 trim）
     * @param startAt 这条预约的开始时刻（epoch 毫秒）
     * @param now 现在（epoch 毫秒）
     * @param minutes 用户选的分钟数，原样传进来即可（内部先过 [wanted]）
     * @return 恰好是 [Decision] 三种之一，**没有第四种**、也不抛异常
     */
    fun decide(status: String, startAt: Long, now: Long, minutes: Int): Decision {
        val want = wanted(minutes)
        if (want <= 0) return Decision.SKIP
        if (BookingKind.kindOf(status) != BookingKind.Kind.BOOKED) return Decision.SKIP
        return if (now >= cancelAt(startAt, want)) Decision.CANCEL else Decision.WAIT
    }

    /**
     * 该在什么时刻动手取消：**违约时刻减去这一档分钟数** =
     * `startAt + (65 - minutes) * 60000`（公式的唯一出处是 [BookingClock.violationAt]）。
     *
     * 三个例子（`minutes = 5`）：开始时刻 19:55 → 违约时刻 21:00 → 动手时刻 20:55。
     * `minutes = 30` 时动手时刻是 20:30，`minutes = 10` 时是 20:50。
     *
     * **`minutes` 不是 [CHOICES] 里的一档（0、负数、或者一个认不出的正数被 [wanted] 收掉之后
     * 仍是 0）时回 `0`**，意思是「这一条不排自动取消」。回 `0` 而不是「现在」，与
     * [BookPlan.renewPlan] 回 `null` 是同一个道理：`0` 是一个**合法的 epoch 毫秒**（1970 年），
     * 调用方拿到它去排闹钟就会立刻响一条谁也不认识的取消通知。空值只有一个意思 ——
     * 这一条没有要排的东西。**也就是说 `minutes <= 0` 时这个函数的返回值调用方必须当「不排」看。**
     *
     * 开始时刻不是正数（不知道 / 读不出来）时也回 `0`：不知道从哪儿起算，就不该瞎猜一个时刻。
     *
     * 返回的时刻**一定在开始时刻之后**（`minutes` 最大 30 < 宽限 65），也就是说这一档永远是
     * 「约上之后还在用的时候才动手」，不会出现「还没开始就被取消」。
     *
     * @return 严格大于 `startAt` 的时刻；不该排的时候回 `0`
     */
    fun cancelAt(startAt: Long, minutes: Int): Long {
        val want = wanted(minutes)
        if (want <= 0) return 0L
        if (startAt <= 0L) return 0L
        return BookingClock.violationAt(startAt) - want.toLong() * BookingClock.MINUTE_MS
    }

    /**
     * 距离违约还有多少毫秒（`开始 + 65 分钟 - 现在`，**可能是负数**）。
     *
     * 算术全在 [BookingClock.minutesToViolation] 里（那一层还有倒计时的写法与文案），
     * 这里留一个同名的门面：设置页的状态行、通知正文、卡片上的倒计时说的必须是同一个数，
     * 各写一份迟早分叉。开始时刻读不出来时回 `0`（含义是「算不出来」）。
     */
    fun minutesToViolation(startAt: Long, now: Long): Long =
        BookingClock.minutesToViolation(startAt, now)

    /**
     * 把「还剩多少毫秒」写成倒计时（**分:秒**，超过一小时带上小时，过期写「已经违约」）。
     * 实现在 [BookingClock.countdownText]（那一层有完整的分支说明与用例）。
     */
    fun countdownText(ms: Long): String = BookingClock.countdownText(ms)

    /**
     * 自动取消的**理由**那一句（通知正文与设置页状态行共用）。
     *
     * 口径是新的：「**离违约还剩几分钟时就替你取消**」。已经过期时说「已经违约了」，
     * 不假装我们替用户取消了什么。实现在 [BookingClock.cancelReasonText]。
     *
     * @param seat 座位名（空白时回落成「这个座位」）
     * @param ms 此刻离违约还有多少毫秒（[minutesToViolation] 算出来的那个数）
     * @param fallbackMinutes 不足一分钟（但还是正数）时顶上用的分钟数
     */
    fun cancelReasonText(seat: String, ms: Long, fallbackMinutes: Int): String =
        BookingClock.cancelReasonText(seat, ms, fallbackMinutes)

    /**
     * [Decision.SKIP] 时给用户的一句实话（界面上的小字用它）。
     *
     * 三种情形各说各的，**绝不把它们都说成「已取消」或者「跳过」**：
     *   · 功能关着 —— 说清这是「关着」，并告诉用户去哪儿打开（设置里）；
     *   · 状态认不出 —— 说「认不出」，不猜它是哪一种（猜错的后果是真去取消了一个还有效的座位）；
     *   · 别的情形（人到了、或者已经收场）—— 用 [BookingKind.label] 说出**是哪一种**状态，
     *     并说明「只有已预约才取消」。
     *
     * @param status 平台的状态码原文
     * @param minutes 用户选的分钟数
     */
    fun skipReason(status: String, minutes: Int): String {
        val want = wanted(minutes)
        if (want <= 0) return "自动取消关着，这一条不用管（在设置里可以打开）"
        val kind = BookingKind.kindOf(status)
        if (kind == BookingKind.Kind.UNKNOWN) return "这一条的状态认不出，就不动它"
        return "这一条的状态是「${BookingKind.label(kind)}」，只有已预约才取消"
    }

    /**
     * 取消通知的标题，形如「快到违约了，替你取消了 05桌 B（还剩 5 分钟）」
     * 或者（那一档读不出来时）「快到违约了，替你取消了 05桌 B（这一档读不出来）」。
     *
     * 括号里那个「还剩 N 分钟」说的是**用户自己设的那一档**（过 [wanted] 之后的值），
     * 不是「这一刻离违约的真实间隔」—— 后者是调用方那一刻才知道的事，由
     * [cancelReasonText] 负责（它拿得到现在的时刻）。
     *
     * 座位名是空白时回落到「这个座位」（与 `SeatReminder.titleOf` 同一个口径），
     * **不编一个具体座位** —— 用户拿着一个假座位名去判断自己有没有被取消，比少一句话坏得多。
     */
    fun cancelNotice(seat: String, minutes: Int): String {
        val name = seat.trim().ifEmpty { "这个座位" }
        val want = wanted(minutes)
        val tail = if (want <= 0) "这一档读不出来" else "还剩 $want 分钟"
        return "快到违约了，替你取消了 $name（$tail）"
    }

    /**
     * 取消通知的正文，形如「05桌 B 一直没人签到，按你设的规矩让平台把它收回了。
     * 还要用就再约一次。」
     *
     * 两句都是实话：① 座位是**平台**按它自己的规矩收回的（我们只是把取消请求发出去），
     * 所以这里不写成「我们收走了你的座位」；② 「还要用就再约一次」是用户接下来唯一要做的事。
     * 座位名空白时用「这个座位」顶上（同 [cancelNotice]）。
     */
    fun cancelBody(seat: String): String {
        val name = seat.trim().ifEmpty { "这个座位" }
        return "$name 一直没人签到，按你设的规矩让平台把它收回了。还要用就再约一次。"
    }
}
