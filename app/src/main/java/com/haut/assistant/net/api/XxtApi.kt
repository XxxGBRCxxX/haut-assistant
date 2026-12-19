package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import com.haut.assistant.xxt.XxtCrypto
import com.haut.assistant.xxt.XxtWorkText
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 学习通（超星）的登录与签到。
 *
 * ## 关于「伪造定位」这件事，先把话说清楚
 *
 * 学习通判断你在不在教室，只看**签到请求里的 `latitude` / `longitude` / `address` 三个参数**，
 * 不看手机真实的 GPS。所以「伪造定位」在这里**不需要改系统定位、不需要 root、不需要 Xposed** ——
 * 把这三个参数换成想要的值就完了（本类就是这么做的）。
 *
 * 代价是：服务器侧完全看得到这三个数是客户端自己报的。
 * 老师端能看到签到时的位置与时间，学校也能拿它跟你的课表对账
 * （上课时间人不在校区、或者一分钟内在两个校区各签一次，都是明摆着的）。
 * 这一条写在这里，是因为**工具能做**和**用了会怎样**是两件事，用户该知道后者。
 *
 * ## 协议来源与未验的部分
 *
 * 字段与加密方式照超星的公开网页实现写：`passport2.chaoxing.com/fanyalogin` 登录、
 * `mobilelearn.chaoxing.com/v2/apis/sign/signIn` 签到，密码与 `enc` 都是
 * AES/ECB/PKCS7 + 固定密钥（见 [XxtCrypto]）。
 *
 * **没有在真机 / 真账号上复测过**（开发时手上没有可用的学习通账号，抓不到一次真实签到）。
 * 所以这里的态度是：能算的（加密、参数拼装、回包解析）都写成纯逻辑并钉了单测，
 * 真出网那一步**如实把服务器原话交给界面**，不替它翻译成「签到成功」。
 *
 * ## 会话
 * 登录成功后服务器发 `_uid` / `_d` / `uf` / `fid` 四个 Cookie，签到时要带上。
 * 这里用内存 CookieJar 存着，**默认不落盘** —— 学习通的会话票据没必要留在手机上。
 * App 关掉就要重新登录一次，换来的是「这台设备上没有学习通的长期凭据」。
 *
 * **唯一的例外是自动签到**（2026-11-08）：那个功能要在后台被闹钟叫醒时还有登录态，
 * 所以开了自动签到之后，登录成功会把一组请求头存进 `XxtSession`（应用私有目录、7 天过期、
 * 退出登录即删）。没开自动签到的话，这里仍然只活在内存里。
 */
class XxtApi {

    /** 登录成功后拿到的东西。[fid] 是学校 id，签到必带。 */
    data class Profile(val uid: String, val fid: String, val name: String)

    /** 一门课（学习通里叫「班级」）。查签到活动必须带 courseId + classId；[cpi] 是课程页签名要的 personid。 */
    data class Course(
        val courseId: String,
        val classId: String,
        val name: String,
        val teacher: String,
        val cpi: String = ""
    )

    /** 当前会话的 Cookie 串（交给 [XxtSignApi] 用，签到接口挂在另一个域上）。 */
    fun cookieHeader(): String = jar.allHeader()

    /**
     * 当前会话里的姓名（登录时下发的 `uf` cookie，2026-12-02）。
     *
     * 签到详情/`enc` 都要姓名，而会话文件里只存了 uid/fid —— 这里从 cookie 里取，
     * **取不到就回空串**（由调用方决定怎么说，不编一个名字）。
     */
    fun profileName(): String = jar.value("uf")

    /** 从已恢复的 Cookie 取签到用的 uid/fid（页面单独刷新签到时用）。 */
    fun profile(): Profile {
        val uid = jar.value("_uid").ifBlank { jar.value("UID") }
        val fid = jar.value("fid")
        return Profile(uid = uid, fid = fid, name = jar.value("uf"))
    }

    /**
     * 把存下来的请求头塞回 jar（自动签到重启后用）。返回塞回去的条数，0 = 这份 header 没用。
     * 具体解析在 jar 里（那里才拿得到 store）。
     */
    fun restore(header: String): Int = jar.restore(header)

