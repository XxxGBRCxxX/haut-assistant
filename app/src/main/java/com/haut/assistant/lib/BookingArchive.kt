package com.haut.assistant.lib

import com.haut.assistant.seat.SeatReminder

/**
 * 「已经结束的预约可以在本机删掉记录、也能恢复」的账本（纯逻辑）。
 *
 * ## 这个类是干什么的
 * 平台 `mybooking` 每拉一次都把**全部**历史预约还回来（去年那次没签到的也还在），
 * 用户想眼不见心不烦，就得在**本机**把某些记录收起来。这里只管两件事：
 *   · 哪些 id 被本机收起来了（[parse] / [encode] / [add] / [remove] / [has] / [split]）；
 *   · 什么样的预约**允许**被收起来（[canDelete] / [isActive]）。
 * 界面怎么画、按钮怎么摆不在这里：这个文件自己一行 android import 都没有，
 * 唯一的外部依赖是 [SeatReminder.startAtOf]（它取的也只是 `java.util.Calendar`，
 * 所以 JVM 单测里跑得动）。
 *
 * ## 「已经结束」的判据（唯一一处，别在别处再写第二遍）
 * **状态码 + 结束时刻，两样都要看**：
 *   ① 状态码得**认得出来**（那张表在 [isActive]）：认不出就不给删；
 *   ② `end` 得**解析得出**（走 [SeatReminder.startAtOf]，认不出回 0）：回 0 就不给删；
 *   ③ 结束时刻**到点了或过点了**（`end <= now`），或者状态本身就是收场的那两个。
 *
 * **为什么不能只看状态码**：`1000` 与 `2`（已签到）只说明「签过了」，不说明「用完了」——
 * 上午签的到、晚上才闭馆，这条预约**现在还在进行中**，这时候让它从记录里消失，
 * 用户会以为自己已经没事了，其实是把一条还活着的预约从眼皮底下抹掉。
 * 反过来 `1`（已预约）也可能**早就过期**（当天没去、时段已经过去），
 * 那种要是也不给删，用户就永远清不掉它。所以「还没结束」= 状态还没收场 **且** 还没到结束时刻。
 *
 * 平台自己写的那句 `descr`（实测见过「用户取消预约」「正常签退」）**不参与判据**：
 * 它是一句自由文本、没有枚举约束，拿它当判断依据就是猜。
 *
 * ## 认不出就不给删（宁可不给删）
 * 状态码认不出（`7`、空串、平台以后新加的）、`end` 解析不出（空串、只写 `18:00`、
 * 时间格式变了）—— 一律**不给删**。代价是用户偶尔碰见一条删不掉的记录，
 * 换来的是**绝不会**把还在进行的预约当成结束的删掉。
 * 这个取舍是硬的：漏删看得见（按钮不给点），误删看不见（记录没了，用户以为一切正常）。
 * 同理，[isActive] 对认不出的状态回 **true**（当成「还活着」）—— 兜底方向只有这一个是对的。
 *
 * ## 账本的形状
 * **一行一条 id**，最新的排在最前，上限 [MAX] 条、超了丢最老的。
 * id 是平台给的编号串（不会有空白，更不会有换行），所以一行一条就够，
 * 不必引 JSON：这一层要能在纯 JVM 单测里跑，手写文本最省事。
 */
object BookingArchive {

    /** 账本上限：一条 id 几十字节，200 条以内的偏好文件很小 */
    const val MAX: Int = 200

    /**
     * 平台状态码里**还没收场**的那几个：`1` 已预约、`2` 已签到、`3` 临时离开、
     * `4` 临时离开回来了、`1000` 已签到。与 [SeatJson.Booking.statusText] 用的是同一张表
     * （那边负责说人话，这边只负责分「进行中 / 已收场」两堆）。
     */
    private val LIVE_STATUSES = setOf("1", "2", "3", "4", "1000")

    /** 已经收场的那两个：`5` 已取消、`6` 用完了（正常签退） */
    private val OVER_STATUSES = setOf("5", "6")

    // ---------------------------------------------------------------- 账本的编解码

