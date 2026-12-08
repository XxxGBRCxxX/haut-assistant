package com.haut.assistant.lib

import java.util.Calendar
import java.util.TimeZone

/**
 * 预约的「倒计时 / 违约 / 封禁提示」这一层（**纯逻辑，零 android import**，JVM 单测里跑得动）。
 *
 * ## 为什么单独一层
 * 「我的」那一页现在有四件事都要用同一份算术：
 *   ① 卡片上那个**每秒都在走**的「距离违约还剩 38:05」；
 *   ② 距离违约还有多久（自动取消的闹钟按它排，见 [BookWatch.cancelAt]）；
 *   ③ 这一页的记录里有几次违约；
 *   ④ 到三次时那句封禁提示。
 * 这四样的判据只要抄第二份就一定会分叉（一边说 65 分钟、一边说 60 分钟这种事），
 * 所以算术与文案全在这里，[BookWatch] 只留「该不该动手」的三态判断。
 *
 * ## 平台的规矩（`_work/lib/SIGN_NOTES.md` 与关于页逐字一致）
 * **预约开始后 65 分钟内没签到，平台记一次违约**（[GRACE_MINUTES]）。
 * 本页只做两件事：把「还剩多久」算准、把「有几次」数准。**封没封号只有平台知道**，
 * 所以 [banText] 一律写成「平台会封禁 3 天，以平台为准」——我们不替平台下结论。
 *
 * ## 时刻一律按东八区理解
 * 平台给的是墙上时间（`2026-10-15 19:55:00`，没有时区标记），座位在国内，所以它写的
 * 「19:55」永远是中国的 19:55（与 `SeatReminder.startAtOf`、`SeatWindow` 同一个口径）。
 * 用 `java.util.Calendar` 换算，**不用 `java.time`**（minSdk 24 上要靠脱糖，为一个换算不值当）。
 *
 * ## 给用户看的说明句里不写冒号
 * 工程硬约定：说明句里不许出现半角或全角冒号（详情页会按冒号切栏目）。本文件的文案函数
 * 一个冒号都不加；[countdownText] 里的 `38:05` 是**时间值本身**，不是说明句的冒号
 * （单测断言前先把 `数字:数字` 抠掉）。
 */
object BookingClock {

    /** 一分钟的毫秒数。 */
    const val MINUTE_MS: Long = 60_000L

    /** 一小时的毫秒数（[countdownText] 判断要不要写小时用）。 */
    private const val HOUR_MS: Long = 3_600_000L

    /**
     * 平台留的签到宽限：**开始后 65 分钟内不签到就记违约**。
     *
     * 这个数与 [com.haut.assistant.assistant.BookWatch] 那边用的是同一个（自动取消就按它
     * 倒着往前算），改这里就等于把平台规矩也改了 —— 所以两边都不许再各写一个 65。
     */
    const val GRACE_MINUTES: Int = 65

    /** 违约几次会被平台封号（用户 2026-10-15 那一批的原话：到达三次后提示被封禁 3 天）。 */
    const val BAN_AT: Int = 3

    /** 封禁天数。**只用于文案**，我们没有任何办法知道平台真封没封。 */
    const val BAN_DAYS: Int = 3

    /**
     * 这条预约的违约时刻：**开始 + 65 分钟**。开始时刻不知道（不是正数）时回 `0`
     * —— 不知道从哪儿起算就不该瞎猜一个时刻（与 [BookWatch.cancelAt] 同一个取舍）。
     */
    fun violationAt(startAt: Long): Long {
        if (startAt <= 0L) return 0L
        return startAt + GRACE_MINUTES.toLong() * MINUTE_MS
    }

    /**
     * 距离违约还有多少毫秒：`开始 + 65 分钟 - 现在`。**可能是负数**（已经违约了）。
     *
     * 负数照实回，不夹到 0：调用方要能分清「还剩 0 毫秒」与「早就过了」，
     * 前者该显示 `00:00`，后者该显示 [EXPIRED_TEXT]。
     *
     * 开始时刻不知道（不是正数）时回 `0` —— 这一支的含义是「算不出来」，
     * 与「刚好到点」撞在同一个值上；界面**不拿这个 0 当倒计时显示**
     * （它先看开始时刻认不认得出来，见 `LibBookPane` 里那张卡片）。
     */
    fun minutesToViolation(startAt: Long, now: Long): Long {
        val at = violationAt(startAt)
        if (at <= 0L) return 0L
        return at - now
    }

