package com.haut.assistant.campus

import android.content.Context
import com.haut.assistant.data.prefs.Prefs

/**
 * 学校网页（学工 `xgxt` / 教务 `jwglxt` / 场馆）在应用里登录后留下的 Cookie 头。
 *
 * ## 为什么需要它
 *
 * 学工系统与教务**同属一个域名后缀、却不是同一张票据**（`haut-protocol` 15 号文档实测：
 * 只带教务那几条 Cookie 打 `xgxt` 会落在统一身份认证页）。教务的会话由 [Prefs] 之外的
 * `SessionStore` 管，学工与场馆只有「在应用里的 WebView 走一次 CAS」这一条路拿得到会话。
 *
 * WebView 的 Cookie 是它自己的罐子，原生协议层（OkHttp）读不到，所以在网页登录完成后
 * 把 `haut.edu.cn` 那几条抄一份到这里，原生页面下一轮就能带着它去读接口。
 *
 * ## 只存 `haut.edu.cn`
 *
 * 其它域（超星、第三方）一条都不进：这张表只服务校内站点，存多了等于把无关会话摊在偏好里。
 */
object SchoolCookieStore {

    /** 偏好键。带 `_v` 的在别处另有含义，这里不复用。 */
    private const val KEY = "school_web_cookie"

    /** 只认这些后缀（按点的边界比，`evil-haut.edu.cn` 不算）。 */
    private val HOSTS = listOf("haut.edu.cn")

    fun read(ctx: Context): String = Prefs.raw(ctx).getString(KEY, "").orEmpty()

    fun save(ctx: Context, header: String) {
        val merged = merge(read(ctx), header)
        if (merged == read(ctx)) return
        Prefs.raw(ctx).edit().putString(KEY, merged).apply()
    }

    fun clear(ctx: Context) {
        Prefs.raw(ctx).edit().remove(KEY).apply()
    }

    /** 这个主机名是不是校内站点。 */
    fun ours(host: String): Boolean {
        val h = host.lowercase()
        return HOSTS.any { h == it || h.endsWith(".$it") }
    }

    /**
     * 合并两个 Cookie 头：同名以 [b] 为准（后登录的那份更新），其余按原顺序保留。
     *
     * 同名不同值不并存 —— 服务器只认一个，留着旧的会让「刚登录完还是没权限」这种
     * 鬼故事重新出现。
     */
    fun merge(a: String, b: String): String {
        val out = LinkedHashMap<String, String>()
        fun eat(raw: String) {
            for (part in raw.split(';')) {
                val kv = part.trim()
                if (kv.isEmpty()) continue
                val i = kv.indexOf('=')
                if (i <= 0) continue
                out[kv.substring(0, i).trim()] = kv.substring(i + 1).trim()
            }
        }
        eat(a)
        eat(b)
        return out.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
