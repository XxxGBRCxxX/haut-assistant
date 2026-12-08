package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.Kind
import com.haut.assistant.net.api.PangguaiApi
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.net.api.XxtSignApi
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtSignList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * **校园平台读/签工具**（2026-12-02 用户要求）：
 * 学习通签到列表 / 签到要求 / 帮忙签到 / 按教室坐标签到、闪动次数、完美校园电费、胖乖附近设备。
 *
 * ## 三条原则（与前几批一致）
 * 1. **没登录就说没登录**，并给出下一步（哪一页登录 / 哪个工具能登），不猜数据；
 * 2. **不编坐标**：教室 → 坐标必须由 `RoomGeo` 里学过的表给出（`room.geo` 先教一次），
 *    编一个坐标去签到只会得到「不在签到范围」；
 * 3. **密码只用于这一次登录**：日志/审计里已由 `AuditLog` 对 password/token 打码，
 *    结果回话里也只说「登录成功」，不回显账号密码。
 */
object PortalTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? =
        withContext(Dispatchers.IO) {
            when (tool) {
                "xxt.signList" -> xxtSignList(ctx)
                "xxt.signInfo" -> xxtSignInfo(ctx, args)
                "xxt.signNow" -> xxtSignNow(ctx, args)
                "xxt.login" -> xxtLogin(ctx, args)
                "xxt.signByRoom" -> xxtSignByRoom(ctx, args)
                "room.geo" -> roomGeo(ctx, args)
                "device.geo" -> deviceGeo(ctx)
                "wanxiao.rooms" -> wanxiaoRooms(ctx, args)
                "wanxiao.bind" -> wanxiaoBind(ctx, args)
                "wanxiao.power" -> wanxiaoPower(ctx, args)
                "pangguai.nearby" -> pangguaiNearby(ctx, args)
                "pangguai.devices" -> pangguaiDevices(ctx, args)
                "pangguai.sendCode" -> pangguaiSendCode(ctx, args)
                "pangguai.login" -> pangguaiLogin(ctx, args)
                else -> null
            }
        }

    // ────────────────────────── 学习通 ──────────────────────────

    /** 取一份可用会话（多账号里最近登录的那份，退回旧版单账号文件）。 */
    private fun sessionOf(ctx: Context): XxtSession.Saved? {
        val now = System.currentTimeMillis()
        val fromStore = XxtAccountStore.list(ctx)
            .mapNotNull { e -> XxtAccountStore.session(ctx, e.uname, now) }
            .filter { XxtSession.usable(it, now) }
            .maxByOrNull { it.savedAt }
        if (fromStore != null) return fromStore
        return runCatching {
            XxtSession.parse(File(ctx.filesDir, XxtSession.FILE_NAME).readText(Charsets.UTF_8))
        }.getOrNull()?.takeIf { XxtSession.usable(it, now) }
    }

    private fun xxtApiOf(saved: XxtSession.Saved): XxtApi? {
        val api = XxtApi()
        val n = runCatching { api.restore(saved.header) }.getOrDefault(0)
        return if (n > 0) api else null
    }

    private fun needLoginText(): String =
        "学习通还没登录（或会话过期）。两条路：\n" +
            "· 让我用账号密码登：xxt.login{uname,password}（密码只用于这一次登录）；\n" +
            "· 或者去「统一登录 → 学习通」自己登一次，再回来问我。"

    private fun xxtSignList(ctx: Context): AgentTools.Result {
        val saved = sessionOf(ctx) ?: return AgentTools.Result(false, needLoginText())
        val api = xxtApiOf(saved) ?: return AgentTools.Result(false, needLoginText())
        val courses = api.courses()
        if (courses !is NetResult.Ok) {
            return AgentTools.Result(false, "拉课程失败：" + courses.message(""))
        }
        if (courses.data.isEmpty()) return AgentTools.Result(true, "这个账号下没有课程。")
        val sign = XxtSignApi(cookie = api.cookieHeader(), uid = saved.uid, fid = saved.fid.ifBlank { "0" })
        val rows = ArrayList<String>()
        var found = 0
        for (c in courses.data) {
            val ar = sign.activeList(c.courseId, c.classId)
            val data = (ar as? NetResult.Ok)?.data ?: continue
            for (a in activitiesOf(data)) {
                if (!a.sign) continue
                found++
                rows.add("· " + c.name + "｜" + a.title + "（" + a.typeLabel + "）\n  id=" + a.id +
                    (if (a.startedAt.isBlank()) "" else "　开始 " + a.startedAt))
            }
        }
        if (found == 0) return AgentTools.Result(true, "现在没有待签到的活动（拉过 " + courses.data.size + " 门课）。")
        return AgentTools.Result(
            true,
            "待签 " + found + " 个：\n" + rows.joinToString("\n") +
                "\n要签到就说「签第一个」或给我 id；要看要求用 xxt.signInfo{activeId}；" +
                "知道教室坐标可以直接 xxt.signByRoom{room,activeId}。"
        )
    }

    private data class Act(val id: String, val title: String, val typeLabel: String, val startedAt: String, val sign: Boolean)

    private fun activitiesOf(root: JSONObject): List<Act> {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("activeList") ?: data.optJSONArray("list") ?: JSONArray()
        val out = ArrayList<Act>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("activeId") }.trim()
            if (id.isEmpty()) continue
            val title = o.optString("nameOne").ifBlank { o.optString("name") }.ifBlank { o.optString("title") }
            val type = o.optString("activeType").ifBlank { o.optString("type") }
            val sign = XxtSignList.isSign(type, title) || type in setOf("2", "42", "45")
            val t = o.optString("startTime").ifBlank { o.optString("createTime") }
            out.add(Act(id, title.ifBlank { "未命名活动" }, typeLabelOf(type), t, sign))
        }
        return out
    }

    private fun typeLabelOf(type: String): String = when (type) {
        "2" -> "签到"
        "42" -> "签到（二维码/位置）"
        "45" -> "签到"
        "1" -> "作业"
        "3" -> "测验"
        else -> if (type.isBlank()) "类型未知" else "类型 " + type
    }

    private fun xxtSignInfo(ctx: Context, args: JSONObject): AgentTools.Result {
        val activeId = args.optString("activeId").ifBlank { args.optString("id") }.trim()
        if (activeId.isEmpty()) return AgentTools.Result(false, "要给 activeId（先用 xxt.signList 看列表）")
        val saved = sessionOf(ctx) ?: return AgentTools.Result(false, needLoginText())
        val api = xxtApiOf(saved) ?: return AgentTools.Result(false, needLoginText())
        val profile = XxtApi.Profile(saved.uid, saved.fid.ifBlank { "0" }, api.profileName())
        val r = api.signDetail(profile, activeId)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "取签到要求失败：" + r.message(""))
        val p = r.data
        val sb = StringBuilder("活动 " + activeId + " 的签到要求：\n")
        sb.append("· 地点：").append(p.location.ifBlank { "老师没写地点" }).append("\n")
        if (p.lat.isNotBlank() && p.lon.isNotBlank()) {
            sb.append("· 坐标：").append(p.lat).append(", ").append(p.lon).append("\n")
            if (p.range > 0) sb.append("· 允许范围：").append(p.range).append(" 米\n")
            sb.append("· 我可以按这个坐标签（xxt.signNow{activeId,lat,lon,address}）；" +
                "也可以用你的实际位置（下方 device.geo）。\n")
        } else {
            sb.append("· 服务器没给坐标：这种签到可能不需要位置，直接 xxt.signNow{activeId} 即可；\n")
            sb.append("  也可能是老师设了位置但没下发 —— 那就得按教室号（room.geo 里学过的）签。\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    private fun xxtSignNow(ctx: Context, args: JSONObject): AgentTools.Result {
        val activeId = args.optString("activeId").ifBlank { args.optString("id") }.trim()
        if (activeId.isEmpty()) return AgentTools.Result(false, "要给 activeId")
        val saved = sessionOf(ctx) ?: return AgentTools.Result(false, needLoginText())
        val api = xxtApiOf(saved) ?: return AgentTools.Result(false, needLoginText())
        val lat = args.optString("lat").trim()
        val lon = args.optString("lon").trim()
        val address = args.optString("address").trim().ifBlank { args.optString("room").trim() }
        val kind = when {
            lat.isNotBlank() && lon.isNotBlank() -> Kind.LOCATION_SUBMIT
            else -> Kind.NORMAL
        }
        val sign = XxtSignApi(cookie = api.cookieHeader(), uid = saved.uid, fid = saved.fid.ifBlank { "0" })
        val r = sign.sign(kind, activeId, address = address, latitude = lat, longitude = lon, uid = saved.uid)
        return if (r is NetResult.Ok) {
            Prefs.markXxtSigned(ctx, activeId)
            AgentTools.Result(
                true,
                "签到已提交（" + kind.label + "）：" + r.data.toString().take(160) +
                    "\n活动 " + activeId + (if (address.isBlank()) "" else "，地点 " + address)
            )
        } else {
            AgentTools.Result(
                false,
                "签到没成功：" + r.message("") +
                    "\n（先 xxt.signInfo 看要求；位置签到要带对坐标，扫码签到得给我二维码内容）"
            )
        }
    }

    private fun xxtLogin(ctx: Context, args: JSONObject): AgentTools.Result {
        val uname = args.optString("uname").ifBlank { args.optString("account") }.trim()
        val password = args.optString("password").ifBlank { args.optString("pwd") }
        if (uname.isEmpty() || password.isEmpty()) {
            return AgentTools.Result(false, "要给 uname（手机号/学号）与 password。密码只用于这一次登录。")
        }
        val api = XxtApi()
        val r = api.login(uname, password)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "学习通登录没成功：" + r.message(""))
        val p = r.data
        val header = api.cookieHeader()
        if (header.isBlank()) return AgentTools.Result(false, "登录接口说通过，但没拿到 cookie，签到用不了。")
        val now = System.currentTimeMillis()
        runCatching {
            XxtAccountStore.saveSession(ctx, uname, XxtSession.Saved(header, p.uid, p.fid, now))
            XxtAccountStore.upsert(
                ctx,
                XxtAccount.Entry(uname = uname, uid = p.uid, fid = p.fid.ifBlank { "0" }, name = p.name, loginAt = now)
            )
        }
        runCatching { Prefs.setXxtUname(ctx, uname) }
        return AgentTools.Result(
            true,
            "学习通已登录（学号 " + p.uid + (if (p.name.isBlank()) "" else "，姓名 " + p.name) + "）。" +
                "会话已存好，现在可以 xxt.signList 看签到。"
        )
    }

    private fun roomGeo(ctx: Context, args: JSONObject): AgentTools.Result {
        val room = args.optString("room").trim()
        val latS = args.optString("lat").trim()
        val lngS = args.optString("lng").trim().ifBlank { args.optString("lon").trim() }
        if (room.isEmpty()) {
            val list = RoomGeo.load(ctx)
            if (list.isEmpty()) {
                return AgentTools.Result(
                    true,
                    "还没有教室坐标。教我一间就行：room.geo{room:\"4136\",lat:34.83,lng:113.55}；" +
                        "以后这间教室签到直接用。"
                )
            }
            return AgentTools.Result(true, "已知 " + list.size + " 间教室：\n" + list.joinToString("\n") { "· " + it.line })
        }
        if (latS.isEmpty() || lngS.isEmpty()) {
            val hit = RoomGeo.find(RoomGeo.load(ctx), room)
                ?: return AgentTools.Result(false, "不知道「" + room + "」在哪：给一次坐标 room.geo{room,lat,lng}")
            return AgentTools.Result(true, "「" + room + "」→ " + hit.line)
        }
        val lat = latS.toDoubleOrNull()
        val lng = lngS.toDoubleOrNull()
        if (lat == null || lng == null) return AgentTools.Result(false, "经纬度要写成数字，例如 34.8301 / 113.5502")
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return AgentTools.Result(false, "经纬度超出范围了")
        RoomGeo.put(ctx, RoomGeo.Spot(room, lat, lng, args.optString("note").trim()))
        return AgentTools.Result(
            true,
            "记住了：「" + room + "」→ " + String.format(java.util.Locale.US, "%.5f, %.5f", lat, lng) +
                "。以后 xxt.signByRoom{room:\"" + room + "\"} 就用它。"
        )
    }

    private fun xxtSignByRoom(ctx: Context, args: JSONObject): AgentTools.Result {
        val room = args.optString("room").ifBlank { args.optString("classroom") }.trim()
        if (room.isEmpty()) return AgentTools.Result(false, "要给教室号，比如 room=\"4136\"")
        val spot = RoomGeo.find(RoomGeo.load(ctx), room)
            ?: return AgentTools.Result(
                false,
                "不知道「" + room + "」的坐标。先教我一次：room.geo{room:\"" + room + "\",lat:…,lng:…}。" +
                    "我不编坐标 —— 编一个签上去只会「不在签到范围」。"
            )
        // 找活动：给了 id 就用；否则按课程名找，再不行取第一个待签
        var activeId = args.optString("activeId").ifBlank { args.optString("id") }.trim()
        if (activeId.isEmpty()) {
            val saved = sessionOf(ctx) ?: return AgentTools.Result(false, needLoginText())
            val api = xxtApiOf(saved) ?: return AgentTools.Result(false, needLoginText())
            val courses = api.courses()
            if (courses !is NetResult.Ok) return AgentTools.Result(false, "拉课程失败：" + courses.message(""))
            val sign = XxtSignApi(cookie = api.cookieHeader(), uid = saved.uid, fid = saved.fid.ifBlank { "0" })
            val want = args.optString("course").trim()
            var pick: String = ""
            var pickTitle = ""
            outer@ for (c in courses.data) {
                val ar = sign.activeList(c.courseId, c.classId)
                val data = (ar as? NetResult.Ok)?.data ?: continue
                for (a in activitiesOf(data)) {
                    if (!a.sign) continue
                    if (want.isEmpty() || c.name.contains(want) || want.contains(c.name)) {
                        pick = a.id
                        pickTitle = c.name + "｜" + a.title
                        break@outer
                    }
                }
            }
            if (pick.isEmpty()) return AgentTools.Result(false, "现在没有可签的活动（或没匹配到「" + want + "」这门课）。")
            activeId = pick
            args.put("address", spot.room)
            args.put("lat", String.format(java.util.Locale.US, "%.6f", spot.lat))
            args.put("lon", String.format(java.util.Locale.US, "%.6f", spot.lng))
            args.put("activeId", activeId)
            val r = xxtSignNow(ctx, args)
            return AgentTools.Result(
                r.ok,
                (if (r.ok) "按教室「" + spot.room + "」签到：" + pickTitle + "\n" else "") + r.text
            )
        }
        args.put("address", spot.room)
        args.put("lat", String.format(java.util.Locale.US, "%.6f", spot.lat))
        args.put("lon", String.format(java.util.Locale.US, "%.6f", spot.lng))
        val r = xxtSignNow(ctx, args)
        return AgentTools.Result(r.ok, (if (r.ok) "按教室「" + spot.room + "」的坐标签到\n" else "") + r.text)
    }

    // ────────────────────────── 本机位置 ──────────────────────────

    private fun deviceGeo(ctx: Context): AgentTools.Result {
        if (!com.haut.assistant.util.Locate.hasPermission(ctx)) {
            return AgentTools.Result(false, "没有定位权限：去系统设置给本应用开「位置」，或者用教室坐标（room.geo）。")
        }
        val p = com.haut.assistant.util.Locate.lastKnown(ctx)
            ?: return AgentTools.Result(
                false,
                "系统里没有最近一次定位（刚开机/没开 GPS 都会这样）。可以出门走两步再问，" +
                    "或者用教室坐标 room.geo。"
            )
        return AgentTools.Result(
            true,
            "当前经纬度：" + com.haut.assistant.util.Locate.fmt(p.first) + ", " +
                com.haut.assistant.util.Locate.fmt(p.second) + "（系统最近一次定位，不一定很新）"
        )
    }

    // ────────────────────────── 完美校园 ──────────────────────────

    private fun wanxiaoRooms(ctx: Context, args: JSONObject): AgentTools.Result {
        val account = args.optString("account").ifBlank { args.optString("sid") }.trim()
            .ifBlank { Prefs.wanxiaoSid(ctx) }
        if (account.isEmpty()) return AgentTools.Result(false, "要给学号：wanxiao.rooms{account:\"2023xxxx\"}")
        val r = WanxiaoApi().rooms(account)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "查房间失败：" + r.message(""))
        if (r.data.isEmpty()) {
            return AgentTools.Result(false, "这个学号下没有绑定房间（完美校园那边要先绑过宿舍）。")
        }
        return AgentTools.Result(
            true,
            "账号 " + account + " 绑了 " + r.data.size + " 间：\n" +
                r.data.joinToString("\n") { "· " + it.name + "（room=" + it.verify + "）" } +
                "\n要绑哪间：wanxiao.bind{account,room}；绑好之后直接 wanxiao.power 查电费。"
        )
    }

    private fun wanxiaoBind(ctx: Context, args: JSONObject): AgentTools.Result {
        val account = args.optString("account").ifBlank { Prefs.wanxiaoSid(ctx) }.trim()
        val room = args.optString("room").trim()
        if (account.isEmpty()) return AgentTools.Result(false, "要给学号")
        if (room.isEmpty()) return AgentTools.Result(false, "要给房间号（wanxiao.rooms 里括号中的那串）")
        val r = WanxiaoApi().rooms(account)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "查房间失败：" + r.message(""))
        val hit = r.data.firstOrNull { it.verify == room || it.name == room || it.name.contains(room) }
            ?: return AgentTools.Result(false, "这个账号下没有匹配「" + room + "」的房间。")
        Prefs.setWanxiaoSid(ctx, account)
        Prefs.setWanxiaoRoom(ctx, hit.verify, hit.name)
        return AgentTools.Result(true, "已绑定：" + hit.name + "（room=" + hit.verify + "），以后 wanxiao.power 直接查。")
    }

    private fun wanxiaoPower(ctx: Context, args: JSONObject): AgentTools.Result {
        val account = args.optString("account").ifBlank { Prefs.wanxiaoSid(ctx) }.trim()
        val roomArg = args.optString("room").trim()
        if (account.isEmpty()) return AgentTools.Result(false, "还没绑定完美校园：先给我学号（wanxiao.rooms{account}）。")
        Prefs.setWanxiaoSid(ctx, account)
        var verify = Prefs.wanxiaoRoomVerify(ctx)
        if (roomArg.isNotEmpty()) {
            val rooms = WanxiaoApi().rooms(account)
            if (rooms is NetResult.Ok) {
                val hit = rooms.data.firstOrNull { it.verify == roomArg || it.name.contains(roomArg) }
                if (hit != null) {
                    Prefs.setWanxiaoRoom(ctx, hit.verify, hit.name)
                    verify = hit.verify
                }
            }
        }
        if (verify.isEmpty()) {
            val rooms = WanxiaoApi().rooms(account)
            return if (rooms is NetResult.Ok && rooms.data.isNotEmpty()) {
                AgentTools.Result(
                    false,
                    "还没选房间。这个账号下有：" +
                        rooms.data.joinToString("、") { it.name + "(" + it.verify + ")" } +
                        "；用 wanxiao.bind{room} 选一间。"
                )
            } else AgentTools.Result(false, "这个学号没绑定房间，完美校园那边要先绑宿舍。")
        }
        val r = WanxiaoApi().water(account, verify)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "查电费没成功：" + r.message(""))
        val w = r.data
        val name = Prefs.wanxiaoRoomName(ctx).ifBlank { w.room }
        val sb = StringBuilder(name + "：\n")
        w.remainYuan?.let { sb.append("· 剩余 ").append(String.format(java.util.Locale.US, "%.2f", it)).append(" 元\n") }
        w.todayKwh?.let { sb.append("· 今天用电 ").append(it).append(" 度\n") }
        if (w.price.isNotBlank()) sb.append("· 单价 ").append(w.price).append("\n")
        if (w.remainYuan == null && w.todayKwh == null) {
            sb.append("· 服务器这次没给余额与用量（字段可能变了）\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ────────────────────────── 胖乖 ──────────────────────────

    private fun pgToken(ctx: Context): String = runCatching {
        com.haut.assistant.data.crypto.CredentialVault.load(ctx, "pangguai_token").orEmpty()
    }.getOrDefault("")

    private fun pangguaiNearby(ctx: Context, args: JSONObject): AgentTools.Result {
        val token = pgToken(ctx)
        if (token.isBlank()) return AgentTools.Result(false, pgLoginHint())
        val lat = args.optString("lat").trim().ifBlank {
            com.haut.assistant.util.Locate.lastKnown(ctx)?.let { com.haut.assistant.util.Locate.fmt(it.first) }
                ?: com.haut.assistant.util.Locate.LIANHUAJIE.lat
        }
        val lng = args.optString("lng").trim().ifBlank {
            com.haut.assistant.util.Locate.lastKnown(ctx)?.let { com.haut.assistant.util.Locate.fmt(it.second) }
                ?: com.haut.assistant.util.Locate.LIANHUAJIE.lng
        }
        val r = PangguaiApi().nearbyShops(token, lat, lng)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "查附近设备失败：" + r.message(""))
        val items = collectObjects(r.data)
        if (items.isEmpty()) return AgentTools.Result(false, "这个坐标附近没查到店铺/设备（回包结构可能变了）。")
        val lines = items.take(8).map { o ->
            val name = firstText(o, "name", "shopName", "storeName", "title")
            val id = firstText(o, "shopId", "id", "storeId")
            val addr = firstText(o, "address", "addr")
            "· " + (name.ifBlank { "未命名" }) + (if (id.isBlank()) "" else "（shop=" + id + "）") +
                (if (addr.isBlank()) "" else "　" + addr)
        }
        return AgentTools.Result(
            true,
            "附近设备（" + lat + ", " + lng + "）：\n" + lines.joinToString("\n") +
                "\n要看某个店的具体机器：pangguai.devices{shopId}。"
        )
    }

    private fun pangguaiDevices(ctx: Context, args: JSONObject): AgentTools.Result {
        val token = pgToken(ctx)
        if (token.isBlank()) return AgentTools.Result(false, pgLoginHint())
        val shop = args.optString("shopId").ifBlank { args.optString("shop") }.trim()
        if (shop.isEmpty()) return AgentTools.Result(false, "要给 shopId（pangguai.nearby 里括号中的那串）")
        val r = PangguaiApi().shopPoints(token, shop)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "查设备失败：" + r.message(""))
        val items = collectObjects(r.data)
        if (items.isEmpty()) return AgentTools.Result(true, "这个店铺下没查到设备。")
        val lines = items.take(10).map { o ->
            val name = firstText(o, "name", "deviceName", "machineName", "title")
            val id = firstText(o, "id", "deviceId", "machineId")
            val status = firstText(o, "status", "state", "useStatus")
            "· " + (name.ifBlank { "设备" }) + (if (id.isBlank()) "" else "（id=" + id + "）") +
                (if (status.isBlank()) "" else "　状态 " + status)
        }
        return AgentTools.Result(true, "店铺 " + shop + " 的设备：\n" + lines.joinToString("\n"))
    }

    private fun pangguaiSendCode(ctx: Context, args: JSONObject): AgentTools.Result {
        val phone = args.optString("phone").trim()
        if (phone.length != 11) return AgentTools.Result(false, "手机号要 11 位")
        val r = PangguaiApi().sendCode(phone)
        return if (r is NetResult.Ok) AgentTools.Result(true, "验证码已发到 " + phone + "，收到后用 pangguai.login{phone,code}。")
        else AgentTools.Result(false, "发验证码失败：" + r.message(""))
    }

    private fun pangguaiLogin(ctx: Context, args: JSONObject): AgentTools.Result {
        val phone = args.optString("phone").trim()
        val code = args.optString("code").trim()
        if (phone.isEmpty() || code.isEmpty()) return AgentTools.Result(false, "要给 phone 与 code")
        val r = PangguaiApi().loginByCode(phone, code)
        if (r !is NetResult.Ok) return AgentTools.Result(false, "登录失败：" + r.message(""))
        runCatching {
            com.haut.assistant.data.crypto.CredentialVault.save(ctx, "pangguai_token", r.data.token)
        }
        return AgentTools.Result(true, "胖乖已登录（token 已加密保存）。现在可以 pangguai.nearby 查附近设备。")
    }

    private fun pgLoginHint(): String =
        "胖乖还没登录。可以：pangguai.sendCode{phone} → 收到验证码 → pangguai.login{phone,code}；" +
            "或者去「胖乖生活」页自己登一次。"

    // ── JSON 小工具（结构不稳时也能挑出东西，但认不出就回空，不乱猜） ──

    private fun collectObjects(root: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun walk(v: Any?, depth: Int) {
            if (depth > 5 || out.size >= 40) return
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i), depth + 1)
                is JSONObject -> {
                    if (v.has("name") || v.has("shopName") || v.has("deviceName") ||
                        v.has("machineName") || v.has("id") || v.has("shopId")
                    ) out.add(v)
                    for (k in v.keys()) walk(v.opt(k), depth + 1)
                }
            }
        }
        for (k in root.keys()) walk(root.opt(k), 0)
        return out.distinctBy { it.toString() }
    }

    private fun firstText(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.opt(k)
            if (v is String && v.isNotBlank()) return v
            if (v is Number) return v.toString()
        }
        return ""
    }
}
