package com.haut.assistant.lib

import com.haut.assistant.net.api.ZfJson
import org.json.JSONArray
import org.json.JSONObject

/**
 * 智慧空间综合平台（wslib，RuoYi 系）的回包 → 界面模型（纯逻辑，零 Android import）。
 *
 * ## 实测出来的形状（2026-10-15，匿名可读，样本 `_work/lib/seat_sample.json`、`seat_layout.json`、`seat_hit.json`）
 * 这一套接口是 RuoYi 生成的，**同一个平台里三种外壳**：
 *   · `{code:200, msg, data:[…]}`      —— 规则、区划树
 *   · `{code:200, msg, rows:[…]}`      —— 空间那一半（`/api/haizhiscreen/` 下那几个）
 *   · `{code:200, msg, <名字>[…]}`     —— 座位那一半（`builderInfo` / `layerList` / `regionList` / `seatList` / `timeList` / `list`）
 * 所以读列表一律走 [rowsOf]，按候选键挨个试；`code != 200` 时**回 null**，
 * 让调用方说「平台这次没给数据」，不要拿空列表冒充「没有」。
 *
 * ## 三个实测坑（写界面的人必须知道）
 * 1. **`regionList` 里 `can` 是布尔、`cannum` 才是数字**：`can=true` 表示这个区域今天能约，
 *    `cannum`/`num` 是可约/总座位数。第一版把 `can` 当数字读，结果挑不出任何区域。
 * 2. **座位图必须传「从当前时刻起」的时间窗**：实测拿当天 08:00–22:00 去问，66 个座位
 *    的 `isCan` 全是 0（早过的时间段不给选），换成「现在+10 分钟 → 今天 22:00」同一个区域
 *    就有 4 个 `isCan=1`。所以界面上的时间要取服务器给的 [DefaultTime]，不要自己拼整点。
 * 3. **`/api/seatbook/continuitybooking/query` 不会替你分组**：它回的就是「可约座位」那批
 *    （实测与 `layout/query?isCan=1` 逐条相同）——「几个人连座」得自己按桌号与字母算，见 [SeatPick]。
 */
object SeatJson {

    // ---------------------------------------------------------------- 模型

    /** 一栋馆（座位侧的 `builderInfo`） */
    data class Building(val id: Int, val name: String)

    /** 一层楼（座位侧的 `layerList`） */
    data class Layer(val id: Int, val name: String, val buildingId: Int, val isOpen: Boolean)

    /**
     * 一个座位区（`regionList` 的一项）。
     *
     * @param canBook    `can`：这个区域今天能不能约（**布尔**）
     * @param available  `cannum`：可约座位数
     * @param total      `num`：座位总数
     * @param openTime   `07:30` 这种
     * @param continuity `isContinuity`：允不允许几个人连着约
     */
    data class Region(
        val id: Int,
        val layerId: Int,
        val name: String,
        val openTime: String,
        val closeTime: String,
        val canBook: Boolean,
        val available: Int,
        val total: Int,
        val continuity: Boolean
    ) {
        /** 界面上那句「可约 4 / 66 个座位」 */
        val countText: String get() = "可约 $available / $total 个座位"
    }

    /** 一个座位（`seatList` 的一项） */
    data class Seat(
        val id: Int,
        val name: String,
        /** `A` / `B` … 桌内的座号字母 */
        val short: String,
        /** `1` / `2` 这种原始状态码；界面上不直接显示，见 [can] */
        val status: String,
        val can: Boolean,
        val layerId: Int,
        val regionId: Int,
        val regionName: String
    ) {
        /** 桌号（`三层东书库南区 03桌 B座` → `03桌`）；认不出回空串 */
        val table: String get() = SeatPick.tableOf(name)
    }

    /** 一次座位图查询的结果（`layout` + `seatList`） */
    data class SeatLayout(val regionName: String, val seats: List<Seat>)

    /**
     * 服务器给的默认可选时间（`getDefaultTime`）。
     *
     * `startTime` 实测是**当前时刻**（16:18 这种，不是整点），`endTime` 是闭馆时间；
     * `isCanSetTime` 为 `0` 时表示「时间由系统定，用户不能改」。
     */
    data class DefaultTime(
        val canSetTime: Boolean,
        val startTime: String,
        val endTime: String,
        val startDate: String,
        val endDate: String
    )

