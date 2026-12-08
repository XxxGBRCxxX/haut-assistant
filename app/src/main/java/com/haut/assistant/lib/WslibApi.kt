package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.ZfJson
import java.net.URLEncoder

/**
 * 智慧空间综合平台（wslib.haut.edu.cn，RuoYi 系）。
 *
 * ## 前后端约定（2026-10-15 实测 + 公开 api-docs）
 * - 前端前缀 `/stage-api`，后端上下文是 `/spacelink`（401 文案里能看到），**这里只用 `/stage-api`**。
 * - 登录：`GET /stage-api/captchaImage` 拿 `uuid` + 裸 base64 JPEG；`POST /stage-api/login`
 *   交 `{username, password, code, uuid}`，成功回 `token`；之后每个请求带
 *   `Authorization: Bearer <token>`。**密码是明文提交**（前端没有加密），
 *   所以密码只能来自本机保险柜 / 用户当场输入，绝不落盘到图书馆的文件里。
 * - **验证码是算式题**（实测图上是「6×5=?」）：让用户自己看图填。
 * - 查座位/空间**不需要登录**；预约、取消、「我的预约」需要登录。
 *
 * ## 时间参数
 * `starttime` / `endtime` 是 `YYYY-MM-DD HH:mm`（要 URL 编码，这里用 [enc]），
 * 而且**只能是当天**（约明天报 `seat.10057`；写 `HH:mm` 报 `seat.10094`）。
 * 所以界面上要按 [defaultTime] 给的窗口来，不要自己拼整点。
 */