    /** 倒计时过期之后那一句（[countdownText] 与卡片都用它，不许两处各写一份）。 */
    const val EXPIRED_TEXT: String = "已经违约"

    /**
     * 把「还剩多少毫秒」写成倒计时：**分:秒**，**不带小时那一段**。
     *
     *   · `2_285_000`（38 分 5 秒）→ `38:05`
     *   · `3_600_000`（整 60 分）→ `60:00`
     *   · `4_040_000`（67 分 20 秒）→ `67:20`
     *   · 负数 → [EXPIRED_TEXT]（`已经违约`）
     *
     * **为什么超过一小时不写 `01:07:20`**：用户点名要的就是「分:秒」；而且这一格盯的是
     * 「距离违约还剩多久」，最长的档位（平台 65 分钟那条线）也就 65 分钟 —— 多一段小时位
     * 只会让每一秒变动的位置往后挪、读屏软件念出来更长。分钟位补零到两位，
     * 这样秒数变动时前面那两个字符不跳。
     *
     * 秒数**向下取整**（还剩 38 分 5.9 秒时写 `38:05`）：宁可早说一秒，也不要说成还剩
     * 一秒却其实已经过了。方向与平台一致 —— 平台也是到点就记违约。
     */
    fun countdownText(ms: Long): String {
        if (ms < 0L) return EXPIRED_TEXT
        val total = ms / 1000L
        val minutes = total / 60L
        val seconds = total % 60L
        // 分钟可能超过两位（最长 65），`pad` 只补到两位，不会把 65 截掉
        return pad(minutes) + ":" + pad(seconds)
    }

    /**
     * 卡片上那句倒计时的**前半截**（时间串由调用方接在后面）。
     *
     * 状态不同说的不是同一件事，所以分三种（**认不出状态就回空串**，由调用方整段不画）：
     *   · [BookingKind.Kind.BOOKED] 已预约 —— `距离违约还剩`（还没签到，平台 65 分钟后记违约）；
     *   · [BookingKind.Kind.SIGNED] 已签到 / [BookingKind.Kind.LEFT] 临时离开 —— `距离结束还剩`
     *     （人已经在用了，该盯的是这一段时间什么时候用完）；
     *   · 其余（已返回 / 已签退 / 已违约 / 已取消 / 认不出）—— 空串：已经收场或者认不出，
     *     画一个倒计时只会让用户以为还有什么要赶。
     */
    fun countdownLabel(kind: BookingKind.Kind): String = when (kind) {
        BookingKind.Kind.BOOKED -> "距离违约还剩"
        BookingKind.Kind.SIGNED, BookingKind.Kind.LEFT -> "距离结束还剩"
        else -> ""
    }

    /**
     * 这条预约离「违约」还有多少毫秒；开始时刻认不出时回空（`null` = 说不出来）。
     *
     * 与 [minutesToViolation] 的差别：那个是纯算术（回 0 表示算不出来），这个是给界面用的
     * —— **说不出来就什么都不说**，不拿一个 0 去画 `00:00` 骗用户以为马上要违约了。
     */
    fun violationRemainMs(b: SeatJson.Booking, now: Long): Long? {
        val startAt = startAtOf(b.start)
        if (startAt <= 0L) return null
        return minutesToViolation(startAt, now)
    }

    /**
     * 这条预约离「结束」还有多少毫秒；结束时刻认不出时回空（同上，说不出来就不说）。
     */
    fun endRemainMs(b: SeatJson.Booking, now: Long): Long? {
        val endAt = startAtOf(b.end)
        if (endAt <= 0L) return null
        return endAt - now
    }

    /**
     * 卡片上那句「还剩多久」的完整一行（`null` = 这一条现在不该显示倒计时）。
     *
     * @param now 现在（epoch 毫秒）。调用方每秒更新它一次，这一行就跟着每秒变。
     */
    fun countdownLine(b: SeatJson.Booking, now: Long): String? {
        val kind = BookingKind.kindOf(b.status)
        val label = countdownLabel(kind)
        if (label.isEmpty()) return null
        val ms = when (kind) {
            BookingKind.Kind.BOOKED -> violationRemainMs(b, now)
            else -> endRemainMs(b, now)
        } ?: return null
        return "$label ${countdownText(ms)}"
    }