    /**
     * 收下一个 id 的**唯一一把尺**：去掉前后空白后非空、且中间不含空白
     * （id 是平台给的连续编号串，一行一条；夹着空白的「一行」不是 id，
     * 多半是两行粘在一起、或者界面把整行记录误当成 id 存了）。
     *
     * 认不出回 null。[parse] / [encode] / [add] / [remove] / [has] / [split] **全走它**，
     * 就是为了让 [encode] 写下去的东西 [parse] 一定读得回来：两把尺不一样的话，
     * 会出现「删了、下次进来它又回来了」这种最难查的账。
     */
    private fun clean(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.any { it.isWhitespace() }) return null
        return s
    }

    /** 过一遍 [clean] 并去重，**保持第一次出现的位置**（后续重复的丢掉，不改变排序） */
    private fun normalize(ids: List<String>): List<String> {
        val out = ArrayList<String>(ids.size)
        val seen = HashSet<String>()
        for (raw in ids) {
            val id = clean(raw) ?: continue
            if (seen.add(id)) out.add(id)
        }
        return out
    }

    /**
     * 读回账本。**认不出的行整条丢、空行丢、去重、保持出现顺序**
     * （与 `DownloadDone` 一个口径：认不出不猜）。
     *
     * 「认不出」的判据见 [clean]：空行、只有空白的行、中间夹空白的行。
     * 去重留的是**先出现的那一份**，所以同一批输入算两遍结果完全一样。
     */
    fun parse(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return normalize(raw.split('\n'))
    }

    /**
     * 一行一条 id（id 里不会有换行，平台给的是编号串）；**空列表回空串**。
     *
     * 写出去之前同样过 [clean] 与去重：调用方（界面）随手传进来的空串、重复项
     * 不会落到偏好文件里，也就不会出现「写下去读不回来」的那类账。
     */
    fun encode(ids: List<String>): String = normalize(ids).joinToString("\n")

    // ---------------------------------------------------------------- 增删查

    /**
     * 删掉一条（**最新删的排最前**，超上限丢最老的）。
     * 已经在里面就把它**挪到最前**，不重复。
     *
     * id 认不出（空、夹空白）时原样回一份规整过的账 —— 界面传了一个坏 id 进来时
     * 宁可什么都不记，也不把一行脏数据写进偏好文件。
     */
    fun add(ids: List<String>, id: String): List<String> {
        val v = clean(id) ?: return normalize(ids)
        val rest = normalize(ids).filterNot { it == v }
        return (listOf(v) + rest).take(MAX)
    }

    /** 恢复一条（从里面摘掉），不在里面就原样回。id 认不出时也原样回。 */
    fun remove(ids: List<String>, id: String): List<String> {
        val v = clean(id) ?: return normalize(ids)
        return normalize(ids).filterNot { it == v }
    }

    /** 这一条是不是已经被本机删掉了。id 认不出时一律回 false（当没删过，记录照旧显示）。 */
    fun has(ids: List<String>, id: String): Boolean {
        val v = clean(id) ?: return false
        return normalize(ids).any { it == v }
    }

    // ---------------------------------------------------------------- 能不能删

    /**
     * 这个预约现在能不能「删掉记录」：只有**已经结束的**才让删。
     *
     * 判据三条缺一不可（理由见类头 KDoc）：
     *   ① 状态码认得出来（[isActive] 那张表）；
     *   ② `end` 能解析出时刻（[SeatReminder.startAtOf]，认不出回 0）；
     *   ③ 状态已经收场，**或者**结束时刻已经到了（`end <= now`，与
     *      [SeatReminder.upcoming] 那条 `startAt > now` 的边界口径一致：
     *      正好等于 now 的那一条不算「还没到」）。
     *
     * @param now 现在（epoch 毫秒）。默认取本机时钟；单测里**必须显式传**一个固定值，
     *   否则用例会随真实时间漂 —— 这个默认值只是给界面少写一个参数用的。
     */
    fun canDelete(b: SeatJson.Booking, now: Long = System.currentTimeMillis()): Boolean {
        if (!statusKnown(b.status)) return false
        val end = SeatReminder.startAtOf(b.end)
        if (end <= 0L) return false
        return !isActive(b.status) || end <= now
    }

    /**
     * 这个状态码本身是不是「还没结束」：`1` / `2` / `3` / `4` / `1000` 是，
     * `5`（已取消）/ `6`（正常签退）不是。
     *
     * **认不出的状态回 true**（当成还活着）：兜底只能往「不给删」那边倒，
     * 因为把还活着的预约判成结束、让用户删掉它，是看不见的错。
     * 注意这一层**只看状态码**：「已签到」也可能是今天刚签的、离结束还早，
     * 所以能不能删不能只问它，要问 [canDelete]（状态 + 结束时刻）。
     *
     * 状态码表来自 [SeatJson.Booking.statusText]（平台 `mybooking` 的 `bookingStatus`）；
     * 平台自己写的 `descr` 不作为判据（自由文本，没有枚举约束）。
     */
    fun isActive(status: String): Boolean = when (status.trim()) {
        in OVER_STATUSES -> false
        else -> true
    }

    /** 状态码认不认得出来（认得 = 在那张表里，不管它是进行中还是已收场） */
    private fun statusKnown(status: String): Boolean {
        val s = status.trim()
        return s in LIVE_STATUSES || s in OVER_STATUSES
    }

    // ---------------------------------------------------------------- 分堆与文案

    /**
     * 把一批预约分成「还看得见的」与「已经被本机删掉的」，**两边都保持传入顺序**。
     *
     * 返回的第一份是界面上照旧要画的，第二份是折叠起来的那一堆（标题见 [hiddenTitle]）。
     * id 认不出的记录**永远留在左边**：它不可能被本机删过（[add] 根本不会收那种 id）。
     */
    fun split(
        all: List<SeatJson.Booking>,
        ids: List<String>
    ): Pair<List<SeatJson.Booking>, List<SeatJson.Booking>> {
        val hidden = normalize(ids).toHashSet()
        val visible = ArrayList<SeatJson.Booking>(all.size)
        val gone = ArrayList<SeatJson.Booking>()
        for (b in all) {
            val id = clean(b.id)
            if (id != null && id in hidden) gone.add(b) else visible.add(b)
        }
        return visible to gone
    }

    /** 「已删除的记录（3 条）」；0 条时回「没有已删除的记录」 */
    fun hiddenTitle(count: Int): String =
        if (count <= 0) "没有已删除的记录" else "已删除的记录（$count 条）"
}
