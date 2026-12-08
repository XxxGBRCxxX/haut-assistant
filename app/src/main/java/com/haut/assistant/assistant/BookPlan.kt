package com.haut.assistant.assistant

import com.haut.assistant.lib.SeatJson
import com.haut.assistant.lib.SeatWindow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 「预约助手」的计划与账本（纯逻辑，**零 android import**，可在 JVM 单测里钉死）。
 *
 * ## 这是什么
 * 用户设一条**自动预约任务**：「每天 07:20 自动预约上一次的座位」或者「每周一、周三 07:20
 * 预定随机空位」，可选「被占了就改成随机空位」「自动续约」「自动签到」。这一层只算
 * **该干什么、哪一天干、什么时候干、怎么记账、怎么说给用户听**；界面、网络与闹钟全在调用方。
 *
 * ## 哪天约（[Repeat]）
 * 「每天 / 每周哪几天 / 每月哪几号 / 仅某一天」四档，见 [Repeat]：
 *   · [Repeat.WEEKLY] 的星期几存成 `Set<Int>`，**1 = 周一 … 7 = 周日**（人话口径），
 *     与 `java.util.Calendar.DAY_OF_WEEK`（1 = 周日 … 7 = 周六）的换算**只写在
 *     [dayOfWeekOf] 与 [weekdayOf] 两个函数里**，单测钉着；
 *   · [Repeat.MONTHLY] 的号数存成 `Set<Int>`（1..31）。**小月里没有那一天就不跑那一个月**
 *     （31 号在 4 月不存在 ⇒ 那一个月不预约、也不会顺手挪到 5 月 1 日）；
 *   · [Repeat.ONCE] 存一个 `yyyy-MM-dd`。日期已经过去 ⇒ [nextTriggerAt] 回 `0` 表示
 *     「不再跑」；**约成功之后这条任务由 [afterSuccess] 自动删掉**。
 *
 * ## 约哪个馆区（[Campus]）
 * 用户要能选「莲花街 / 嵩山路 / 都行」。**平台里没有「校区」这一层字段**（实测见 [Campus] 的
 * KDoc：只有「馆舍 → 层 → 区域」三级，整个座位回包里「嵩山」两个字一次都没出现过），
 * 所以这一层只认一张**实测出来的 buildingId ↔ 馆区对应表**（[campusBuildingIds]），
 * 并且要求调用方拿层名对一遍（[campusMatchesLayers]）—— **认不出就不许瞎约**。
 *
 * ## 开馆时段闸门（07:30–22:00）
 * 平台只在开馆时段给约（[com.haut.assistant.lib.SeatJson.Region.openTime] 与
 * `getDefaultTime` 实测都是 `07:30`–`22:00`，见 `_work/lib/API_NOTES.md`）。所以
 * [nextTriggerAt] 算出来的那一刻**必须落在 [WINDOW_OPEN_MINUTES] 与 [WINDOW_CLOSE_MINUTES]
 * 之间**：落在窗口外就顺延到窗口内那一刻（23:10 → 次日 07:30；07:00 → 当日 07:30）。
 * 这条规则只有一份实现 —— [intoWindow]，`assistant/BookAlarm.kt` 排任务闹钟时也调它。
 *
 * ## 账本与 [com.haut.assistant.seat.SeatReminder] 是**同一套口径**（但各记各的账）
 * 「同一套口径」指的是做法：制表符分隔的多行文本、一行一条、[encode] 与 [parse] 互逆、
 * **认不出的字段一律丢掉这一行而不猜**、越界但认得出的数字夹进区间收下（见 [parse]）、
 * 存放方式由调用方给（SeatReminder 落在 `gongda_seat_reminders`，这边由调用方自己选键）。
 * 两边**故意不共用一份账本**：那边记的是「平台给我的预约，到点提醒我一声」，这边记的是
 * 「我让 App 到点去替我约一个座位」——用户预期完全不同，混在一份账里谁也说不清哪条该响
 * （与 SeatReminder KDoc 里对课前提醒那段话是同一个理由）。
 *
 * ## 三件**这一层没做**的事（如实写在前面，免得界面承诺得比实现多）
 * 1. **不联网、不排闹钟**：[nextTriggerAt] 只算出一个时刻。谁拿它去 `AlarmManager` 或
 *    `WorkManager` 上排、到点怎么发请求、失败了怎么退避，全在调用方。到点跑不跑得起来
 *    最终由系统说了算（省电策略、被强行停止、精确闹钟权限都会影响它）。
 * 2. **「座位被占了」的判据不在这里**：那是平台的事（要登录、要真提交一次才知道回的是成功
 *    还是「该座位已被预约」）。这一层只提供 [Task.fallbackRandom] 这个开关，以及「被占了之后
 *    从候选里挑哪个」的稳定规则 [pickCandidate]。
 * 3. **「随机空位」的随机不由这一层抽**：真候选（这一刻哪些座位空着）只有平台知道，抓候选是
 *    调用方的事。这一层只给 [pickCandidate] 这条**同样输入必给同样输出**的规则 —— 它不调用
 *    `Random()`，好让「同一份候选算两遍结果一样」这件事能被单测钉住，也让「为什么偏偏是这个
 *    座位」事后说得清（候选加了个座位，挑中的就变了，这是可复现的，不是玄学）。
 *
 * ## 自动签到
 * [Task.autoSignIn] 现在只是一个**意愿开关**：签到那条路能不能走通还没验过，所以这一层
 * 不写「签到功能可用」，也不假装签过了。[describe] 在它关着的时候一个字都不提。
 *
 * ## [afterSuccess] 是留给执行侧的口子（`BookRunner` 在本文件之外）
 * `assistant/BookRunner.kt` 不由本层改；它约成功之后需要调 [afterSuccess]、把结果
 * `Prefs.setBookTasks` 写回、再 `BookAlarm.syncNow` 重排闹钟。**编排写在 [afterSuccess] 的
 * KDoc 里**，本层只给这个纯函数与它的测试。
 */
object BookPlan {

    /** [encode] 的字段分隔符。制表符与换行在真实数据里不会出现，见 [parse]。 */
    private const val FIELD_SEP = '\t'

    private const val MINUTE_MS = 60_000L

    /**
     * 旧账本（只有 12 列、没有「哪天约」那一组）的列数。**认得出这一种，整行按「每天」收下**
     * （见 [parse]）：老用户升级上来时账本里没有重复规则，而升级前那条任务的行为就是每天跑，
     * 把它当成「认不出」丢掉等于把用户设好的任务全删了。
     */
    const val OLD_COLUMNS_12 = 12

    /**
     * 上一版新格式的列数（有「哪天约」那一组，**没有馆区**）。[parse] 认得它，
     * 读出来的那一条馆区落成 [Campus.ANY]（升级前那几条任务本来就是「哪个馆区都行」）。
     */
    const val COLUMNS_17 = 17

    /**
     * 账本一行**最多**有几列：在 [COLUMNS_17] 后面再加一列「馆区」。
     *
     * [encode] 只在任务真选了馆区（[Task.campus] 不是 [Campus.ANY]）时才写第 18 列，
     * 没选就只写 17 列 —— 这样「都行」的账本与上一版**逐字一样**，装回上一版也照样读得出来。
     * [parse] 认 12 / 17 / 18 三种列数，见 [parse]。
     */
    const val COLUMNS = 18

    /**
     * [canRun] 的宽限：距动手时刻**不足**这么多毫秒就不算「现在能跑」。
     *
     * 一分钟是留给调用方「取候选 + 提交 + 把结果记回来」的最低限度，也顺手挡掉
     * 「时间已经过去了、现在才想起来要跑」那一类调用（那时它该做的是排下一次，不是立刻扑上去）。
     */
    const val GRACE_MS = 60_000L

    /** [renewPlan] 的默认提前量（分钟）。 */
    const val DEFAULT_LEAD_MINUTES = 5

    /**
     * 莲花街图书馆的 `buildingId`。**实测值**（`layout/building` 的 `builderInfo[]`：
     * `{id:1, buildingName:「莲花街图书馆」}`）—— 平台的馆舍编号换了就要改这一行，
     * 改之前先看 [campusMatchesLayers]：它对不上时会如实说「认不出馆区」，不会瞎约。
     */
    const val BUILDING_LIANHUA = 1

    /**
     * 嵩山路校区那个馆的 `buildingId`。**实测值**（`builderInfo[]` 里
     * `{id:2, buildingName:「东区图书馆」}`）—— 平台的馆名里没有「嵩山」两个字，
     * 这一格是推断，依据与代价都写在 [Campus] 的 KDoc 里。
     */
    const val BUILDING_SONGSHAN = 2

