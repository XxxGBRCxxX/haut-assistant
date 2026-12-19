package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SessionRepo
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.lib.LibAutoLogin
import com.haut.assistant.lib.LibClients
import com.haut.assistant.lib.LibNav
import com.haut.assistant.net.AccountCookieJar
import com.haut.assistant.net.LoginApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.api.CalendarText
import com.haut.assistant.net.api.TimetableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * 全应用唯一的一个 ViewModel：账号、学期、会话都归它管。
 *
 * ## 为什么是 AndroidViewModel 而不是普通 ViewModel
 * 它要 `Context` 才能读 [Prefs]、[SessionRepo]、[CredentialVault]（这三个的 API
 * 都是 `(ctx, ...)`）。用 `Application` 这个 Context 是安全的（跟进程同生命周期），
 * 用 Activity 就会泄漏。
 *
 * ## 为什么不用 Hilt / 手写 Factory
 * 只有一个 ViewModel。多一个依赖注入框架换来的「少写一行构造」，代价是
 * 编译期多一个注解处理器、出问题时多一层看不见的图。这里直接
 * `viewModel<RootViewModel>()` 就能拿到 —— `AndroidViewModel` 有系统自带的工厂。
 *
 * ## 会话恢复的策略
 * 冷启动时**先用盘上的 Cookie 试着进业务页**（[init]），不直接重新登录：
 * 一是不必要地反复解密学号密码，二是正方对频繁登录有风控。
 * 真过期了会由第一次业务请求的 `NeedLogin` 把人引到登录页（[onNeedLogin]）。
 */
class RootViewModel(app: Application) : AndroidViewModel(app) {
    /** 水电页快捷入口；集中在这里，避免更多页同一路由被重复登记。 */
    fun openUtilities() { nav.push(Route.Utilities) }

    // 存的是 Application 上下文（AndroidViewModel 本来就是这么用的），不是 Activity
    @SuppressLint("StaticFieldLeak")
    private val ctx = app.applicationContext

    /** 数据层门面。所有 Room 操作都从这里进，界面不直接拿 DAO。 */
    val repo: AppRepository = AppRepository.get(app)

    /** 内存里的会话表。每个账号一套 CookieJar + OkHttpClient。 */
    val sessions = SessionStore()

    val nav = Nav()

    /**
     * 外部要求「打开工大 AI 并直接问一句」（2026-11-30，真机验证/快捷方式用）。
     *
     * 由 `MainActivity` 从 intent 的 `extra.ASK` 读出来放这儿，`AiChatScreen` 消费一次就清空。
     * 中文没法用 `adb shell input text` 打进去，这条通道也是为了能用 adb 跑真机用例。
     */
    /**
     * 待发问题队列（2026-11-30）。
     *
     * 为什么是队列而不是一个变量：票与问题可能前后脚到（外部带票 / 自动登录 / 手工粘贴），
     * 一个变量会被互相顶掉；队列让 AI 页在「票齐 + 不忙」时一条条发出去。
     */
    /** 弹窗/对话框打开时把软件内悬浮球藏起来（2026-11-30：对话框会盖住球）。 */
    val overlayBlocked = androidx.compose.runtime.mutableStateOf(false)

    val askQueue = androidx.compose.runtime.mutableStateListOf<String>()

    fun enqueueAsk(q: String) {
        val t = q.trim()
        if (t.isNotEmpty()) askQueue.add(t)
    }

    /** 取一条待发问题；没有就回 null。 */
    fun takeAsk(): String? = if (askQueue.isEmpty()) null else askQueue.removeAt(0)

    // 老接口保留：等价于队列的「有没有 / 取一条」
    val pendingAskState = androidx.compose.runtime.mutableStateOf<String?>(null)

    /** 外部带进来要问的一句话；`AiChatScreen` 读完就置空。 */
    // 外部带进来的一张 Console 票（--es token）；AI 页读完即清空。
    // 外部带进来的 Web 票（--es webtoken）。
    var pendingWebToken: String?
        get() = pendingWebState.value
        set(value) { pendingWebState.value = value }

    val pendingWebState = androidx.compose.runtime.mutableStateOf<String?>(null)

    var pendingConsoleToken: String?
        get() = pendingTokenState.value
        set(value) { pendingTokenState.value = value }

    val pendingTokenState = androidx.compose.runtime.mutableStateOf<String?>(null)

    var pendingAsk: String?
        get() = pendingAskState.value
        set(v) { pendingAskState.value = v }

    /** 要打开的会话 id（通知点进来时带）。AI 页读完即清空。 */
    val pendingConvState = androidx.compose.runtime.mutableStateOf<String?>(null)

    /**
     * **调试用：直接往对话里塞一条 AI 消息**（2026-12-03，验证 Markdown/HTML/LaTeX 渲染）。
     *
     * 只在 debug 包里由 adb 的 `--es …TEST_MD_B64` 带入；AI 页读完即清空。
     * 不写进本机记录，重启就没了 —— 它就是一块"渲染测试画布"。
     */
    val pendingTestMdState = androidx.compose.runtime.mutableStateOf<String?>(null)