    /**
     * 我有哪些课。**查签到活动的前提** —— 活动列表接口按 courseId + classId 拉，
     * 不知道这两个 id 就只能干看着。
     *
     * 回包结构（2026-10-23 实测）：
     * `channelList[].content = { id: 班级id, course: { data: [ { id: 课程id, name } ] }, roletype }`
     * 认不出的条目直接跳过，不猜。
     */
    fun courses(): NetResult<List<Course>> {
        val req = Request.Builder()
            .url("https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1")
            .get()
            .header("User-Agent", UA)
            .header("Referer", "https://mooc1.chaoxing.com/")
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return NetResult.Rejected(resp.code, "课程列表回了 HTTP " + resp.code)
                resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("拉课程列表失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("课程列表回的不是 JSON")
        // 没登录 / 会话过期时服务端会回 {"result":0,"msg":"请先登录"}，
        // 以前这里直接当"没有课程"返回空表，界面就只说"先选一门课"，把人引到错的方向。
        val result = root.optInt("result", 1)
        val msg = root.optString("msg")
        if (result == 0 && root.optJSONArray("channelList") == null) {
            return NetResult.Rejected(200, msg.ifBlank { "会话过期了，重新登录一次" })
        }
        val list = ArrayList<Course>()
        val arr = root.optJSONArray("channelList") ?: return NetResult.ok(list)
        for (i in 0 until arr.length()) {
            val ch = arr.optJSONObject(i) ?: continue
            val c = ch.optJSONObject("content") ?: continue
            val courseArr = c.optJSONObject("course")?.optJSONArray("data")
            val first = courseArr?.optJSONObject(0)
            val courseId = first?.optString("id").orEmpty()
            val classId = c.optString("id").orEmpty()
            val name = first?.optString("name").orEmpty().ifBlank { c.optString("name") }
            val teacher = first?.optString("teacherfactor").orEmpty()
            val cpi = c.optString("cpi").ifBlank { ch.optString("cpi") }
            if (courseId.isNotBlank() && classId.isNotBlank()) {
                list.add(
                    Course(
                        courseId = courseId, classId = classId, name = name,
                        teacher = teacher, cpi = cpi
                    )
                )
            }
        }
        return NetResult.ok(list)
    }

    /** 签到结果：成功与否 + 服务器原话（界面照抄，不翻译）。 */
    data class SignOutcome(val ok: Boolean, val message: String)

    /**
     * 签到要求的位置（老师在那次签到里设的地点）。
     *
     * 拿到它就用它签，比手填靠谱：老师设的范围通常就几十米，自己猜一个坐标很容易落在圈外。
     * 认不出时各字段为空串 / 0，界面照实说「服务器没给」。
     */
    data class SignPlace(
        val lat: String,
        val lon: String,
        val location: String,
        val range: Int
    )

    companion object {
        const val LOGIN_URL = "https://passport2.chaoxing.com/fanyalogin"

        /**
         * 2026-10-23 实测可用的登录入口：**密码放明文 `code` 参数**，成功回
         * `{"mes":"验证通过","type":1,"status":true,"url":"…"}`，并在 Set-Cookie 里下发
         * `_uid` / `_d` / `fid` / `vc3` / `uf`。
         *
         * 老的 `fanyalogin` 现在三种写法里只有 **DES/ECB（key `u2oh6Vu^`）+ Base64** 能被认成
         * 「用户名或密码错误」（说明参数终于被解析了），AES/ECB+hex 直接回「参数为空」。
         * 所以主路径换成 v11，fanyalogin 只做兜底。
         */
        const val LOGIN_V11 = "https://passport2-api.chaoxing.com/v11/loginregister"
        /**
         * 签到接口。**7.0.4 换了**（2026-10-22 拆 114.9MB 的 dex 确认）。
         *
         * 新版：/newsign/studentSign?rcode=%s&uid=%s
         * 旧版：/v2/apis/sign/signIn?activeId=...
         *
         * 实测：新的打空参数回 500 tengine（路径存在），旧的打过去回登录页 HTML（已废弃）。
         * 所以两个都留着——**先试新的，不行再试旧的**，并把两边的原因都报出来。
         */
        const val SIGN_URL_NEW = "https://mobilelearn.chaoxing.com/newsign/studentSign"
        const val SIGN_URL = "https://mobilelearn.chaoxing.com/v2/apis/sign/signIn"
        const val DETAIL_URL = "https://mobilelearn.chaoxing.com/v2/apis/sign/signDetail"

        /**
         * 从签到详情回包里抠出位置。
         *
         * 见过的两种层级（`data.signInfo.*` 与平铺在 `data.*`）都试；
         * 字段名也做同义兜底。**认不出就回 null**，不编一个坐标出来 ——
         * 编出来的坐标签上去就是「不在签到范围」，用户还以为是工具坏了。
         */
        fun parsePlace(root: JSONObject): SignPlace? {
            val data = root.optJSONObject("data") ?: root
            val info = data.optJSONObject("signInfo")
                ?: data.optJSONObject("signSet")
                ?: data
            fun s(vararg keys: String): String {
                for (k in keys) {
                    val v = info.optString(k)
                    if (v.isNotBlank() && v != "null") return v
                }
                return ""
            }
            val lat = s("latitude", "lat")
            val lon = s("longitude", "lon", "lng")
            val loc = s("location", "address", "signAddress")
            val range = info.optInt("range", info.optInt("signRange", 0))
            if (lat.isBlank() && lon.isBlank() && loc.isBlank()) return null
            return SignPlace(lat = lat, lon = lon, location = loc, range = range)
        }

        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        /**
         * 从一段文本里抠出签到活动 id。
         *
         * 用户拿到 `activeId` 的方式基本都是「在学习通里点分享 / 复制链接」，
         * 那段文本长这样：`…activeId=123456789&…` 或 `…/signDetail?activeId=123456789`。
         * 认不出就回空串，**不猜**。
         */
        fun activeIdOf(text: String): String {
            val m = Regex("""activeId=(\d{4,})""").find(text) ?: return ""
            return m.groupValues[1]
        }

        /**
         * 登录回包 → 成败 + 一句话。
         *
         * 学习通的回包是 `{"status":true,"msg":"…","name":"…","fid":"…"}`，
         * 失败时 `status` 是 `false`（也可能直接回 `"status":"false"` 这种字符串，两种都认）。
         */
        fun parseLogin(json: JSONObject): Pair<Boolean, String> {
            val raw = json.opt("status")
            val ok = raw == true || raw?.toString()?.equals("true", ignoreCase = true) == true
            val msg = json.optString("msg").ifBlank { if (ok) "登录成功" else "登录失败（服务器没写原因）" }
            return ok to msg
        }

        /**
         * 签到回包 → 成败 + 一句话。
         *
         * `{"result":1,"msg":"签到成功"}` 是成功；`result` 不是 1 一律算失败，
         * 并把 `msg` **原样**带出去（可能是「您已签到」「签到已结束」「不在签到范围」）。
         */
        fun parseSign(text: String): SignOutcome {
            val json = runCatching { JSONObject(text) }.getOrNull()
                ?: return SignOutcome(false, "服务器回的不是 JSON，原样：" + text.take(120))
            val r = json.opt("result")
            val ok = r == 1 || r?.toString() == "1"
            val msg = json.optString("msg").ifBlank {
                if (ok) "服务器说成功了" else "服务器没写原因（只给了一个结果码 " + r + "）"
            }
            return SignOutcome(ok, msg)
        }
    }

    // ────────────────────────── 会话 ──────────────────────────

    /** 只活在这个对象里的一份 Cookie（换进程就没了，见类头 KDoc）。 */
    private val jar = object : CookieJar {
        // **按 cookie 自己的 Domain 存**（不是按 url.host）。
        // 学习通把 _uid / fid / uf / _d 下在 Domain=chaoxing.com 上，
        // 而课程列表在 mooc1-api.chaoxing.com、签到在 mobilelearn.chaoxing.com；
        // 早先按"谁发的请求"存（passport2-api.chaoxing.com），换个子域就一个都带不上，
        // 于是登录明明成功、课程列表却是空的（2026-10-23 真账号复现）。
        private val store = LinkedHashMap<String, MutableList<Cookie>>()

        private fun keyOf(url: HttpUrl, c: Cookie): String {
            val d = c.domain.trim().trimStart('.')
            return d.ifBlank { url.host }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            for (c in cookies) {
                val k = keyOf(url, c)
                val list = store.getOrPut(k) { ArrayList() }
                list.removeAll { it.name == c.name }
                list.add(c)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host
            // 请求域等于存的域，或者是它的子域 → 带上（chaoxing.com 的 cookie 会带给所有 *.chaoxing.com）
            return store.entries
                .filter { (d, _) -> host.equals(d, ignoreCase = true) ||
                    host.endsWith("." + d, ignoreCase = true) }
                .flatMap { it.value }
        }

        fun value(host: String, name: String): String =
            store[host]?.firstOrNull { it.name == name }?.value.orEmpty()

        /** 不关心挂在哪个域上时用这个：学习通把 `_uid` / `fid` 下在 passport 域、又要在 mobilelearn 用。 */
        fun value(name: String): String =
            store.values.flatten().firstOrNull { it.name == name }?.value.orEmpty()

        /** 把目前拿到的 Cookie 拼成请求头 —— 交给 [XxtSignApi] 用。 */
        fun allHeader(): String =
            store.values.flatten().joinToString("; ") { it.name + "=" + it.value }

        /**
         * 把一份存下来的请求头塞回 jar（自动签到重启后用）。
         *
         * 学习通那四个 cookie 都是 `Domain=chaoxing.com` + `Path=/`，所以统一按这个规则重建，
         * 不去反解 header 里的域名信息（那里面本来也没有）。**解析不出 name=value 的片段直接跳过**，
         * 不塞一个空的 cookie 进去 —— 空 cookie 会让后续请求带上一串 `_uid=`，反而更难排查。
         *
         * @return 成功塞回去的条数（0 = 这份 header 没用）
         */
        fun restore(header: String): Int {
            if (header.isBlank()) return 0
            var n = 0
            for (part in header.split(";")) {
                val kv = part.trim()
                if (kv.isEmpty()) continue
                val eq = kv.indexOf('=')
                if (eq <= 0) continue
                val name = kv.substring(0, eq).trim()
                val value = kv.substring(eq + 1).trim()
                if (name.isEmpty() || value.isEmpty()) continue
                val cookie = runCatching {
                    Cookie.Builder()
                        .domain("chaoxing.com")
                        .path("/")
                        .name(name)
                        .value(value)
                        .build()
                }.getOrNull() ?: continue
                val list = store.getOrPut("chaoxing.com") { ArrayList() }
                list.removeAll { it.name == name }
                list.add(cookie)
                n++
            }
            return n
        }

        fun clear() = store.clear()
    }

    /**
     * 把存下来的 Cookie 头塞回本实例（2026-12-11：进页面自动恢复登录态）。
     *
     * 只塞 cookie，不发请求 —— 恢复完是否真有效，由下一次业务请求自己回话。
     * @return 塞进去的条数（0 = 这份头没用）
     */
    fun importSession(header: String): Int = jar.restore(header)

    private val TAG = "XxtApi"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(com.haut.assistant.net.NetLogInterceptor("学习通"))
            .cookieJar(jar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * 登录。
     *
     * 主路径是 v11 接口（2026-10-23 用真账号验过：`status:true`，拿到 `_uid` / `fid` / `vc3`），
     * 失败再退到老 `fanyalogin`（密码走 DES/ECB + Base64）。
     * 两条都失败时**把两边的原因都报出来**，不合并成一句「登录失败」。
     */
    fun login(uname: String, password: String): NetResult<Profile> {
        val name = uname.trim()
        val v11 = loginV11(name, password)
        if (v11 is NetResult.Ok) return v11
        val old = loginFanya(name, password)
        if (old is NetResult.Ok) return old
        return NetResult.Rejected(
            200,
            "登录没成功，两条路各说了一句：\n· v11 接口：" + v11.message("没回内容") +
                "\n· fanyalogin：" + old.message("没回内容")
        )
    }

    private fun loginV11(uname: String, password: String): NetResult<Profile> {
        val url = LOGIN_V11 +
            "?code=" + enc(password) +
            "&cx_xxt_passport=json&uname=" + enc(uname) +
            "&loginType=1&roleSelect=true"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Referer", "https://passport2.chaoxing.com/login")
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return NetResult.Rejected(resp.code, "学习通回了 HTTP " + resp.code)
                resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上学习通的服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("v11 回包不是 JSON（可能被网络门户拦了）")
        val raw = json.opt("status")
        val ok = raw == true || raw?.toString()?.equals("true", ignoreCase = true) == true
        if (!ok) {
            return NetResult.Rejected(200, json.optString("mes").ifBlank { json.optString("msg").ifBlank { "v11 没写原因" } })
        }
        val uid = jar.value("_uid").ifBlank { jar.value("UID") }
        val fid = jar.value("fid")
        if (uid.isBlank()) {
            return NetResult.Rejected(200, "v11 说通过了，但没下发 _uid Cookie，签到没法继续")
        }
        return NetResult.ok(Profile(uid = uid, fid = fid, name = jar.value("uf")))
    }

    private fun loginFanya(uname: String, password: String): NetResult<Profile> {
        val form = buildString {
            append("fid=-1")
            append("&uname=").append(enc(uname))
            append("&password=").append(enc(XxtCrypto.desEcbBase64(password)))
            append("&refer=").append(enc("https://i.chaoxing.com"))
            append("&t=true")
            append("&forbidotherlogin=0")
            append("&validate=")
            append("&doubleFactorLogin=0")
            append("&independentId=0")
        }
        val req = Request.Builder()
            .url(LOGIN_URL)
            .post(form.toByteArray().toRequestBody(FormType))
            .header("User-Agent", UA)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://passport2.chaoxing.com/login?fid=&refer=http://i.chaoxing.com")
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return NetResult.Rejected(resp.code, "学习通回了 HTTP " + resp.code)
                resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上学习通的服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("fanyalogin 回包不是 JSON")
        val (ok, msg) = parseLogin(json)
        if (!ok) return NetResult.Rejected(200, msg)
        val uid = json.optString("uid").ifBlank { jar.value("_uid") }
        val fid = json.optString("fid").ifBlank { jar.value("fid") }
        if (uid.isBlank()) return NetResult.Rejected(200, "登录看起来成功了，但服务器没给 uid")
        return NetResult.ok(Profile(uid = uid, fid = fid, name = jar.value("uf")))
    }

    /**
     * 签到。
     *
     * @param lat 纬度（**伪造定位就是改这个**，见类头 KDoc）
     * @param lon 经度
     * @param address 地址文字（学习通会显示给老师看）
     * @param objectId 班级 id；不知道就传空串，服务器多数时候不校验
     */
    fun sign(
        p: Profile,
        activeId: String,
        lat: String,
        lon: String,
        address: String,
        objectId: String = ""
    ): NetResult<SignOutcome> {
        if (activeId.isBlank()) return NetResult.Rejected(400, "先填签到活动 id")
        val enc = XxtCrypto.enc(lat, lon, p.uid, p.fid, p.name, address, activeId)

        // ── 先试 7.0.4 的新接口 /newsign/studentSign ──
        val qNew = buildString {
            append("rcode=").append(enc(activeId))
            append("&uid=").append(enc(p.uid))
            append("&name=").append(enc(p.name))
            append("&fid=").append(enc(p.fid))
            append("&appType=15")
            append("&ifTiJiao=1")
            append("&objectId=").append(enc(objectId))
            append("&address=").append(enc(address))
            append("&latitude=").append(enc(lat))
            append("&longitude=").append(enc(lon))
            append("&enc=").append(enc)
        }
        val newRes = hit(SIGN_URL_NEW + "?" + qNew)
        val newText = newRes.first
        val newErr = newRes.second
        if (newText != null) {
            val parsed = parseSign(newText)
            if (parsed.ok) return NetResult.ok(parsed)
        }

        // ── 再试老接口（万一对接的是老部署）──
        val qOld = buildString {
            append("activeId=").append(enc(activeId))
            append("&uid=").append(enc(p.uid))
            append("&name=").append(enc(p.name))
            append("&fid=").append(enc(p.fid))
            append("&appType=15")
            append("&ifTiJiao=1")
            append("&objectId=").append(enc(objectId))
            append("&address=").append(enc(address))
            append("&latitude=").append(enc(lat))
            append("&longitude=").append(enc(lon))
            append("&clientip=")
            append("&token=")
            append("&enc=").append(enc)
        }
        val oldRes = hit(SIGN_URL + "?" + qOld)
        val oldText = oldRes.first
        val oldErr = oldRes.second
        if (oldText != null) {
            val parsed = parseSign(oldText)
            if (parsed.ok) return NetResult.ok(parsed)
            return NetResult.Rejected(
                0,
                "签到没成功，两条接口各说了一句：" +
                    "\n· /newsign/studentSign（7.0.4 用的）：" + (newErr ?: "回包认不出") +
                    "\n· /v2/apis/sign/signIn（老接口）：" + parsed.message
            )
        }

        return NetResult.Failed(
            "新旧两条签到接口都没通：" +
                "\n· /newsign/studentSign：" + (newErr ?: "没回内容") +
                "\n· /v2/apis/sign/signIn：" + (oldErr ?: "没回内容")
        )
    }


    // ══════════════════ 作业 / 考试 / 成绩（2026-11-30，参考 LIXIYAN01/chaoxing-api）══════════════════

    /**
     * 拿**原始 HTML**（与 [hit] 不同：那个见到 `<` 就判失败，而作业/考试/成绩全是 HTML）。
     *
     * @return `(html, 失败原因)`，二选一非空
     */
    private fun getHtml(url: String, referer: String = "https://mooc1.chaoxing.com/"): Pair<String?, String?> {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                when {
                    !resp.isSuccessful -> Pair(null, "HTTP " + resp.code)
                    text.isBlank() -> Pair(null, "回包是空的")
                    // 被踢回登录页：学习通会直接给一个登录表单。
                    // **加长度闸门**：真实课程主页有 109KB（2026-11-30 实测），
                    // 里面到处是 passport2 的链接；只看关键字会把正常页面判成过期。
                    (text.contains("passport2.chaoxing.com/login") || text.contains("请先登录")) &&
                        text.length < 20000 ->
                        Pair(null, "会话过期了（学习通把请求退回登录页），重新登录一次")
                    else -> Pair(text, null)
                }
            }
        } catch (e: Exception) {
            Pair(null, "请求失败：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * 进课程主页抠 `courseid / clazzid / cpi / workEnc / examEnc` 与两个 `data-url`。
     *
     * **enc 每次进课都变**，所以这里不缓存 —— 缓存了下次一定失败。
     */
    fun courseParams(
        courseId: String,
        classId: String,
        cpiHint: String = ""
    ): XxtWorkText.CourseParams? {
        // 真实课程页必须带 cpi + v=2 才会渲染 workEnc/openc/enc 等隐藏域（学习通 mcp 实测）。
        val hint = cpiHint.trim()
        val base = "https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=" + courseId +
            "&clazzid=" + classId
        val url = if (hint.isNotBlank()) {
            base + "&cpi=" + hint + "&ismooc2=1&v=2"
        } else {
            base + "&vc=1&ismooc2=1"
        }
        val (html, why) = getHtml(url)
        if (html == null) {
            android.util.Log.d(TAG, "课程主页没打开：$why")
            return null
        }
        var p = XxtWorkText.parseCourseParams(html)
        p = p.copy(
            courseId = p.courseId.ifBlank { courseId },
            classId = p.classId.ifBlank { classId },
            cpi = p.cpi.ifBlank { hint }
        )
        // 新版 mooc2 课程页会单独下发 time/enc/openc；主页缺字段时再补一次，不能拿空 enc 硬拼。
        if (p.workEnc.isBlank() || p.examEnc.isBlank() || p.enc.isBlank() || p.t.isBlank()) {
            val fallback = "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu?courseid=" + courseId +
                "&clazzid=" + classId + "&cpi=" + p.cpi.ifBlank { "0" } +
                "&enc=" + p.enc.ifBlank { p.stuenc } +
                "&t=" + p.t.ifBlank { System.currentTimeMillis().toString() } + "&pageHeader=1"
            val (html2, why2) = getHtml(fallback, referer = "https://mooc2-ans.chaoxing.com/")
            if (html2 != null) {
                val q = XxtWorkText.parseCourseParams(html2)
                p = p.copy(
                    cpi = p.cpi.ifBlank { q.cpi },
                    workEnc = p.workEnc.ifBlank { q.workEnc },
                    examEnc = p.examEnc.ifBlank { q.examEnc },
                    workUrl = p.workUrl.ifBlank { q.workUrl },
                    examUrl = p.examUrl.ifBlank { q.examUrl },
                    t = p.t.ifBlank { q.t },
                    stuenc = p.stuenc.ifBlank { q.stuenc },
                    enc = p.enc.ifBlank { q.enc },
                    openc = p.openc.ifBlank { q.openc }
                )
            } else {
                android.util.Log.d(TAG, "mooc2 课程页兜底没拿到：$why2")
            }
        }
        android.util.Log.d(TAG, "课程主页参数 cid=" + p.courseId + " clid=" + p.classId +
            " cpi=" + (if (p.cpi.isBlank()) "无" else "有") +
            " workEnc=" + (if (p.workEnc.isBlank()) "无" else "有") +
            " examEnc=" + (if (p.examEnc.isBlank()) "无" else "有") +
            " enc=" + (if (p.enc.isBlank()) "无" else "有") +
            " openc=" + (if (p.openc.isBlank()) "无" else "有") +
            " t=" + (if (p.t.isBlank()) "无" else "有"))
        return if (p.usable) p else null
    }

    /** 一门课的作业列表；先用课程页给的旧入口，解析不到再用 mooc2 新版入口。 */
    fun workTasks(
        courseId: String,
        classId: String,
        params: XxtWorkText.CourseParams? = null
    ): NetResult<List<XxtWorkText.Task>> {
        val p = params ?: courseParams(courseId, classId)
            ?: return NetResult.Failed("这门课的课程主页没打开（可能没权限或会话过期）")
        val urls = XxtWorkText.workListUrls(p)
        if (urls.isEmpty()) return NetResult.Failed("这门课没给作业 enc/t，作业列表打不开")
        val reasons = ArrayList<String>()
        var opened = false
        for (url in urls) {
            val (html, why) = getHtml(url)
            if (html == null) {
                if (!why.isNullOrBlank()) reasons + why
                continue
            }
            if (html.contains("没有此页面访问权限")) {
                reasons + "作业页拒绝了签名（workEnc 可能已过期）"
                continue
            }
            val list = XxtWorkText.parseList(html)
            if (list.isNotEmpty()) return NetResult.ok(list)
            // 只有回包确实像列表页，空结果才算“这门课没有作业”；错页/空壳不当成功。
            val looksLikeList = html.contains("作业列表") || html.contains("overHidden2") ||
                html.contains("goTask") || html.contains("xlPaging")
            if (looksLikeList) {
                opened = true
            } else {
                reasons + "作业页结构不认识（${html.length} 字节）"
            }
            android.util.Log.d(TAG, "作业页没解析出条目（${html.length} 字节，像列表=$looksLikeList），换下一个入口")
        }
        if (opened) return NetResult.ok(emptyList())
        return NetResult.Failed("作业列表没拉到：" + reasons.joinToString("；").ifBlank { "页面结构没认出来" })
    }

    /** 一门课的考试列表；先用课程页给的旧入口，解析不到再用 mooc2 新版入口。 */
    fun examTasks(
        courseId: String,
        classId: String,
        params: XxtWorkText.CourseParams? = null
    ): NetResult<List<XxtWorkText.Task>> {
        val p = params ?: courseParams(courseId, classId)
            ?: return NetResult.Failed("这门课的课程主页没打开（可能没权限或会话过期）")
        val urls = XxtWorkText.examListUrls(p)
        if (urls.isEmpty()) return NetResult.Failed("这门课没给考试 enc/t，考试列表打不开")
        val reasons = ArrayList<String>()
        var opened = false
        for (url in urls) {
            val (html, why) = getHtml(url)
            if (html == null) {
                if (!why.isNullOrBlank()) reasons + why
                continue
            }
            if (html.contains("没有此页面访问权限")) {
                reasons + "考试页拒绝了访问（可能没权限或会话过期）"
                continue
            }
            val list = XxtWorkText.parseList(html)
            if (list.isNotEmpty()) return NetResult.ok(list)
            // 只有回包确实像考试列表页，空结果才算“这门课没有考试”。
            val looksLikeList = html.contains("考试列表") || html.contains("overHidden2") ||
                html.contains("viewExamAnswer") || html.contains("exam-list")
            if (looksLikeList) {
                opened = true
            } else {
                reasons + "考试页结构不认识（${html.length} 字节）"
            }
            android.util.Log.d(TAG, "考试页没解析出条目（${html.length} 字节，像列表=$looksLikeList），换下一个入口")
        }
        if (opened) return NetResult.ok(emptyList())
        return NetResult.Failed("考试列表没拉到：" + reasons.joinToString("；").ifBlank { "页面结构没认出来" })
    }

    /**
     * 扫描一门课的章节任务点（只读 GET，不提交、不改状态）。
     *
     * 章节 id 依次从课程主页、新版章节树接口、学生课程页里取；拿到就停。
     * 每章请求 `knowledge/cards` 带 `mooc2=1`，失败的章节如实计数。最多扫 40 章。
     */
    fun taskPoints(
        courseId: String,
        classId: String,
        params: XxtWorkText.CourseParams? = null
    ): NetResult<XxtWorkText.PointScan> {
        val p = params ?: courseParams(courseId, classId)
            ?: return NetResult.Failed("这门课的课程主页没打开（可能没权限或会话过期）")
        val cpi = p.cpi.ifBlank { "0" }
        val now = System.currentTimeMillis().toString()
        // 优先取真实章节列表页（`id="cur<knowledgeid>"`）；其余为旧版/跳转页兜底。
        val chapterUrls = listOf(
            "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse" +
                "?courseid=$courseId&clazzid=$classId&cpi=$cpi&enc=" + p.enc +
                "&openc=" + p.openc + "&fromMiddle=1&ut=s&t=" + now,
            "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse" +
                "?courseid=$courseId&clazzid=$classId&cpi=$cpi&ut=s",
            "https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=$courseId&clazzid=$classId" +
                "&cpi=$cpi&ismooc2=1&v=2",
            "https://mooc1.chaoxing.com/mooc-ans/mycourse/studentstudycourselist" +
                "?courseId=$courseId&chapterId=&clazzid=$classId&cpi=$cpi&mooc2=1&isMicroCourse=false",
            "https://mooc1.chaoxing.com/mycourse/studentcourse?courseid=$courseId&clazzid=$classId&vc=1&cpi=$cpi"
        )
        val reasons = ArrayList<String>()
        var chapters = emptyList<XxtWorkText.Chapter>()
        for (url in chapterUrls) {
            val referer = if (url.contains("mooc2-ans.chaoxing.com")) {
                "https://mooc2-ans.chaoxing.com/"
            } else {
                "https://mooc1.chaoxing.com/"
            }
            val (html, why) = getHtml(url, referer = referer)
            if (html == null) {
                if (!why.isNullOrBlank()) reasons + why
                continue
            }
            if (html.contains("没有此页面访问权限")) {
                reasons + "章节页拒绝了访问（enc 可能已过期）"
                continue
            }
            chapters = XxtWorkText.parseChapters(html)
            if (chapters.isEmpty()) {
                val ids = XxtWorkText.parseChapterIds(html)
                chapters = ids.map { XxtWorkText.Chapter(id = it) }
            }
            if (chapters.isNotEmpty()) break
        }
        chapters = chapters.take(40)
        if (chapters.isEmpty()) {
            val why = reasons.joinToString("；").ifBlank { "课程页面里没有章节 id" }
            return NetResult.Failed("任务点章节没找到：$why")
        }
        val points = ArrayList<XxtWorkText.Point>()
        var failed = 0
        for ((index, chapter) in chapters.withIndex()) {
            val label = chapter.title.ifBlank { "第 " + (index + 1) + " 章" }
            // 参考实现按 num=0..6 逐页取；用章节页的 knowledgeJobCount 限制请求数，
            // 绝大多数章节只有 1 个任务点，只发 1 次请求，避免整课几十次无谓往返。
            val count = chapter.jobCount.coerceIn(1, 7)
            var loaded = 0
            for (num in 0 until count) {
                val url = "https://mooc1.chaoxing.com/mooc-ans/knowledge/cards?clazzid=" + classId +
                    "&courseid=" + courseId + "&knowledgeid=" + chapter.id + "&ut=s&cpi=" + cpi +
                    "&v=2025-0424-1038-3&mooc2=1&num=" + num
                val (body, why) = getHtml(url)
                if (body == null) {
                    android.util.Log.d(TAG, "任务点章节 ${chapter.id} 第 ${num + 1} 页没拉到：$why")
                    continue
                }
                loaded++
                if (body.contains("章节未开放")) break
                val got = XxtWorkText.parsePointCards(body, label)
                points.addAll(got)
                // 后续页空说明这章已经没有更多卡片了，提前收手。
                if (num > 0 && got.isEmpty()) break
            }
            if (loaded == 0) failed++
        }
        return NetResult.ok(
            XxtWorkText.PointScan(
                points = points.distinctBy { it.chapter + "|" + it.name + "|" + it.kind + "|" + it.passed },
                chapters = chapters.size,
                failedChapters = failed
            )
        )
    }

    /** 一门课的综合成绩（只抠一个数；抠不到回空串）。 */
    fun overallScore(courseId: String, classId: String): NetResult<String> {
        val p = courseParams(courseId, classId)
            ?: return NetResult.Failed("这门课的课程主页没打开")
        val cpi = p.cpi.ifBlank { "0" }
        val url = "http://stat2-ans.chaoxing.com/stat2/overall-score/stu-score?courseid=" + courseId +
            "&clazzid=" + classId + "&cpi=" + cpi + "&ut=s"
        val (html, why) = getHtml(url, referer = "https://mooc1.chaoxing.com/")
        if (html == null) return NetResult.Failed("成绩页没拉到：" + why)
        return NetResult.ok(XxtWorkText.parseOverallScore(html))
    }

    /**
     * 发一次 GET，返回 (正文, 失败原因) —— 二选一非空。
     *
     * 单独抽出来是因为签到要打两条不同的地址，两边的失败必须分别记下来，
     * 否则最后只能报一句含糊的「签到失败」。
     */
    private fun hit(url: String): Pair<String?, String?> {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Referer", "https://mobilelearn.chaoxing.com")
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Pair(null, "HTTP " + resp.code)
                } else {
                    val text = resp.body?.string().orEmpty()
                    if (text.trimStart().startsWith("<")) {
                        Pair(null, "回了网页而不是数据（多半没登录或路径不对）")
                    } else {
                        Pair(text, null)
                    }
                }
            }
        } catch (e: Exception) {
            Pair(null, "连不上：" + (e.message ?: e.javaClass.simpleName))
        }
    }
    /**
     * 查这次签到**要求的位置**（老师设的那个点）。
     *
     * 用户的原话是「使用获取签到需要的位置，然后直接签到回去」——
     * 也就是别自己猜坐标，先问服务器它要你在哪儿。这样签出来的点一定落在它划的圈里。
     *
     * 回包结构在不同版本上见过两种：`data.signInfo` 一层，或者直接平铺在 `data` 上。
     * 两种都试，字段名也做了同义兜底；**都认不出就如实说「服务器没给位置」**，不猜一个。
     */
    fun signDetail(p: Profile, activeId: String): NetResult<SignPlace> {
        if (activeId.isBlank()) return NetResult.Rejected(400, "先填签到活动 id")
        val q = buildString {
            append("activeId=").append(enc(activeId))
            append("&uid=").append(enc(p.uid))
            append("&fid=").append(enc(p.fid))
            append("&name=").append(enc(p.name))
        }
        val req = Request.Builder()
            .url(DETAIL_URL + "?" + q)
            .get()
            .header("User-Agent", UA)
            .header("Referer", "https://mobilelearn.chaoxing.com")
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return NetResult.Rejected(resp.code, "学习通回了 HTTP " + resp.code)
                resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上学习通的服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("签到详情回的不是 JSON")
        val place = parsePlace(root)
            ?: return NetResult.Rejected(200, "这次签到的详情里没有位置信息（老师可能设的是「手势签到」或「签到码」）")
        return NetResult.ok(place)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private val FormType = "application/x-www-form-urlencoded".toMediaType()
}