    /**
     * 执行侧一轮最多问几个区域的座位图（[regionOrder] 排好序之后从前往后取）。
     *
     * 一个区域的座位图实测约 65KB（66 个座位那一种），莲花街今天有 38 个能约的区域 ——
     * 一路问到底就是 2.4MB、用户还要等到天荒地老。四份是够的：[regionOrder] 按「上一次那个区域
     * 优先、再按可约座位从多到少」排，前几个都空着的概率很低；而真一个都挑不出来时
     * 我们**如实说没有空位**，不拿一个不可约的座位去撞。四这个数取自
     * `lib/SeatFilter.kt` 的 `MAX_MERGE_REGIONS`（那边也是「一次最多几份座位图」）。
     */
    const val MAX_REGION_TRIES = 4

    /** 一次约多久（分钟）的合法区间与默认值。默认值给 [Task.durationMinutes] 用，见 [saneDuration]。 */
    const val MIN_DURATION_MINUTES = 30
    const val MAX_DURATION_MINUTES = 240
    const val DEFAULT_DURATION_MINUTES = 120

    /**
     * 开馆时段闸门的两头，写成**当天零点起的分钟数**。
     *
     * 07:30 与 22:00 是平台给的两个数（`regionList[].openDate` / `closeDate`、
     * `getDefaultTime` 的 `startTime` / `endTime`，见 `_work/lib/API_NOTES.md` 的座位那几行），
     * **不是我们自己定的作息**：闭馆时段提交预约平台会拒，白排一次闹钟还多一条失败通知。
     * 下界**含**、上界**不含**（22:00 整已经闭馆了）。
     *
     * ## 这是**全局**窗口，个别馆区比它晚开
     * 07:30 是莲花街那一批区域的值；东区图书馆（`buildingId` 2）那两个区域的 `openDate` 实测是
     * **08:30**，比这里晚一个小时，而这一层**只有一个**全局两头的数（[intoWindow] 与
     * `assistant/BookAlarm.kt` 都读它，按馆区拆开要改签名、牵动一大片单测）⇒ **不按馆区区分**。
     * **真正提交用的时间窗一律以平台那一刻回的 `getDefaultTime` 为准**
     * （`assistant/BookRunner.kt` 的 `windowFor`），代价只是：选了那类馆区时闹钟可能**早响一次**
     * （在这个馆区自己开馆之前就动手），那一次的结果照样会照实说给用户。
     * 平台在它自己开馆之前那一刻会回什么，**没有实测过**（只测过开馆之后）。
     */
    const val WINDOW_OPEN_MINUTES = 7 * 60 + 30
    const val WINDOW_CLOSE_MINUTES = 22 * 60

    /**
     * 找下一次时要往后翻的最大天数。够覆盖「每月 31 号」在两三个小月连着时的等待，
     * 也让 [nextTriggerAt] 在任何输入下都在有限步里收口（翻不到就回 `0`）。
     */
    private const val HORIZON_DAYS = 400L

    /** [nextId] 用的编号前缀。**改一个字，已经发给用户的编号就对不上了**（界面拿它当行的键）。 */
    const val ID_PREFIX = "T"

    /**
     * 一条任务约什么：**上一次的座位** / **随机空位**。
     *
     * 落账时写的是枚举名（`LAST_SEAT` / `RANDOM_SEAT`），[parse] 只认这两个名字 ——
     * 大小写不对、或者以后加了第三种模式而账本还是老的，都按「认不出」丢掉那一行，
     * 而不是猜一个模式出来（猜错的后果是用户设的「固定座位」被当成「随便约一个」）。
     */
    enum class Mode { LAST_SEAT, RANDOM_SEAT }

    /**
     * 这条任务**哪一天**约。
     *
     * 落账时写的同样是枚举名；[parse] 只认这四个名字，别的（写小写、写中文、写没见过的）
     * 一律丢掉那一行 —— 猜错的后果是**在一个用户没设过的日子去提交预约**，
     * 那比少一条任务坏得多。
     *
     *   · [DAILY] 每天。
     *   · [WEEKLY] 每周的某几天，见 [Task.weekdays]（1 = 周一 … 7 = 周日）。
     *   · [MONTHLY] 每月的某几号，见 [Task.monthDays]（1..31）。**小月里没有那一天就不跑**
     *     （4 月没有 31 号 ⇒ 4 月不预约；绝不顺手挪到 5 月 1 日，那是另一个日子）。
     *   · [ONCE] 仅 [Task.onceDate] 那一天。
     */
    enum class Repeat { DAILY, WEEKLY, MONTHLY, ONCE }

    /**
     * 这条任务**约哪个馆区**。
     *
     * ## 平台里没有「校区」这一层字段（2026-10-16 实测）
     * 座位那边只有三级：**馆舍**（`layout/building` 的 `builderInfo[]`）→ **层**
     * （`layout/layer?buildingid=` 的 `layerList[]`）→ **区域**（`layout/region` 的 `regionList[]`）。
     * 真回包里的样例值：
     *   · `builderInfo[]` = `{id:1, buildingName:「莲花街图书馆」}`、`{id:2, buildingName:「东区图书馆」}`
     *     —— **只有两个馆舍**，整份回包里没有 `campus` / `campusName` / `校区` 这类键；
     *   · `layerList[]` = `{id:3, layerName:「莲花街图书馆三层」, buildingId:1, isOpen:1}` … `{id:23,
     *     layerName:「东区图书馆二层」, buildingId:2, isOpen:0}` —— 层名带着馆名前缀；
     *   · `regionList[]` = `{id:7, buildingLayerId:3, regionName:「三层东书库北区」, openDate:「07:30」,
     *     closeDate:「22:00」, can:true, cannum:66, num:66}` —— **区域只写 `buildingLayerId`**，
     *     `layerName` 是 `null`、也没有 `buildingId`，所以「这个区域属于哪个馆区」只能靠层表拼。
     * 把整份区域回包（40 个区域）当字符串数过：「嵩山」出现 **0** 次、「校区」0 次、`campus` 0 次。
     * 所以**没有**「按校区字段筛」这条路，只能按馆舍分。
     *
     * ## 这一层只认这张实测的 buildingId ↔ 馆区对应表
     *   · [LIANHUA] → `buildingId` **1**（`buildingName` 实测逐字是「莲花街图书馆」）
     *   · [SONGSHAN] → `buildingId` **2**（`buildingName` 实测逐字是「东区图书馆」）
     *
     * [SONGSHAN] 这一格是**推断，不是接口给的**：平台的馆名里从来没有「嵩山」两个字
     * （「嵩山路」只出现在 OPAC 藏书地，比如 `总馆 - 01 嵩山路流通库`，那是书在哪儿不是座位在哪儿）。
     * 推断的依据是学校自己的叫法 —— 东校区管委会在嵩山南路 140 号，那栋楼就是嵩山路校区的馆；
     * 平台只有两个馆舍、学校也只有两个馆区（莲花街校区中心馆 + 嵩山路校区分馆），一对一。
     * 所以界面上那两个字（「莲花街」「嵩山路」）是**我们给用户看的说法**，
     * 平台的说法是「莲花街图书馆」与「东区图书馆」，这一条在预约助手那一页也如实写着。
     *
     * 正因为它是推断，[campusMatchesLayers] 还要拿服务器给的层名对一遍：层名里一个字都对不上时
     * **认不出这个馆区**，调用方据此如实说「认不出」并且**一个座位都不许约**。
     *
     * 落账时写枚举名（`LIANHUA` / `SONGSHAN`）；[ANY] **不写那一列**（见 [encode]），
     * 所以老账本升级上来、以及用回上一版都不会变形。
     */
    enum class Campus {
        /** 哪个馆区都行 —— 这是默认档，也是升级上来那几条任务落到的档 */
        ANY,

        /** 莲花街图书馆（`buildingId` 实测 1） */
        LIANHUA,

        /** 嵩山路校区那个馆（`buildingId` 实测 2，平台叫「东区图书馆」） */
        SONGSHAN
    }

