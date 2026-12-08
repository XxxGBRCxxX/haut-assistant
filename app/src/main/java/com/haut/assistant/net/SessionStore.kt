package com.haut.assistant.net

import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 登录会话的集合：**每个账号一套 CookieJar + 一套 OkHttpClient**。
 *
 * 为什么一个账号一个 Client 而不是共用一个 Client 换 CookieJar：
 * OkHttp 的连接池是按 host 复用的，共用连接会让「刚切的账号」复用到上一个账号
 * 已建立的 TCP/HTTP2 连接，虽然 Cookie 头是对的，但服务端的会话粘性
 * （route 参数、负载均衡）会把你带到别的节点，表现是**偶发的「没登录」**。
 * 这点代价（每个账号一个连接池）换来的是确定性。
 *
 * 会话只活在内存里；进程被杀之后再打开 App，把上次存下来的 Cookie（见
 * `data/prefs/SessionRepo`）装回 Jar 直接试业务请求，**失败了才重新走一遍 CAS**。
 * 之所以不无条件重登：正方一次登录要校验密码，而多数情况下会话还没过期，
 * 每次冷启动都重登等于把学号密码多解密一次、也平白多一次密码错误的风险。
 * 反过来，**Cookie 也不会当成长期凭据**：业务请求一旦被踢回登录页，
 * `ZfHttp.looksLikeLoginPage` 会判成 NeedLogin，界面就该把人引到登录页重新登录。
 */
class SessionStore {

    /** 一个账号的在线会话 */
    class Session(
        val accountId: Long,
        val studentNo: String,
        val host: String,
        val cookieJar: AccountCookieJar,
        val client: OkHttpClient,
        /** 教务域的根，如 https://jwglxt.haut.edu.cn */
        val baseUrl: String
    ) {
        @Volatile
        var loggedIn: Boolean = false

        /** 登录时刻，界面上显示「上次登录」 */
        @Volatile
        var loginAt: Long = 0L

        /** 学生姓名，登录后从个人信息页回填 */
        @Volatile
        var realName: String = ""

        /** 教务下发的 route（URL 里带 route=xxx 时要原样透传，否则会掉会话） */
        @Volatile
        var route: String = ""
    }

    private val sessions = ConcurrentHashMap<Long, Session>()

    @Volatile
    var currentAccountId: Long = -1L
        private set

    /**
     * 建一个客户端：**必须挂上这个账号自己的 [jar]**。
     *
     * 2026-10-14 用真账号追登录失败时才发现：以前这里是 `clientFor(host)` —— 按 host 缓存、
     * **从头到尾没有 `.cookieJar(...)`**，于是 OkHttp 一个 Cookie 都不发。表现是
     * ①统一身份认证的跳转链每一跳都是「无 Cookie 的新会话」，票都发了还是被弹回认证页；
     * ②业务请求（课表/成绩/信息）也全是未登录，教务回 `901` 空响应或登录页。
     * 会话机制（`AccountCookieJar` 的 29+8 条单测）一直是好的，只是**没接上去**。
     *
     * 所以这里不再按 host 共享客户端：Cookie 是按账号分份的，客户端也得按账号建。
     * 每个账号一套客户端带来的只是几个连接池，换账号时旧客户端不会被回收（切回来还是热的）。
     */
    private fun clientFor(jar: AccountCookieJar): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(com.haut.assistant.net.NetLogInterceptor("会话"))
            .cookieJar(jar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    fun session(accountId: Long): Session? = sessions[accountId]

    fun current(): Session? = sessions[currentAccountId]

    fun switchTo(accountId: Long): Session? {
        currentAccountId = accountId
        return sessions[accountId]
    }

    /** 建（或重置）一个账号的会话。切换账号时旧会话**不删**，切回来还是热的。 */
    fun open(accountId: Long, studentNo: String, host: String): Session =
        open(accountId, studentNo, host, AccountCookieJar())

    /**
     * 用一个**已经装好 Cookie 的** Jar 建会话 —— App 冷启动时走这条：
     * 盘上有上次存下的 `/jwglxt` 会话（见 `data/prefs/SessionRepo`），
     * 先用它试着直接进业务页，能进就不用再走一遍 CAS 登录（省一次密码校验，
     * 也避免学号密码在内存里多留一次）。
     *
     * 注意这里**不校验** Cookie 是否还有效 —— 那是业务请求的事：
     * 正方的会话失效时返回的是**HTTP 200 + 登录页 HTML**，只有真打一次接口才知道，
     * 所以 `loggedIn` 保持 false，等第一次业务请求（或 LoginApi.verifyBusinessSession）来定。
     */
    fun open(accountId: Long, studentNo: String, host: String, jar: AccountCookieJar): Session {
        val base = if (host.startsWith("http")) host.trimEnd('/') else "https://${host.trimEnd('/')}"
        val s = Session(
            accountId = accountId,
            studentNo = studentNo,
            host = host,
            cookieJar = jar,
            client = clientFor(jar),
            baseUrl = base
        )
        sessions[accountId] = s
        if (currentAccountId == -1L) currentAccountId = accountId
        return s
    }

    fun close(accountId: Long) {
        sessions.remove(accountId)
        if (currentAccountId == accountId) currentAccountId = -1L
    }

    fun closeAll() {
        sessions.clear()
        currentAccountId = -1L
    }

    fun ids(): List<Long> = sessions.keys.toList()
}