    var pendingTestMd: String?
        get() = pendingTestMdState.value
        set(v) { pendingTestMdState.value = v }

    /** 调试：样例回答附带的思考轨迹（每行 `KIND|文本`）。 */
    val pendingTestTraceState = androidx.compose.runtime.mutableStateOf<String?>(null)

    var pendingTestTrace: String?
        get() = pendingTestTraceState.value
        set(v) { pendingTestTraceState.value = v }

    var pendingConv: String?
        get() = pendingConvState.value
        set(v) { pendingConvState.value = v }

    val ui = UiState()

    /**
     * 图书馆那两个站点（馆藏书目检索 + 智慧空间）的客户端。
     *
     * ## 为什么单独一套，不并进 [sessions]
     * 图书馆的域是 `libspace.haut.edu.cn` 与 `wslib.haut.edu.cn`，跟教务不是同一套
     * Cookie；而 [SessionStore] 是**一个账号一套会话**，同名账号再 `open` 一个别的域
     * 会把教务那套顶掉。
     *
     * 它也用同一个账号的学号与统一认证密码登录，但**只在内存里保留 Cookie/token**，
     * 密码本身照旧只在 [CredentialVault] 里那份密文。
     */
    val lib = LibClients(ctx)

    /**
     * 图书馆那一层「返回上级」（页面左上的箭头、系统返回键都走这里）。
     *
     * 三步顺序由纯逻辑 [LibNav.back] 定：先退「我的 / 空间」那层，再退子页，
     * 已经在图书馆首页了就交还给进来之前那个一级标签（[UiState.libReturnTab]）。
     */
    fun libUp() {
        val step = LibNav.back(ui.libSub, ui.libMine, ui.libRooms)
        ui.libSub = step.sub
        ui.libMine = step.mine
        ui.libRooms = step.rooms
        if (step.exit) nav.switchTab(ui.libReturnTab)
    }

    /** 一级 TabRow 上点了图书馆的某一格（换子页时把「预约」里那两层收掉）。 */
    fun libOpenSub(sub: Int) {
        val step = LibNav.openSub(LibNav.saneSub(sub))
        ui.libSub = step.sub
        ui.libMine = step.mine
        ui.libRooms = step.rooms
    }

    /** 从底部栏点进图书馆之前，先记下当时停在哪一格。 */
    fun libEnterFrom(tab: Route.Tab) {
        ui.libReturnTab = tab
    }

    private var started = false

    /** 这一次使用里已经试过「掉线后自动登录」了没有（一个页面撞一次就够，别每页都撞） */
    private var autoReloginTried = false

    /**
     * 密码被教务拒过就**再也不自动试**（直到用户手动登录成功、把这一位清掉）。
     *
     * 这条是本工程 §五 那条老口径的底线：拿存下来的密码反复撞教务会**锁号**，
     * 所以自动重登只允许「这一次使用里一次」，被拒即停。
     */
    private var autoReloginBlocked = false

    /**
     * 这一会话里「教务认的学期」是否已经校准过（见 [syncSemesterFromJw]）。
     * 每个账号一次；换账号时在 [adopt] 里重置。
     */
    private var semesterSynced = false

    /**
     * 启动时调一次（`LaunchedEffect(Unit)`）。重复调是安全的 —— 界面重组、旋转屏幕
     * 都会再走一次，不能因此重读一遍偏好或重开一遍会话。
     */
    fun init() {
        if (started) return
        started = true
        // 票据过期时的**补登**要用「学号 + 保险柜里那份密码」：把「从哪儿取」装给 LibClients。
        // 它自己不存密码（密码只在 CredentialVault 那份密文里，键按账号算，那套算法在这里），
        // 所以只给它一个回调；回调在**网络线程**上被同步调用（LibHttp 发请求那条线程），
        // 取密文与登录都是阻塞式的，正好不占界面那一帧。
        // 回调回 null ＝ 这一次拿不到密码 ⇒ 不补登、直接停手（绝不拿空密码去撞统一认证）。
        lib.webVpnCredentials = {
            val id = ui.accountId
            val pwd = if (id > 0L) savedPassword(id) else null
            val no = ui.studentNo
            if (no.isBlank() || pwd.isNullOrEmpty()) null else no to pwd
        }
        viewModelScope.launch {
            // 1. 时间规则：课表格要与小组件共用同一条规则，越早读越好
            ui.timeRule = withContext(Dispatchers.IO) { Prefs.loadTimeRule(ctx) }

            // 2. 账号：优先用偏好里记着的那个；它不在了（被删了）就退回第一个
            val accounts = withContext(Dispatchers.IO) { repo.accounts.all() }
            val remembered = withContext(Dispatchers.IO) { Prefs.curAccountId(ctx) }
            val account = accounts.firstOrNull { it.id == remembered } ?: accounts.firstOrNull()
            if (account == null) {
                // 一个账号都没有：停在首页，首页会显示「还没有登录」并把人引到登录页
                ui.accountId = 0L
                ui.loggedIn = false
                return@launch
            }
            adopt(account.id, account.studentNo, account.label,
                account.avatarPath ?: "", account.host)
        }
    }