    /**
     * 自动取消的**理由**（通知正文与设置页状态行共用这一句）。
     *
     * 这一版的口径变了：不再是「等了 N 分钟」，而是「**离违约还剩几分钟时就替你取消**」。
     * [ms] 是此刻离违约还有多少毫秒（由调用方现算，见 [BookWatch]），所以闹钟晚响几分钟
     * 说的也仍然是真话 —— 不把用户设的那一档抄一遍。
     *
     * 已经过期（[ms] 不是正数）时说「已经违约了，平台会把它记成一次违约」，
     * **不说「已经替你取消」**：那一刻我们很可能什么都没来得及做。
     */
    fun cancelReasonText(seat: String, ms: Long, fallbackMinutes: Int): String {
        val name = seat.trim().ifEmpty { "这个座位" }
        if (ms <= 0L) return "$name 已经违约了，平台会把它记成一次违约。"
        val left = (ms + MINUTE_MS - 1L) / MINUTE_MS
        val minutes = if (left > 0L) left else fallbackMinutes.toLong()
        return "离违约还剩 $minutes 分钟，先把 $name 取消掉，免得白记一次违约。"
    }

    /**
     * 这一页拿到的记录里有几次违约。
     *
     * 判据**只有一条**：状态码严格等于 `7`（[BookingKind.Kind.VIOLATED] 那一档，
     * 见 `BookingKind` 类头那张表）。不按 [SeatJson.Booking.descr] 里的自由文本猜
     * （平台没给 `descr` 一个枚举约束），也不把「已取消」「已签退」算进来。
     *
     * **这就是「我在这台手机上、这一页记录里数出来的」** —— 平台是分页给的，别的地方
     * （更早的页、空间那一半）还有没有违约，我们不知道，界面上要如实说明这一点。
     */
    fun violationCount(rows: List<SeatJson.Booking>): Int =
        rows.count { BookingKind.kindOf(it.status) == BookingKind.Kind.VIOLATED }

    /**
     * 违约 [count] 次时该说的那句封禁提示；**不到 [BAN_AT] 次时回空串**（没到就不用说）。
     *
     * 措辞是刻意的：`学校平台会把账号封禁 3 天（以平台为准）`——我们**没有任何办法**
     * 知道平台到底封没封（客户端读不到封禁状态），所以只说规则、不替平台宣布结果。
     * 说成「你已经被封禁」就是谎报。
     */
    fun banText(count: Int): String {
        if (count < BAN_AT) return ""
        return "已经 $count 次违约，学校平台会把账号封禁 $BAN_DAYS 天（以平台为准）"
    }

    /**
     * 现在要不要弹那句封禁提示。
     *
     * 两个条件都要满足：**次数到了**（[banText] 非空）**并且这台手机上还没提示过**
     * （[alreadyWarned] 是记在本机偏好里的那位「我已知晓」）。
     * 「到三次就弹一次、点过不再弹」这件事就是这一条判据，别在界面里再写一遍。
     */
    fun shouldWarnBan(count: Int, alreadyWarned: Boolean): Boolean =
        count >= BAN_AT && !alreadyWarned

    /**
     * 「我已知晓」那一颗按钮上的字。与 [shouldWarnBan] 配套，界面上只写它。
     */
    const val BAN_ACK: String = "我已知晓"

    /**
     * 卡片上给用户看的一句状态说明：**这一条是不是正在用的那一条**。
     *
     * 进行中的四种（已预约 / 已签到 / 临时离开 / 已返回）说「正在用的就是这一条」；
     * 其余四种（已签退 / 已违约 / 已取消 / 状态认不出）**如实标注这是最近一次、已经结束**
     * —— 用户要能分清「我现在坐着」和「我上一次坐的是这儿」。
     */
    fun pinNoteOf(kind: BookingKind.Kind): String = when (kind) {
        BookingKind.Kind.BOOKED,
        BookingKind.Kind.SIGNED,
        BookingKind.Kind.LEFT,
        BookingKind.Kind.BACK -> "正在用的就是这一条"
        else -> "这是最近一次（已经结束）"
    }

    /**
     * 卡片里「地点与位置」那一行：**区域 / 楼层 / 馆**（[SeatJson.Booking.where]）
     * 与**座位名 / 房间名**（[SeatJson.Booking.what]）各写一遍，中间用 ` · ` 隔开。
     *
     * 为什么不与 `BookingKind.lineOf` 那样去重（它怕「五层东书库北区 五层东书库北区 01桌 B座」
     * 这种重复）：卡片上这两行是**分开的两行**，一行归一行，重复不刺眼；
     * 而 `lineOf` 是把它们拼成一行，重复就看得出。两样都留空时回空串（调用方整段不画）。
     */
    fun placeLineOf(b: SeatJson.Booking): String {
        val parts = ArrayList<String>(2)
        if (b.where.isNotBlank()) parts.add(b.where.trim())
        if (b.what.isNotBlank()) parts.add(b.what.trim())
        return parts.joinToString(" · ")
    }