    /**
     * 一条自动预约任务。
     *
     * @param id 调用方给的编号（[nextId] 可以生成单调递增的那种）。**不要拿时间戳当编号**：
     *   同一秒里改两次会撞号，撞了就分不清哪条是哪条；这一层只要求「非空、稳定」。
     * @param mode 约 [Mode.LAST_SEAT] 还是 [Mode.RANDOM_SEAT]
     * @param atHour 几点动手，0..23，落账前过 [saneHour]。**这一层只认「零点起的分钟数」**，
     *   闸门见 [intoWindow]
     * @param atMinute 几分动手，0..59，落账前过 [saneMinute]
     * @param fallbackRandom 「上一次的座位」被占了就改成随机找一个空位。**只在 [Mode.LAST_SEAT]
     *   下有意义**；[Mode.RANDOM_SEAT] 本来就是随机，这个开关说什么都不影响
     * @param autoRenew 座位快到点了自动续一次，该什么时候动手见 [renewPlan]
     * @param autoSignIn 自动签到（现在还只是一个意愿开关，见 BookPlan 的 KDoc）
     * @param enabled 总开关。关着时 [canRun] 一律 false，但账本照留（用户只是暂停了它）
     * @param lastSeatId 上一次约到的座位号，0 = 还没记下。约上之后由调用方写回来
     * @param lastSeatName 上一次约到的座位名（形如「05桌 B」）。**界面要显示的就是它** ——
     *   「把约到的座位显示出来」这件事靠调用方把平台的座位名写进这里，这一层不编座位名
     * @param lastRegionId 上一次约到的座位所在的区（筛选「上一次那一片」时要用），0 = 还没记下
     * @param durationMinutes 这次约多久，落账前过 [saneDuration]
     * @param repeat 这条任务重复的档位，见 [Repeat]
     * @param weekdays [Repeat.WEEKLY] 用：哪几个星期几，**1 = 周一 … 7 = 周日**
     *   （与 `Calendar.DAY_OF_WEEK` 的换算见 [dayOfWeekOf]）。空集 = 这条任务没有一个可跑的日子
     * @param monthDays [Repeat.MONTHLY] 用：哪几号，1..31。空集 = 同上
     * @param onceDate [Repeat.ONCE] 用：`yyyy-MM-dd`。**认不出的日期由 [parse] 整行丢掉**，
     *   所以这里存下来的要么是空串（还没设），要么是能解析出的一天
     * @param lastRunAt 上一次**真的跑成**的时刻（epoch 毫秒），0 = 还没有过。
     *   由 [afterSuccess] 写；界面可以拿它说「上次是哪天跑的」，这一层不解释它
     * @param campus 这条任务**约哪个馆区**，见 [Campus]。默认 [Campus.ANY]（哪个馆区都行），
     *   也就是升级上来那几条任务的行为。**这是每一条任务自己的选择**，同一个人可以一条约莲花街、
     *   另一条约嵩山路
     */
    data class Task(
        val id: String = "",
        val mode: Mode = Mode.LAST_SEAT,
        val atHour: Int = 7,
        val atMinute: Int = 20,
        val fallbackRandom: Boolean = true,
        val autoRenew: Boolean = false,
        val autoSignIn: Boolean = false,
        val enabled: Boolean = true,
        val lastSeatId: Int = 0,
        val lastSeatName: String = "",
        val lastRegionId: Int = 0,
        val durationMinutes: Int = DEFAULT_DURATION_MINUTES,
        val repeat: Repeat = Repeat.DAILY,
        val weekdays: Set<Int> = emptySet(),
        val monthDays: Set<Int> = emptySet(),
        val onceDate: String = "",
        val lastRunAt: Long = 0L,
        val campus: Campus = Campus.ANY
    )

    /**
     * 把小时夹进 0..23：负数抬到 0、24 及以上压到 23。
     *
     * 越界不丢任务、只挪数字（与 [com.haut.assistant.seat.SeatReminder.saneAhead] 同一个取舍）：
     * 丢掉的后果是用户以为这条任务还开着、却永远不跑。「没设过」那一层由 [Task] 的默认值负责，
     * 这里只管「存坏了的数字」。
     */
    fun saneHour(v: Int): Int = when {
        v < 0 -> 0
        v > 23 -> 23
        else -> v
    }

    /** 把分钟夹进 0..59：负数抬到 0、60 及以上压到 59。口径同 [saneHour]。 */
    fun saneMinute(v: Int): Int = when {
        v < 0 -> 0
        v > 59 -> 59
        else -> v
    }

    /**
     * 把时长夹进 [MIN_DURATION_MINUTES]..[MAX_DURATION_MINUTES]（30..240 分钟）。
     *
     * 下限 30 是平台那边最短能约的一档（再短没有意义）；上限 240 是一次约四个小时
     * （图书馆一次预约本来也不允许更长）。**「没设过」在这里不特殊处理**：默认值由
     * [Task.durationMinutes] 的默认参数（[DEFAULT_DURATION_MINUTES]）负责，与 [saneHour] 同一个分工。
     */
    fun saneDuration(v: Int): Int = when {
        v < MIN_DURATION_MINUTES -> MIN_DURATION_MINUTES
        v > MAX_DURATION_MINUTES -> MAX_DURATION_MINUTES
        else -> v
    }

    /**
     * 把星期几夹进 1..7 并去重排序。**1 = 周一 … 7 = 周日**（人话口径，见 [dayOfWeekOf]）。
     *
     * 存坏的数字（0、8、-1）在这里**夹**而不是丢（与 [saneHour] 同一个取舍：越界只挪数字）：
     * 丢掉的后果是用户看到的「每周一、周三」少了一天却没有任何提示。
     */
    fun weekdaysOf(values: Collection<Int>): Set<Int> =
        values.map { when {
            it < 1 -> 1
            it > 7 -> 7
            else -> it
        } }.toSortedSet()

    /**
     * 把号数夹进 1..31 并去重排序。**小月里没有那一天时那一个月不跑**（见 [Repeat.MONTHLY]）。
     *
     * 32 与 0 会分别落成 31 与 1：平台与界面都不会产生它们，出现只可能是账本被写坏，
     * 夹进区间比丢掉整条任务温和（口径同 [saneHour]）。
     */
    fun monthDaysOf(values: Collection<Int>): Set<Int> =
        values.map { when {
            it < 1 -> 1
            it > 31 -> 31
            else -> it
        } }.toSortedSet()