    /**
     * 把一个账号变成「当前账号」：开会话（能就从盘上装 Cookie）、读学期与当前周。
     *
     * 会话恢复**不当作已登录**：盘上有 Cookie 只说明上次登录过。
     * [UiState.loggedIn] 只在真的过了业务请求（[markLoggedIn]）之后才为 true，
     * 否则界面上会出现「显示着已登录、一点开课表就要重新登录」这种谎话。
     */
    private fun adopt(id: Long, studentNo: String, name: String, avatar: String, host: String) {
        ui.accountId = id
        ui.studentNo = studentNo
        ui.accountName = name
        ui.avatarPath = avatar
        ui.loggedIn = false
        ui.semester = Prefs.semester(ctx, id).takeIf { it.xnm.isNotBlank() } ?: Semester.guess()
        // 换了账号：学期校准要重新做一次（见 syncSemesterFromJw）
        semesterSynced = false
        // 当前周是**全局**偏好（不是每个账号一份）：同一个人在同一个学期里，
        // 不管看哪个账号的课表，「现在第几周」都是同一个事实。
        ui.week = Prefs.currentWeek(ctx)
        // 开一个空会话先放着（业务页在没登录时会提示去登录），Cookie 在后台装
        val jar = AccountCookieJar()
        val session = sessions.open(id, studentNo, host, jar)
        sessions.switchTo(id)
        // route 必须跟着 Cookie 一起恢复，否则冷启动之后的业务请求（后台抢课、小组件）
        // 会掉到别的负载均衡节点上，表现为**偶发的「没登录」**。详见 Prefs.route 的注释。
        viewModelScope.launch {
            val restored = withContext(Dispatchers.IO) {
                val n = SessionRepo.load(ctx, id, jar)
                session.route = Prefs.route(ctx, id)
                // 图书馆的 Cookie/token 也按账号一份，一起装回来（没有就什么都不做）
                lib.restore(id)
                n
            }
            if (restored > 0) {
                // 有会话记录：现在还不知道服务端认不认，先标记「有待验证」，
                // 由第一次业务请求去定。这里不设 loggedIn。
                ui.loggedIn = false
                // 冷启动**主动验一次**：只 GET 一次教务首页，是这条链路上最便宜的业务请求。
                //
                // 为什么值得跑：2026-10-13 真账号实测，不验的话个人主页会一直挂着
                // 「未验证 / 请登录」（见 ProfileScreen 那个徽标），用户以为还得再登一次，
                // 其实会话好好的。验成功就 markLoggedIn() —— 它顺带会把教务认的学年学期读回来。
                //
                // 为什么失败什么都不做：网络不通和会话真过期，在这一次请求里分不出来，
                // 所以既不置 loggedIn，也不弹错、更不清 Cookie —— 别把话说死。
                viewModelScope.launch {
                    val alive = withContext(Dispatchers.IO) {
                        runCatching { LoginApi(session).verifyBusinessSession() is NetResult.Ok }
                            .getOrDefault(false)
                    }
                    if (alive && sessions.currentAccountId == id) {
                        markLoggedIn()
                        // 会话是活的：顺手把「本学期第一周的周一」补上（偏好空着时才出网一次），
                        // 用户一进课表就落在本周 —— 不用先去「校历」页点一下刷新。
                        // 拿不到就保持空串，课表页那边会把手动定位的说明摊开。
                        ensureFirstMonday()
                    } else if (sessions.currentAccountId == id) {
                        // 这次没验成（会话过期、或者网络不通）：如果用户开了「掉线后自动登录」，
                        // 就用保险柜里那份密码静默重登一次（只一次，被拒即停）。
                        tryAutoRelogin(id, studentNo)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 登录

    /**
     * 走一遍 CAS 登录。
     *
     * 成功后做三件事，缺一不可：
     *   1. `SessionRepo.save` 把 Cookie 落盘（下次冷启动可以跳过登录）
     *   2. `CredentialVault.save` 把密码加密存起来（自动抢课要能重新登录）
     *   3. `AccountRepo.touchLogin` 记一下登录时刻（个人主页显示「上次登录」）
     *
     * ## 为什么不在这里顺手拉课表
     * 登录只负责「拿到会话」。拉课表是课表页的事 —— 放在这里的话，登录成功之后
     * 用户被切到别的 Tab，拉回来的数据就成了没人看的流量。而且教务在选课期间
     * 对并发请求很敏感，登录时顺带打一圈接口容易被风控。
     */
    /** 进程内只跑一次（转屏/回桌面再进来不重复登）。 */
    private var unifiedAutoRan = false

    /**
     * 进入软件后自动统一登录一次（2026-12-10 用户要求，m10312）。
     *
     * 与 [com.haut.assistant.core.AutoLogin] 的分工：那边只管「本机存过密码的学习通/闪动」，
     * 这里补**教务统一身份认证**这一路 —— 它必须走 [login]，而 `login` 要账号表与会话表都在手边，
     * 放在 ViewModel 里是唯一不重复造轮子的位置。
     *
     * 只在开关打开、本机存过学号与密码时跑；没有就静静地什么都不做（启动时弹登录框是打扰）。
     */
    fun autoUnifiedLoginOnce() {
        if (unifiedAutoRan) return
        if (!Prefs.autoLoginOnce(ctx)) return
        unifiedAutoRan = true
        val no = Prefs.studentNo(ctx).trim()
        if (no.isBlank()) return
        val pwd = runCatching {
            com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no)
        }.getOrDefault("")
        if (pwd.isBlank()) return
        login(no, pwd) { ok, why ->
            if (!ok) {
                runCatching {
                    com.haut.assistant.notify.MessageStore.post(
                        ctx,
                        com.haut.assistant.notify.MessageFeed.Kind.SYSTEM,
                        "自动统一登录没成功",
                        why.ifBlank { "学校那边没给会话，去统一登录页手动登一次" }
                        // 不带跳转目标：账号页的路由名各版本不一样，留空只读更稳

                    )
                }
            }
        }
    }

    fun login(studentNo: String, password: String, onDone: (Boolean, String) -> Unit) {
        val no = studentNo.trim()
        if (no.isBlank() || password.isEmpty()) {
            onDone(false, "学号和密码都要填")
            return
        }
        ui.loggingIn = true
        ui.loginError = ""
        ui.loginStep = ""
        viewModelScope.launch {
            val host = com.haut.assistant.data.db.AccountEntity.DEFAULT_HOST
            // 已存在的账号沿用它的 host（自建部署/备用域名的人不必重新配一遍）
            val existing = withContext(Dispatchers.IO) { repo.accounts.byNo(no, host) }
            // 这一次登录是不是现建的账号 —— 失败时要把它删掉（见下面的 rollbackNewAccount）
            val createdHere = existing == null
            val accountId = existing?.id
                ?: withContext(Dispatchers.IO) { repo.accounts.create(no, host) }
            val account = withContext(Dispatchers.IO) { repo.accounts.byId(accountId) }
            val realHost = account?.host ?: host

            val session = sessions.session(accountId)
                ?: sessions.open(accountId, no, realHost)
            sessions.switchTo(accountId)

            val outcome = withContext(Dispatchers.IO) {
                LoginApi(session).login(LoginApi.Input(studentNo = no, password = password)) { stage ->
                    // 回调在 IO 线程上被调，写的是 Compose 的 mutableState：
                    // 这里只赋值一个字符串，真正的重组由主线程的 snapshot 机制接管。
                    ui.loginStep = loginStepText(stage)
                }
            }
            when (outcome) {
                is LoginApi.Outcome.Ok -> {
                    // 会话已经拿到，但还没落盘：这一步也要让用户看见（写密码密文、
                    // Cookie、route 都是磁盘操作，慢的时候能感到停顿）
                    ui.loginStep = LOGIN_STEP_SAVING
                    session.loggedIn = true
                    session.loginAt = System.currentTimeMillis()
                    withContext(Dispatchers.IO) {
                        SessionRepo.save(ctx, accountId, session.cookieJar)
                        // 「记住教务密码」开着才存（用户 2026-10-15 要求把这个变成可关的开关）。
                        // 关掉时顺手把旧的密文删掉 —— 不然用户以为关了、密文还躺在保险柜里。
                        if (Prefs.keepPassword(ctx)) {
                            CredentialVault.save(ctx, credentialKey(accountId), password)
                        } else {
                            CredentialVault.delete(ctx, credentialKey(accountId))
                        }
                        repo.accounts.touchLogin(accountId)
                        Prefs.setCurAccountId(ctx, accountId)
                        // route 是教务负载均衡的粘性标记，不存下来冷启动后业务请求
                        // 会掉到别的节点上，表现为偶发的「没登录」（详见 Prefs.route）。
                        Prefs.setRoute(ctx, accountId, session.route)
                    }
                    val name = account?.label.orEmpty().ifBlank { no }
                    adopt(accountId, no, name, account?.avatarPath.orEmpty(), realHost)
                    ui.loggedIn = true
                    ui.loggingIn = false
                    ui.loginStep = LOGIN_STEP_DONE
                    // 登录完顺手把「教务认的当前学期」读回来：本地猜的那个只对得上日历，
                    // 对不上教务的 xnm/xqm 编码（猜错时课表会显示成「这个学期没有课」）
                    syncSemesterFromJw()
                    // 用户 2026-10-15 的要求「第一次登录时自动一次登录三个平台」：教务这一步已经成了，
                    // 图书馆那两个平台顺手登一遍。**不等它** —— 它慢、或者哪一个失败，都不该让用户
                    // 卡在登录页上；结果不弹窗，只体现在主页那张登录状态卡与图书馆页自己的登录入口上。
                    viewModelScope.launch {
                        runCatching {
                            // 用户在「统一登录」里单独填过图书馆密码就用那份（2026-12-01），
                            // 没填才退回教务密码（多数人两边是同一个）
                            val libPwdNow = runCatching {
                                com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no + ".lib")
                            }.getOrDefault("").ifBlank { password }
                            val wsPwdNow = runCatching {
                                com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no + ".ws")
                            }.getOrDefault("").ifBlank { libPwdNow }
                            LibAutoLogin.run(lib, accountId, no, libPwdNow, wsPwdNow)
                        }
                    }
                    onDone(true, "")
                }
                is LoginApi.Outcome.BadCredential -> {
                    // 账号密码错：**不要说成网络错误**，用户会一直重试
                    rollbackNewAccount(createdHere, accountId)
                    ui.loggingIn = false
                    ui.loginStep = LOGIN_STEP_DONE
                    ui.loginError = outcome.message
                    onDone(false, outcome.message)
                }
                is LoginApi.Outcome.Error -> {
                    rollbackNewAccount(createdHere, accountId)
                    ui.loggingIn = false
                    ui.loginStep = LOGIN_STEP_DONE
                    ui.loginError = outcome.message
                    onDone(false, outcome.message)
                }
            }
        }
    }

    /**
     * 登录失败时，把**这一次登录现建的**账号记录删掉。
     *
     * 不删会留下一个幽灵账号：下次冷启动 `init()` 会把「唯一的那个账号」当成当前账号拉起来，
     * 于是个人主页上出现一张写着学号、徽标却是「未验证 / 请登录」的卡片 ——
     * 用户压根没登录成功，却被当成了一个正常账号（这正是用户报上来的那个问题）。
     *
     * 已经存在的账号（上一次真的登录成功过的那个）**不动**：它有自己的 Cookie 与缓存，
     * 用户名密码打错一次不该把别人的课表一起抹掉。
     */
    private suspend fun rollbackNewAccount(createdHere: Boolean, accountId: Long) {
        if (!createdHere) return
        withContext(Dispatchers.IO) {
            runCatching { sessions.close(accountId) }
            runCatching { repo.accounts.delete(ctx, accountId) }
            runCatching { if (Prefs.curAccountId(ctx) == accountId) Prefs.clearCurAccount(ctx) }
        }
        if (ui.accountId == accountId) {
            ui.accountId = 0L
            ui.studentNo = ""
            ui.accountName = ""
            ui.avatarPath = ""
            ui.loggedIn = false
        }
    }

    /**
     * 业务请求被判成 NeedLogin 时调它。
     *
     * 只改状态，**不自动重登**：密码可能已经改了，拿旧密码反复试会把账号锁掉。
     * 界面收到这个状态后把人引到登录页，让用户自己确认一次。
     */
    fun onNeedLogin(hint: String) {
        ui.loggedIn = false
        val s = sessions.current()
        if (s != null) {
            s.loggedIn = false
            s.cookieJar.clear()
        }
        ui.loginError = hint.ifBlank { "登录已过期，请重新登录" }
    }

    /** 一次业务请求成功之后调它：这才算真登录上了（Cookie 确实被服务端认）。 */
    fun markLoggedIn() {
        if (!ui.loggedIn) ui.loggedIn = true
        val s = sessions.current() ?: return
        if (!s.loggedIn) {
            s.loggedIn = true
            s.loginAt = System.currentTimeMillis()
        }
        // 冷启动恢复会话的那条路：第一次真打成业务请求之后，也去把教务认的学期读回来
        syncSemesterFromJw()
    }

    /**
     * 把**教务认的当前学年学期**读回来存上（每个账号一次）。
     *
     * 为什么值得单独跑一趟：本地只能按日期猜（[Semester.guess]），而教务的 `xnm` 是它自己那套
     * 单年编码 —— 2026-10-13 真账号实测，猜成 `2026-2027` 去查课表只回 **4 字节 `null`**，
     * 界面上就是「这个学期没有课」。读的是课表表单页上被选中的那个 `<option>`，见 [TimetableApi.fetchCurrentSemester]。
     *
     * 失败一律静默（本地猜的那个继续用），**不打扰用户**：这只是把默认值校准一下。
     */
    private fun syncSemesterFromJw() {
        if (semesterSynced) return
        val id = ui.accountId
        if (id <= 0L) return
        val s = sessions.current() ?: return
        semesterSynced = true
        viewModelScope.launch {
            val local = ui.semester
            val real = withContext(Dispatchers.IO) {
                runCatching { TimetableApi(s).fetchCurrentSemester(local) }.getOrNull()
            } ?: return@launch
            // 这一趟是真的打到教务并拿到回话了 —— 「最近一次同步」就该往前走
            touchSync()
            if (real.xnm == local.xnm && real.xqm == local.xqm) return@launch
            ui.semester = real
            withContext(Dispatchers.IO) {
                Prefs.saveSemester(ctx, id, real)
                Prefs.setCurSemester(ctx, real)
            }
        }
    }

    // ------------------------------------------------------------------ 账号切换

    /**
     * 切账号。
     *
     * 与 [com.haut.assistant.data.repo.AccountRepo.delete] 不同，这里**什么都不删** ——
     * 被切走的账号会话留在内存里，切回来立刻可用（Cookie 是热的）。
     */
    fun switchAccount(id: Long, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) { repo.accounts.byId(id) }
            if (a == null) {
                onDone(false)
                return@launch
            }
            withContext(Dispatchers.IO) { Prefs.setCurAccountId(ctx, id) }
            adopt(a.id, a.studentNo, a.label, a.avatarPath.orEmpty(), a.host)
            onDone(true)
        }
    }