    /**
     * 这一页现在该把哪一条预约摆在卡片上。
     *
     * 顺序是刻意的（用户 2026-10-15 的原话）：**先看正在用的那一条**（[inProgress]，
     * 也就是 `mybookingInProgress` 拿回来的那些），**一条都没有时**才退到 [fallback]
     * （`mybooking` 那份清单）里**最近一次已经结束**的那一条。
     *
     * 三条硬规矩：
     *   · [inProgress] 里**按平台给的次序取第一条**（状态认不出的跳过）：这个接口实测就是
     *     「正在用的那几条」，而「哪条算最新」平台自己已经排过一次了 —— 我们拿
     *     [startAtOf] 重排一遍反而会在开始时刻读不出来时把一条真在用的挤掉；
     *   · 只从 [fallback] 里挑**已经结束**的（已预约 / 已签到 / 临时离开 / 已返回这四种
     *     都还占着座位，出现在这里说明「进行中」那一趟没读到，不该拿它冒充「最近一次已经结束」）；
     *   · 认不出状态的那些（`UNKNOWN`）两边都不挑 —— 拿一条我们没看懂的记录当「最近一次预约」
     *     是替用户下结论，比空着坏。
     *
     * [fallback] 那一侧按 [startAtOf] 取最大的；开始时刻读不出来的那几条算 `0`，
     * 所以它们只有在**别的都读不出来**时才会被选中（宁可显示一条时间不明的，
     * 也不要因为一条记录的时间没解析出来就把整张卡片空掉）。
     */
    fun pinnedOf(inProgress: List<SeatJson.Booking>, fallback: List<SeatJson.Booking>): SeatJson.Booking? {
        val live = inProgress.firstOrNull { BookingKind.kindOf(it.status) != BookingKind.Kind.UNKNOWN }
        if (live != null) return live
        return fallback
            .filter {
                when (BookingKind.kindOf(it.status)) {
                    BookingKind.Kind.SIGNED_OUT,
                    BookingKind.Kind.VIOLATED,
                    BookingKind.Kind.CANCELED -> true
                    else -> false
                }
            }
            .maxByOrNull { startAtOf(it.start) }
    }

    /**
     * 平台那种时刻写法（`2026-10-15 19:55:00`、带不带秒都认）→ epoch 毫秒，**按东八区**。
     *
     * 与 `SeatReminder.startAtOf` 逐字同一个口径（那边是排闹钟用的，这边是画倒计时用的），
     * 认不出回 `0`。**为什么不直接调它**：它在 `seat` 包里带着 `AlarmManager` 那一串
     * android import，这一层沾上就再也进不了纯逻辑单测了。两份实现由单测钉着同一个口径
     * （`BookingClockTest` 里那几个固定时刻的毫秒断言）。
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
        val cal = Calendar.getInstance(PLATFORM_ZONE)
        cal.clear()
        cal.set(y, mo - 1, d, h, mi, 0)
        return cal.timeInMillis
    }

    /**
     * 「已经提示过第 3 次违约」那一位，记在**本机偏好**里的键名（值是一个布尔）。
     *
     * 记的是「我已经知晓这条规则」，**不是**「我被封了」—— 封没封只有平台知道，
     * 我们一个字都不替它宣布（见 [banText]）。文件与键的落盘代码在 `ui/lib/LibBookPane.kt`
     * （那一层才许碰 android），这里只留名字，免得界面与单测各写一个串。
     */
    const val BAN_WARNED_PREF: String = "gongda_seat_ban"

    /** [BAN_WARNED_PREF] 文件里那一位的键。 */
    const val BAN_WARNED_KEY: String = "warned"

    /** 平台所在地的时区，见类头「时刻一律按东八区理解」。 */
    private val PLATFORM_ZONE: TimeZone = TimeZone.getTimeZone("GMT+08:00")

    /** 两位十进制（补零）。`38:05` 里的 `05` 就是它写出来的。 */
    private fun pad(n: Long): String = if (n < 10L) "0$n" else n.toString()
}
