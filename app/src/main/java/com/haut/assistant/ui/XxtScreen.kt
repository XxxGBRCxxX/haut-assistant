@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.haut.assistant.ui
import com.haut.assistant.ui.common.FirstRunNotice

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.xxt.XxtCacheCodec
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.xxt.QuickPlaceBox
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.Kind
import com.haut.assistant.net.api.SignResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtSignApi
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.GdSubBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 学习通签到（查活动 / 普通签到 / 模拟定位 / 模拟照片）。
 *
 * ## 页面结构
 * 原来是**一长页**：登录、活动 id、三个坐标、签到按钮、风险说明全堆在一起，
 * 手机上要滚很久，而且每次只干一件事却要翻整页。
 * 2026-10-23 改成子导航四格（与图书馆页同一套 [GdSubBar]）：
 * 账号 / 活动 / 签到 / 说明，一屏只做一件事。
 *
 * ## 伪造定位怎么做的
 * 学习通只看**签到请求参数**里的 `latitude` / `longitude` / `address`，不看手机真实 GPS。
 * 所以本页不动系统定位、不要定位权限：下面填什么，服务器就收到什么。
 *
 * ## 这一版验到哪一步
 * - 登录：v11 接口用真账号验过（`status:true`，拿到 `_uid` / `fid`）。
 * - 课程、活动列表：真账号验过（17 门课，活动列表回真 JSON）。
 * - 签到：`preSign` → `pptSign/stuSignajax` 这条链按公开实现写，**还没在真签到活动上点过**，
 *   所以失败时一律照抄服务器原话，不替它翻译成「签到成功」。
 */
private val XXT_TABS = listOf("账号", "活动", "签到", "日志", "说明")
private val XXT_ICONS = listOf(Icons.Filled.Person,
    Icons.Filled.EventNote,
    Icons.Filled.Place,
    Icons.Filled.Info)

/** 活动列表里的一条（签到用得到的字段都在这里）。 */
private data class XxtAct(
    val id: String,
    val title: String,
    val time: String,
    val typeLabel: String,
    val state: String,
    /** 这门课叫什么（「全部签到」那张表要显示成「课程 - 活动」）。 */
    val courseName: String = "",
    /** 开始时刻（毫秒）；0 = 不知道。排序用。 */
    val startMs: Long = 0L,
    /**
     * 这条活动属于哪门课（2026-12-11 补）。
     *
     * 合并表里每条来自不同课程，点进去签到时**必须带着它自己的 id** ——
     * 以前只从「当前选中的课」取，选着「全部课程」时就是空串，服务端记不上这门课。
     */
    val courseId: String = "",
    val classId: String = "",
)