    // ------------------------------------------------------------------ 学期 / 周次

    /**
     * 保证「本学期第一周的周一」有值 —— 用户不用先去「校历」页点一下刷新。
     *
     * 1. 本机已经定过、而且按它推今天第几周还落在 1..30 之内 → **原样返回**；
     *    落在范围外说明这是上学期留下的旧值（或日期过期了），当作不可用，去教务重新算一次；
     * 2. 没定过 / 旧值不可用 → 用当前会话拉一次校历那一段 HTML，从教务自己写着的学期范围
     *    （形如「2026-2027学年1学期(2026-08-31至2027-01-17)」）里取学期第一天，
     *    换算成它所在那一周的周一，落进偏好再返回；
     * 3. 拿不到（没登录、网络失败、教务没写学期范围、日期认不出）→ 回**空串**，不猜；
     *    这时如果本机原本有个旧值，就接着用那个旧值（总比一个字都没有强）。
     *
     * 只在需要时出网，所以正常手机上一整个学期只会走一次第 2 步。
     * 走的是 `ui/CalendarScreen.kt` 那个 `fetchCalendarHtml`（内部可见性，同一个出口），
     * 不另抄一份路径与表单参数 —— 抄一份就会在教务改路径时只改到一半。
     */
    suspend fun ensureFirstMonday(): String {
        val stored = withContext(Dispatchers.IO) { Prefs.firstMonday(ctx) }
        if (stored.isNotBlank() && weekLooksUsable(stored)) return stored
        val session = sessions.current() ?: return stored
        val html = withContext(Dispatchers.IO) {
            runCatching { fetchCalendarHtml(session) }
                .getOrElse { NetResult.Failed(ZfHttp.translate(it), it) }
        }.valueOrNull() ?: return stored
        val term = CalendarText.termRange(html) ?: return stored
        val monday = TimeEngine.mondayOf(term.start)
        if (monday.isBlank()) return stored
        withContext(Dispatchers.IO) {
            Prefs.setFirstMonday(ctx, monday)
            // 学期进度条按校历原文开学日起算，不能用换算后的周一顶替。
            if (term.start.isNotBlank()) Prefs.setTermStart(ctx, session.accountId, term.start)
            if (term.end.isNotBlank()) Prefs.setTermEnd(ctx, session.accountId, term.end)
        }
        // 校历那一段 HTML 也是从教务真拉回来的
        touchSync()
        return monday
    }

