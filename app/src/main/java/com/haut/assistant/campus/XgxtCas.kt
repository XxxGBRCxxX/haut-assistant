package com.haut.assistant.campus

import com.haut.assistant.lib.LibCas
import com.haut.assistant.lib.LibHttp

/**
 * 学工系统（`xgxt.haut.edu.cn`）的统一身份认证登录。
 *
 * ## 为什么单独写一份，而不复用教务的 `LoginApi`
 *
 * 教务那套 `LoginApi` 的会话绑在 `jwglxt` 的 CookieJar 上，把它搬过来会把学工的
 * Cookie 混进教务罐里（`haut-protocol` 15 号文档记着这个坑：第二个域会把会话顶掉）。
 * 但登录**表单本身**是同一张 —— 账号、`{gilight}` 编码的密码、`lt`、`execution`、
 * `_eventId` —— 所以这里直接用 [LibCas.login]（它已经处理了 `lt`、验证码、错误文案），
 * 只把**入口地址**和**罐子**换成学工的。
 *
 * ## 实证（2026-12-13，账号 261070100000）
 *
 * ```
 * GET  /xsxt/sys/wjcf/﹡default/index.do（星号是路径的一部分）
 *   → 302 https://mapp.haut.edu.cn/cas/login?service=…（wjcf 列表页）
 * POST /cas/login;jsessionid=…（username / password={gilight}_… / lt / execution / _eventId）
 *   → 302 xgxt…/wjcf/﹡default/index.do?ticket=ST-41812-…   ← 进得去
 * ```
 *
 * **不带 `lt` 会原地弹回登录页**（第一次试就是这么失败的）—— 表单里那个隐藏域不是装饰。
 *
 * ## 一次只提交一次密码
 *
 * 失败不重试：撞多了会锁号。要验证码就如实回 [Outcome.NeedCaptcha]，交给界面。
 */
object XgxtCas {

    /** 违纪查询页：它就是学工的入口，落地后能拿到 `xgxt` 那几条会话 Cookie。 */
    const val ENTRY = "https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do"

    private const val ORIGIN = "https://xgxt.haut.edu.cn"

    /** 学工系统的 host（终点判据用）。 */
    const val XGXT_HOST = "xgxt.haut.edu.cn"

    /**
     * 学工登录的终点判据：地址的 host 是 [XGXT_HOST]（或它的子域），**并且**
     * 会话罐里真的有 xgxt 域下的 Cookie。两条都要成立 —— 只看域名会被
     * CAS 登录页 `service=` 参数里带着的域名骗过去。
     */
    fun landedOk(url: String, hasXgxtCookie: Boolean): Boolean {
        val h = LibCas.hostOf(url)
        return (h == XGXT_HOST || h.endsWith(".$XGXT_HOST")) && hasXgxtCookie
    }

    sealed class Outcome {
        /** 登上去了；[header] 是 `k=v; k=v` 形式的 `xgxt` 会话头 */
        data class Ok(val header: String) : Outcome()

        /** 要验证码，[imageUrl] 是验证码图（绝对地址） */
        data class NeedCaptcha(val imageUrl: String) : Outcome()

        /** 账号密码不对 / 学校换了表单 */
        data class Bad(val why: String) : Outcome()

        /** 连不上、超时 */
        data class Failed(val why: String) : Outcome()
    }

    /**
     * 用学号 + 统一认证密码登一次学工。
     *
     * 调用方负责「什么时候愿意花这一次密码」：这里**不缓存、不重试、不在后台跑**。
     */
    fun login(studentNo: String, password: String, entry: String = ENTRY): Outcome {
        val no = studentNo.trim()
        if (no.isEmpty() || password.isEmpty()) return Outcome.Bad("学号和密码都要有")

        val http = LibHttp(ORIGIN, "$ORIGIN/")
        // LibCas.login 默认按「图书馆域名 + 图书馆会话 Cookie」判成功；学工要用自己的判据，
        // 不然 CAS 过了也会被判成失败（2026-12-14 真机截图里的「最后停在 …」就是它）。
        val accept: (LibHttp, LibHttp.Page, String) -> LibCas.Outcome = { h, p, note ->
            if (landedOk(p.url, h.hasHostCookies(XGXT_HOST))) {
                LibCas.Outcome.Ok(p.url)
            } else {
                LibCas.Outcome.Error(note + "，但最后还是停在 " + p.url.substringBefore('?'))
            }
        }
        return when (val r = LibCas.login(http, entry, no, password, accept)) {
            is LibCas.Outcome.Ok -> {
                val header = headerOf(http.snapshot())
                if (header.isBlank()) {
                    // 落地了却没有会话：宁可说失败，也不让上层拿空 Cookie 去读
                    Outcome.Failed("统一认证放行了，但学工一条会话都没发（可能被门户拦在中间）")
                } else {
                    Outcome.Ok(header)
                }
            }

            is LibCas.Outcome.NeedCaptcha -> Outcome.NeedCaptcha(r.imageUrl)
            is LibCas.Outcome.BadCredential -> Outcome.Bad(r.message)
            is LibCas.Outcome.Error -> Outcome.Failed(r.message)
        }
    }

    /**
     * 把罐子里的快照拼成请求头，只留 `haut.edu.cn` 那几条。
     *
     * 快照每行是 `域\t路径\t名\t值`（见 `LibHttp` 的 `snapshot`）；认不出的行直接跳过。
     * 同名以**后出现的**为准：后写的那条是这一趟登录刚拿到的。
     */
    /** 域名是不是 `haut.edu.cn` 自己或它的子域（按点的边界比，`evil-haut.edu.cn` 不算）。 */
    fun ours(domain: String): Boolean {
        val d = domain.removePrefix(".").lowercase()
        return d == "haut.edu.cn" || d.endsWith(".haut.edu.cn")
    }

    fun headerOf(lines: List<String>): String {
        val out = LinkedHashMap<String, String>()
        for (line in lines) {
            val p = line.split('\t')
            if (p.size < 4) continue
            val domain = p[0]
            val name = p[2]
            val value = p[3]
            if (name.isBlank() || !ours(domain)) continue
            out[name] = value
        }
        return out.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