class WslibApi(
    val http: LibHttp = LibHttp(LibHttp.HOST_WSLIB, REFERER)
) {

    /** 登录后拿到的 token；为空就是没登录（读接口照样能用） */
    var token: String = ""
        private set

    fun useToken(t: String) {
        token = t.trim()
    }

    fun isLoggedIn(): Boolean = token.isNotBlank()

    private fun auth(): Map<String, String> =
        if (token.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $token")

    // ------------------------------------------------------------ 登录

    /** 取验证码：`uuid` 与**裸 base64 的 JPEG**（要由界面自己解成图片给用户看） */
    fun captcha(): NetResult<Captcha> = when (val r = http.get("/stage-api/captchaImage")) {
        is NetResult.Ok -> parseCaptcha(r.data)?.let { NetResult.Ok(it) }
            ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT)
        is NetResult.NeedLogin -> r
        is NetResult.Rejected -> r
        is NetResult.Failed -> r
    }

    /**
     * 登录。成功时把 token 记在 [token] 里，并回 [NetResult.Ok]（值是服务器那句 `msg`）。
     *
     * 失败一定是 [NetResult.Rejected]，`message` 直接用服务器的话（「验证码错误」「密码错误」…）。
     */
    fun login(studentNo: String, password: String, code: String, uuid: String): NetResult<String> {
        val body = org.json.JSONObject()
            .put("username", studentNo)
            .put("password", password)
            .put("code", code)
            .put("uuid", uuid)
            .toString()
        return when (val r = http.postJson("/stage-api/login", body)) {
            is NetResult.Ok -> {
                val root = ZfJson.parse(r.data)
                val t = ZfJson.str(root, "token")
                if (t.isBlank()) {
                    NetResult.Rejected(ZfJson.int(root, "code"), ZfJson.message(root).ifBlank { LOGIN_NO_TOKEN })
                } else {
                    token = t
                    NetResult.Ok(ZfJson.message(root).ifBlank { "登录成功" })
                }
            }
            is NetResult.NeedLogin -> r
            is NetResult.Rejected -> r
            is NetResult.Failed -> r
        }
    }

    // ------------------------------------------------------------ 座位（读，不需要登录）

    fun buildings(): NetResult<List<SeatJson.Building>> =
        listParsed(http.get("/stage-api/api/seatbook/layout/building")) { SeatJson.buildings(it) }

    /**
     * 一栋馆舍的楼层。
     *
     * 两层信息都在这份回包里（2026-10-16 实测）：`layerName` 带着馆名前缀
     * （「莲花街图书馆三层」「东区图书馆二层」），`isOpen` 是平台自己的开关
     * （东区那层是 `0`，它的座位图接口一律回 `code 1111` 空正文）。所以「这个馆区有没有
     * 能约的区域」是拿这份层表算出来的，见 `assistant/BookRunner.kt` 的 `planRegions`。
     */
    fun layers(buildingId: Int): NetResult<List<SeatJson.Layer>> =
        listParsed(http.get("/stage-api/api/seatbook/layout/layer?buildingid=$buildingId")) { SeatJson.layers(it) }

    /**
     * 全部区域（50KB 上下；一次拿回来在本地按楼层筛，比每层打一次稳）。
     *
     * ⚠️ **区域回包里没有馆舍**：`regionList[]` 只有 `buildingLayerId`，`layerName` 是 `null`、
     * 也没有 `buildingId`（2026-10-16 实测）。所以「按馆区取区域」必须先把 [layers] 拿回来，
     * 用 `region.layerId == layer.id` 拼一下才认得出这个区域属于哪一栋 ——
     * 预约助手那边就是这条（`assistant/BookRunner.kt` 的 `planRegions`），
     * 界面筛选那边是 `lib/SeatFilter.buildingOf`。
     */
    fun regions(): NetResult<List<SeatJson.Region>> =
        listParsed(http.get("/stage-api/api/seatbook/layout/region")) { SeatJson.regions(it) }

    /**
     * 默认可约时段（今天）。
     *
     * ⚠️ [regionId] **不许传 0**：2026-10-16 实测 `getDefaultTime?regionid=0` 回 HTTP 200 +
     * `{「msg」:null,「code」:500}`（同一个 0 传给 [seats] 也是 500）。所以问之前必须先在本地
     * 按馆区与层筛出**一个真区域**再问它 —— 预约助手那边就是这么做的
     * （`assistant/BookRunner.kt` 的 `planRegions`）。签名上留默认值 0 只是因为改它要动别的
     * 调用点；**传 0 等于白问一趟**。
     */
    fun defaultTime(regionId: Int = 0): NetResult<SeatJson.DefaultTime> =
        when (val r = http.get("/stage-api/api/seatbook/layout/getDefaultTime?regionid=$regionId")) {
            is NetResult.Ok -> SeatJson.defaultTime(r.data)?.let { NetResult.Ok(it) }
                ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT)
            is NetResult.NeedLogin -> r
            is NetResult.Rejected -> r
            is NetResult.Failed -> r
        }

    /** 整点表（7:00 … 22:00） */
    fun hours(): NetResult<List<String>> =
        listParsed(http.get("/stage-api/api/seatbook/layout/time")) { SeatJson.hours(it) }

    /** 预约规则（12 条，包括「不签到会释放」那条） */
    fun rules(): NetResult<List<String>> =
        listParsed(http.get("/stage-api/api/seatbook/layout/rule")) { SeatJson.rules(it) }

    /**
     * 座位图。
     *
     * [start] / [end] 用 [SeatJson.DefaultTime] 给的值（`2026-10-15 16:30` 这种）。
     * [onlyCan] = 只看能约的。
     */
    fun seats(regionId: Int, start: String, end: String, onlyCan: Boolean = true): NetResult<SeatJson.SeatLayout> =
        seatLayout("/stage-api/api/seatbook/layout/query?regionid=$regionId&starttime=${enc(start)}&endtime=${enc(end)}&isCan=${if (onlyCan) 1 else 0}")

    /** 连座候选（实测与 [seats] 同一批数据，「谁跟谁挨着」得自己算，见 [SeatPick]） */
    fun continuity(regionId: Int, start: String, end: String): NetResult<SeatJson.SeatLayout> =
        seatLayout("/stage-api/api/seatbook/continuitybooking/query?regionid=$regionId&starttime=${enc(start)}&endtime=${enc(end)}&isCan=1")

    // ------------------------------------------------------------ 空间（读）

    fun roomBuildings(): NetResult<List<SeatJson.Room>> =
        listParsed(http.get("/stage-api/api/haizhiscreen/room/list?pageNum=1&pageSize=50")) { SeatJson.rooms(it) }

    fun roomStat(): NetResult<SeatJson.RoomStat> =
        when (val r = http.get("/stage-api/api/haizhiscreen/room/statistics")) {
            is NetResult.Ok -> SeatJson.roomStat(r.data)?.let { NetResult.Ok(it) }
                ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT)
            is NetResult.NeedLogin -> r
            is NetResult.Rejected -> r
            is NetResult.Failed -> r
        }

    // ------------------------------------------------------------ 预约（写，需要登录）

    /** 我的座位预约；[status] 0 全部 / 1 已预约 / 1000 已签到 / 5 已取消 */
    fun mySeatBookings(status: Int = 0, page: Int = 1, limit: Int = 20): NetResult<List<SeatJson.Booking>> =
        listParsed(
            http.get("/stage-api/api/seatbook/user/mybooking?bookingstatus=$status&limit=$limit&page=$page", auth())
        ) { SeatJson.bookings(it) }

    /**
     * 预约一个座位（成功回服务器那句 msg）。
     *
     * ⚠️ `starttime` / `endtime` **必须带秒**（`2026-10-15 18:51:00`）：
     * 少写秒会回 HTTP 200 + `{「msg」:null,「code」:500}`（实测 2026-10-15），
     * 这就是用户说的「预约报错」。读接口（`layout/query`）两种写法都收，
     * 所以这里只在写接口上补秒 —— 见 [SeatWindow.exact]。
     */
    fun bookSeat(seatId: Int, start: String, end: String): NetResult<String> =
        plain(
            http.get(
                "/stage-api/api/seatbook/user/addbooking?channel=$CHANNEL&seatid=$seatId" +
                    "&starttime=${enc(SeatWindow.exact(start))}&endtime=${enc(SeatWindow.exact(end))}",
                auth()
            )
        )

    /** 取消座位预约 */
    fun cancelSeat(bookingId: String): NetResult<String> =
        plain(http.get("/stage-api/api/seatbook/user/cancel?bookingid=${enc(bookingId)}&channelType=$CHANNEL", auth()))

    // ------------------------------------------------------------ 签到 / 签退 / 临时离开（写，需要登录）
    //
    // 这一组是 2026-10-15 晚从平台公开的 api-docs 上逐字抄下来接上的（参数一个不多一个不少）：
    //   · `signin`   `bookingid, channelType, iscyc, lat, lon, positionType`
    //   · `signoff`  `bookingid, channelType`
    //   · `leave` / `leave4short` / `leave4long` / `leaveBack` / `leaveDelay`  `bookingid, channelType`(+minutes)
    //
    // **参数形状已在真账号上验过**（服务器不再回「缺参数」，只回业务码 `seat.10021` 这类），
    // 但**「签到成功」那一步没验到**：需要开馆时段 + 一条状态为「已预约」的预约，
    // 而闭馆前后平台连座位图都不给查（`seat.10081`）。细节见 `_work/lib/SIGN_NOTES.md`。
    // 所以界面上这些按钮的失败提示**一律照实呈服务器原话**，一个字都不许自己编。

    /**
     * 人员签到（在座签到）。
     *
     * [positionType] 是平台定义的定位来源：0 大屏 / 1 beacon / 2 wifi / 3 定位。
     * 默认给 0（大屏那条路）：这台模拟器没有真蓝牙/WiFi 定位，**哪一个值真能签上没验到**，
     * 所以界面上把它当「试一次」而不是承诺。
     */
    fun signIn(
        bookingId: String,
        lat: String = "",
        lon: String = "",
        positionType: Int = 0,
        iscyc: Boolean = false
    ): NetResult<String> {
        val url = StringBuilder("/stage-api/api/seatbook/user/signin?bookingid=${enc(bookingId)}&channelType=$CHANNEL")
        url.append("&positionType=$positionType&iscyc=$iscyc")
        if (lat.isNotBlank()) url.append("&lat=${enc(lat)}")
        if (lon.isNotBlank()) url.append("&lon=${enc(lon)}")
        return plain(http.get(url.toString(), auth()))
    }

    /** 人员签退（离开座位、结束这次使用） */
    fun signOff(bookingId: String): NetResult<String> =
        plain(http.get("/stage-api/api/seatbook/user/signoff?bookingid=${enc(bookingId)}&channelType=$CHANNEL", auth()))

    /**
     * 临时离开（短期那一种）。
     *
     * 平台另有 `leave`（普通）、`leave4long`（长期）两个近义接口，语义差别**没有实证**，
     * 所以这里只用文档里写明「短期」的那个，别的一律不碰。
     */
    fun leaveShort(bookingId: String): NetResult<String> =
        plain(http.get("/stage-api/api/seatbook/user/leave4short?bookingid=${enc(bookingId)}&channelType=$CHANNEL", auth()))

    /** 临时离开返回（回到座位） */
    fun leaveBack(bookingId: String): NetResult<String> =
        plain(http.get("/stage-api/api/seatbook/user/leaveBack?bookingid=${enc(bookingId)}&channelType=$CHANNEL", auth()))

    /**
     * 续约（把这条预约的结束时间往后延）。
     *
     * `endtime` 与预约一样**必须带秒**（[SeatWindow.exact]）；
     * 能延多长、要不要赶在结束前多久，平台有它自己的规矩 —— 这里只把请求发出去、
     * 把它的话原样带回来（失败时那句就是它给的原因）。
     */
    fun keepOn(bookingId: String, endTime: String): NetResult<String> =
        plain(
            http.get(
                "/stage-api/api/seatbook/user/keepon?bookingid=${enc(bookingId)}&channel=$CHANNEL" +
                    "&endtime=${enc(SeatWindow.exact(endTime))}",
                auth()
            )
        )

    /**
     * 随机选座（预约助手用）。
     *
     * 参数照文档：`channel, endtime, layerid, regionId, starttime`。**成功回包里给不给座位名没验到**
     * （闭馆前的 `seat.10081` 把这条也挡住了），所以预约助手那边约完必须再读一次
     * 「我的预约」才能说出约到了哪个座位，**不许拿请求里的 id 冒充结果**。
     */
    fun randomSeat(
        regionId: Int,
        start: String,
        end: String,
        layerId: Int = 0
    ): NetResult<String> =
        plain(
            http.get(
                "/stage-api/api/seatbook/user/random?channel=$CHANNEL&regionId=$regionId&layerid=$layerId" +
                    "&starttime=${enc(SeatWindow.exact(start))}&endtime=${enc(SeatWindow.exact(end))}",
                auth()
            )
        )

    /** 我的预约（进行中那半边）：`mybookingInProgress`，与 [mySeatBookings] 的字段一致 */
    fun mySeatBookingsInProgress(status: Int = 0, page: Int = 1, size: Int = 20): NetResult<List<SeatJson.Booking>> =
        listParsed(
            http.get("/stage-api/api/seatbook/user/mybookingInProgress?bookingstatus=$status&pageNum=$page&pageSize=$size", auth())
        ) { SeatJson.bookings(it) }

    /** 我的预约（历史那半边）：`mybookinghis` */
    fun mySeatBookingsHistory(status: Int = 0, page: Int = 1, size: Int = 20): NetResult<List<SeatJson.Booking>> =
        listParsed(
            http.get("/stage-api/api/seatbook/user/mybookinghis?bookingstatus=$status&pageNum=$page&pageSize=$size", auth())
        ) { SeatJson.bookings(it) }

    /** 我的空间预约（`type` 由服务器定义，实测未定；默认不传） */
    fun myRoomBookings(type: String = ""): NetResult<List<SeatJson.Booking>> =
        listParsed(http.get("/stage-api/api/h5user/my/booking" + if (type.isBlank()) "" else "?type=$type", auth())) { SeatJson.bookings(it) }

    /** 取消空间预约 */
    fun cancelRoom(bookingId: String): NetResult<String> =
        plain(http.get("/stage-api/api/h5user/cancel/booking?bookingId=${enc(bookingId)}", auth()))

    /**
     * 约一个研讨间（空间）。
     *
     * ⚠️ **这条的参数是按服务端公开的接口文档拼的，还没在真账号上验过**（写操作要登录）。
     * `POST /api/bigscreen/booking/add`，body 是 `StsBookingInfoBigScreenRequset`；
     * 文档里还有 `bookingTop`、`cardNo`、`pwd`、`usernos` 等字段，**一个都不猜** ——
     * 只送房间与时间，缺什么让服务器用它的原话告诉我们（那句话会原样显示给用户）。
     */
    fun bookRoom(roomId: Int, start: String, end: String, attenderNum: Int = 1): NetResult<String> {
        val body = org.json.JSONObject()
        body.put("roomId", roomId)
        body.put("startTime", start)
        body.put("endTime", end)
        body.put("attenderNum", attenderNum)
        return plain(http.postJson("/stage-api/api/bigscreen/booking/add", body.toString(), auth()))
    }

    // ------------------------------------------------------------ 内部


    /**
     * 回包里的 `code` 是不是「没登录 / 令牌过期」。
     *
     * RuoYi 系的这一支是 **HTTP 200 + body `code = 401`**（前端 `request.js` 里也按 401 跳登录），
     * 而 `LibHttp.run` 只认 **HTTP** 401/403 ⇒ 以前它一路走到这里变成 `Rejected(BAD_FORMAT)`，
     * 界面上说「格式看不懂」、状态那一行也只能说「这次没问到」。
     * 2026-10-16 用户那两张截图之后补上：状态必须说得出「登录过期」。
     */
    private fun isSessionGone(code: Int): Boolean = code == 401 || code == 403

    private fun <T> listParsed(raw: NetResult<String>, parse: (String) -> List<T>?): NetResult<List<T>> = when (raw) {
        is NetResult.Ok -> {
            val code = ZfJson.int(ZfJson.parse(raw.data), "code")
            if (isSessionGone(code)) {
                NetResult.NeedLogin(sessionGoneText(raw.data))
            } else {
                parse(raw.data)?.let { NetResult.Ok(it) } ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT)
            }
        }
        is NetResult.NeedLogin -> raw
        is NetResult.Rejected -> raw
        is NetResult.Failed -> raw
    }

    private fun <T> one(raw: NetResult<String>, parse: (String) -> T?): NetResult<T> = when (raw) {
        is NetResult.Ok -> {
            val code = ZfJson.int(ZfJson.parse(raw.data), "code")
            if (isSessionGone(code)) {
                NetResult.NeedLogin(sessionGoneText(raw.data))
            } else {
                parse(raw.data)?.let { NetResult.Ok(it) } ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT)
            }
        }
        is NetResult.NeedLogin -> raw
        is NetResult.Rejected -> raw
        is NetResult.Failed -> raw
    }

    /** 令牌过期那句：服务器有原话就用原话（照实），没有就用我们这句 —— 说明句不带冒号 */
    private fun sessionGoneText(body: String): String {
        val said = LibText.serverSaid(ZfJson.message(ZfJson.parse(body))).trim()
        return said.ifBlank { "智慧空间说登录过期了，去图书馆那一页重新登一次" }
    }

    private fun seatLayout(url: String): NetResult<SeatJson.SeatLayout> = one(http.get(url)) { SeatJson.seats(it) }

    /**
     * 只关心「成没成功、服务器说了什么」的写操作。
     *
     * **成败只看回包里的 `code`，不看 HTTP 状态** —— 实测 `addbooking` 被拒时
     * 回的是 HTTP 200 + `{「msg」:null,「code」:500}` / 一句 i18n 兜底串，
     * 拿 HTTP 200 当成功就会对用户说「操作完成」，那是骗人（模拟器上真这么显示过）。
     */
    private fun plain(raw: NetResult<String>): NetResult<String> = when (raw) {
        is NetResult.Ok -> {
            val root = ZfJson.parse(raw.data)
            val code = ZfJson.int(root, "code")
            val said = ZfJson.message(root).trim()
            if (code == 200) {
                // 成了但服务器没多说话：照实说「它说成功了」，不自己编一句「预约成功」
                NetResult.Ok(if (said.isBlank()) "服务器说成功了（它没多说别的）" else LibText.serverSaid(said))
            } else if (isSessionGone(code)) {
                // 同上：HTTP 200 + code 401 是「没登录/令牌过期」，不是「参数被拒」
                NetResult.NeedLogin(sessionGoneText(raw.data))
            } else {
                NetResult.Rejected(code, LibText.serverSaid(said))
            }
        }
        is NetResult.NeedLogin -> raw
        is NetResult.Rejected -> raw
        is NetResult.Failed -> raw
    }

    /** 退出登录：丢掉 token 与内存里的 Cookie（盘上的由 [LibSession] 清） */
    fun forget() {
        token = ""
        http.clearCookies()
    }

    /** 验证码：`uuid` 用来交卷，`image` 是**裸 base64** 的 JPEG */
    data class Captcha(val uuid: String, val image: String)

    companion object {
        const val REFERER = "https://wslib.haut.edu.cn/index"

        /**
         * 客户端标识（`channel`）。
         *
         * **必须是 `1001`**：实测 2026-10-15 用 `1001` + 带秒的时间戳提交成功
         * （回 `bookingid` 与座位名），用 `2` / `app` 一律回
         * `No message found under code 'seat.10063' for locale ''`（HTTP 200 + code 500）。
         * 原来这里写的 `2` 是照着 api-docs 里「取值未实证」猜的 —— 现在实证过了。
         */
        const val CHANNEL = "1001"

        const val BAD_FORMAT = -1001
        const val BAD_FORMAT_TEXT = "智慧空间回的格式看不懂（可能改版了），先不把这些内容当成预约信息"
        const val LOGIN_NO_TOKEN = "服务器说登录成功了，但没有给凭据（可能改版了）"

        /** `captchaImage` 的回包 → [Captcha]；认不出回 null */
        fun parseCaptcha(text: String): Captcha? {
            val root = ZfJson.parse(text) ?: return null
            val uuid = ZfJson.str(root, "uuid")
            val img = ZfJson.str(root, "img")
            if (uuid.isBlank() || img.isBlank()) return null
            return Captcha(uuid, img)
        }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