    /**
     * 本机那份「第一周周一」现在还准不准：按它推今天第几周，落在 1..30 才算能用。
     *
     * 上学期留下的值会让整张课表的周次一直往上数（开学日期是旧的），
     * 所以过期就当作没有，去教务重新算一次 —— 这是用户 m09842 第 2 项要的「自动计算」。
     */
    private fun weekLooksUsable(mondayIso: String): Boolean {
        val today = TimeEngine.today(ZoneId.systemDefault())
        return TimeEngine.weekOf(mondayIso, today) in 1..MAX_WEEKS
    }

    /**
     * 记下「本机刚刚真的从教务拉到过东西」。
     *
     * 用户 m09842 第 11 项报的是「最后一次同步不更新」：库里 `AccountEntity.lastSyncAt`
     * 只有 `AccountRepo.setLastSync` 一个写入口，而**全工程没有任何地方调它**，
     * 于是个人主页永远显示「还没有同步过」。现在改成：凡是真的从教务拉成功的那几条路
     * （课表、成绩、教务信息页、校历、学期校准）末尾都调一次这里。
     *
     * 失败一律静默：这只是给界面看的时间戳，写不进去也不该影响拉取本身。
     * 界面上的相对时间（「3 分钟前」）不用在这里刷新 —— 个人主页自己每 30 秒重算一次。
     */
    fun touchSync() {
        val id = ui.accountId
        if (id <= 0L) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { repo.accounts.setLastSync(id) }
            }
        }
    }

    fun setSemester(semester: Semester) {
        ui.semester = semester
        val id = ui.accountId
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (id > 0) Prefs.saveSemester(ctx, id, semester) else Prefs.setCurSemester(ctx, semester)
            }
        }
    }

    fun setWeek(week: Int) {
        val w = week.coerceIn(0, com.haut.assistant.core.time.WeekParser.MAX_WEEKS)
        ui.week = w
        val id = ui.accountId
        viewModelScope.launch {
            withContext(Dispatchers.IO) { if (id > 0) Prefs.setCurrentWeek(ctx, w) }
        }
    }

    fun setTimeRule(rule: com.haut.assistant.core.time.TimeEngine.TimeRule) {
        ui.timeRule = rule
        viewModelScope.launch { withContext(Dispatchers.IO) { Prefs.saveTimeRule(ctx, rule) } }
    }

    /** 账号的数据都变了（改了头像、昵称、退出登录）之后刷新顶部的显示 */
    fun refreshAccount() {
        val id = ui.accountId
        if (id <= 0L) {
            ui.accountId = 0L
            ui.loggedIn = false
            return
        }
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) { repo.accounts.byId(id) }
            if (a == null) {
                ui.accountId = 0L
                ui.loggedIn = false
                ui.accountName = ""
                ui.studentNo = ""
            } else {
                ui.accountName = a.label
                ui.studentNo = a.studentNo
                ui.avatarPath = a.avatarPath.orEmpty()
            }
        }
    }

    /**
     * 退出登录：清 Cookie、清凭据、清盘上的会话，**保留账号记录**。
     *
     * 与「删除账号」（[com.haut.assistant.data.repo.AccountRepo.delete]）的区别：
     * 退出登录之后学号还在列表里，下次点一下就能重新登录；删除是真的抹掉。
     * 这样区分是因为「换个人用这台手机」比「再也不用了」常见得多。
     */
    fun logout() {
        val id = ui.accountId
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (id > 0) {
                    sessions.session(id)?.cookieJar?.clear()
                    SessionRepo.clear(ctx, id)
                    CredentialVault.delete(ctx, credentialKey(id))
                    // 图书馆那两套凭据跟教务是一起登的，退出一并清掉（下次点「去登录」重登）
                    lib.forget(id)
                    // route 跟 Cookie 是一对：Cookie 清了，粘性标记也必须跟着清，
                    // 否则下次登录前若有人误用它，请求会被送到上一个会话的节点。
                    Prefs.clearRoute(ctx, id)
                }
                sessions.close(id)
                Prefs.clearCurAccount(ctx)
            }
            ui.loggedIn = false
            ui.loginError = ""
        }
    }

    /**
     * 自动抢课要重新登录时，从保险柜里取回密码。
     *
     * 返回 null 表示「取不到」（用户没勾保存凭据、或者密文坏了）——
     * 这时抢课任务应当**停下来并如实说「需要重新登录」**，而不是拿空密码硬试，
     * 那会把账号试到锁定。
     */
    fun savedPassword(accountId: Long): String? =
        CredentialVault.load(ctx, credentialKey(accountId))

    /**
     * 手动把图书馆那两个平台都登一遍（用户 2026-10-15 要求的那件事的手动入口）。
     *
     * 首次登录教务成功时已经自动跑过一次（见 [login] 的成功分支）；这里是给
     * 「当时没跑成 / 后来退出了图书馆登录 / 换了网络」的人补一次的按钮，
     * 挂在个人主页那张登录状态卡上。
     *
     * 结果一句话交给 [onNote]（`LibAutoLogin.Outcome.line()` 拼的，两个平台各自的回话
     * 都在里面）；**不谎报**：取不到密码就说取不到，不拿空密码去撞统一认证。
     */
    fun loginLibraries(onNote: (String) -> Unit) {
        val id = ui.accountId
        val no = ui.studentNo
        if (id <= 0L || no.isBlank()) {
            onNote("这台手机上还没有登录过的账号，先去登录教务")
            return
        }
        viewModelScope.launch {
            // 有专用图书馆密码就用它（统一登录里填过的那份），否则用教务密码
            val pwd = withContext(Dispatchers.IO) {
                runCatching { com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no + ".lib") }
                    .getOrDefault("")
            }.ifBlank { withContext(Dispatchers.IO) { savedPassword(id) }.orEmpty() }
            if (pwd.isBlank()) {
                onNote("保险柜里没有这个账号的密码，去图书馆那一页手动登一次")
                return@launch
            }
            val wsPwd = withContext(Dispatchers.IO) {
                runCatching { com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no + ".ws") }
                    .getOrDefault("")
            }.ifBlank { pwd }
            onNote(LibAutoLogin.run(lib, id, no, pwd, wsPwd).line())
        }
    }

    /**
     * 掉线后自动登录**一次**（用户 2026-10-15 要求的那条设置）。
     *
     * ## 为什么不许重试
     * 拿存下来的密码反复去撞教务会**锁号** —— 这是本工程 §五 里「有意不自动重登」原本的理由。
     * 现在用户点名要这个功能，所以折中成三条硬约束，改代码的人别把它们拆掉：
     *   1. 一次使用里**只试一次**（[autoReloginTried]）；
     *   2. 教务说密码不对（[LoginApi.Outcome.BadCredential]）就**再也不自动试**（[autoReloginBlocked]），
     *      直到用户手动登录成功；
     *   3. 每一步都往 [UiState.autoReloginNote] 里写实话，界面上看得见（成功、被拒、没密码、网络不通）。
     *
     * 只挂在冷启动那次会话验证的失败分支上（见 [adopt]）：页面里各处的会话过期仍然走
     * 原来的「提示去登录」，不在这里替用户做决定。
     */
    private fun tryAutoRelogin(accountId: Long, studentNo: String) {
        if (autoReloginTried || autoReloginBlocked) return
        if (studentNo.isBlank()) return
        if (!Prefs.autoRelogin(ctx)) return
        val session = sessions.session(accountId) ?: return
        autoReloginTried = true
        viewModelScope.launch {
            val pwd = withContext(Dispatchers.IO) { savedPassword(accountId) }.orEmpty()
            if (pwd.isBlank()) {
                ui.autoReloginNote = "会话过期了，但保险柜里没有密码（「记住教务密码」关着），这次没自动登"
                return@launch
            }
            ui.autoReloginNote = "会话过期了，正在用存下来的密码自动登录一次…"
            val outcome = withContext(Dispatchers.IO) {
                LoginApi(session).login(LoginApi.Input(studentNo = studentNo, password = pwd))
            }
            when (outcome) {
                is LoginApi.Outcome.Ok -> {
                    session.loggedIn = true
                    session.loginAt = System.currentTimeMillis()
                    withContext(Dispatchers.IO) {
                        SessionRepo.save(ctx, accountId, session.cookieJar)
                        Prefs.setRoute(ctx, accountId, session.route)
                    }
                    autoReloginBlocked = false
                    ui.autoReloginNote = "会话过期了，已经用存下来的密码自动登录了一次。"
                    markLoggedIn()
                }
                is LoginApi.Outcome.BadCredential -> {
                    autoReloginBlocked = true
                    ui.autoReloginNote = "自动登录被教务拒了（它说「" + outcome.message +
                        "」），不会再自动试，请手动登录一次"
                }
                is LoginApi.Outcome.Error -> {
                    ui.autoReloginNote = "自动登录没成功 · " + outcome.message
                }
            }
        }
    }

    /** 设置里「记住教务密码」的开关：关掉时把已经存下的那份密文一起删掉 */
    fun setKeepPassword(on: Boolean) {
        Prefs.setKeepPassword(ctx, on)
        val id = ui.accountId
        if (!on && id > 0L) CredentialVault.delete(ctx, credentialKey(id))
    }

    /** 设置里「掉线后自动登录」的开关：打开/关掉都把「这一次试过没有」的闸门复位 */
    fun setAutoRelogin(on: Boolean) {
        Prefs.setAutoRelogin(ctx, on)
        autoReloginTried = false
        ui.autoReloginNote = ""
    }

    /**
     * 从应用外面跳进某个一级 Tab（小组件点击、通知点击都走这里）。
     *
     * 认不出的 key **什么都不做**（停在当前页），而不是猜一个页面跳 ——
     * 老版本通知里可能带着这一版已经没有的名字，猜错了用户会莫名其妙被换页。
     * 只认一级 Tab：二级页需要参数（课程 id、页码 key），
     * 从外部拿不到参数时跳过去只会是一页空白。
     */
    fun openRoute(key: String) {
        when (key.trim().lowercase(java.util.Locale.US)) {
            com.haut.assistant.OpenRoute.TIMETABLE -> nav.switchTab(Route.Timetable)
            com.haut.assistant.OpenRoute.GRAB -> nav.push(Route.Grab)
            // 真机验「操作手机」那一层用：adb shell am start … --es com.haut.assistant.extra.ROUTE a11y
            com.haut.assistant.OpenRoute.A11Y -> nav.push(Route.A11yCheck)
            // 消息中心的「点一下去…」（2026-12-08）
            com.haut.assistant.OpenRoute.RUNS -> nav.push(Route.Runs)
            com.haut.assistant.OpenRoute.RUNDATA -> nav.push(Route.RunData)
            com.haut.assistant.OpenRoute.PANGGUAI -> nav.push(Route.Pangguai)
            "utilities" -> nav.push(Route.Utilities)
            "today" -> nav.push(Route.Today)
            "freeroom" -> nav.push(Route.FreeRoom)
            "pickup" -> nav.push(Route.PickupIdentity)
            com.haut.assistant.OpenRoute.DOWNLOADER -> nav.push(Route.Downloader)
            "xxt" -> nav.switchTab(Route.Xxt)
            "ai" -> nav.switchTab(Route.AiChat)
            // 场地预约（2026-12-08）：计划页 / 直接落到官方预约页
            com.haut.assistant.OpenRoute.RESERVE -> nav.push(Route.Reserve)
            com.haut.assistant.OpenRoute.SPORTS -> nav.push(Route.WebEmbed("sports"))
            com.haut.assistant.OpenRoute.VENUE -> nav.push(Route.VenueBook)
            // 快递（2026-12-10）：消息中心里「快递动了」那条点的就是这个 key ——
            // 之前这里没这支，点了等于没点。
            com.haut.assistant.OpenRoute.EXPRESS -> nav.push(Route.Express)
            com.haut.assistant.OpenRoute.TAKEOUT -> nav.push(Route.Takeout)
            com.haut.assistant.OpenRoute.ITEST -> nav.push(Route.Itest)
            com.haut.assistant.OpenRoute.EXAM_CALENDAR -> nav.push(Route.ExamCalendar)
        }
    }

    companion object {
        /**
         * 保险柜里的键名。**必须带账号 id**：多账号各自存一份密码，
         * 只用学号当键的话，两个账号学号相同（不同学院）会互相覆盖。
         */
        fun credentialKey(accountId: Long): String = "pwd_$accountId"

        /** 与 `reminder/WeekParser.MAX_WEEKS` 同一个口径：一个学期不会超过 30 周。 */
        private const val MAX_WEEKS = 30
    }
}