    /** 一个研讨间/空间（`/api/haizhiscreen/room/list` 的 `rows`） */
    data class Room(
        val id: Int,
        val name: String,
        val area: String,
        val size: String,
        val building: String,
        val layer: String,
        /** `1` 这种原始状态；没有可靠的「空着」判据时不要猜（见 [RoomStatusText]） */
        val status: String,
        /**
         * 正在用这间的是哪个单位（`stsBookingInfo.deptName`）。
         *
         * **只取单位，不取姓名/手机号**：平台那份回包里 `stsBookingInfo` 带着真实学生的
         * `nickName`/`telephone`，界面上一个字都不显示（空着就是空着）。
         */
        val usedBy: String,
        val courseTimes: List<CourseTime>
    ) {
        /** 「12平方米 · 6人」 */
        val specText: String
            get() = listOf(area, size).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** 空间里的节次时段（房间对象里带的 `courseTimeInfo`） */
    data class CourseTime(val label: String, val start: String, val end: String, val can: String)

    /** 空间统计（`{all:11, booking:7}`） */
    data class RoomStat(val all: Int, val booking: Int) {
        val freeText: String get() = "共 $all 间，今天已有 $booking 间被约"
    }

    /**
     * 一条预约记录。
     *
     * 座位预约（`/api/seatbook/user/mybooking`）与空间预约（`/api/h5user/my/booking`）
     * 是两个接口、字段名不完全一样；这里统一成一份界面能直接画的模型，
     * **认不出的一律留空**（[what] 空就说明「这条记录没写约的是哪个座位/房间」）。
     *
     * @param status 原始状态码（RuoYi 那套：1 已预约、1000 已签到、5 已取消…**未逐个实证**）
     * @param descr 平台自己那句状态话（实测：「用户取消预约」「正常签退」）；有它就以它为准
     */
    data class Booking(
        val id: String,
        /** 约的是什么：座位名或房间名 */
        val what: String,
        /** 在哪儿：区域 / 楼层 / 馆 */
        val where: String,
        val start: String,
        val end: String,
        val status: String,
        val signIn: String,
        /** true = 空间（研讨间），false = 座位 */
        val isRoom: Boolean,
        /**
         * 平台自己写的状态说明（`descr`）。
         *
         * 真账号上看到的两条：`5` 写「用户取消预约」、`6` 写「正常签退」。平台给了原话就
         * **照它说**（比下面那张状态码表可靠）；它没写才用状态码表，认不出的状态码如实说没见过。
         */
        val descr: String = "",
        /**
         * 座位 id（真回包里的 `seatId`，如 `756`）。
         *
         * 原来没读它，于是「预约助手」只能记下座位名、复现不了同一个座位。认不出回 **0**
         * （0 不是合法座位号）—— 与「区域 / 楼层 id」一样，**拿不到就说拿不到**，
         * 不许拿别的数字凑。
         */
        val seatId: Int = 0,
        /**
         * 区域 id（真回包里的 `buildingLayerRegionId`，如 `15`；有的接口写作 `regionId`）。
         *
         * 随机选座 / 复现上一次座位都要它；认不出回 0。
         */
        val regionId: Int = 0
    ) {
        /** 界面上那句状态；没见过的状态码**如实说没见过**，不猜 */
        val statusText: String
            get() {
                if (descr.isNotBlank()) return descr
                return when (status.trim()) {
                    "1" -> "已预约"
                    "2" -> "已签到"
                    "3" -> "临时离开"
                    "4" -> "临时离开回来了"
                    "1000" -> "已签到"
                    // 6 是 2026-10-15 在真账号上看到的（回包里 descr 写着「正常签退」）
                    "6" -> "用完了（正常签退）"
                    "5" -> "已取消"
                    "" -> "状态没写"
                    else -> "状态码 $status（还没见过这个状态）"
                }
            }

        /**
         * 「2026-10-15 16:30 → 18:00」；有一头没有就照实显示一头。
         *
         * 平台回的是 `2026-10-15 13:13:00`（带秒），界面上那一行放不下，这里把
         * 结尾的 `:00` 收掉；**不改日期部分**，也不猜平台没给的那一头。
         */
        val timeText: String
            get() {
                val a = short(start)
                val b = short(end)
                return when {
                    a.isBlank() && b.isBlank() -> "时间没写"
                    b.isBlank() -> a
                    a.isBlank() -> "到 $b"
                    else -> "$a → $b"
                }
            }

        private fun short(raw: String): String {
            val t = raw.trim()
            val sp = t.indexOf(' ')
            if (sp <= 0) return t
            val day = t.substring(0, sp)
            val time = t.substring(sp + 1)
            // 只有「日期 + HH:mm:ss」这种完整写法才收秒；光一个「22:00」不动它
            return if (time.length == 8 && time.endsWith(":00")) "$day ${time.substring(0, 5)}" else t
        }
    }

    // ---------------------------------------------------------------- 解析

    /**
     * 读一个 RuoYi 列表回包。
     *
     * @param keys 候选键（按顺序试）：`rows` / `data` / `layerList` / …
     * 不是 JSON、`code != 200`、没有任何候选键 ⇒ 回 **null**（认不出，不是空）
     */
    fun rowsOf(text: String, vararg keys: String): List<JSONObject>? {
        val root = ZfJson.parse(text) ?: return null
        if (root.has("code") && root.optInt("code", 0) != 200) return null
        for (k in keys) {
            when (val v = root.opt(k)) {
                is JSONArray -> return ZfJson.rows(v)
                is JSONObject -> {
                    // RuoYi 的分页有时是 {data:{list:[…]}}：往里再找一层（找到就用它）
                    for (inner in NESTED_KEYS) {
                        val a = v.optJSONArray(inner)
                        if (a != null) return ZfJson.rows(a)
                    }
                }
            }
        }
        return null
    }

    private val NESTED_KEYS = listOf("list", "rows", "data", "records")

    /**
     * 我的预约记录。
     *
     * 座位与空间两个接口的字段名不一样，这里按候选键挨个试；**认不出的字段留空**，
     * 界面照实说「这条记录没写约的是哪个座位」，不要随手填一个像样的默认值。
     */
    fun bookings(text: String): List<Booking>? =
        rowsOf(text, "rows", "data", "list", "bookingList", "seatList")?.map { o ->
            val seatName = ZfJson.str(o, "seatName")
            val roomName = ZfJson.str(o, "roomName")
            Booking(
                id = ZfJson.str(o, "bookingId", "id", "recId"),
                what = seatName.ifBlank { roomName },
                where = listOf(
                    ZfJson.str(o, "regionName"),
                    ZfJson.str(o, "layerName"),
                    ZfJson.str(o, "buildingName")
                ).filter { it.isNotBlank() }.joinToString(" · "),
                start = ZfJson.str(o, "startDate", "startTime", "starttime", "beginTime"),
                end = ZfJson.str(o, "endDate", "endTime", "endtime", "finishTime"),
                status = ZfJson.str(o, "bookingStatus", "status"),
                signIn = ZfJson.str(o, "signInTime", "signinTime"),
                isRoom = seatName.isBlank() && roomName.isNotBlank(),
                // 平台自己那句状态说明（真样本里 5 写「用户取消预约」、6 写「正常签退」）
                descr = ZfJson.str(o, "descr", "statusDescr", "remark"),
                // 座位 id 与区域 id：预约助手复现「上一次的座位」要用；认不出回 0，不猜
                seatId = ZfJson.int(o, "seatId", "seatid"),
                regionId = ZfJson.int(o, "buildingLayerRegionId", "regionId", "regionid", "layerRegionId")
            )
        }

    /** 平台的错误话术（`msg` 原文，如「验证码错误」「登录状态已过期」） */
    fun message(text: String): String = ZfJson.message(ZfJson.parse(text))

    /** 平台状态码（不是 JSON 回 -1） */
    fun code(text: String): Int {
        val root = ZfJson.parse(text) ?: return -1
        return root.optInt("code", -1)
    }

    fun buildings(text: String): List<Building>? =
        rowsOf(text, "builderInfo", "build", "rows", "data")?.mapNotNull { o ->
            val id = ZfJson.int(o, "id", "recId")
            val name = ZfJson.str(o, "buildingName", "remark", "name")
            if (name.isBlank()) null else Building(id, name)
        }

    fun layers(text: String): List<Layer>? =
        rowsOf(text, "layerList", "layer", "rows", "data")?.mapNotNull { o ->
            val name = ZfJson.str(o, "layerName", "name")
            if (name.isBlank()) null
            else Layer(
                id = ZfJson.int(o, "id", "recId"),
                name = name,
                buildingId = ZfJson.int(o, "buildingId"),
                isOpen = ZfJson.str(o, "isOpen") != "0"
            )
        }

    fun regions(text: String): List<Region>? =
        rowsOf(text, "regionList", "data", "rows")?.mapNotNull { o ->
            val name = ZfJson.str(o, "regionName", "name")
            if (name.isBlank()) null
            else Region(
                id = ZfJson.int(o, "id", "regionId", "recId"),
                layerId = ZfJson.int(o, "buildingLayerId", "layerId"),
                name = name,
                openTime = ZfJson.str(o, "openDate"),
                closeTime = ZfJson.str(o, "closeDate"),
                canBook = ZfJson.str(o, "can").equals("true", true) || ZfJson.str(o, "can") == "1",
                available = ZfJson.int(o, "cannum"),
                total = ZfJson.int(o, "num"),
                continuity = ZfJson.int(o, "isContinuity") == 1
            )
        }

    /**
     * 座位图。
     *
     * `layout` 里带区域名（有时候 `seatList` 为空但 `layout` 有，那是「这个区今天没有可选座位」）。
     */
    fun seats(text: String): SeatLayout? {
        val root = ZfJson.parse(text) ?: return null
        if (root.has("code") && root.optInt("code", 0) != 200) return null
        val arr = root.optJSONArray("seatList") ?: return null
        val layout = ZfJson.obj(root, "layout")
        val regionName = ZfJson.str(layout, "regionName")
        return SeatLayout(
            regionName = regionName,
            seats = ZfJson.rows(arr).map { s ->
                Seat(
                    id = ZfJson.int(s, "id"),
                    name = ZfJson.str(s, "seatName"),
                    short = ZfJson.str(s, "seatShortName"),
                    status = ZfJson.str(s, "seatStatus"),
                    can = ZfJson.int(s, "isCan") == 1,
                    layerId = ZfJson.int(s, "buildingLayerId"),
                    regionId = ZfJson.int(s, "buildingLayerRegionId"),
                    regionName = ZfJson.str(s, "regionName").ifBlank { regionName }
                )
            }
        )
    }

    fun defaultTime(text: String): DefaultTime? {
        val root = ZfJson.parse(text) ?: return null
        if (root.has("code") && root.optInt("code", 0) != 200) return null
        val s = ZfJson.str(root, "startTime")
        if (s.isBlank()) return null
        return DefaultTime(
            canSetTime = ZfJson.str(root, "isCanSetTime") == "1" || ZfJson.str(root, "isCanSetTime").equals("true", true),
            startTime = s,
            endTime = ZfJson.str(root, "endTime"),
            startDate = ZfJson.str(root, "startDate"),
            endDate = ZfJson.str(root, "endDate")
        )
    }

    /** 整点表（`timeList` 的 `{time:"7:00"}`，实测 7:00…22:00 共 16 条） */
    fun hours(text: String): List<String>? =
        rowsOf(text, "timeList", "list", "data")?.mapNotNull { o -> ZfJson.str(o, "time").ifBlank { null } }

    /** 预约规则（`/api/seatbook/layout/rule` 的 `data[].content`） */
    fun rules(text: String): List<String>? =
        rowsOf(text, "data", "rows")?.mapNotNull { o -> ZfJson.str(o, "content").ifBlank { null } }

    /** 研讨间列表（空间那一半用 `rows`） */
    fun rooms(text: String): List<Room>? =
        rowsOf(text, "rows", "data")?.mapNotNull { o ->
            val name = ZfJson.str(o, "roomName")
            if (name.isBlank()) null
            else Room(
                id = ZfJson.int(o, "recId", "id", "roomId"),
                name = name,
                area = ZfJson.str(o, "roomArea"),
                size = ZfJson.str(o, "roomSize"),
                building = ZfJson.str(o, "buildingName"),
                layer = ZfJson.str(o, "layerName"),
                status = ZfJson.str(o, "roomStatus"),
                usedBy = o.optJSONObject("stsBookingInfo")?.let { b -> ZfJson.str(b, "deptName") }.orEmpty(),
                courseTimes = ZfJson.rows(o.optJSONArray("courseTimeInfo")).map { c ->
                    CourseTime(
                        label = ZfJson.str(c, "courseSequence"),
                        start = ZfJson.str(c, "start", "winterStart"),
                        end = ZfJson.str(c, "end", "winterEnd"),
                        can = ZfJson.str(c, "isCan")
                    )
                }
            )
        }

    /** 空间统计（顶层就是 `all` / `booking`，没有 data 壳） */
    fun roomStat(text: String): RoomStat? {
        val root = ZfJson.parse(text) ?: return null
        if (!root.has("all") && !root.has("booking")) return null
        return RoomStat(ZfJson.int(root, "all"), ZfJson.int(root, "booking"))
    }
}