@Composable
fun XxtScreen(nav: com.haut.assistant.ui.Nav) {
    FirstRunNotice("xxt_sign")
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { XxtApi() }

    var tab by remember { mutableStateOf(0) }
    var uname by remember { mutableStateOf(Prefs.xxtUname(ctx)) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var profile by remember { mutableStateOf<XxtApi.Profile?>(null) }

    var courses by remember { mutableStateOf<List<XxtApi.Course>>(emptyList()) }
    var courseIdx by remember { mutableStateOf(-1) }
    var acts by remember { mutableStateOf<List<XxtAct>>(emptyList()) }

    var activeId by remember { mutableStateOf("") }
    var activeTitle by remember { mutableStateOf("") }

    /**
     * 「这条活动属于哪门课」——点「所有课程的签到」里的一行时记下来（2026-12-11）。
     *
     * 为什么不能只看 `courseIdx`：那张合并表里同时列着十几门课的签到，
     * 用户的 chip 往往还停在「全部课程」（courseIdx = -1），此时 courseId 是空串。
     */
    var pickedCourseId by remember { mutableStateOf("") }
    var pickedClassId by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(Kind.NORMAL) }
    var lat by remember { mutableStateOf("34.8060") }
    var lon by remember { mutableStateOf("113.5640") }
    var address by remember { mutableStateOf("河南工业大学") }
    var signCode by remember { mutableStateOf("") }
    // 二维码签到的原文（粘整段地址也行，QrEnc 会自己挑出 enc）
    var qrText by remember { mutableStateOf("") }
    // 批量签到的结果（2026-11-19）：每行一个账号
    var batchRows by remember { mutableStateOf(emptyList<com.haut.assistant.xxt.BatchSign.Row>()) }
    // 「全部签到」那张表（2026-11-11）：自动拉所有课程后合并的结果
    var allSigns by remember { mutableStateOf(emptyList<XxtAct>()) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var photoName by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<SignResult?>(null) }

    // 账号列表的「重画信号」：自动登录写进了存储，账号页要按这个值重新读一次
    var acctTick by remember { mutableStateOf(0) }
    var autoTried by remember { mutableStateOf(false) }
    // 自测签到（2026-12-11）：粘一条课程链接，用教师账号在原页面发签到
    var selfUrl by remember { mutableStateOf("") }
    var selfOpen by remember { mutableStateOf(false) }

    /**
     * 「登录态刚恢复，顺手把课程也拉一次」（2026-12-11 用户报的第一个问题）。
     *
     * 以前自动登录只恢复 Cookie 就结束了：页面看着像登录好了，
     * 但课程列表还是空的，用户点「刷新（拉课程 + 拉签到）」只会被告知「还没拉到课程」——
     * 于是「自动登录之后拉不到课程」。现在恢复完就自动拉一次。
     */
    var wantCourses by remember { mutableStateOf(false) }

    /**
     * 进页面自动登录（2026-12-11）。
     *
     * 两步，顺序不能反：
     * 1. **先恢复主账号**：存着 Cookie 就直接塞回 jar，不用再登一次（省一次风控暴露）；
     * 2. **再把「有密码、没会话」的账号逐个登**：串行、每个之间 800 毫秒，
     *    与手动「批量登录」同一套节奏 —— 学习通对同 IP 的突发请求敏感。
     *
     * 失败不弹窗、不打断：只把结果写进底部那行 [notice]，页面照常能用。
     */
    fun autoLoginSaved() {
        val list = com.haut.assistant.xxt.XxtAccountStore.list(ctx)
        if (list.isEmpty()) return
        val primary = Prefs.xxtUname(ctx).ifBlank { list.first().uname }
        val saved = com.haut.assistant.xxt.XxtAccountStore.session(ctx, primary)
        // **会话得是齐的**（含 _uid 与 fid）才敢说「已恢复」：否则课程接口只会回「请先登录」
        if (saved != null &&
            com.haut.assistant.net.api.XxtSession.complete(saved.header) &&
            api.importSession(saved.header) > 0
        ) {
            profile = XxtApi.Profile(saved.uid, saved.fid, "")
            notice = "已恢复 " + com.haut.assistant.xxt.XxtAccount.maskPhone(primary) + " 的登录态，正在拉课程…"
            wantCourses = true
        }
        val pend = list.filter { acc ->
            val sess = com.haut.assistant.xxt.XxtAccountStore.session(ctx, acc.uname)
            val good = sess != null && com.haut.assistant.net.api.XxtSession.complete(sess.header)
            !good && com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, acc.uname).isNotBlank()
        }
        if (pend.isEmpty()) {
            acctTick++
            return
        }
        busy = true
        scope.launch {
            var ok = 0
            for (acc in pend) {
                val pwd = com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, acc.uname)
                val got = withContext(Dispatchers.IO) {
                    runCatching {
                        val a = XxtApi()
                        val lr = a.login(acc.uname, pwd)
                        if (lr is NetResult.Ok) lr.data to a.cookieHeader() else null
                    }.getOrNull()
                }
                if (got != null) {
                    val now = System.currentTimeMillis()
                    com.haut.assistant.xxt.XxtAccountStore.saveSession(
                        ctx, acc.uname,
                        com.haut.assistant.net.api.XxtSession.Saved(got.second, got.first.uid, got.first.fid, now)
                    )
                    com.haut.assistant.xxt.XxtAccountStore.upsert(
                        ctx,
                        acc.copy(uid = got.first.uid, fid = got.first.fid,
                            name = got.first.name.ifBlank { acc.name }, loginAt = now)
                    )
                    if (acc.uname == primary) {
                        api.importSession(got.second)
                        profile = got.first
                        wantCourses = true
                    }
                    ok++
                    notice = "自动登录 " + ok + "/" + pend.size + "…"
                }
                delay(800)
            }
            acctTick++
            busy = false
            notice = if (ok > 0) "自动登录：恢复 " + ok + " 个账号"
            else "自动登录：有 " + pend.size + " 个账号没登上（密码改了或被风控）"
        }
    }

    LaunchedEffect(Unit) {
        if (!autoTried) {
            autoTried = true
            autoLoginSaved()
        }
    }

    /** 登录后每条请求都要带这份 Cookie；[XxtSignApi] 与 [XxtApi] 各管一个域。 */
    fun signApi(): XxtSignApi? {
        val p = profile ?: return null
        return XxtSignApi(cookie = api.cookieHeader(), uid = p.uid, fid = p.fid.ifBlank { "0" })
    }

    fun doLogin() {
        if (busy) return
        val u = uname.trim()
        if (u.isBlank() || password.isBlank()) {
            notice = "账号和密码都要填。"
            return
        }
        Prefs.setXxtUname(ctx, u)
        busy = true
        notice = ""
        acts = emptyList()
        courses = emptyList()
        courseIdx = -1
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.login(u, password) }
            when (r) {
                is NetResult.Ok -> {
                    profile = r.data
                    // 记住密码（2026-11-19）：存进加密偏好，批量登录要用
                    runCatching { com.haut.assistant.data.prefs.SecureStore.putPassword(ctx, u, password) }
                    password = ""
                    notice = "登录成功" + if (r.data.name.isNotBlank()) "，当前账号「" + r.data.name + "」" else ""
                    // 多账号（2026-11-19）：登录成功就进账号列表 + 按账号存会话
                    runCatching {
                        val now = System.currentTimeMillis()
                        com.haut.assistant.xxt.XxtAccountStore.saveSession(
                            ctx, u,
                            com.haut.assistant.net.api.XxtSession.Saved(
                                header = api.cookieHeader(),
                                uid = r.data.uid,
                                fid = r.data.fid,
                                savedAt = now
                            )
                        )
                        com.haut.assistant.xxt.XxtAccountStore.upsert(
                            ctx,
                            com.haut.assistant.xxt.XxtAccount.Entry(
                                uname = u,
                                uid = r.data.uid,
                                fid = r.data.fid,
                                name = r.data.name,
                                loginAt = now
                            )
                        )
                        // 第一个登录成功的账号自动成为主账号（拉课程/活动用它）
                        if (com.haut.assistant.data.prefs.Prefs.xxtPrimaryAccount(ctx).isBlank()) {
                            com.haut.assistant.data.prefs.Prefs.setXxtPrimaryAccount(ctx, u)
                        }
                    }
                    val cr = withContext(Dispatchers.IO) { api.courses() }
                    when (cr) {
                        is NetResult.Ok -> {
                            courses = cr.data
                            if (cr.data.isNotEmpty()) courseIdx = 0
                            runCatching { HourlyCache.write(ctx, XxtCacheCodec.coursesKey(u), XxtCacheCodec.encodeCourses(cr.data)) }
                        }
                        else -> notice = (notice + "\n拉课程列表没成功：" + cr.message()).trim()
                    }
                }
                else -> {
                    profile = null
                    notice = "登录没成功：" + r.message("未知原因")
                }
            }
            busy = false
        }
    }

    /**
     * 只重拉课程列表（不动登录态）。
     *
     * 为什么要单独一颗按钮：课程列表为空的两类原因完全不同 ——
     *   · 会话 Cookie 没带上（换子域丢了）：重拉一次就好；
     *   · 账号下确实没课：重拉也还是空，界面要说清楚，不能让人一直点。
     */
    fun reloadCourses(force: Boolean = true) {
        if (busy) return
        busy = true
        notice = ""
        val cacheUser = Prefs.xxtUname(ctx).ifBlank { uname.trim() }
        scope.launch {
            val out: Triple<NetResult<List<XxtApi.Course>>, Long, Boolean> = withContext(Dispatchers.IO) {
                if (!force && cacheUser.isNotBlank()) {
                    val cached = HourlyCache.read(ctx, XxtCacheCodec.coursesKey(cacheUser))
                    if (cached != null && cached.fresh) {
                        XxtCacheCodec.decodeCourses(cached.text)?.let {
                            return@withContext Triple(NetResult.ok(it), cached.at, true)
                        }
                    }
                }
                val r = api.courses()
                if (r is NetResult.Ok && cacheUser.isNotBlank()) {
                    runCatching { HourlyCache.write(ctx, XxtCacheCodec.coursesKey(cacheUser), XxtCacheCodec.encodeCourses(r.data)) }
                }
                Triple(r, System.currentTimeMillis(), false)
            }
            val cr = out.first
            when (cr) {
                is NetResult.Ok -> {
                    courses = cr.data
                    if (cr.data.isNotEmpty()) {
                        if (courseIdx !in cr.data.indices) courseIdx = 0
                        notice = if (out.third) "读取本地缓存 " + cr.data.size + " 门课（" +
                            HourlyCache.timeText(out.second) + "，1 小时内有效）"
                        else "拉到 " + cr.data.size + " 门课。"
                    } else {
                        notice = "服务端回了空列表：这个账号下没有课程，或不是学生身份。"
                    }
                }
                else -> notice = "拉课程列表没成功：" + cr.message("未知原因")
            }
            busy = false
        }
    }

    // 自动登录一恢复完就拉一次课程（放在 reloadCourses 之后：Kotlin 局部函数要先声明）
    LaunchedEffect(wantCourses) {
        if (wantCourses) {
            wantCourses = false
            reloadCourses(force = false)
        }
    }

    fun loadActs(force: Boolean = false) {
        val sid = signApi()
        val course = courses.getOrNull(courseIdx)
        if (sid == null) { notice = "先登录。"; tab = 0; return }
        if (course == null) { notice = "先选一门课。"; return }
        busy = true
        notice = ""
        val cacheUser = Prefs.xxtUname(ctx).ifBlank { uname.trim() }
        scope.launch {
            val out: Pair<NetResult<JSONObject>, Boolean> = withContext(Dispatchers.IO) {
                val key = XxtCacheCodec.activeKey(cacheUser, course.courseId, course.classId)
                if (!force && cacheUser.isNotBlank()) {
                    val cached = HourlyCache.read(ctx, key)
                    if (cached != null && cached.fresh) {
                        val json = runCatching { JSONObject(cached.text) }.getOrNull()
                        if (json != null) return@withContext NetResult.ok(json) to true
                    }
                }
                val r = sid.activeList(course.courseId, course.classId)
                if (r is NetResult.Ok && cacheUser.isNotBlank()) {
                    runCatching { HourlyCache.write(ctx, key, r.data.toString()) }
                }
                r to false
            }
            val r = out.first
            when (r) {
                is NetResult.Ok -> {
                    acts = parseActs(r.data, courseId = course.courseId, classId = course.classId)
                    val tail = if (out.second) "（1 小时缓存；点刷新立即更新）" else ""
                    notice = (if (acts.isEmpty()) "这门课现在没有活动（或者都已经结束了）。" else "共 " + acts.size + " 条活动") + tail
                }
                else -> notice = "查活动没成功：" + r.message("未知原因")
            }
            busy = false
        }
    }

    fun fillPlaceFromServer() {
        val sid = signApi()
        val id = XxtApi.activeIdOf(activeId).ifBlank { activeId.trim() }
        if (sid == null) { notice = "先登录。"; tab = 0; return }
        if (id.isBlank()) { notice = "先选一条活动，或填活动 id。"; return }
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { sid.activeInfo(id) }
            when (r) {
                is NetResult.Ok -> {
                    val i = r.data
                    if (i.latitude.isNotBlank()) lat = i.latitude
                    if (i.longitude.isNotBlank()) lon = i.longitude
                    if (i.locationText.isNotBlank()) address = i.locationText
                    if (i.signCode.isNotBlank()) signCode = i.signCode
                    // 二维码签到：详情里如果给了码，直接当二维码原文用（QrEnc 认得出 32 位值）
                    if (i.signCode.isNotBlank() && kind == Kind.QRCODE) qrText = i.signCode
                    // **按 otherId 自动选签到方式**（2026-11-11 真账号实测）：
                    // 2 = 扫码、4 = 位置、5 = 签到码。认不出就保持用户当前选择，不猜。
                    val inferred = com.haut.assistant.net.api.XxtKind.of(
                        i.otherId,
                        i.signCode,
                        ifPhoto = i.ifPhoto.trim().let { it.isNotEmpty() && it != "0" },
                        activeSort = i.activeSort
                    )
                    if (inferred != null) kind = inferred
                    val kindNote = com.haut.assistant.net.api.XxtKind.note(inferred)
                    notice = when {
                        kindNote.isNotBlank() -> kindNote
                        i.locationText.isNotBlank() || i.signCode.isNotBlank() ->
                            "已按服务器给的要求填好" +
                                (if (i.locationText.isNotBlank()) "：" + i.locationText else "") +
                                (if (i.signCode.isNotBlank()) "；签到码 " + i.signCode else "")
                        else -> "服务器这条没给位置也没给码（可能就是普通签到，直接签）"
                    }
                }
                else -> notice = "取签到要求没成功：" + r.message("未知原因")
            }
            busy = false
        }
    }

    // 读屏幕那片服务扫到之后会写进这个槽位；回到本页时取一次（2026-11-11）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                runCatching {
                    val sp = ctx.getSharedPreferences(
                        com.haut.assistant.xxt.ScreenScanService.SCAN_PREFS,
                        android.content.Context.MODE_PRIVATE
                    )
                    val text = sp.getString(com.haut.assistant.xxt.ScreenScanService.PREF_KEY, "").orEmpty()
                    if (text.isNotBlank() && text != qrText) {
                        qrText = text
                        kind = Kind.QRCODE
                        val aid = com.haut.assistant.xxt.QrEnc.activeIdOf(text)
                        if (aid.isNotBlank()) activeId = aid
                        notice = "已经从屏幕上读到二维码（" +
                            com.haut.assistant.xxt.QrEnc.extract(text).length + " 位 enc），确认无误就点签到"
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    /**
     * 一次拉全部（2026-11-11 用户要求）：遍历所有课程，只留签到，标注「课程 - 活动」，按时间升序。
     *
     * **串行**跑：17 门课并发打过去太像机器，学习通对活动列表有风控。
     * 每门之间不 sleep —— 网络本身就有 200~800ms 的往返，够自然了。
     */
    fun refreshAllSigns(force: Boolean = true) {
        val sid = signApi()
        if (sid == null) { notice = "先登录。"; tab = 0; return }
        if (courses.isEmpty()) { notice = "还没拉到课程，先点「重新拉课程」。" ; return }
        busy = true
        notice = ""
        allSigns = emptyList()
        val cacheUser = Prefs.xxtUname(ctx).ifBlank { uname.trim() }
        scope.launch {
            val merged = ArrayList<XxtAct>()
            var failed = 0
            var cachedCount = 0
            val total = courses.size
            courses.forEachIndexed { i, c ->
                notice = com.haut.assistant.xxt.XxtSignList.progressText(i + 1, total, c.name)
                val out: Pair<NetResult<JSONObject>, Boolean> = withContext(Dispatchers.IO) {
                    val key = XxtCacheCodec.activeKey(cacheUser, c.courseId, c.classId)
                    if (!force && cacheUser.isNotBlank()) {
                        val cached = HourlyCache.read(ctx, key)
                        if (cached != null && cached.fresh) {
                            val json = runCatching { JSONObject(cached.text) }.getOrNull()
                            if (json != null) return@withContext NetResult.ok(json) to true
                        }
                    }
                    val r = sid.activeList(c.courseId, c.classId)
                    if (r is NetResult.Ok && cacheUser.isNotBlank()) {
                        runCatching { HourlyCache.write(ctx, key, r.data.toString()) }
                    }
                    r to false
                }
                val r = out.first
                if (r is NetResult.Ok) {
                    if (out.second) cachedCount++
                    val rows = parseActs(r.data, c.name, c.courseId, c.classId).filter {
                        com.haut.assistant.xxt.XxtSignList.isSign(it.typeLabel, it.title)
                    }
                    merged.addAll(rows)
                } else {
                    failed++
                }
            }
            // 按开始时间降序（最新在前）；时间不明的排在最后
            allSigns = com.haut.assistant.xxt.XxtSignList.sortedByTime(merged) { it.startMs }
            notice = com.haut.assistant.xxt.XxtSignList.doneText(total - failed, allSigns.size, failed) +
                if (cachedCount > 0) "（$cachedCount 门来自 1 小时缓存）" else ""
            busy = false
        }
    }

    // 进活动页先用 1 小时缓存显示；缺缓存的课程才联网，点「刷新」会强制全部重拉。
    LaunchedEffect(tab, courses.size) {
        if (tab == 1 && courses.isNotEmpty() && allSigns.isEmpty() && !busy) {
            refreshAllSigns(force = false)
        }
    }

    /**
     * 帮所有账号签到（2026-11-19 用户要求，方案 A）。
     *
     * ## 流程
     * ```
     * for (账号 in 账号列表) {
     *     读它的会话（过期就记「去重登」，不发请求）
     *     api = XxtApi().restore(它的 Cookie)
     *     拉它自己的课程列表
     *     有没有 activeId 所属的那门课？
     *        没有 → 记「没有这门课」（**不发签到请求**，服务端不留失败痕迹）
     *        有   → preSign + sign，记成功/失败
     * }
     * ```
     *
     * ## 为什么按 courseId 过滤
     * `activeId` 是老师发起的那次签到的全局编号，但它**属于某门课**。
     * 每个账号只需要问一件事：「我的课程列表里有没有这个 courseId」。
     * `classId` 用**该账号自己的**（同一个 courseId，不同人可能在不同班）。
     */
    /**
     * 批量登录（2026-11-19）：把所有**存了密码**的账号依次登一遍。
     *
     * ## 为什么要有它
     * 之前每个账号都得手输一次密码，五个号就是五遍。密码存在加密偏好里之后
     * （`SecureStore`，Keystore 加密），一次点击就能全部恢复登录态。
     *
     * ## 三种结局
     * - **成功**：拿到新的 Cookie，写进它的会话文件；
     * - **没存密码**：跳过，提示「去账号页重新输一次密码」；
     * - **失败**：服务器原话照抄（密码改了 / 被风控 / 网络）。
     *
     * ## 并发策略
     * **串行**，不并发 —— 学习通对同 IP 的突发请求敏感，五个号同时登更容易触发风控。
     * 每个之间留 800 毫秒，看起来像人在一顿操作而不是脚本。
     */
    fun doBatchLogin() {
        val list = com.haut.assistant.xxt.XxtAccountStore.list(ctx)
        if (list.isEmpty()) {
            notice = "还没有账号。先在上面填手机号和密码登一次，登过就会记住。"
            return
        }
        busy = true
        notice = ""
        scope.launch {
            var okCount = 0
            var skipCount = 0
            var failCount = 0
            for (acc in list) {
                val pwd = com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, acc.uname)
                if (pwd.isBlank()) {
                    skipCount++
                    continue
                }
                val label = acc.name.ifBlank { com.haut.assistant.xxt.XxtAccount.maskPhone(acc.uname) }
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val api = XxtApi()
                        val lr = api.login(acc.uname, pwd)
                        if (lr is NetResult.Ok) {
                            val now = System.currentTimeMillis()
                            com.haut.assistant.xxt.XxtAccountStore.saveSession(
                                ctx, acc.uname,
                                com.haut.assistant.net.api.XxtSession.Saved(
                                    header = api.cookieHeader(),
                                    uid = lr.data.uid,
                                    fid = lr.data.fid,
                                    savedAt = now
                                )
                            )
                            com.haut.assistant.xxt.XxtAccountStore.upsert(
                                ctx,
                                acc.copy(uid = lr.data.uid, fid = lr.data.fid,
                                    name = lr.data.name.ifBlank { acc.name }, loginAt = now)
                            )
                            null
                        } else {
                            lr.message("登录失败")
                        }
                    }.getOrElse { it.message.orEmpty() }
                }
                if (r == null) okCount++ else failCount++
                // 串行 + 间隔，别让五个号在同一瞬间登（风控敏感）
                delay(800)
            }
            notice = "批量登录：成功 " + okCount + " 个" +
                (if (skipCount > 0) "，跳过 " + skipCount + " 个（没存密码）" else "") +
                (if (failCount > 0) "，失败 " + failCount + " 个" else "")
            busy = false
        }
    }

    fun doBatchSign() {
        val targetCourseId = courses.getOrNull(courseIdx)?.courseId.orEmpty()
        val id = XxtApi.activeIdOf(activeId).ifBlank { activeId.trim() }
        if (id.isBlank() || !id.all { it.isDigit() }) {
            notice = "先填活动 id（只认数字），或从活动列表点一条。"
            return
        }
        if (targetCourseId.isBlank()) {
            notice = "先选一门课（活动列表里点一条会自动带过来）—— 批量签要按课程 id 过滤。"
            return
        }
        val list = com.haut.assistant.xxt.XxtAccountStore.list(ctx)
        if (list.isEmpty()) {
            notice = "还没有账号。先去「账号」页添加并登录。"
            return
        }
        busy = true
        notice = ""
        batchRows = emptyList()
        scope.launch {
            val rows = ArrayList<com.haut.assistant.xxt.BatchSign.Row>()
            for (acc in list) {
                val label = acc.name.ifBlank { com.haut.assistant.xxt.XxtAccount.maskPhone(acc.uname) }
                val sess = com.haut.assistant.xxt.XxtAccountStore.session(ctx, acc.uname)
                if (sess == null) {
                    rows.add(
                        com.haut.assistant.xxt.BatchSign.Row(
                            label, com.haut.assistant.xxt.BatchSign.Kind.FAILED, "会话过期，去账号页重登"
                        )
                    )
                    continue
                }
                val one = withContext(Dispatchers.IO) {
                    runCatching {
                        val api = XxtApi().also { it.restore(sess.header) }
                        val cr = api.courses()
                        val mine = (cr as? NetResult.Ok)?.data?.firstOrNull { it.courseId == targetCourseId }
                        if (mine == null) return@runCatching com.haut.assistant.xxt.BatchSign.Row(
                            label, com.haut.assistant.xxt.BatchSign.Kind.SKIPPED_NO_COURSE
                        )
                        val signer = XxtSignApi(
                            cookie = api.cookieHeader(), uid = sess.uid, fid = sess.fid.ifBlank { "0" }
                        )
                        signer.preSign(mine.courseId, mine.classId, id)
                        val r = signer.sign(
                            kind = com.haut.assistant.net.api.Kind.NORMAL,
                            activeId = id,
                            uid = sess.uid,
                            courseId = mine.courseId,
                            classId = mine.classId,
                            name = acc.name
                        )
                        if (r is NetResult.Ok) {
                            com.haut.assistant.xxt.BatchSign.Row(
                                label, com.haut.assistant.xxt.BatchSign.Kind.OK
                            )
                        } else {
                            com.haut.assistant.xxt.BatchSign.Row(
                                label, com.haut.assistant.xxt.BatchSign.Kind.FAILED, r.message("")
                            )
                        }
                    }.getOrElse {
                        com.haut.assistant.xxt.BatchSign.Row(
                            label, com.haut.assistant.xxt.BatchSign.Kind.FAILED, it.message.orEmpty()
                        )
                    }
                }
                rows.add(one)
            }
            batchRows = rows
            notice = com.haut.assistant.xxt.BatchSign.summary(rows)
            // 存一条签到日志（2026-11-19）：批量签完能回顾「刚才帮谁签上了」
            runCatching {
                com.haut.assistant.xxt.XxtLog.append(
                    ctx,
                    com.haut.assistant.xxt.XxtLog.of(
                        atMs = System.currentTimeMillis(),
                        activeId = id,
                        courseName = courses.getOrNull(courseIdx)?.name.orEmpty(),
                        rows = rows
                    )
                )
            }
            busy = false
        }
    }

    fun doSign() {
        val sid = signApi()
        val course = courses.getOrNull(courseIdx)
        val p = profile
        val id = XxtApi.activeIdOf(activeId).ifBlank { activeId.trim() }
        if (sid == null || p == null) { notice = "先登录。"; tab = 0; return }
        // 群聊签到没有 courseId：允许手填活动 id 直接签，让服务器自己说要什么
        if (course == null && activeId.trim().isBlank()) {
            notice = "先选一门课，或直接填一个活动 id（群聊签到的 id 也能填）。"
            return
        }
        if (id.isBlank() || !id.all { it.isDigit() }) { notice = "活动 id 只认数字。"; return }
        busy = true
        notice = ""
        result = null
        scope.launch {
            // 课程 / 班级 id 先算出来：群聊签到没有课程，要据此换一条入口（2026-12-11）
            val ids = com.haut.assistant.xxt.SignTarget.of(
                actCourseId = pickedCourseId,
                actClassId = pickedClassId,
                pickedCourseId = course?.courseId.orEmpty(),
                pickedClassId = course?.classId.orEmpty()
            )
            val isChat = ids.courseId.isBlank()
            // ① 预签到：课程签到必须先打一次；群聊走 /sign/preStuSign（在 chatSign 里面）
            if (!isChat) {
                val pre = withContext(Dispatchers.IO) {
                    sid.preSign(ids.courseId, ids.classId, id)
                }
                if (pre is NetResult.Failed || pre is NetResult.NeedLogin) {
                    notice = "预签到没通过：" + pre.message("未知原因") + "（跳过它直接签，服务器会含糊地拒掉）"
                    busy = false
                    return@launch
                }
            } else {
                notice = "没带课程 id：按群聊签到走 /sign/ 那条入口。"
            }
            // ② 照片签到：先把图传到超星网盘换 objectId
            var objectId = ""
            if (kind == Kind.PHOTO_UPLOAD) {
                val bytes = photo
                if (bytes == null) {
                    notice = "拍照签到（提交图片）要先选一张图。"
                    busy = false
                    return@launch
                }
                val up = withContext(Dispatchers.IO) { sid.uploadForPhoto(bytes) }
                if (up !is NetResult.Ok) {
                    notice = "图片上传没成功：" + up.message("未知原因")
                    busy = false
                    return@launch
                }
                objectId = up.data
            }
            // ③ 二维码签到：先把 enc 从粘贴的原文里挑出来（挑不到就别发请求）
            var qrEnc = ""
            if (kind == Kind.QRCODE) {
                qrEnc = com.haut.assistant.xxt.QrEnc.extract(qrText)
                // 粘贴的原文里没 enc 时，复用两分钟内别人（或上一次）扫到的同一个码：
                // 全班是同一张码，没必要让每个人各扫一遍
                if (qrEnc.isBlank()) {
                    qrEnc = com.haut.assistant.xxt.EncCache.get(id)
                    if (qrEnc.isNotBlank()) notice = "用的是两分钟内缓存的二维码码值（同一张码全班通用）"
                }
                if (qrEnc.isBlank()) {
                    notice = "二维码签到要 enc：把二维码内容整段粘进那个框，或者点「取签到要求」看服务端有没有下发"
                    busy = false
                    return@launch
                }
            }
            // ③b 真正签到
            val code = when (kind) {
                Kind.GESTURE, Kind.CODE -> signCode.trim()
                else -> ""
            }
            // 位置签到：在原地 8 米内抖一下（真人 GPS 每次都不一样，固定坐标太像机器）
            var signLat = lat.trim()
            var signLon = lon.trim()
            if (kind == Kind.LOCATION_SUBMIT) {
                val la = signLat.toDoubleOrNull()
                val lo = signLon.toDoubleOrNull()
                if (la != null && lo != null) {
                    val (a, b) = com.haut.assistant.xxt.LocJitter.shift(la, lo)
                    signLat = a
                    signLon = b
                }
            }
            val r = withContext(Dispatchers.IO) {
                if (isChat) return@withContext sid.chatSign(id)
                sid.sign(
                    kind = kind,
                    activeId = id,
                    codeOrGesture = code,
                    address = if (kind == Kind.LOCATION_SUBMIT) address.trim() else "",
                    latitude = if (kind == Kind.LOCATION_SUBMIT) signLat else "",
                    longitude = if (kind == Kind.LOCATION_SUBMIT) signLon else "",
                    objectId = objectId,
                    enc = qrEnc,
                    // GoodSign 的每种签到都带 uid（2026-11-11 对照出来的）
                    uid = p.uid,
                    courseId = ids.courseId,
                    classId = ids.classId,
                    name = p.name,
                )
            }
            when (r) {
                is NetResult.Ok -> {
                    // 两路对照（2026-12-11）：回包说成功还不够，得看列表状态变没变
                    val before = acts.firstOrNull { it.id == id }?.state.orEmpty()
                    val after = withContext(Dispatchers.IO) {
                        runCatching {
                            val list = sid.activeList(ids.courseId, ids.classId)
                            if (list is NetResult.Ok)
                                parseActs(list.data, course?.name.orEmpty(), ids.courseId, ids.classId)
                            else emptyList()
                        }.getOrNull()
                    }?.firstOrNull { it.id == id }?.state.orEmpty()
                    val v = com.haut.assistant.xxt.SignVerify.verdict(
                        replyOk = r.data.ok,
                        replyText = r.data.serverText,
                        statusBefore = before,
                        statusAfter = after
                    )
                    result = r.data.copy(note = com.haut.assistant.xxt.SignVerify.line(v, r.data.kindLabel))
                    if (v == com.haut.assistant.xxt.SignVerify.Verdict.UNCONFIRMED) {
                        notice = "签到列表里还是「待签到」：这次没算签上，过几秒再点一次。"
                    }
                }
                else -> notice = "签到请求没发出去：" + r.message("未知原因")
            }
            // 这次二维码签成功了，就把 enc 存两分钟：同学/其它账号直接复用
            if (kind == Kind.QRCODE && qrEnc.isNotBlank() && r is NetResult.Ok && r.data.ok) {
                com.haut.assistant.xxt.EncCache.put(id, qrEnc)
            }
            busy = false
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
            }
            if (b == null) {
                notice = "这张图读不出来。"
            } else {
                photo = b
                photoName = runCatching { uri.lastPathSegment.orEmpty() }.getOrDefault("")
                val size = runCatching { BitmapFactory.decodeByteArray(b, 0, b.size) }
                    .getOrNull()?.let { it.width.toString() + "×" + it.height } ?: (b.size / 1024).toString() + " KB"
                notice = "已选好要上传的图：" + size
            }
        }
    }

    GdPage(title = "学习通签到", onBack = { if (!nav.back()) nav.switchTab(Route.Timetable) }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            // 自测签到（2026-12-11）：教师账号在自己课上发一条，再用学生身份签，
            // 这是唯一能自己把「发布 → 识别 → 提交 → 列表状态」走通的办法。
            if (tab == 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = selfUrl,
                        onValueChange = { selfUrl = it.trim() },
                        label = { Text("课程页或群聊链接（自测签到用）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val c = com.haut.assistant.xxt.SelfTest.parse(selfUrl)
                        if (com.haut.assistant.xxt.SelfTest.acceptable(selfUrl)) selfOpen = true
                        else notice = "只认 chaoxing.com 的 https 地址。" + com.haut.assistant.xxt.SelfTest.hint(c)
                    }) { Text("打开") }
                }
            }
            if (selfOpen) {
                Dialog(
                    onDismissRequest = { selfOpen = false; loadActs() },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        EmbeddedWebScreen(
                            page = com.haut.assistant.campus.XgxtPages.Page(
                                key = "xxt-self",
                                title = if (com.haut.assistant.xxt.SelfTest.isGroup(selfUrl)) "群聊（发签到）" else "课程页（发签到）",
                                url = com.haut.assistant.xxt.SelfTest.teacherUrl(selfUrl),
                                note = "官方网页。用教师账号发一条签到（群聊里发不会惊动整门课的学生），关掉后回本页刷新，再用学生身份签。",
                                readOnly = false,
                                needJwCookie = false
                            ),
                            cookieHeader = api.cookieHeader(),
                            onBack = { selfOpen = false; loadActs() }
                        )
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> XxtAccountPane(
                        acctTick = acctTick,
                        uname = uname,
                        onUname = { uname = it.trim() },
                        password = password,
                        onPassword = { password = it },
                        busy = busy,
                        profile = profile,
                        onLogin = { doLogin() },
                        onBatchLogin = { doBatchLogin() },
                        onSignOut = {
                            profile = null
                            password = ""
                            acts = emptyList()
                            courses = emptyList()
                            courseIdx = -1
                            notice = "已退出登录。账号可以改，改完重新登录一次。"
                        },
                    )
                    1 -> XxtActivePane(
                        busy = busy,
                        courses = courses,
                        allSigns = allSigns,
                        onRefreshAll = { refreshAllSigns() },
                        courseIdx = courseIdx,
                        onPickCourse = { courseIdx = it },
                        acts = acts,
                        onLoad = { loadActs(force = true) },
                        onReloadCourses = { reloadCourses() },
                        onPick = { a ->
                            activeId = a.id
                            activeTitle = a.title
                            // 把这条活动自己的课程带过去（2026-12-11）：否则「全部课程」下签到不带 courseId
                            pickedCourseId = a.courseId
                            pickedClassId = a.classId
                            tab = 2
                        },
                    )
                    2 -> XxtSignPane(
                        busy = busy,
                        activeId = activeId,
                        onActiveId = { activeId = it },
                        activeTitle = activeTitle,
                        kind = kind,
                        onKind = { kind = it },
                        address = address,
                        onAddress = { address = it },
                        lat = lat,
                        onLat = { lat = it },
                        lon = lon,
                        onLon = { lon = it },
                        signCode = signCode,
                        onSignCode = { signCode = it },
                        qrText = qrText,
                        onQrText = { scanned ->
                            qrText = scanned
                            // 扫到就自动填活动号，并在条件齐备时直接批量签（2026-11-19）
                            val sid = XxtApi.activeIdOf(scanned).ifBlank { scanned.trim() }
                            if (sid.isNotBlank() && sid.all { it.isDigit() }) {
                                activeId = sid
                                // 只有「已选课」且「本机超过一个账号」才自动批量签 ——
                                // 没选课拿不到 courseId，批量签会被拦下（那是正确的：不瞎签）
                                if (courses.isNotEmpty() && courseIdx < courses.size &&
                                    com.haut.assistant.xxt.XxtAccountStore.list(ctx).size > 1
                                ) {
                                    doBatchSign()
                                }
                            }
                        },
                        photoName = photoName,
                        onPickPhoto = { photoPicker.launch("image/*") },
                        onFetchPlace = { fillPlaceFromServer() },
                        onSign = { doSign() },
                        onBatchSign = { doBatchSign() },
                        batchRows = batchRows,
                        result = result,
                    )
                // 日志页（2026-11-19）：每次批量签到的结果
                3 -> XxtLogPane()

                    else -> XxtAboutPane()
                }
            }
            notice.takeIf { it.isNotBlank() }?.let { line ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
            GdSubBar(
                titles = XXT_TABS,
                icons = XXT_ICONS,
                selected = tab,
                onPick = { tab = it },
            )
        }
    }
}
@Composable
private fun XxtAccountPane(
    acctTick: Int,
    uname: String,
    onUname: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    busy: Boolean,
    profile: XxtApi.Profile?,
    onLogin: () -> Unit,
    onSignOut: () -> Unit,
    onBatchLogin: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        // ── 多账号列表（2026-11-19）──
        val accCtx = androidx.compose.ui.platform.LocalContext.current
        // acctTick 变了就重读：自动登录写的是存储，不重读界面还显示「已过期」
        var accounts by remember(acctTick) { mutableStateOf(com.haut.assistant.xxt.XxtAccountStore.list(accCtx)) }
        var primary by remember { mutableStateOf(Prefs.xxtPrimaryAccount(accCtx)) }
        if (accounts.isNotEmpty()) {
            Text(
                "本机账号（" + accounts.size + " 个，其中 " +
                    com.haut.assistant.xxt.XxtAccountStore.usableCount(accCtx) + " 个会话还有效）",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(Modifier.height(6.dp))
            for (a in accounts) {
                val isPrimary = a.uname == primary
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isPrimary) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (a.name.isNotBlank() && !com.haut.assistant.xxt.looksLikeHash(a.name)) a.name else "未命名", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.width(6.dp))
                            if (isPrimary) {
                                Text(
                                    "主账号",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            com.haut.assistant.xxt.XxtAccount.maskPhone(a.uname) +
                                " · " + (if (a.loggedIn) "已登录" else "未登录") +
                                " · 设备 " + a.deviceId.take(8) + "…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    primary = a.uname
                                    Prefs.setXxtPrimaryAccount(accCtx, a.uname)
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) { Text(if (isPrimary) "已是主账号" else "设为主账号", style = MaterialTheme.typography.labelSmall) }
                            OutlinedButton(
                                onClick = {
                                    accounts = com.haut.assistant.xxt.XxtAccountStore.remove(accCtx, a.uname)
                                    if (primary == a.uname) {
                                        primary = ""
                                        Prefs.setXxtPrimaryAccount(accCtx, "")
                                    }
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) { Text("删除", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
            // ── 签到自拍（2026-12-08）──
            // 按账号各存各的；换账号签到时用你自己的那张。见 SelfieStore 的说明。
            Spacer(Modifier.height(10.dp))
            var selfieTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val selfieOwner = primary.ifBlank { accounts.firstOrNull { it.loggedIn }?.uname.orEmpty() }
            val selfieShot = androidx.compose.runtime.remember(accounts, selfieOwner, selfieTick) {
                runCatching { com.haut.assistant.xxt.SelfieStore.current(accCtx, selfieOwner) }.getOrNull()
            }
            val selfiePick = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.GetContent()
            ) { uri ->
                if (uri == null || selfieOwner.isBlank()) return@rememberLauncherForActivityResult
                val bytes = runCatching {
                    accCtx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
                if (bytes == null || bytes.isEmpty()) {
                    android.widget.Toast.makeText(accCtx, "这张图读不出来，换一张试试", android.widget.Toast.LENGTH_SHORT).show()
                } else if (com.haut.assistant.xxt.SelfieStore.save(accCtx, selfieOwner, bytes) == null) {
                    android.widget.Toast.makeText(accCtx, "存不进去（手机空间可能满了）", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    selfieTick++
                    android.widget.Toast.makeText(accCtx, "自拍已存（只这台手机上有）", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            Text(
                com.haut.assistant.xxt.SelfieStore.label(selfieShot) +
                    (if (selfieOwner.isBlank()) "（先登录一个账号）" else "（" + com.haut.assistant.xxt.XxtAccount.maskPhone(selfieOwner) + "）"),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { if (selfieOwner.isNotBlank()) selfiePick.launch("image/*") },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) { Text("选一张自拍", style = MaterialTheme.typography.labelSmall) }
                if (selfieShot != null) {
                    OutlinedButton(
                        onClick = {
                            com.haut.assistant.xxt.SelfieStore.remove(accCtx, selfieOwner)
                            selfieTick++
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) { Text("删掉自拍", style = MaterialTheme.typography.labelSmall) }
                }
            }
            Text(
                "照片只存在本机 filesDir/selfies/，不自动上传；人脸签到真要交照片时，用的就是这张。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        com.haut.assistant.xxt.XxtAccountStore.logoutAll(accCtx)
                        accounts = com.haut.assistant.xxt.XxtAccountStore.list(accCtx)
                    }
                ) { Text("全部退登") }
                // 批量登录（2026-11-19）：把所有存了密码的账号依次登一遍
                OutlinedButton(onClick = onBatchLogin, enabled = !busy) { Text("批量登录") }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (profile != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("已登录：" + profile.name, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "学号 " + profile.uid + "（签到用这个账号的身份）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onSignOut, enabled = !busy) { Text("换账号") }
        } else {
            Text("用学习通的手机号和密码登录一次，之后签到都用这个身份。", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = uname,
                onValueChange = onUname,
                label = { Text("手机号或学号") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password,
                onValueChange = onPassword,
                label = { Text("密码") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onLogin, enabled = !busy) { Text(if (busy) "正在登录…" else "登录") }
                if (busy) CircularProgressIndicator(Modifier.height(20.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun XxtActivePane(
    busy: Boolean,
    courses: List<XxtApi.Course>,
    allSigns: List<XxtAct>,
    onRefreshAll: () -> Unit,
    courseIdx: Int,
    onPickCourse: (Int) -> Unit,
    acts: List<XxtAct>,
    onLoad: () -> Unit,
    onReloadCourses: () -> Unit,
    onPick: (XxtAct) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        // 课程：横向 chip，选哪门课就拉哪门课的活动
        if (courses.isNotEmpty()) {
            Text("课程", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            // 课程：**整行可横向滚动**（2026-11-11 修「课程无法滚动」）。
            // 以前是 Row + take(3)：名字一长就撑出屏幕，第 4 门课以后根本点不到。
            // 现在全部课程都摆上，横向滑；名字放宽到 12 字（再长才省略）。
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 「全部课程」放在最前面（2026-11-20）：有了课程筛选就必须有回退项，
                // 否则选了某门课之后再也回不到「看所有课」。
                FilterChip(
                    selected = courseIdx < 0,
                    onClick = { onPickCourse(-1) },
                    label = { Text("全部课程") }
                )
                courses.forEachIndexed { i, c ->
                    FilterChip(
                        selected = courseIdx == i,
                        onClick = { onPickCourse(i) },
                        label = { Text(c.name.take(12), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // 一次拉全部（2026-11-11 用户要求）：不选课、不单拉，直接给「所有课程的签到」
        //
        // 2026-11-20 精简：原来下面还有「拉活动」「重新拉课程」两颗按钮 ——
        // 前者与这颗完全重复（都是拉活动列表），后者只是把课程再拉一遍。
        // 现在合成一颗：**刷新 = 重拉课程 + 重拉所有签到**，一次点到位。
        Button(
            onClick = onRefreshAll,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (allSigns.isEmpty()) "刷新（拉课程 + 拉签到）" else "再刷新一次（共 " + allSigns.size + " 条）") }
        Spacer(Modifier.height(10.dp))
        if (allSigns.isNotEmpty()) {
            // 合并表：按时间**降序**（最新的在前），标注「课程 - 活动」
            //
            // 2026-11-20：**点上面的课程 chip 就只看那门课**。
            // 以前点 chip 只是把索引挪一下、列表照旧显示全部 —— 用户点了个寂寞。
            // 现在 chip 是真的筛选器：选某门课只列那门课的签到，选「全部课程」才看所有。
            val pickedCourse = courses.getOrNull(courseIdx)?.name.orEmpty()
            val shown = if (pickedCourse.isBlank() || courseIdx < 0) allSigns
                        else allSigns.filter { it.courseName == pickedCourse }
            Text(
                if (shown.size == allSigns.size) "所有课程的签到（最新的在最前面）"
                else pickedCourse + " 的签到（" + shown.size + " 条 / 全部 " + allSigns.size + " 条）",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(Modifier.height(6.dp))
            if (shown.isEmpty()) {
                Text(
                    "这门课目前没有签到活动。选上面的「全部课程」可以看别的课。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            shown.forEach { a ->
                Card(
                    onClick = { onPick(a) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                com.haut.assistant.xxt.XxtSignList.label(a.courseName, a.title),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            // **类型徽章**（2026-11-20 用户要求「说明是什么签到」）：
                            // 以前类型只是灰色小字里的一段，一眼看不出「这条是签到还是别的」。
                            // 现在做成一枚有色徽章：签到用主色、正在签到用醒目的第二色。
                            if (a.typeLabel.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = a.typeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (a.state == "1")
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    else
                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (a.state == "1")
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            else
                                                MaterialTheme.colorScheme.primaryContainer
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            // 状态单独说清楚：进行中的写「正在签到」，能点的写「可签」，
                            // 剩下的（已结束/未开始）不加字 —— 不拿「进行中」去描述已经完的活动。
                            listOf(
                                a.time,
                                when (a.state) {
                                    "1" -> "正在签到"
                                    "0" -> "可签"
                                    else -> ""
                                }
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (a.state == "1")
                                MaterialTheme.colorScheme.tertiary
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (acts.isEmpty()) {
            Text(
                "还没有活动。教师端发起签到后，点上面「拉活动」就能看到。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            // 只列签到活动（2026-11-08 用户要求）：问卷、随堂练习、测验、作业在这一页点了也没用。
            val signActs = acts.filter { isSignIn(it) }
            val hidden = acts.size - signActs.size
            if (hidden > 0 && signActs.isEmpty()) {
                Text(
                    "这门课现在有 " + acts.size + " 条活动，但没有一条是签到（都是问卷/练习/测验/作业）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            signActs.forEach { a ->
                // 整张卡可点：不用再找「去签到」那个小按钮
                Card(
                    onClick = { onPick(a) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(a.title.ifBlank { "（没有标题）" }, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            (if (a.typeLabel.isNotBlank()) a.typeLabel + " · " else "") +
                                (if (a.time.isNotBlank()) a.time else "时间未给") +
                                (if (a.state.isNotBlank()) " · " + a.state else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun XxtSignPane(
    busy: Boolean,
    activeId: String,
    onActiveId: (String) -> Unit,
    activeTitle: String,
    kind: Kind,
    onKind: (Kind) -> Unit,
    address: String,
    onAddress: (String) -> Unit,
    lat: String,
    onLat: (String) -> Unit,
    lon: String,
    onLon: (String) -> Unit,
    signCode: String,
    onSignCode: (String) -> Unit,
    qrText: String,
    onQrText: (String) -> Unit,
    photoName: String,
    onPickPhoto: () -> Unit,
    onFetchPlace: () -> Unit,
    onSign: () -> Unit,
    onBatchSign: () -> Unit,
    result: SignResult?,
    batchRows: List<com.haut.assistant.xxt.BatchSign.Row>,
) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 88.dp)
        ) {
            // ① 状态卡：先看清「在签什么、上次结果如何」
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        if (activeTitle.isNotBlank()) activeTitle
                        else if (activeId.isNotBlank()) "活动 " + activeId
                        else "还没有选活动",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "方式：" + kind.label + (if (address.isNotBlank() && address.trim() != "null") " · " + address else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    result?.let { o ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            (if (o.ok) "上次：签上了" else "上次：没签上") + " —— " + o.human,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (o.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            // ② 活动 id（多数情况从「活动」页点过来，这里只是兜底入口）
            OutlinedTextField(
                value = activeId,
                onValueChange = onActiveId,
                label = { Text("活动 id（或把通知整段粘进来）") },
                minLines = 1,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))
            Text("签到方式", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            // 八种签到方式全部可选，横向滚动（2026-11-11 用户要求「增加二维码签到等签到」）
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Kind.NORMAL to "普通",
                    Kind.LOCATION_SUBMIT to "定位",
                    Kind.LOCATION_NO_SUBMIT to "位置（不报坐标）",
                    Kind.CODE to "签到码",
                    Kind.GESTURE to "手势",
                    Kind.QRCODE to "二维码",
                    Kind.PHOTO_UPLOAD to "照片",
                    Kind.PHOTO_NO_UPLOAD to "拍照（不传图）",
                ).forEach { (k, label) ->
                    FilterChip(selected = kind == k, onClick = { onKind(k) }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onFetchPlace, enabled = !busy) { Text("取签到要求") }
                if (busy) CircularProgressIndicator(Modifier.height(20.dp), strokeWidth = 2.dp)
            }
            Text(
                "手势 / 签到码那几种要老师发的码：点「取签到要求」能读出来就直接填进下面的码框。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (kind == Kind.LOCATION_SUBMIT) {
                Spacer(Modifier.height(10.dp))
                GdSection("报到位置（服务器只认这三个参数）")

                // 快捷点（2026-11-08）：点一下填坐标；也能把当前位置存成新点、加备注、改、删
                // LocalContext 必须在 Composable 作用域取，不能塞进 remember 的 lambda（那不是 Composable 上下文）
                val qpCtx = androidx.compose.ui.platform.LocalContext.current
                val qpAccount = androidx.compose.runtime.remember { Prefs.curAccountId(qpCtx) }
                QuickPlaceBox(
                    accountId = qpAccount,
                    onPick = { la, lo, name ->
                        onLat(la); onLon(lo); onAddress(name)
                    }
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetChip("校南门", "34.7995", "113.5630") { a, b -> onLat(a); onLon(b); onAddress("河南工业大学南门") }
                    PresetChip("教学楼", "34.8060", "113.5640") { a, b -> onLat(a); onLon(b); onAddress("河南工业大学教学楼") }
                    PresetChip("图书馆", "34.8048", "113.5662") { a, b -> onLat(a); onLon(b); onAddress("河南工业大学图书馆") }
                }
                Spacer(Modifier.height(8.dp))
            // 自动签到设置（2026-11-08）：开关与轮询间隔，参数存本地
            AutoSignCard(androidx.compose.ui.platform.LocalContext.current)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lat,
                        onValueChange = onLat,
                        label = { Text("纬度") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lon,
                        onValueChange = onLon,
                        label = { Text("经度") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = address,
                    onValueChange = onAddress,
                    label = { Text("地址文字（老师端会看到这一句）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (kind == Kind.PHOTO_UPLOAD) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onPickPhoto, enabled = !busy) { Text("选一张图") }
                    Text(
                        if (photoName.isBlank()) "还没选图" else "已选：" + photoName,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (kind == Kind.QRCODE) {
                Spacer(Modifier.height(10.dp))
                // 二维码签到（2026-11-11）：粘整段二维码内容，QrEnc 自己挑 enc
                OutlinedTextField(
                    value = qrText,
                    onValueChange = onQrText,
                    // 早先这里写过「enc 十秒一变」——那是转述 README，不是实测（见下面那两行的说明）
                    // （原来的说法引用了 xxtSignApi 的 README，那句不准确，已删）
                    // 所以这个框**没有记忆功能**，每次都要现粘现签。
                    // 2026-11-11 两轮实测后的口径：
                    //  ① 它不是「活动结束才作废」—— 活动还在期内（09:48）时，08:27 的码已经失效了；
                    //  ② 具体多久失效没测出来（八种参数变体全试过，缺的不是参数）。
                    // 所以只说能确认的：会失效，扫到就签。
                    supportingText = { Text("enc 会失效（实测：活动还没结束，一小时前的码就已经签不上了），扫到就立刻签") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                // 从相册选一张大屏照片/截图，App 自己解二维码（2026-11-11）
                val qrCtx = androidx.compose.ui.platform.LocalContext.current
                val qrPick = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.GetContent()
                ) { uri ->
                    if (uri != null) {
                        val text = runCatching {
                            qrCtx.contentResolver.openInputStream(uri)?.use { s ->
                                val bytes = s.readBytes()
                                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (bmp == null) "" else com.haut.assistant.xxt.QrImage.decode(bmp).orEmpty()
                            }.orEmpty()
                        }.getOrDefault("")
                        if (text.isBlank()) {
                            onQrText("")
                        } else {
                            onQrText(text)
                            // 活动号也顺手填上（扫码 URL 里叫 id=）
                            val aid = com.haut.assistant.xxt.QrEnc.activeIdOf(text)
                            if (aid.isNotBlank()) onActiveId(aid)
                        }
                    }
                }
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3
                ) {
                    // 「从图片识别」原来写了两遍（用户 m10312 截图里两颗一模一样的按钮）：
                    // 删一颗，并把它改叫「从相册选」，与「实时扫码」区分开。
                    OutlinedButton(onClick = { qrPick.launch("image/*") }) { Text("从相册选") }
                    // 生成二维码图片（2026-11-19）：把扫到/粘进来的地址画成图，发群里让别人也扫。
                    // **enc 会过期**（实测 81 分钟后签不上），所以这是「有效期内共享」，不是永久有效。
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val m = com.haut.assistant.xxt.QrImage.encodeMatrix(qrText, 640)
                                val bmp = m?.let { com.haut.assistant.xxt.QrImage.toBitmap(it) }
                                if (bmp == null) {
                                    android.widget.Toast.makeText(qrCtx, "这段内容画不出二维码（可能是空的）", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    val dir = java.io.File(qrCtx.filesDir, "exports/qr")
                                    dir.mkdirs()
                                    val f = java.io.File(dir, "qr_" + System.currentTimeMillis() + ".png")
                                    java.io.FileOutputStream(f).use { out ->
                                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                                    }
                                    android.widget.Toast.makeText(qrCtx, "已存到 " + f.absolutePath + "（enc 会过期，尽快发出去）", android.widget.Toast.LENGTH_LONG).show()
                                    // 顺手拉起分享：把这张图发给群里
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        qrCtx, qrCtx.packageName + ".files", f
                                    )
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    qrCtx.startActivity(
                                        android.content.Intent.createChooser(send, "把这张二维码发出去")
                                    )
                                }
                            }.onFailure { android.widget.Toast.makeText(qrCtx, "生成二维码失败：" + it.message, android.widget.Toast.LENGTH_SHORT).show() }
                        }
                    ) { Text("生成二维码") }
                    val qrCam = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
                    ) { res ->
                        val text = res.data?.getStringExtra(
                            com.haut.assistant.ui.xxt.QrScanActivity.EXTRA_TEXT
                        ).orEmpty()
                        if (text.isNotBlank()) {
                            onQrText(text)
                            val aid = com.haut.assistant.xxt.QrEnc.activeIdOf(text)
                            if (aid.isNotBlank()) onActiveId(aid)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                qrCam.launch(
                                    android.content.Intent(qrCtx, com.haut.assistant.ui.xxt.QrScanActivity::class.java)
                                )
                            }
                        }
                    ) { Text("实时扫码") }
                    // 读屏幕上的码：授权后挂一个悬浮窗小窗自己解（2026-11-11）
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                qrCtx.startActivity(
                                    android.content.Intent(
                                        qrCtx,
                                        com.haut.assistant.ui.xxt.QrScreenScanActivity::class.java
                                    )
                                )
                            }
                        }
                    ) { Text("读屏幕上的码") }
                    Text(
                        "拍了老师大屏的码就选进来，省得手抄 enc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val encNow = com.haut.assistant.xxt.QrEnc.extract(qrText)
                val aid = com.haut.assistant.xxt.QrEnc.activeIdOf(qrText)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (qrText.isBlank()) "二维码内容通常是 …stuSignajax?activeId=..&enc=.. 这样的地址"
                    else if (encNow.isBlank()) com.haut.assistant.xxt.QrEnc.describe(qrText)
                    else "已认出 enc（" + encNow.length + " 位）" + (if (aid.isNotBlank()) "，活动 " + aid else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (encNow.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary
                )
            }
            if (kind == Kind.GESTURE || kind == Kind.CODE) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = signCode,
                    onValueChange = onSignCode,
                    label = { Text("签到码 / 手势码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "签到结果会显示在顶部那张卡里（服务器原话照抄，不包装）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ③ 「签到」固定在底部：参数再多也不用滚下去找
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        ) {
            Column {
            Button(
                onClick = onSign,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(if (busy) "正在签…" else "签到")
            }
                // 帮所有账号签（2026-11-19）：先按课程 id 过滤，只签有这门课的那些号
                OutlinedButton(
                    onClick = onBatchSign,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)
                ) {
                    Text(if (busy) "正在批量…" else "帮所有账号签")
                }

            }
        }
    }
}
/**
 * 签到日志页（2026-11-19 用户要求）：每次**批量签到**的结果都记在这儿。
 *
 * 单账号签到不记 —— 那是「我点了一下」，没有回顾价值；
 * 批量签才需要「刚才到底帮谁签上了」这个凭证。
 */
@Composable
private fun XxtLogPane() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var list by remember { mutableStateOf(com.haut.assistant.xxt.XxtLog.all(ctx)) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        if (list.isEmpty()) {
            Text(
                "还没有记录。去「签到」页点一次「帮所有账号签」，这里就有了。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text("共 " + list.size + " 条（最新的在最上面）", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            for (e in list.take(60)) {
                Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(com.haut.assistant.xxt.XxtLog.title(e), style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            com.haut.assistant.xxt.XxtLog.subtitle(e),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (e.lines.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            for (line in e.lines.take(10)) {
                                Text(
                                    line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (list.size > 60) {
                Text("只显示最近 60 条", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                com.haut.assistant.xxt.XxtLog.clear(ctx)
                list = com.haut.assistant.xxt.XxtLog.all(ctx)
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("清空本机记录") }
        Spacer(Modifier.height(24.dp))
    }
}


@Composable
private fun XxtAboutPane() {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        GdSection("这个页面做什么")
        Text(
            "按学习通的接口替你点一次「签到」：预签到 + 正式签到。签不上会把服务器原话念给你，不编成功。",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(12.dp))
        GdSection("几条实话")
        Text(
            "· 定位签到只认服务器那三个参数，跟你手机在哪无关；\n" +
                "· 同一分钟在两个相距很远的地方各签一次，是能被看出来的；\n" +
                "· 拍照签到用的是你选的那张图，不是现场拍；\n" +
                "· 老师开了人脸或动态码，这个页面签不了，只能去官方 App。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PresetChip(label: String, a: String, b: String, onPick: (String, String) -> Unit) {
    TextButton(onClick = { onPick(a, b) }) { Text(label) }
}


/**
 * 活动列表回包 → [XxtAct]。
 *
 * 回包形状：`data.activeList[]`，每条有 `id` / `nameOne` / `nameTwo` / `startTime` /
 * `activeType`（或 `type`）/ `status`（或 `state`）。**认不出的一律跳过，不猜**。
 */
private fun parseActs(
    root: org.json.JSONObject,
    courseName: String = "",
    courseId: String = "",
    classId: String = ""
): List<XxtAct> {
    val data = root.optJSONObject("data") ?: root
    val arr = data.optJSONArray("activeList")
        ?: data.optJSONArray("list")
        ?: root.optJSONArray("activeList")
        ?: return emptyList()
    val out = ArrayList<XxtAct>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id").ifBlank { o.optString("activeId") }
        if (id.isBlank()) continue
        val title = o.optString("nameOne").ifBlank { o.optString("name") }
            .ifBlank { o.optString("title") }
        // **真实字段是全小写的 starttime**（2026-11-11 实测），而这里早先读的是 startTime ——
        // Android 的 JSONObject 大小写敏感，所以「时间」那一列一直是空的。三种写法都试一遍。
        var startMs = o.optLong("starttime", 0L)
        if (startMs <= 0L) startMs = o.optLong("startTime", 0L)
        if (startMs <= 0L) startMs = o.optLong("time", 0L)
        val time = if (startMs > 0L) 
            com.haut.assistant.xxt.XxtSignList.timeText(startMs) 
        else o.optString("startTime").ifBlank { o.optString("time") }
        val typeRaw = o.optString("activeType").ifBlank { o.optString("type") }
        val state = o.optString("status").ifBlank { o.optString("state") }
        out.add(
            XxtAct(
                id = id,
                title = title,
                time = time,
                typeLabel = typeLabelOf(typeRaw),
                state = state,
                courseName = courseName,
                courseId = courseId,
                classId = classId,
                startMs = startMs,
            )
        )
    }
    return out
}
/** 活动类型码 → 人话。认不出的原样显示（不猜）。 */
/**
 * 活动类型码 → 人话。**映射按真账号实测的 28 条活动校准过**（2026-11-11）。
 *
 * | type | 是什么 | 实测实例 |
 * |---|---|---|
 * | 2  | **签到** | 签到码签到 / 位置签到 / 56班签到11.11 |
 * | 14 | 问卷 | 你当初为什么选择材料专业？ |
 * | 42 | 随堂练习 | 随堂练习 |
 * | 45 | **通知** | 关于2026融媒体中心笔试说明 |
 * | 5  | 讨论 | 主题讨论 |
 * | 35 | 分组 | 思想道德与法治分组 |
 *
 * **特别注意 42 与 45**：早先的版本把它们也当成「签到」（据说是从别处的表抄的），
 * 结果活动页里混进随堂练习与一堆通知 —— 那些点进去只会得到一句看不懂的失败。
 * 现在只认 2。认不出的原样写「类型 N」，**不猜**。
 */
private fun typeLabelOf(raw: String): String = when (raw) {
    "2" -> "签到"
    "14" -> "问卷"
    "42" -> "随堂练习"
    "45" -> "通知"
    "1" -> "测验"
    "3" -> "作业"
    "5" -> "讨论"
    "35" -> "分组"
    "57" -> "课堂活动"
    "" -> ""
    else -> "类型 " + raw
}

/**
 * 这条活动算不算「签到」。
 *
 * 两条判据：类型标签是「签到」（activeType 2 / 42 / 45），或者标题里带「签到」二字
 * （有的老师把签到建成别的类型码，标题仍写「签到码签到」「位置签到」）。
 * **两条都不满足就当它不是签到** —— 这一页只会走签到接口，把问卷列进来只会让人点错。
 */
private fun isSignIn(a: XxtAct): Boolean =
    a.typeLabel == "签到" || a.title.contains("签到")