    /** `1` → `周一` … `7` → `周日`；认不出的天数如实说「认不出的星期」，**不猜**（口径同 [modeLabel]）。 */
    fun weekdayLabel(day: Int): String = when (day) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "认不出的星期 $day"
    }

    /**
     * `Calendar.DAY_OF_WEEK`（1 = 周日 … 7 = 周六）→ 人话口径（1 = 周一 … 7 = 周日）。
     *
     * **换算只写在这里**（[weekdayOf] 是它的逆），别处一律用 1..7 那套。认不出的值
     * （0 与 7 以外的数）按「周一」收下 —— 它只会出现在我们自己算错的时候，而丢一整条任务
     * 比把星期挪偏一天更坏（口径同 [saneHour]）。
     */
    fun dayOfWeekOf(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.SUNDAY -> 7
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        else -> 1
    }

    /** [dayOfWeekOf] 的逆：1 = 周一 → `Calendar.MONDAY` … 7 → `Calendar.SUNDAY`；认不出的回 `Calendar.MONDAY`。 */
    fun weekdayOf(day: Int): Int = when (day) {
        1 -> Calendar.MONDAY
        2 -> Calendar.TUESDAY
        3 -> Calendar.WEDNESDAY
        4 -> Calendar.THURSDAY
        5 -> Calendar.FRIDAY
        6 -> Calendar.SATURDAY
        7 -> Calendar.SUNDAY
        else -> Calendar.MONDAY
    }

    /**
     * 账本的行格式：**一行一条，十七或十八个字段用制表符隔开**，依次是
     * 编号、模式（`LAST_SEAT` / `RANDOM_SEAT`）、几点、几分、被占了改随机（`1` / `0`）、
     * 自动续约（`1` / `0`）、自动签到（`1` / `0`）、总开关（`1` / `0`）、
     * 上一次的座位号、上一次的座位名、上一次的座位所在区、约多久（分钟）、
     * 重复档位（`DAILY` / `WEEKLY` / `MONTHLY` / `ONCE`）、星期几（`,` 分隔，空的就是空串）、
     * 几号（`,` 分隔）、仅那一天（`yyyy-MM-dd`）、上一次跑成的时刻（epoch 毫秒，`0` = 没有过）、
     * **馆区**（`LIANHUA` / `SONGSHAN`，`Campus.ANY` 时这一列**根本不写**）。
     *
     * 后五列是更早那一版加的（比它更老的账本只有前十二列，见 [parse] 的兼容分支），
     * 最后一列（馆区）是这一版加的。**列顺序就是上面这个顺序**，改动等于把用户已经设好的任务
     * 全读废，要动就得同时给 [parse] 写兼容分支。
     *
     * ## 为什么第 18 列是「有时候写、有时候不写」
     * 选了馆区才写那一列：账本里绝大多数任务都是 [Campus.ANY]（默认值、也是升级上来那几条的
     * 行为），不写这一列它们的账本与上一版**逐字一样** —— 装回上一版照样读得出来（上一版的
     * `parse` 只认 12 / 17 两列）。写死了 18 列的话，退回上一版会把**所有**任务读废，
     * 那个代价比格式统一更重。这一列认得出才收下（[campusOf]），认不出整行丢掉（见 [parse]）。
     *
     * 为什么是手写文本而不是 JSON：这一层要能在 JVM 单测里跑，不能碰 `org.json`
     * （单测里那是桩实现）。
     *
     * 布尔一律写 `1` / `0`：短、切不开、也没有 `true` / `false` 的大小写问题。
     * 星期几与几号用 `,` 而不是制表符：制表符在这里是**列分隔符**，多一个就多一列、
     * 整行会被 [parse] 丢掉。集合一律按升序写，这样「同样的任务编两遍」逐字一样。
     */
    fun encode(list: List<Task>): String = list.joinToString("\n") { task ->
        val columns = listOf(
            task.id,
            task.mode.name,
            task.atHour.toString(),
            task.atMinute.toString(),
            boolText(task.fallbackRandom),
            boolText(task.autoRenew),
            boolText(task.autoSignIn),
            boolText(task.enabled),
            task.lastSeatId.toString(),
            task.lastSeatName,
            task.lastRegionId.toString(),
            task.durationMinutes.toString(),
            task.repeat.name,
            task.weekdays.sorted().joinToString(","),
            task.monthDays.sorted().joinToString(","),
            task.onceDate.trim(),
            task.lastRunAt.toString()
        ).toMutableList()
        // 第 18 列只有「选了馆区」的任务才有，见上面那段说明。
        if (task.campus != Campus.ANY) columns.add(task.campus.name)
        columns.joinToString(FIELD_SEP.toString())
    }

    /**
     * 读回账本。**认不出的整条丢、不猜**（与 [com.haut.assistant.seat.SeatReminder.parse] 同一口径）：
     * 列数不是 12 / 17 / 18 里的任何一个、编号是空的、模式或重复档位或馆区认不出、
     * 时刻或座位号或时长根本不是数字、开关不是 `1` 也不是 `0`、星期几或号数越界、
     * [Repeat.ONCE] 的日子不是 `yyyy-MM-dd` —— 一律丢掉那一行。宁少一条任务，
     * 也不要编出一条假的（编错的后果是**在一个用户没设过的时间、或者一个他没设过的馆区
     * 去提交预约**）。
     *
     * ## 三种列数各读成什么
     *   · **12 列**（更早那一版，没有「哪天约」那一组）：整行按 [Repeat.DAILY] 收下。
     *     升级上来的那一刻，用户手里那几条任务**行为就是每天跑**，丢掉等于替用户删了他的任务。
     *     有单测钉着（`BookPlanTest` 里那条老账本用例）。
     *   · **17 列**（上一版的新格式，有「哪天约」、没有馆区）：馆区落成 [Campus.ANY]
     *     —— 上一版的行为就是「哪个馆区都行」。也有单测钉着。
     *   · **18 列**（这一版）：最后一列是馆区，过 [campusOf]，认不出丢掉整行。
     *     猜错馆区的后果是**在一个用户没设过的校区提交预约**，那比少一条任务坏得多。
     *
     * 两处**不丢**的（写明白，免得以后有人「顺手统一成丢」）：
     * ① 「认得出但越界」的数字（24 点、70 分、999 分钟、星期几写 9）：那是我们自己写坏的
     *    数字，按 [saneHour] / [saneMinute] / [saneDuration] / [weekdaysOf] / [monthDaysOf]
     *    夹进区间收下这一条 —— 与 SeatReminder 对提前量越界的取舍一致。
     * ② 座位名可以是空的（还没约过、或用户清过记录）：不因为少了展示用的字段就丢掉整条任务。
     *
     * 编号与座位名**两端空白会去掉**（`encode` 写什么就是什么，所以往返是一致的）；
     * 座位名里若真有一个制表符，那一行会多出一列，于是整行被丢掉 —— 与 SeatReminder 一样，
     * 宁可少一条，也不要把半条错的数据读进来。
     */
    fun parse(text: String): List<Task> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Task>()
        for (line in text.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split(FIELD_SEP)
            // 只认三种：这一版（最多十八列）、上一版的新格式（十七列）、老账本（十二列）。
            // 别的列数一律丢掉那一行。十八列那种里，第 18 列在没选馆区时**根本不存在**。
            if (parts.size != COLUMNS && parts.size != COLUMNS_17 && parts.size != OLD_COLUMNS_12) continue
            val id = parts[0].trim()
            if (id.isEmpty()) continue
            val mode = modeOf(parts[1].trim()) ?: continue
            val hour = parts[2].trim().toIntOrNull() ?: continue
            val minute = parts[3].trim().toIntOrNull() ?: continue
            val fallback = boolOf(parts[4].trim()) ?: continue
            val renew = boolOf(parts[5].trim()) ?: continue
            val signIn = boolOf(parts[6].trim()) ?: continue
            val enabled = boolOf(parts[7].trim()) ?: continue
            val seatId = parts[8].trim().toIntOrNull() ?: continue
            val seatName = parts[9].trim()
            val regionId = parts[10].trim().toIntOrNull() ?: continue
            val duration = parts[11].trim().toIntOrNull() ?: continue

            // 后五列分老账本与新格式两种读法，**两种各写一支**：老账本根本没有这五列，
            // 新格式那五列各有各的「认不出」判据。混成一支写容易把「这一列本来该是空的」
            // 当成「认不出」（上一版就在这儿栽过：不是 ONCE 的那几档 `onceDate` 本来就是空串，
            // 却被当成读不出来，于是**每一条新格式任务都被丢掉**）—— 那正是这一层最不能出的错。
            val repeat: Repeat
            val days: Set<Int>
            val months: Set<Int>
            var onceDate = ""
            var lastRunAt = 0L
            var campus = Campus.ANY
            if (parts.size == OLD_COLUMNS_12) {
                // 老账本到上面那十二列为止：重复档位落成「每天」（升级前它就是每天跑的）。
                repeat = Repeat.DAILY
                days = emptySet()
                months = emptySet()
            } else {
                repeat = repeatOf(parts[12].trim()) ?: continue
                days = daysOf(parts[13].trim(), 1, 7) ?: continue
                months = daysOf(parts[14].trim(), 1, 31) ?: continue
                // 只有 ONCE 那一档才要求这列是一个真日子；其余三档这一列**就该是空的**
                val raw = parts[15].trim()
                if (repeat == Repeat.ONCE) {
                    onceDate = onceOf(raw) ?: continue
                }
                lastRunAt = parts[16].trim().toLongOrNull() ?: continue
                // 第 18 列（馆区）只有「选了馆区」的任务才写；上一版那 17 列根本没有它，
                // 那几条任务的行为就是「哪个馆区都行」，所以落成 [Campus.ANY]。
                if (parts.size == COLUMNS) {
                    campus = campusOf(parts[17].trim()) ?: continue
                }
            }

            out.add(
                Task(
                    id = id,
                    mode = mode,
                    atHour = saneHour(hour),
                    atMinute = saneMinute(minute),
                    fallbackRandom = fallback,
                    autoRenew = renew,
                    autoSignIn = signIn,
                    enabled = enabled,
                    lastSeatId = seatId,
                    lastSeatName = seatName,
                    lastRegionId = regionId,
                    durationMinutes = saneDuration(duration),
                    repeat = repeat,
                    weekdays = weekdaysOf(days),
                    monthDays = monthDaysOf(months),
                    onceDate = onceDate,
                    lastRunAt = lastRunAt,
                    campus = campus
                )
            )
        }
        return out
    }

    /**
     * 把任意一个时刻挪进开馆时段 `[07:30, 22:00)`：在里面就原样回，07:30 之前挪到**当天 07:30**，
     * 22:00 及以后挪到**次日 07:30**。
     *
     * 这是「7:30–22:00 之外不排」那条闸门的**唯一实现**：[nextTriggerAt] 用它算任务的下一次，
     * `assistant/BookAlarm.kt` 排任务闹钟时也用它（那边**不另算一套**）。平台只在开馆时段给约
     * （`_work/lib/API_NOTES.md` 里 `getDefaultTime` 实测 `07:30`–`22:00`），
     * 闭馆时提交平台会拒，白排一次闹钟还多一条失败通知。
     *
     * 为什么是「顺延到窗口内那一刻」而不是「那一天不跑了」：用户设的是**几点动手的作息**
     * （例如每天 06:00 起床先把座位约上），顺延到 07:30 正好是开馆第一刻，比整个跳过一天
     * 更贴近他想要的东西。**四档重复规则都过这一关**，[Repeat.ONCE] 也不例外。
     */
    fun intoWindow(at: Long): Long {
        val cal = dayOf(at)
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (minutes in WINDOW_OPEN_MINUTES until WINDOW_CLOSE_MINUTES) return at
        if (minutes < WINDOW_OPEN_MINUTES) {
            cal.set(Calendar.HOUR_OF_DAY, WINDOW_OPEN_MINUTES / 60)
            cal.set(Calendar.MINUTE, WINDOW_OPEN_MINUTES % 60)
        } else {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, WINDOW_OPEN_MINUTES / 60)
            cal.set(Calendar.MINUTE, WINDOW_OPEN_MINUTES % 60)
        }
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /**
     * 下一次该动手的绝对时刻：**按 [Task.repeat] 找出下一个符合规则的日子**，把那一刻的
     * 时、分放上去，再过一遍开馆时段闸门 [intoWindow]（跨周、跨月、跨年、闰年都由 `Calendar`
     * 自己处理）。
     *
     * ## 四档各自的下一次
     *   · [Repeat.DAILY] 今天这个点钟，过了就明天（口径与老版一致）；
     *   · [Repeat.WEEKLY] 往后最多翻七天，挑第一个「星期几在 [Task.weekdays] 里」的日子；
     *   · [Repeat.MONTHLY] 往后最多翻到下一个「号数在 [Task.monthDays] 里」的日子。
     *     **小月里没有那一天就跳过那个月**（4 月没有 31 号 ⇒ 那个月不跑，不会挪到 5 月 1 日）；
     *   · [Repeat.ONCE] [Task.onceDate] 那一天；那天已经过去（或者日期读不出）⇒ 回 `0`。
     *
     * ## 闸门怎么进来的
     * 算出来的那一刻若落在 `[07:30, 22:00)` 之外，就顺延到窗口内的那一刻（23:10 → 次日 07:30、
     * 07:00 → 当日 07:30，见 [intoWindow]）。**ONCE 也不例外**：那是一句「这一次别在闭馆时段
     * 白撞一回」的取舍，所以 ONCE 的 22:30 会落到次日 07:30 —— 规则说的那一天还是「起算的那一天」。
     *
     * ## 为什么这里**不**按东八区（与 [com.haut.assistant.seat.SeatReminder.startAtOf] 故意不同）
     * SeatReminder 解析的是**平台给的墙上时间**：`2026-10-15 19:07` 永远指中国的 19:07、
     * 座位也在中国，所以要响的那一刻是东八区那个绝对时刻（手机时区不是东八区时会整体偏一截，
     * 那边单测钉着两个具体数字）。
     *
     * 这里算的是**本机的作息**：「7 点 20 自动去约」是用户对着自己手机说的 —— 此刻是几点、
     * 提示什么时候弹、任务什么时候真跑，全都发生在这台手机上。所以用本机时区
     * （`Calendar.getInstance()` 的默认时区）：用户出国把手机时区改了，这条任务就跟着新时区走，
     * 这是用户当场能看见、能预期的行为。拿东八区去解析它，反而会让「每天 7 点 20」在用户眼里
     * 变成「每天 15 点 20」，那才是错的。
     *
     * 用 `java.util.Calendar` 而不是 `java.time`：本工程的 minSdk 26 上 `java.time` 要靠脱糖，
     * 为一个「第几个星期几」不值当（与 SeatReminder 同一个取舍）。
     *
     * 边界：**正好等于 [now] 的那一瞬也算过去**，与 SeatReminder 的 `upcoming` 判据
     * `startAt > now` 是同一条规矩 —— 「下一次」必须是**严格**在未来的时刻，
     * 否则到点那一刻重排会把刚跑过的那一班再排一次。
     *
     * @return 严格大于 [now] 的时刻；这条任务从此不再跑（[Repeat.ONCE] 的日子已过）时回 **`0`**
     */
    fun nextTriggerAt(task: Task, now: Long): Long {
        // ONCE 先单独收口：日子读不出、或者那一天整个已经过去，就没有「下一次」了。
        if (task.repeat == Repeat.ONCE) {
            val day = dayStartOf(task.onceDate) ?: return 0L
            val base = atClock(day, task.atHour, task.atMinute)
            val at = intoWindow(base)
            return if (at > now) at else 0L
        }
        // 「哪几天 / 哪几号」一个都没选：这条任务一个可跑的日子都没有，直接回 0
        // （不这样的话每次都要翻 [HORIZON_DAYS] 天才收口，界面上每张卡都会白算几百天）。
        if (task.repeat == Repeat.WEEKLY && weekdaysOf(task.weekdays).isEmpty()) return 0L
        if (task.repeat == Repeat.MONTHLY && monthDaysOf(task.monthDays).isEmpty()) return 0L
        val cal = dayOf(now)
        for (step in 0..HORIZON_DAYS) {
            val day = atClock(cal.timeInMillis, 0, 0)
            if (matchesDay(task, day)) {
                val at = intoWindow(atClock(day, task.atHour, task.atMinute))
                if (at > now) return at
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        // 翻到极限都没找到（规则里一个可跑的日子都没有）：如实说「不再跑」，不硬凑一个时刻。
        return 0L
    }

    /**
     * 模式的说法（给人看的那几个字）。
     *
     * 与 [describe] 分开，是因为界面上的下拉项、任务行的小字、确认弹窗都要用同一份说法：
     * 分开写就会变成「上一次的座位」和「上次的座位」两种字，用户以为是两个功能。
     */
    fun modeLabel(mode: Mode): String = when (mode) {
        Mode.LAST_SEAT -> "上一次的座位"
        Mode.RANDOM_SEAT -> "随机空位"
    }

    /**
     * 重复档位的说法（给人看的那几个字）：`每天` / `每周` / `每月` / `仅一次`。
     *
     * 与 [describe] 分开，理由同 [modeLabel]：弹窗里的 chips、任务卡上的小字、说明句
     * 必须是同一份字，不然用户以为是两种规则。
     */
    fun repeatLabel(repeat: Repeat): String = when (repeat) {
        Repeat.DAILY -> "每天"
        Repeat.WEEKLY -> "每周"
        Repeat.MONTHLY -> "每月"
        Repeat.ONCE -> "仅一次"
    }

    /**
     * 馆区在**界面 chips** 上那几个字：`都行` / `莲花街` / `嵩山路`。
     *
     * 与 [campusName] 分开，理由同 [modeLabel]：弹窗里的 chips 要短、说明句里要写全
     * （「莲花街图书馆」）。两处必须来自这一份，不许界面自己再抄一遍字。
     * **「莲花街」「嵩山路」是我们给用户看的说法**，平台里那两个馆舍叫「莲花街图书馆」与
     * 「东区图书馆」（见 [Campus] 的 KDoc）。
     */
    fun campusLabel(campus: Campus): String = when (campus) {
        Campus.ANY -> "都行"
        Campus.LIANHUA -> "莲花街"
        Campus.SONGSHAN -> "嵩山路"
    }

    /**
     * 馆区的全名，给说明句与通知用：`莲花街图书馆` / `嵩山路图书馆`；[Campus.ANY] 时回**空串**
     * （那个档没有馆名可说，用 [campusWhere] 那句）。
     *
     * 「嵩山路图书馆」这个名字是**我们按校区叫法写的**，平台里那一栋叫「东区图书馆」
     * （实测 `buildingName`，见 [Campus] 的 KDoc）—— 认它靠的是那张 buildingId 对应表。
     */
    fun campusName(campus: Campus): String = when (campus) {
        Campus.ANY -> ""
        Campus.LIANHUA -> "莲花街图书馆"
        Campus.SONGSHAN -> "嵩山路图书馆"
    }

    /**
     * 说明句里那半句「约哪个馆区」：`在莲花街图书馆` / `在嵩山路图书馆` /
     * `两个馆区哪个有座就约哪个`。
     *
     * 与 [describe] 的关系同 [repeatText]：这一段里**没有冒号**，可以安全拼进说明句；
     * 三个档**各有各的说法**，[Campus.ANY] 不写成「在哪个馆区都行」那种半截话 ——
     * 用户设这一档的本意就是「哪个有座约哪个」。
     */
    fun campusWhere(campus: Campus): String {
        val name = campusName(campus)
        return if (name.isEmpty()) "两个馆区哪个有座就约哪个" else "在$name"
    }

    /**
     * 这个馆区对应服务器里的哪几栋馆舍（`buildingId`）。[Campus.ANY] 回**空集** = 哪一栋都算。
     *
     * **[Campus.ANY] 故意不回 `{1, 2}`**：那个档的意思是「哪个有座约哪个」，
     * 应该按服务器当时给的馆舍列表来（平台要是哪天加了第三栋，它就该被算进去），
     * 所以取哪几栋这件事由调用方先问一次 `layout/building` 再决定。
     * 指定馆区那两个档则**只认这张实测表**（见 [Campus] 的 KDoc）：
     * `1` 莲花街图书馆、`2` 东区图书馆。
     */
    fun campusBuildingIds(campus: Campus): Set<Int> = when (campus) {
        Campus.ANY -> emptySet()
        Campus.LIANHUA -> setOf(BUILDING_LIANHUA)
        Campus.SONGSHAN -> setOf(BUILDING_SONGSHAN)
    }

    /**
     * 服务器给的这几层，**像不像**这个馆区的。
     *
     * 平台里没有「校区」字段（见 [Campus] 的 KDoc），所以「`buildingId` 2 就是嵩山路」这件事
     * 本身是个推断。这里是那道安全闸：层名里得出现这个馆区的字才算认得出 ——
     * 实测层名是「莲花街图书馆三层」「东区图书馆二层」这种**带馆名前缀**的写法。
     *
     *   · [Campus.LIANHUA] 认「莲花街」；
     *   · [Campus.SONGSHAN] 认「东区」（**平台的叫法**）或「嵩山」（学校/用户的叫法，
     *     平台哪天把馆名改成「嵩山路图书馆」也照样认）；
     *   · [Campus.ANY] 恒真（那个档本来就不点名，没有「认错馆」这回事）。
     *
     * 一个字都对不上就回 `false`：调用方据此**一个座位都不许约**，如实说「认不出这个馆区」——
     * 平台的馆舍编号换了、或者传进来的这批层其实是别的馆的，凭那张表硬约就是
     * 把用户送到另一个校区去。
     */
    fun campusMatchesLayers(campus: Campus, layers: List<SeatJson.Layer>): Boolean {
        // 「都行」本来就不点名，没有「认错馆」这回事，直接放行（先收口，免得下面那张表要写空集）
        if (campus == Campus.ANY) return true
        val markers = when (campus) {
            Campus.LIANHUA -> listOf("莲花街")
            Campus.SONGSHAN -> listOf("东区", "嵩山")
            Campus.ANY -> emptyList()
        }
        return layers.any { layer -> markers.any { layer.name.contains(it) } }
    }

    /**
     * 这批区域里**能约的**（执行侧只许用这一批找座位）。
     *
     * 判据两条，缺一不可：
     *   · 区域的 `canBook`（真回包的 `can`，实测是布尔）—— 平台说这个区域今天不能约，
     *     拿它去提交就是白撞一枪；
     *   · 它挂的那一层**开着**（[SeatJson.Layer.isOpen]，真回包的 `isOpen`）。
     *     这一条实测很有用：东区图书馆那两层（层 23 与它上面那两个「阅览室」）`isOpen` 都是 0，
     *     而区域自己的 `can` 却是 `true`、`cannum` 还写着 168 —— **光看 `can` 会以为它能约**，
     *     真去打座位图接口它回 `code 1111`、正文空。所以「层关着」必须当「不能约」。
     *
     * 传进来的层表按馆区取（[campusBuildingIds] / 服务器的馆舍列表），所以
     * 「这个区域属于哪个馆区」这件事在调用方那一层就定好了，这里不再拼一次
     * （`lib/SeatFilter.buildingOf` 是界面筛选那一侧的同一件事，那边口径是「勾了馆舍才筛」）。
     *
     * **保持传进来的顺序**；该按什么顺序去试是 [regionOrder] 的事。
     */
    fun bookableRegions(
        regions: List<SeatJson.Region>,
        layers: List<SeatJson.Layer>
    ): List<SeatJson.Region> = regions.filter { region ->
        region.canBook && layers.any { it.id == region.layerId && it.isOpen }
    }

    /**
     * 执行侧试区域的顺序：**把「上一次那个区域」提到最前**，其余按可约座位数从多到少、
     * 同数按区域号升序。
     *
     * 为什么要有固定顺序：一轮只试 [MAX_REGION_TRIES] 个区域，没有固定顺序的话
     * 「这次试了哪几个」会跟着服务器返回顺序变，出了问题没法复现，用户也会觉得飘。
     * 为什么「上一次那个区域」优先：那条路是用户上次真约成的座位，`Mode.LAST_SEAT`
     * 要在里面找同一个座位；不把它排在前面，试的那四个区域可能根本不含它，
     * 于是「上次那个座位」永远复现不出来。
     *
     * @param preferRegionId 上一次那个区域（[Task.lastRegionId]）；0 或不在表里就是没有偏好
     */
    fun regionOrder(regions: List<SeatJson.Region>, preferRegionId: Int): List<SeatJson.Region> =
        regions.sortedWith(
            compareBy<SeatJson.Region>(
                { if (preferRegionId > 0 && it.id == preferRegionId) 0 else 1 },
                { -it.available },
                { it.id }
            )
        )

    /**
     * 这条任务**哪一天跑**的那半句，形如「每天」/「每周一、周三」/「每月 1、15 号」/
     * 「仅 2026-11-01」。
     *
     * 几处刻意的地方：
     *   · 星期几与号数一律**按升序**写（账本里也是升序），同一份集合怎么说都一个顺序；
     *   · 集合是空的时候说「哪几天还没选」（[Repeat.WEEKLY] / [Repeat.MONTHLY] 都是），
     *     而**不是**编一个「周一」出来 —— 那种任务现在确实一个日子都跑不了；
     *   · [Repeat.ONCE] 的日子读不出（空串或写坏了）时说「哪一天还没定」，
     *     绝不拿今天顶上（拿今天顶上的后果是**今天**去提交一次用户没设过的预约）。
     *
     * 返回的这一段里**没有冒号**，可以安全地拼进 [describe]。
     */
    fun repeatText(task: Task): String = when (task.repeat) {
        Repeat.DAILY -> "每天"
        Repeat.WEEKLY -> {
            val days = weekdaysOf(task.weekdays)
            if (days.isEmpty()) "每周（哪几天还没选）"
            else "每" + days.joinToString("、") { weekdayLabel(it) }
        }
        Repeat.MONTHLY -> {
            val days = monthDaysOf(task.monthDays)
            if (days.isEmpty()) "每月（哪几号还没选）"
            else "每月 " + days.joinToString("、") + " 号"
        }
        Repeat.ONCE -> {
            val day = dayStartOf(task.onceDate)
            if (day == null) "仅一次（哪一天还没定）" else "仅 " + dateTextOf(day)
        }
    }

    /**
     * 这条任务的一句话说明，形如
     * 「每天 07:20 自动预约上一次的座位（05桌 B），被占了就随机找一个空位；在莲花街图书馆；自动续约；约 120 分钟」、
     * 「每周一、周三 07:20 自动预约随机空位；两个馆区哪个有座就约哪个；约 120 分钟」、
     * 「仅 2026-11-01 12:00 自动预约…」。
     *
     * 开头那半句由 [repeatText] 给（哪天约），拼法按开关走，**关掉的那部分整句不出现**：
     *  · 「（座位名）」只在 [Mode.LAST_SEAT] 下出现；**还没记下座位名时如实说「还没记下是哪个座位」**，
     *    绝不编一个具体座位出来（用户会拿着一个假座位名去判断值不值得跑一趟）；
     *  · 「被占了就随机找一个空位」只在 [Mode.LAST_SEAT] **且** [Task.fallbackRandom] 打开时出现
     *    （[Mode.RANDOM_SEAT] 本来就是随机，再提一句「被占了怎么办」是自相矛盾）；
     *  · 「在莲花街图书馆」/「在嵩山路图书馆」/「两个馆区哪个有座就约哪个」这一句**永远出现**
     *    （[campusWhere]）—— 任务卡上要一眼看出这条约的是哪个馆区；[Campus.ANY] 也要说清它是
     *    「哪个有座就约哪个」，而不是看着像「没设过」；
     *  · 「自动续约」「自动签到」各自按开关出现；
     *  · 「约 N 分钟」永远出现，数字过一遍 [saneDuration] —— 说的就是真会用的那个数。
     *
     * 时间串写成 `07:20`（补零、过半点的 05 也要补），用的是 [SeatWindow.hhmm]，与预约那边同一个格式。
     *
     * **整句里不许出现冒号**（半角与全角都不许）：这句话会进说明句/字段行的位置，
     * 冒号会被渲染成一个假栏目（工程硬约定，`LibText` 里单测钉着同一条）。**时间串里的
     * 半角冒号是值的组成部分**，不算说明句的冒号 —— 单测断言前先把 `数字:数字` 抠掉。
     */
    fun describe(task: Task): String {
        val at = SeatWindow.hhmm(saneHour(task.atHour) * 60 + saneMinute(task.atMinute))
        val seat = if (task.mode == Mode.LAST_SEAT) {
            val name = task.lastSeatName.trim()
            if (name.isEmpty()) "（还没记下是哪个座位）" else "（$name）"
        } else {
            ""
        }
        val fallback =
            if (task.mode == Mode.LAST_SEAT && task.fallbackRandom) "，被占了就随机找一个空位" else ""
        val head = "${repeatText(task)} $at 自动预约${modeLabel(task.mode)}$seat$fallback"
        val tail = ArrayList<String>()
        tail.add(campusWhere(task.campus))
        if (task.autoRenew) tail.add("自动续约")
        if (task.autoSignIn) tail.add("自动签到")
        tail.add("约 ${saneDuration(task.durationMinutes)} 分钟")
        return (listOf(head) + tail).joinToString("；")
    }

    /**
     * 现在这一轮能不能跑：**总开关开着**，而且下一次动手时刻离现在**至少** [GRACE_MS]
     * （也就是那 1 分钟的宽限，见 [GRACE_MS]）。
     *
     * 上界不用单独查：[nextTriggerAt] 只看有规则的那几天，差值天然有限
     * （[Repeat.DAILY] 最多明天、[Repeat.WEEKLY] 最多七天、[Repeat.MONTHLY] 最多一年上下），
     * 不存在「一年以后才跑」这种要拦的情形。
     *
     * **[nextTriggerAt] 回 `0` 时一律 false**：那表示这条任务从此不再跑（[Repeat.ONCE] 的
     * 日子已经过去了），而 `0 - now` 是一个大负数 —— 不显式挡住的话它反而像「特别该跑」。
     *
     * 这里**不看**座位有没有记下来：那是「这一轮跑起来之后能不能约成」的事，
     * 而且 [Mode.RANDOM_SEAT] 压根不需要上一次的座位 —— 拿它当拦路条件会把能跑的任务拦掉。
     */
    fun canRun(task: Task, now: Long): Boolean {
        if (!task.enabled) return false
        val at = nextTriggerAt(task, now)
        if (at <= 0L) return false
        return at - now >= GRACE_MS
    }

    /**
     * **约成功之后**把账本改成什么样（纯函数，不回写、不排闹钟）。
     *
     * ## 它做什么
     *   · [Repeat.ONCE] 的那一条：**从列表里删掉**（用户要的就是「仅 xxxx 那一天预约，
     *     成功后自动删除任务」——留一条永远不再跑的任务只会让他以为还要再约一次）；
     *   · 别的三档：把 [Task.lastRunAt] 记成 [now]（这一次真跑成了），其余字段一个字不改；
     *     账本里没有这个编号时**原样返回**（用户在我们干活这会儿把它删了，
     *     这时添回去就成了「删掉的任务自己长回来」，与 `BookRunner.writeBack` 同一条规矩）。
     *
     * 返回的是**新列表**，传进来的那一份不动（与这一层其余纯函数同一个风格）。
     *
     * ## 编排（**由 `assistant/BookRunner.kt` 那一侧接上，这一层不碰磁盘与闹钟**）
     * `BookRunner.runTask` 走到「提交成功、并且已经把座位记录写回账本」之后，按这个顺序来：
     *   ① `val next = BookPlan.afterSuccess(BookPlan.parse(Prefs.bookTasks(app)), latest.id, System.currentTimeMillis())`；
     *   ② `Prefs.setBookTasks(app, BookPlan.encode(next))` —— 整份写回，与界面同一套做法；
     *   ③ `BookAlarm.syncNow(app)` —— **删掉一条 ONCE 任务之后必须重排**，否则系统里那条
     *      闹钟还在（`BookAlarm` 是先全撤再全排，所以它会跟着新账本一起消失）。
     *
     * 顺序上有一处必须当心：`runTask` 里现在那句 `writeBack(app, updated)` 是**整份写回**
     * 并把座位记录写上去的，它一定要排在 ① **之前**；排在之后会把刚删掉的那条 ONCE 任务
     * 又写回账本（`writeBack` 只在「账本里已经没有这个编号」时才什么都不写，而那时它还在）。
     *
     * @param list 现在的账本（调用方从 [Prefs] 读出来、过 [parse] 的那一份）
     * @param taskId 这一次跑成的任务编号
     * @param now 这一次跑成的时刻（epoch 毫秒），写进 [Task.lastRunAt]
     */
    fun afterSuccess(list: List<Task>, taskId: String, now: Long): List<Task> {
        val id = taskId.trim()
        if (id.isEmpty()) return list
        if (list.none { it.id == id }) return list
        return list.mapNotNull { task ->
            if (task.id != id) {
                task
            } else if (task.repeat == Repeat.ONCE) {
                null
            } else {
                task.copy(lastRunAt = now)
            }
        }
    }

    /**
     * 续约该在什么时候动手：**结束时刻前 [leadMinutes] 分钟**。已经过了就回 `null`。
     *
     * 回 `null`（而不是 `0`）是刻意的：`0` 是一个**合法的 epoch 毫秒**，调用方拿到它只会
     * 把闹钟排到 1970 年去，或者把它当成「没设」而静默不续 —— 两种都是一声不响地坏了。
     * 空值只有一个意思：这一条现在没什么可续的。（SeatReminder 那边的 `0` 是「这条不排」，
     * 因为那是一个**用户选出来的档位**；这里没有这种档位，所以不留 `0` 这个哨兵值。）
     *
     * @param bookingEnd 这次预约的结束时刻（epoch 毫秒）。**不是正数就是「不知道」**，回 `null`
     *   —— 不知道结束时刻却去续，只能瞎猜一个时间点
     * @param leadMinutes 提前几分钟动手。小于 1 都按 1 分钟算（与 SeatReminder 的
     *   `saneAhead` 同一个取舍：提前量落在结束之后没有意义，而 0 会让「续约」和「到点释放」
     *   撞在同一毫秒上）
     * @return 严格大于 [now] 的动手时刻；没什么可续的回 `null`
     */
    fun renewPlan(bookingEnd: Long, now: Long, leadMinutes: Int = DEFAULT_LEAD_MINUTES): Long? {
        if (bookingEnd <= 0L) return null
        val lead = if (leadMinutes < 1) 1 else leadMinutes
        val at = bookingEnd - lead.toLong() * MINUTE_MS
        // 算出来的时刻必须严格在将来；顺带挡掉 at <= 0 这种「算出来是个不是时刻的数」
        if (at <= now || at <= 0L) return null
        return at
    }

    /**
     * 从候选座位号里挑一个：**同样输入必给同样输出**，与候选的先后顺序无关。
     *
     * 规则是「[scoreOf] 分数最大的那个，同分取小号」。为什么不是「取第一个」或者
     * 「按候选顺序抽一个」：候选是调用方按平台回包拼出来的，**同一份数据换个遍历顺序
     * （或者平台换了返回顺序）结果就会变**，那样用户看到的「挑中的座位」每次刷新都不一样，
     * 也没法复现。用确定性哈希之后：同样的候选永远挑同一个座位，候选里多一个少一个才可能变。
     *
     * 为什么不用 `Random()`：`Random()` 抽出来的东西**没法在单测里断言**（只能说「结果在候选里」），
     * 而这条规则可以被钉死成「算两遍一模一样」「换个顺序一模一样」。抽签的「随机性」由
     * 调用方通过 [seed] 给（比如当天日期，或者这一轮的序号）—— 换 seed 就是另一场抽签，
     * 这属于调用方要的语义，不归这一层管。
     *
     * @param ids 候选座位号（可以重复、可以乱序）
     * @param seed 抽签用的种子。同样的 ids + 同样的 seed = 同样的结果
     * @return 挑中的座位号；[ids] 是空表时回 `null`（**不是 0**：0 可能是一个真的座位号）
     */
    fun pickCandidate(ids: List<Int>, seed: Long): Int? {
        if (ids.isEmpty()) return null
        var bestId = 0
        var bestScore = 0
        var has = false
        for (id in ids) {
            val score = scoreOf(seed, id)
            if (!has || score > bestScore || (score == bestScore && id < bestId)) {
                bestId = id
                bestScore = score
                has = true
            }
        }
        return if (has) bestId else null
    }

    /**
     * 下一个编号：从现有账本里**最大的那个 [ID_PREFIX] 数字**往后加一（一个都没有就从 1 开始）。
     *
     * 为什么不用时间戳：同一秒里连点两次「加一条」会撞出同一个编号（这一层的账本按编号覆盖，
     * 撞号等于后一条把前一条顶掉，用户加的第三条凭空消失）。为什么用字符串而不是自增整数：
     * 调用方给的编号本来就是字符串（界面拿它当行的键），而且以后想换一套编号规则时不必改账本。
     *
     * 认不出的编号（`手写的`、别的程序写进去的、空串）**不参与计数、也不影响结果** ——
     * 与 [parse] 同一个口径：读不懂的就当它不在，不猜它的意思。
     */
    fun nextId(existing: List<Task>): String {
        var max = 0L
        for (task in existing) {
            val id = task.id.trim()
            if (!id.startsWith(ID_PREFIX)) continue
            val n = id.substring(ID_PREFIX.length).toLongOrNull() ?: continue
            if (n > max) max = n
        }
        return ID_PREFIX + (max + 1)
    }

    // ---------------------------------------------------------------- 内部实现

    /** `true` → `1`、`false` → `0`。见 [encode] 对布尔写法的说明。 */
    private fun boolText(v: Boolean): String = if (v) "1" else "0"

    /**
     * 模式那一列认不认得出。**只认枚举自己的名字**（[Mode.name]），别的一律回 `null`
     * 表示「这一行丢掉」：写小写、写中文、写一个我们没见过的模式，都不是能靠猜补齐的东西。
     */
    private fun modeOf(text: String): Mode? = when (text) {
        Mode.LAST_SEAT.name -> Mode.LAST_SEAT
        Mode.RANDOM_SEAT.name -> Mode.RANDOM_SEAT
        else -> null
    }

    /** 重复档位那一列认不认得出。口径同 [modeOf]：只认枚举自己的名字，别的一律丢掉那一行。 */
    private fun repeatOf(text: String): Repeat? = when (text) {
        Repeat.DAILY.name -> Repeat.DAILY
        Repeat.WEEKLY.name -> Repeat.WEEKLY
        Repeat.MONTHLY.name -> Repeat.MONTHLY
        Repeat.ONCE.name -> Repeat.ONCE
        else -> null
    }

    /**
     * 馆区那一列认不认得出。口径同 [modeOf]：**只认枚举自己的名字**（`LIANHUA` / `SONGSHAN`），
     * 写小写、写中文（「莲花街」）、写没见过的档位一律回 `null` 让调用方丢掉那一行 ——
     * 猜错馆区的后果是在一个用户没设过的校区提交预约。
     *
     * `ANY` 也认得出来（有人手写账本时写上了它），但 [encode] 正常情况下**不写**这一列。
     */
    private fun campusOf(text: String): Campus? = when (text) {
        Campus.ANY.name -> Campus.ANY
        Campus.LIANHUA.name -> Campus.LIANHUA
        Campus.SONGSHAN.name -> Campus.SONGSHAN
        else -> null
    }

    /** 开关那一列认不认得出。**只有 `1` 与 `0` 两个写法**，别的一律回 `null`（丢掉那一行）。 */
    private fun boolOf(text: String): Boolean? = when (text) {
        "1" -> true
        "0" -> false
        else -> null
    }

    /**
     * 读一列「天数集合」（星期几或号数），逗号分隔。
     *
     * 空串是**合法的**（这一档还没选任何一天）：回空集，不是 `null`。两项「不丢」的写法
     * （与 [saneHour] 同一个取舍：越界只挪数字、不丢整条任务）：
     *  · 落在 [low]..[high] 之外的数字**夹进区间**收下（星期几写 9 就是周日、写 0 就是周一）；
     *  · 项的两端空白去掉（`1, 3` 与 `1,3` 一样）。
     *
     * 真正回 `null`（让调用方**丢掉整行**）的只有一种：**有一个空项**（`1,,3`）或者某一项
     * 根本不是数字（`1,十五`）—— 那不是「数字写坏了」，是这一行本身被人写坏了，
     * 与 [parse] 的「认不出绝不猜」同一条：猜错一天的后果是在一个用户没设过的日子去提交预约。
     */
    private fun daysOf(text: String, low: Int, high: Int): Set<Int>? {
        val t = text.trim()
        if (t.isEmpty()) return emptySet()
        val out = sortedSetOf<Int>()
        for (piece in t.split(",")) {
            val one = piece.trim()
            if (one.isEmpty()) return null
            val n = one.toIntOrNull() ?: return null
            out.add(when {
                n < low -> low
                n > high -> high
                else -> n
            })
        }
        return out
    }

    /**
     * 读 [Repeat.ONCE] 的那一列日期，`yyyy-MM-dd`。
     *
     * 空串（还没设）与认不出的写法都回 `null`，让调用方丢掉那一行：**绝不拿今天顶上**
     * （那会在今天去提交一次用户没设过的预约）。日期本身要真存在（`2026-02-30` 不算），
     * 所以解析器关掉了宽松模式。
     */
    private fun onceOf(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        return if (dayStartOf(t) == null) null else t
    }

    /** `yyyy-MM-dd` → 那天零点的绝对时刻；空串、认不出、或者日历上不存在的那一天回 `null`。 */
    private fun dayStartOf(text: String): Long? {
        val t = text.trim()
        if (t.length != 10) return null
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.isLenient = false
        return try {
            val d = fmt.parse(t) ?: return null
            val cal = Calendar.getInstance()
            cal.time = d
            // 解析器给的时分秒是 0，但换个时区实现可能带上别的；这里一律归零，做成「那一天零点」
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 把一个 `yyyy-MM-dd` 的日期日做成 `2026-11-01` 这种写法（[describe] 与 [repeatText] 用）。
     *
     * 走 `SimpleDateFormat` 而不是自己拼字符串：拼字符串会把「时区把零点挪到前一天」
     * 这种事写错，而这里要的是**日历上那一天**。
     */
    private fun dateTextOf(dayStart: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dayStart)

    /** 把 [at] 那一天（时刻不动）交给 `Calendar`，方便按天加减。 */
    private fun dayOf(at: Long): Calendar {
        val cal = Calendar.getInstance()
        cal.timeInMillis = at
        return cal
    }

    /** 某一天的 [hour] 点 [minute] 分（秒与毫秒归零）。 */
    private fun atClock(dayStart: Long, hour: Int, minute: Int): Long {
        val cal = dayOf(dayStart)
        cal.set(Calendar.HOUR_OF_DAY, saneHour(hour))
        cal.set(Calendar.MINUTE, saneMinute(minute))
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /**
     * [day] 这一天（当天任意时刻）符不符合 [Task.repeat] 的规则。
     *
     * [Repeat.ONCE] 不在这里判（它在 [nextTriggerAt] 里单独收口，因为它的「哪一天」是一个
     * 具体日期而不是一条周期性规则）。[Repeat.DAILY] 恒真。
     */
    private fun matchesDay(task: Task, day: Long): Boolean = when (task.repeat) {
        Repeat.DAILY -> true
        Repeat.WEEKLY -> dayOfWeekOf(dayOf(day).get(Calendar.DAY_OF_WEEK)) in weekdaysOf(task.weekdays)
        Repeat.MONTHLY -> dayOf(day).get(Calendar.DAY_OF_MONTH) in monthDaysOf(task.monthDays)
        Repeat.ONCE -> false
    }

    /**
     * 确定性打分：FNV-1a 32 位哈希，喂进去的字节依次是 [seed] 的 8 个字节（高位在前）、
     * 然后是 [id] 的 4 个字节（高位在前），最后 `and 0x7FFFFFFF` 保证非负。
     *
     * 与 [com.haut.assistant.seat.SeatReminder.requestCodeOf] 是同一套哈希（同源同算法，
     * 只是喂的字节不同），所以这个工程里「稳定编号」只有一种算法，不用记两套。
     *
     * 为什么不用 `String.hashCode()` 或者 `id.hashCode()`：那两者没有跨版本承诺，
     * 而这条规则的全部价值就是「换个版本、换台手机，同一份候选挑出来的还是同一个座位」。
     * 为什么高位在前而不是用 `ByteBuffer`：这一层不许引额外的类，也不依赖本机字节序。
     */
    private fun scoreOf(seed: Long, id: Int): Int {
        var hash = 0x811C9DC5.toInt()
        for (shift in 56 downTo 0 step 8) {
            hash = hash xor ((seed ushr shift).toInt() and 0xFF)
            hash *= 0x01000193
        }
        for (shift in 24 downTo 0 step 8) {
            hash = hash xor ((id ushr shift) and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }
}
