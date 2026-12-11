package com.haut.assistant.xxt

/**
 * 二维码 `enc` 的短期缓存（2026-12-11）。
 *
 * ## 为什么要缓存
 *
 * 老师在大屏上放的那张二维码，**全班是同一个 enc**；它有时效（`ifRefreshEwm != 0`
 * 时十秒一变，普通情况几分钟）。帮多个账号签到时，第一个账号必然要扫一次码，
 * 后面几个没有理由再让用户扫一遍 —— 只要还在有效期内，直接复用。
 *
 * ## 为什么是 2 分钟
 *
 * 参考实现（xuexitong 的 `enc_ttl`）默认也是这个量级：够帮同宿舍几个人签完，
 * 又不至于拿一张已经轮换掉的码去撞「二维码已失效」。
 * 过期就**当没有**，让界面重新要码 —— 绝不用过期 enc 硬试。
 *
 * 只在内存里存，进程结束就没了：enc 是敏感凭据，不落盘。
 */
object EncCache {

    /** 缓存有效期（毫秒）。 */
    const val TTL_MS: Long = 120_000L

    private val map = HashMap<String, Pair<String, Long>>()

    /** 存一个 enc。空串不存（那等于没扫到）。 */
    @Synchronized
    fun put(activeId: String, enc: String, now: Long = System.currentTimeMillis()) {
        val id = activeId.trim()
        val e = enc.trim()
        if (id.isEmpty() || e.isEmpty()) return
        map[id] = e to now
    }

    /**
     * 取一个还有效的 enc。
     *
     * @return 过期、没存过、activeId 为空都回空串 —— 调用方据此让用户重新扫。
     */
    @Synchronized
    fun get(activeId: String, now: Long = System.currentTimeMillis()): String {
        val id = activeId.trim()
        if (id.isEmpty()) return ""
        val hit = map[id] ?: return ""
        if (now - hit.second > TTL_MS) {
            map.remove(id)
            return ""
        }
        return hit.first
    }

    /** 还剩多久过期（毫秒）；没存过或已过期回 0。 */
    @Synchronized
    fun ttlOf(activeId: String, now: Long = System.currentTimeMillis()): Long {
        val hit = map[activeId.trim()] ?: return 0L
        val left = TTL_MS - (now - hit.second)
        return if (left > 0) left else 0L
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size
}
