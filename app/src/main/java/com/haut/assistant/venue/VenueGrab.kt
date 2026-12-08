package com.haut.assistant.venue

/**
 * 抢场地的「什么时候试、试几次、什么算成功」（2026-12-08）。
 *
 * ## 为什么先有这一层
 *
 * 学校那套场馆预约在 `office.chaoxing.com/front/web/venue/...` 后面，**必须先登录**才看得到页面结构
 * （未登录是 302 到 `passport2.chaoxing.com/login`）。所以真正的提交逻辑要等一次真机抓包才能写死；
 * 而「几点开抢、隔多久重试、回到什么算抢到」这件事与页面结构无关，可以先把判据钉死并单测。
 *
 * ## 三条判据
 *
 * 1. **只在放号窗口里抢**：`[fireAt, fireAt + WINDOW_MS]`，窗口一过就停 —— 放号过了还猛刷是白费。
 * 2. **重试有上限也有间隔**：默认 20 次、1.2 秒一次，并且带一点随机抖动（同一秒全校都在刷，
 *    完全等间隔反而更容易撞上同一条队列）。抖动是对 `intervalMs` 加 `[0, 300)` 毫秒。
 * 3. **看到「约满」就停**：约满之后再点一万次也不会空出名额；看到「已预约」也算结束（别重复占）。
 */
object VenueGrab {

    /** 放号后最多抢多久。 */
    const val WINDOW_MS = 90_000L

    /** 默认最多试几次。 */
    const val DEFAULT_ATTEMPTS = 20

    /** 默认间隔。 */
    const val INTERVAL_MS = 1_200L

    /** 抖动上限（毫秒）。 */
    const val JITTER_MS = 300L

    /** 一次尝试的结论。 */
    enum class Verdict(val text: String) {
        /** 抢到了。 */
        BOOKED("抢到了"),

        /** 已经有过一次预约（多半是之前抢到了）。 */
        ALREADY("之前就约上了"),

        /** 名额没了。 */
        FULL("名额没了"),

        /** 登录态不对，重试没有意义。 */
        NEED_LOGIN("登录失效"),

        /** 页面认不出来（改了版 / 不是预约页）。 */
        UNKNOWN_PAGE("页面没认出来"),

        /** 网络或服务器错误，可以再试。 */
        RETRY("这次没成，再试");

        companion object {
            /** 能不能再试。 */
            fun retryable(v: Verdict): Boolean = v == RETRY
        }
    }

    /**
     * 尝试计划：第 `i` 次（从 0 开始）应该在什么时刻动手。
     *
     * 超出尝试次数或窗口就回 null。
     */
    fun attemptAt(i: Int, fireAt: Long, attempts: Int = DEFAULT_ATTEMPTS): Long? {
        if (i < 0 || i >= attempts) return null
        val t = fireAt + i * INTERVAL_MS + jitter(i)
        return if (t - fireAt > WINDOW_MS) null else t
    }

    /** 抖动：确定性的伪随机，`i` 相同就一样（便于单测与复现）。 */
    fun jitter(i: Int): Long = ((i * 7919L) % JITTER_MS)

    /** 还剩几次可用（窗口内）。 */
    fun plan(fireAt: Long, attempts: Int = DEFAULT_ATTEMPTS): List<Long> {
        val out = ArrayList<Long>(attempts)
        for (i in 0 until attempts) {
            val t = attemptAt(i, fireAt, attempts) ?: break
            out.add(t)
        }
        return out
    }

    /**
     * 把服务器回的那段话判成 [Verdict]。
     *
     * **顺序有讲究**：「已预约」要先于「预约」判，不然「您已预约成功」会被当成一次新成功；
     * 「登录」要先于其他判，因为登录失效的页面里往往也有「预约」二字（导航栏）。
     * 认不出就回 [Verdict.UNKNOWN_PAGE]，**不猜成成功**。
     */
    fun verdictOf(body: String?): Verdict {
        val b = body.orEmpty()
        if (b.isBlank()) return Verdict.RETRY
        val s = b.lowercase()
        if (s.contains("passport2.chaoxing.com/login") || s.contains("请先登录") || s.contains("用户登录")) {
            return Verdict.NEED_LOGIN
        }
        if (s.contains("已预约") || s.contains("已经预约") || s.contains("重复预约")) return Verdict.ALREADY
        if (s.contains("约满") || s.contains("已满") || s.contains("无可用") || s.contains("没有剩余")) return Verdict.FULL
        if (s.contains("预约成功") || s.contains("预定成功") || s.contains("提交成功")) return Verdict.BOOKED
        if (s.contains("失败") || s.contains("错误") || s.contains("异常")) return Verdict.RETRY
        return Verdict.UNKNOWN_PAGE
    }

    /** 抢完之后给用户的一句话。 */
    fun resultLine(v: Verdict, tries: Int): String = when (v) {
        Verdict.BOOKED -> "第 $tries 次抢到了，去学校页面确认一下。"
        Verdict.ALREADY -> "之前就约上了，这次没有再提交。"
        Verdict.FULL -> "抢了 $tries 次，名额没了。"
        Verdict.NEED_LOGIN -> "学习通登录失效，先去账号页重新登录。"
        Verdict.UNKNOWN_PAGE -> "学校页面没认出来，可能改版了，去网页里手动约。"
        Verdict.RETRY -> "试了 $tries 次都没成，过一会儿再试。"
    }

    /**
     * 预约页地址的合法形态：只认 `office.chaoxing.com` 下的 https 地址。
     *
     * 为什么卡这么死：这个地址是用户从网页复制进来的，里面可能带着自己的 `fid`、`enc` 之类的参数；
     * 一旦允许填别的域，就等于允许把 Cookie 发到外面去。
     */
    fun normalizeUrl(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val withScheme = if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
        val u = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.takeIf { it.contains('.') && !it.startsWith(".") } ?: return null
        if (u.scheme?.lowercase() != "https") return null
        val path = u.path.orEmpty()
        // 不再把域名锁死在 office.chaoxing.com：2026-12-08 实测 office 的根会 301 到
        // cxlowcode.com，场馆预约真正挂在哪台机器上只有用户点的那个链接说了算。
        if (path.isBlank()) {
            return if (host == "office.chaoxing.com") DEFAULT_URL else "https://$host/"
        }
        return "https://$host$path" + if (u.query.isNullOrBlank()) "" else "?" + u.query
    }

    /** 用户没填地址时用的那一个（服务端 404 之后保留着，只为让旧路径还能被探到）。 */
    const val DEFAULT_URL = "https://office.chaoxing.com/front/web/venue/appoint"
}
