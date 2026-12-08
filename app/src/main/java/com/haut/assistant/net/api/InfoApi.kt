package com.haut.assistant.net.api

import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.mapOk
import com.haut.assistant.net.netBody

/**
 * 教务没给这张照片时对用户说的话。
 *
 * 与「连不上教务/请求失败」分开写：这一句的意思是「教务那边确实没有这张图」，
 * 用户再点多少次刷新都是一样的结果，**不该拿它冒充网络错误，也不该反过来把
 * 网络错误说成教务没给**。界面与 [InfoApi.fetchStudentPhoto] 引用同一个常量。
 */
private const val PHOTO_NOT_GIVEN_HINT = "这张照片教务没给：教务回了内容，但不是一张图片"

/**
 * 教务信息查询（需求文档第 6 节）：学生照片、个人信息、学业预警、旷课预警、公选课学分。
 *
 * 这一层只做「给一个教务路径，把页面拉回来并解析成 [InfoPage]」。
 * **页面清单不在这一层**（不同学校/不同年级的 gnmkdm 会变，放这里就写死了），
 * 由 [InfoPages] 提供默认清单，界面可以按清单批量抓。
 */
class InfoApi(private val session: SessionStore.Session) {

    private val http = ZfHttp(session)

    /**
     * 这些页面的名字/学院如果表格里没解析出来，就用 [ProfileGuess] 再猜一遍补上。
     * 只挑真正会写「我是谁」的几页 —— 新闻公告那种页面里出现「张三同学获奖」
     * 只是另一个人的名字，补上去就是造谣。
     */
    private val GUESS_KEYS = setOf("student_info", "personal_edit")

    /**
     * 教务首页上的菜单，**每个账号都不一样**，所以必须真读一次（[MenuIndex] 里有为什么）。
     *
     * 缓存 10 分钟：信息页一屏要打十几个路径，每次都比对一遍菜单会把首页拉十几遍。
     * 缓存按「账号 + 学号」分份，换账号立刻失效；拉不到菜单时回上一次的结果，
     * 连一次都没拉到过就回 null（调用方原样用老路径，宁可试错也不要不试）。
     */
    private fun menuItems(): List<MenuIndex.Item>? {
        val key = session.accountId.toString() + "@" + session.studentNo
        val now = System.currentTimeMillis()
        if (CACHE.key == key && now - CACHE.at < MENU_TTL_MS) return CACHE.items
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, InfoPages.MENU_PATH)
        val r = http.netBody(url, referer = url)
        val fresh = if (r is NetResult.Ok) MenuIndex.parse(r.data) else emptyList()
        if (fresh.isEmpty()) return CACHE.items.takeIf { CACHE.key == key && it.isNotEmpty() }
        CACHE.key = key
        CACHE.items = fresh
        CACHE.at = now
        return fresh
    }

    /**
     * 把工程里写死的老路径换成**这个账号菜单上真有的**那条。
     *
     * 2026-10-13 真账号实测：`/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051`（老路径）回的是
     * 「系统维护页面」，而这个账号真正能打开的学籍页在菜单上写着
     * `/xsxxxggl/xsgrxxwh_cxXsxx.html?gnmkdm=N100801`。**菜单上没有这一项就如实说没有**
     * （[InfoPages.MISSING]），绝不拿一个相近的页面顶上 —— 那会把「学业预警」显示成「考试安排」。
     */
    private fun resolvePath(path: String): String {
        val alias = InfoPages.ALIASES[path.trim()] ?: return path
        val items = menuItems() ?: return path
        val item = MenuIndex.findByKeywords(items, *alias.split("|").toTypedArray())
            ?: return InfoPages.MISSING
        return MenuIndex.requestPath(item)
    }

    /**
     * 拉一个信息页。
     *
     * @param key   本地的页面标识（写进 Room 的主键），如 "warn_study"
     * @param path  教务路径，带 gnmkdm，如 "/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051"
     */
    fun fetch(key: String, path: String, title: String): NetResult<InfoPage> {
        if (path.startsWith(InfoPages.QUERY_PREFIX)) return fetchQuery(key, path, title)
        return fetchRaw(path).mapOk { raw ->
            val p = HtmlPage.parse(raw.html, session.baseUrl)
            NetResult.ok(
                InfoPage(
                    key = key,
                    title = title,
                    path = path,
                    headers = p.headers,
                    rows = withGuessed(p.rows, raw.html, key),
                    paragraphs = pageText(p),
                    fetchedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * 拉「带 `doType=query` 的 GET 接口」那一类页面（见 [InfoPages.QUERY_PREFIX] 与 [ExamTable]）。
     *
     * 与 [fetchRaw] 的分工：这一类页面回的**不是 HTML 而是 JSON**，所以不能走
     * [HtmlPage.parse]（那样只会得到一张空表加一堆表单文字）。拆路径的口径：
     * `QUERY <真路径>[#xnm=…&xqm=…]` —— 别名解析只用 `#` 之前那一段（否则别名永远命中不了），
     * `#` 之后的参数原样拼进查询地址。
     */
    private fun fetchQuery(key: String, path: String, title: String): NetResult<InfoPage> {
        val raw = path.removePrefix(InfoPages.QUERY_PREFIX).trim()
        val declared = raw.substringBefore(InfoPages.TERM_MARK).trim()
        val extra = raw.substringAfter(InfoPages.TERM_MARK, "").trim()
        if (declared == InfoPages.MISSING) return NetResult.reject(200, InfoPages.MISSING_HINT)
        // 菜单上没有这一项时 resolvePath 回 MISSING —— 到此为止，不要拿去打教务
        val real = resolvePath(declared)
        if (real == InfoPages.MISSING) return NetResult.reject(200, InfoPages.MISSING_HINT)
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, ExamTable.dataUrl(real, extra))
        val referer = "${session.baseUrl}/jwglxt/xtgl/index_initMenu.html"
        return http.netBody(url, referer = referer).mapOk { text ->
            val table = ExamTable.parse(text)
            if (table == null) {
                // 认不出就如实说认不出：空表与「认不出」是两件事，后者去「考试安排」页看是对的
                NetResult.reject(200, ExamTable.NOT_A_TABLE_HINT)
            } else {
                NetResult.ok(
                    InfoPage(
                        key = key,
                        title = title,
                        path = path,
                        headers = table.headers,
                        rows = table.rows,
                        paragraphs = listOf(ExamTable.noteOf(table.rows.size)),
                        fetchedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    /**
     * 拉原始的 HTML（照片地址、调试都要看原文）。
     *
     * `path` 带 [InfoPages.POST_PREFIX] 前缀的走表单 POST —— 教务那批 `index_cx*` 页面
     * （最近使用、新闻公告、首页各区域、评价未提交数、毕设选题时间、学分确认时间）
     * 都是 POST，参数只要 `localeKey=zh_CN`，用 GET 打过去一律回登录页或空页。
     *
     * 前缀写在**存库的 path 字符串本身**里，而不是给信息页实体单开一列：
     * 单开一列就得动 Room 的 `info_page` 表（加字段 = 必须补 Migration），
     * 而路径这一串本来就是「怎么取这个页面」的自解释描述，多四个字符不会歧义。
     */
    fun fetchRaw(path: String): NetResult<Raw> {
        val isPost = path.startsWith(InfoPages.POST_PREFIX)
        val declared = if (isPost) path.removePrefix(InfoPages.POST_PREFIX).trim() else path
        if (declared == InfoPages.MISSING) return NetResult.reject(200, InfoPages.MISSING_HINT)
        // 菜单上没有这一项时 resolvePath 回 MISSING —— 到此为止，不要拿去打教务
        val real = resolvePath(declared)
        if (real == InfoPages.MISSING) return NetResult.reject(200, InfoPages.MISSING_HINT)
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, real)
        val referer = "${session.baseUrl}/jwglxt/xtgl/index_initMenu.html"
        // 见 net/NetMap.kt：netBody / postForm + mapOk 是唯一稳的写法
        val body = if (isPost) {
            http.postForm(url, formOf(real), referer = referer)
        } else {
            http.netBody(url, referer = referer)
        }
        return body.mapOk { text ->
            // 有些 gnmkdm 已经废弃，教务会回一个 JSON 错误体而不是 HTML
            val asJson = ZfJson.parse(text)
            if (asJson != null && text.trimStart().startsWith("{")) {
                val msg = ZfJson.message(asJson)
                if (!ZfJson.success(asJson)) {
                    NetResult.reject(200, msg.ifBlank { "这个页面教务已经不提供了" })
                } else {
                    NetResult.ok(Raw(url, text))
                }
            } else {
                NetResult.ok(Raw(url, text))
            }
        }
    }

    data class Raw(val url: String, val html: String)

    /**
     * 表单参数。默认只有 `localeKey=zh_CN`；`index_cxYhxxIndex.html` 还要多一个 `xt=jw` ——
     * 教务首页那个面板按 `xt` 分角色（`jw` 是教务），不带它就只回一个空壳页。
     */
    private fun formOf(real: String): Map<String, String> =
        if (real.contains("index_cxYhxxIndex.html")) {
            mapOf("xt" to "jw", "localeKey" to "zh_CN")
        } else {
            mapOf("localeKey" to "zh_CN")
        }

    /**
     * 表格里没读出姓名/学院时，用 [ProfileGuess] 在本页 HTML 上再找一遍，找到就补在最前面。
     *
     * 为什么要补：教务没有统一的「我是谁」接口。同一个软件换个年级，个人信息页就可能变成
     * 「欢迎 XXX 同学」这种一句话的形态，表格里什么都没有 —— 那一版用户看到的就是一片空白。
     * 补出来的行与解析出来的行在界面上长得一样，所以**只有真读到了才补**：读不到就保持原样，
     * 绝不写「未知 / 暂无」这种占位。
     */
    private fun withGuessed(
        rows: List<List<String>>,
        html: String,
        key: String
    ): List<List<String>> {
        if (key !in GUESS_KEYS) return rows
        return ProfileRows.merge(rows, ProfileGuess.fromHtml(html))
    }

    /** 页面上除了表格之外还值得展示的东西：键值对与段落统一进 paragraphs */
    private fun pageText(p: HtmlPage.Parsed): List<String> {
        val out = ArrayList<String>()
        for ((k, v) in p.pairs) out.add("$k：$v")
        out.addAll(p.paragraphs)
        return out
    }

    /**
     * 学生照片的原始字节。**不做 base64 存库**（照片几十 KB，存进 Room 会让整库膨胀），
     * 由调用方写进文件缓存，界面上用 Coil 加载文件。
     */
    fun fetchPhoto(path: String): NetResult<ByteArray> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, path)
        return http.getBytes(url, referer = "${session.baseUrl}/jwglxt/xtgl/index_initMenu.html")
    }

    /**
     * 学生照片的原始字节。
     *
     * ## 两条路，先试「自己拼」的那条
     *
     * 1. **拿学号主动拼地址**（[StudentPhoto.urls]：第一个参数是学号、第二个是照片类型）。
     *    这条路不依赖任何一个页面打得开 —— 2026-10-13 真账号实测，这一届的学籍页
     *    （`/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051`）回「系统维护页面」，
     *    靠「从 HTML 里抠 `<img src>`」是抠不到的，入学照片那块因此一直空白。
     *    每个候选类型取回的字节都要过 [StudentPhoto.looksLikeImage]：认不出就试下一个，
     *    **绝不把一张 HTML 页面或占位图当成照片显示出来**。
     * 2. 再退到页面上的照片地址（学籍页 → 教务首页的用户信息面板）。
     *    自己拼的形态万一在别的学校/别的届不成立，这一条还留着当兜底。
     *
     * 「教务没给照片」与「取照片失败」是两句不同的话（[NetResult.Rejected] 说前者，
     * [NetResult.Failed] 说后者）；会话过期（[NetResult.NeedLogin]）原样报上去，
     * 让界面把人引到登录页，而不是拿一个过期的 Cookie 反复撞。
     */
    fun fetchStudentPhoto(): NetResult<ByteArray> {
        var lastErr: NetResult<ByteArray>? = null
        var needLogin: NetResult<ByteArray>? = null
        var sawNotImage = false

        // 一、拿学号自己拼（参数一 = 学号，参数二 = 照片类型）
        for (path in StudentPhoto.urls(session.studentNo)) {
            val r = fetchPhoto(path)
            if (r is NetResult.NeedLogin) {
                needLogin = r
                break
            }
            val data = r.valueOrNull()
            when {
                data != null && StudentPhoto.looksLikeImage(data) -> return NetResult.ok(data)
                data != null -> sawNotImage = true
                else -> lastErr = r
            }
        }

        // 二、退到页面上的照片地址（学籍页 → 首页用户信息面板）
        if (needLogin == null) {
            for (src in listOf(InfoPages.STUDENT_INFO, InfoPages.post(InfoPages.USER_INFO))) {
                val raw = fetchRaw(src)
                if (raw is NetResult.NeedLogin) {
                    needLogin = raw
                    break
                }
                if (raw !is NetResult.Ok) continue
                val page = raw.data
                val parsed = HtmlPage.parse(page.html, session.baseUrl)
                if (parsed.photoUrl.isBlank()) continue
                val photoUrl = ZfHttp.withRoute(parsed.photoUrl, session.route)
                val bytes = http.getBytes(photoUrl, referer = page.url)
                if (bytes is NetResult.NeedLogin) {
                    needLogin = bytes
                    break
                }
                val data = bytes.valueOrNull()
                when {
                    data != null && StudentPhoto.looksLikeImage(data) -> return NetResult.ok(data)
                    data != null -> sawNotImage = true
                    else -> lastErr = bytes
                }
            }
        }

        // 三、如实说没拿到。顺序是有意的：会话过期最该先说（用户能动手），
        //     其次是「教务回了内容但不是图片」，最后才是网络/HTTP 层的失败。
        val login = needLogin
        return when {
            login != null -> login
            sawNotImage -> NetResult.reject(200, PHOTO_NOT_GIVEN_HINT)
            lastErr != null -> lastErr
            else -> NetResult.reject(200, PHOTO_NOT_GIVEN_HINT)
        }
    }

    /** 菜单缓存（按账号分份，10 分钟过期） */
    private class MenuCache {
        @Volatile var key: String = ""
        @Volatile var items: List<MenuIndex.Item> = emptyList()
        @Volatile var at: Long = 0L
    }

    private companion object {
        const val MENU_TTL_MS = 10 * 60 * 1000L
        val CACHE = MenuCache()
    }
}

/**
 * 学生照片地址的拼装，以及「教务回的这串字节到底是不是一张图」的判据。
 *
 * ## 为什么要自己拼地址
 *
 * 2026-10-13 真账号实测：这一届学生的**学籍页**
 * （`/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051`）回的是「系统维护页面」，
 * 「从 HTML 里抠 `<img src>`」这条路根本走不通 —— 表现就是「入学照片」一直空白。
 * 而照片接口本身是好的，地址形态是
 * `/jwglxt/xtgl/photo_cxXszp4.html?xh_id=<学号>&zplx=<照片类型>`，
 * **第一个参数是学号、第二个参数是照片类型**（入学照片是 `rxhzp`），两个都能自己填。
 * 所以照片不去「等页面告诉我们地址」，而是拿着学号直接拼。
 *
 * ## 2026-10-14 大小写实测（同一次会话、同一台机器，只差路径里那个 s）
 *
 * · `photo_cxXszp4.html`（**小写 s**）→ HTTP 200 `image/jpeg`，回的是一张 GIF 头像；
 * · `photo_cxXSzp4.html`（**大写 S**）→ HTTP 200 `text/html` 1465 字节，是正方那个
 *   「警告提示」错误页 —— 按图片头一认就露馅，这条路**一个页面都取不回来**，
 *   于是每次都退到「从 HTML 抠 src」那条兜底上（学籍页抠不到就是空白框）。
 * 所以 [PATHS] 把小写那份排在前面，大写那份留着当别的学校/别的届的兜底。
 *
 * 同一次实测还确认了两件事，写在这里免得下一批再猜：
 * 1. **这个接口不看 Cookie**：不带任何 Cookie、换 User-Agent、加 `Cache-Control: no-cache`、
 *    换成 http 明文，回的都是同一串字节（1,906 字节的 GIF）。
 * 2. 所以「取不到真照片」**不是会话过期**，是教务那边这个学号现在就只存着默认头像 ——
 *    界面据此如实说明（见 [looksLikeDefaultAvatar]），不拿它冒充用户的照片。
 *
 * ## 为什么要认字节
 *
 * 类型值写错时教务不一定回 404：它可能回一张很小的占位图，也可能回一个 HTML 页面
 * （HTTP 200 也是 200）。只按状态码判断，会把「教务没给这张照片」显示成一张错图。
 * 所以拿到字节先看文件头（[looksLikeImage]），认不出就换下一个类型值，
 * 全都认不出才如实说教务没给。
 *
 * 本对象**零 android 依赖**：参数怎么拼、字节是不是图，都是纯逻辑，
 * 规则由 `StudentPhotoTest` 钉住。
 */
object StudentPhoto {

    /** 照片接口的路径（参数由 [url] 拼）：**小写 `s`** 这份是 2026-10-14 实测能回图的 */
    const val PATH = "/jwglxt/xtgl/photo_cxXszp4.html"

    /**
     * 要试的路径写法，**顺序就是试的顺序**：小写那份实测能回图，大写那份是正方
     * 另一套命名（实测回「警告提示」错误页），留着当别的学校/别的届的兜底。
     * 两种写法都试的成本很低（多一两次请求），而少试一种就可能又是空白框。
     */
    val PATHS: List<String> = listOf(PATH, "/jwglxt/xtgl/photo_cxXSzp4.html")

    /** 教务那张默认头像的大小上限（字节）：实测那张 1,906 字节，这里留一倍余量 */
    const val DEFAULT_AVATAR_MAX = 4096

    /**
     * 照片类型（`zplx`）的候选，**顺序就是试的顺序**。
     *
     * 只有第一个 `rxhzp`（入学照片）是 2026-10-13 在真账号上验过的 ——
     * 教务首页那张用户信息面板上的 `<img src>` 回的就是它。后面几个是同一个接口
     * 在别的学校/别的届常见的取值，**真账号上没验过**；试不到就如实说教务没给，
     * 绝不拿一张来路不明的图顶上。
     */
    val ZPLX: List<String> = listOf("rxhzp", "xszp", "zpxx", "zp")

    /**
     * 按「学号 + 照片类型」拼照片地址。
     *
     * 两个参数缺任何一个都回空串：宁可不试，也不打一个半截地址 ——
     * 少一个参数时教务可能回**别人的**照片，那比空白严重得多。
     */
    fun url(studentNo: String, zplx: String): String = urlOn(PATH, studentNo, zplx)

    /**
     * 指定路径写法拼一个照片地址。
     *
     * 两个参数缺任何一个都回空串：宁可不试，也不打一个半截地址 ——
     * 少一个参数时教务可能回**别人的**照片，那比空白严重得多。
     */
    fun urlOn(path: String, studentNo: String, zplx: String): String {
        val no = studentNo.trim()
        val type = zplx.trim()
        if (no.isEmpty() || type.isEmpty()) return ""
        return path + "?xh_id=" + no + "&zplx=" + type
    }

    /**
     * 依次要试的那几个地址：**先按小写路径把所有类型试一遍，再试另一种大小写**
     * （数组顺序 = 试的顺序；学号为空时回空列表）。
     */
    fun urls(studentNo: String): List<String> {
        val no = studentNo.trim()
        if (no.isEmpty()) return emptyList()
        return PATHS.flatMap { p -> ZPLX.map { urlOn(p, no, it) } }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** 这个类型值对应的人话（失败说明里用得到） */
    fun labelOf(zplx: String): String = when (zplx.trim()) {
        "rxhzp" -> "入学照片"
        "xszp" -> "学生照片"
        "zpxx" -> "照片信息"
        "zp" -> "照片"
        else -> "照片"
    }

    /**
     * 这串字节是不是一张真图片（只看文件头：JPEG / PNG / GIF / BMP / WebP）。
     *
     * 教务没给照片时最常回的是一个 HTML 页面 —— 字节数不少，`getBytes` 那边判完
     * 「不是登录页」就放过来了。那种东西交给图片控件只会显示不出来，
     * 用户看到的就是一个空白框、也不知道为什么。认不出就一个字都不说它是照片。
     */
    fun looksLikeImage(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return true
        if (b0 == 0x42 && b1 == 0x4D) return true
        if (bytes.size >= 12 &&
            b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            (bytes[8].toInt() and 0xFF) == 0x57 &&
            (bytes[9].toInt() and 0xFF) == 0x45 &&
            (bytes[10].toInt() and 0xFF) == 0x42 &&
            (bytes[11].toInt() and 0xFF) == 0x50
        ) return true
        return false
    }

    /**
     * 这串字节是不是教务那张**默认头像**（不是这个学生本人的照片）。
     *
     * 2026-10-14 实测：`rxhzp` 在这个学号上回的是 **GIF89a、70×95、1,906 字节**的一张
     * 灰底人形占位图（教务还把 Content-Type 写成 `image/jpeg`）。它是教务库里真实存着的图，
     * 显示出来不算骗人，但**不能说成是「你的照片」** —— 界面据此加一句说明。
     *
     * 判据故意收得很窄（只认 GIF 且不超过 [DEFAULT_AVATAR_MAX]），
     * 免得把学生自己那张小头像、或者别的格式的小图误判成占位图。
     */
    fun looksLikeDefaultAvatar(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 6 || bytes.size > DEFAULT_AVATAR_MAX) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return b0 == 0x47 && b1 == 0x49 && b2 == 0x46
    }
}

/**
 * 默认的教务信息页面清单。
 *
 * ⚠️ 这里是**候选**：不同学院/年级的 gnmkdm 存在差异，界面上的处理是
 * 「能打开的就显示，打不开的就如实说打不开」，**不要**在这里偷偷换一个相近的路径 ——
 * 那会把「学业预警」显示成「考试安排」，比报错严重得多。
 */
object InfoPages {
    const val STUDENT_INFO = "/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051"

    /**
     * 教务首页的「用户信息」面板（需求文档里个人信息的第一顺位来源）。
     *
     * 与 [STUDENT_INFO] 是两个不同的页面：前者是首页上的小卡片，字段少但**多数账号都能打开**；
     * 后者是学籍信息页，字段全但换了年级可能就打不开。个人主页那一页先试前者、再退到后者。
     */
    const val USER_INFO = "/jwglxt/xtgl/index_cxYhxxIndex.html"

    /** 个人信息页在清单里的 key（个人主页那一页认它） */
    const val STUDENT_INFO_KEY = "student_info"

    /** 「修改个人信息」页。它也是一张完整的学籍表，所以能当个人信息的兜底来源。 */
    const val PERSONAL_EDIT = "/jwglxt/xtgl/index_xgGrxxIndex.html"

    /**
     * 个人信息页打不开时按顺序退到的来源（需求文档第 10 节：① 首页用户信息面板 → ② 修改个人信息页）。
     *
     * **顺序是有理由的**：首页面板字段少但几乎人人打得开；「修改个人信息」页字段最全，
     * 但它是给「填表」用的页面，教务可能因为表单校验回一个别的页面 —— 所以排在后头。
     */
    val PROFILE_FALLBACKS: List<Catalog> = listOf(
        Catalog("user_info", post(USER_INFO), "个人信息（教务首页）"),
        Catalog("personal_edit", post(PERSONAL_EDIT), "个人信息（修改个人信息页）")
    )
    const val WARN_STUDY = "/jwglxt/xjgl/xjgl_cxXjxx.html?gnmkdm=N1041"
    const val WARN_TRUANT = "/jwglxt/xjgl/xjgl_cxKkxx.html?gnmkdm=N1043"
    const val ELECTIVE_CREDIT = "/jwglxt/xsxk/xsxk_cxGxxfxx.html?gnmkdm=N253511"

    /**
     * 「考试安排」：本学期各科考试的时间、地点、座位号。
     *
     * 路径取自真账号的教务首页菜单（`MenuIndexTest` 里钉着这条原文）。
     * 各学校的考试页路径并不一样，所以它同时登记在 [ALIASES] 里 ——
     * 菜单上找不到就如实说「教务里没有这一项」，**不拿相近的页面顶上**
     * （把「学业预警」显示成「考试安排」比报错严重得多）。
     *
     * `/jwglxt` 这个前缀不能省：菜单里给的是站内相对路径，而 [ZfHttp.businessUrl]
     * 拿到的必须是带 `/jwglxt` 的完整路径（清单里其余每一项都是这个写法）。
     * 省掉它只在「菜单没拉到、退回写死路径」那一支才出问题，但那一支正是用来兜底的，
     * 兜底路径写错等于白兜。
     */
    const val EXAM_PATH = "/jwglxt/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105"

    /**
     * 考试安排页在清单与 Room 里的 key。
     *
     * 取数方式见 [ExamTable]：这一页直接 GET 回来的是查询表单，真数据在同一路径上带
     * `doType=query` 的 JSON 里，所以路径带 [QUERY_PREFIX]（见 [examPath]）。
     */
    const val EXAM_KEY = "exam_schedule"

    /**
     * 路径与「学年学期」之间的分隔符，只给 [QUERY_PREFIX] 这类路径用。
     *
     * 为什么把学年学期塞进路径里：这一层只有 [SessionStore.Session]（没有 Context，
     * 读不到偏好），而考试表得按学期查。界面与每天的后台检查各自把自己知道的那个学期
     * 拼进来，取数逻辑就仍然只有一份；`#` 之后的参数是纯查询参数，解析在 [fetchQuery]。
     */
    const val TERM_MARK = "#"

    /**
     * 拼一条考试安排的路径。
     *
     * @param xnm 学年（教务要的是**单年**，如 `2026`；`2026-2027` 那种跨年写法它读不懂）
     * @param xqm 学期代码（`3` 是第一学期）
     */
    fun examPath(xnm: String = "", xqm: String = ""): String {
        val term = if (xnm.isNotBlank() && xqm.isNotBlank()) TERM_MARK + "xnm=" + xnm + "&xqm=" + xqm else ""
        return query(EXAM_PATH + term)
    }

    /**
     * 走 POST 的路径前缀。
     *
     * 教务首页上那批 `index_cx*` 小面板（最近使用、新闻公告、各区域、评价未提交数、
     * 毕设选题时间、学分确认时间）**只认 POST**：参数 `localeKey=zh_CN`，
     * Referer 必须是 `index_initMenu.html`。用 GET 打过去拿不到内容。
     */
    const val POST_PREFIX = "POST "

    /** 拼一条 POST 页面的路径（存进库里的时候就是这个带前缀的串） */
    fun post(path: String): String = POST_PREFIX + path

    /**
     * 走 GET 的 jqGrid 查询接口的前缀。
     *
     * 「考试安排」那类页面直接 GET 回来的是查询表单，真数据在同一路径带 `doType=query`
     * 的 JSON 里（[ExamTable] 里有实测记录）。前缀与 [POST_PREFIX] 一样写在**存库的
     * path 字符串本身**里：不用给 `info_page` 表加列（加列就得补 Migration），
     * 而这一串本来就是「怎么取这个页面」的自解释描述。
     */
    const val QUERY_PREFIX = "QUERY "

    /** 拼一条查询接口页面的路径（可以带学年学期，见 [examPath]） */
    fun query(path: String): String = QUERY_PREFIX + path

    /**
     * 按界面上要展示的顺序排（个人主页的两张卡片用得到前两张）。
     *
     * 后九个是教务首页上的小面板，**都还没在真账号上验过**（没有真实账号）：
     * 打不开时信息页会如实说打不开，不会显示成「暂无内容」。
     * 区域五故意不在列表里 —— 它回的是当前学期的 JSON，被课表接口用来取学年学期，
     * 当成信息页展示出来对用户没有意义。
     */
    val ALL: List<Catalog> = listOf(
        Catalog(STUDENT_INFO_KEY, STUDENT_INFO, "个人信息"),
        Catalog("user_info", post(USER_INFO), "个人信息（教务首页）"),
        Catalog("warn_study", WARN_STUDY, "学业预警"),
        Catalog("warn_truant", WARN_TRUANT, "旷课预警"),
        Catalog("elective_credit", ELECTIVE_CREDIT, "公选课学分"),
        // 「考试安排」排在这里：它和上面四项一样是「教务里的一页表格」，
        // 而不是首页那种小面板；个人主页的快捷入口也直接指向它（Route.InfoDetail）。
        Catalog(EXAM_KEY, examPath(), "考试安排"),
        Catalog("recent_used", post("/jwglxt/xtgl/index_cxZjsy.html"), "最近使用"),
        Catalog("news", post("/jwglxt/xtgl/index_cxNews.html"), "新闻公告"),
        Catalog("area_one", post("/jwglxt/xtgl/index_cxAreaOne.html"), "首页区域一"),
        Catalog("area_two", post("/jwglxt/xtgl/index_cxAreaTwo.html"), "首页区域二"),
        Catalog("area_three", post("/jwglxt/xtgl/index_cxAreaThree.html"), "首页区域三"),
        Catalog("area_four", post("/jwglxt/xtgl/index_cxAreaFour.html"), "首页区域四"),
        Catalog("area_six", post("/jwglxt/xtgl/index_cxAreaSix.html"), "首页区域六"),
        Catalog("eval_pending", post("/jwglxt/xtgl/index_cxXspjWtjNum.html"), "学生评价未提交数"),
        Catalog("thesis_time", post("/jwglxt/xtgl/index_cxBsxtsj.html"), "毕设选题时间"),
        Catalog("credit_confirm", post("/jwglxt/xtgl/index_cxXfqrsj.html"), "学分确认时间"),
        // 这两页在教务那边是「填写/提交」用的表单页。收进来是为了让用户**看清自己现在填的是什么**
        // （尤其是民族、性别、联系方式这类字段）；标题里明写「只读预览」，这一页也**不会把任何东西
        // 提交回教务** —— 想改还是得去教务网站上改，标题不这么写用户会以为在这里改得动。
        Catalog("personal_edit", post("/jwglxt/xtgl/index_xgGrxxIndex.html"), "修改个人信息（只读预览）"),
        Catalog("password_edit", post("/jwglxt/mmgl_xgMm.html"), "修改密码（只读预览）")
    )

    data class Catalog(val key: String, val path: String, val title: String)

    /** 教务首页（菜单就在这一页里，[MenuIndex] 从它上面抓当前账号真有哪几项） */
    const val MENU_PATH = "/jwglxt/xtgl/index_initMenu.html"

    /**
     * 「这个账号的教务里没有这一项」的哨兵。
     *
     * 2026-10-13 真账号实测：`/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051`（学籍）、
     * `/jwglxt/xjgl/xjgl_cxXjxx.html?gnmkdm=N1041`（学业预警）、
     * `/jwglxt/xjgl/xjgl_cxKkxx.html?gnmkdm=N1043`（旷课预警）、
     * `/jwglxt/xsxk/xsxk_cxGxxfxx.html?gnmkdm=N253511`（公选课学分）**全部回「系统维护页面」**，
     * 而这个账号首页菜单上根本没有这几项。所以正确的说法是「教务里没有这一项」，
     * 而不是把 404 页面（一张写着「系统维护」的图）当成内容展示出来。
     */
    const val MISSING = "MISSING"

    const val MISSING_HINT = "这个账号的教务里没有这一项（教务首页的菜单上找不到它）"

    /**
     * 这个失败消息是不是「教务里没有这一项」。
     *
     * 界面要靠它把「没有这一项」与「拉取失败」分开说：前者不是错误，用户做什么都没用；
     * 后者才是要重试的。判据只能是这条消息本身（[NetResult.Rejected] 只带码与文案，
     * 没有别的字段可用），所以两边都引用同一个常量，不许各写一份字符串。
     */
    fun isMissing(message: String?): Boolean = message != null && message == MISSING_HINT

    /**
     * 工程里写死的老路径 → 教务菜单上的中文名（`|` 分隔多个候选说法，先命中的先用）。
     *
     * 只登记**确实会因学校/年级换路径**的那几条；首页那批 `index_cx*` 小面板每个账号都一样，
     * 不在这里绕。
     */
    val ALIASES: Map<String, String> = mapOf(
        STUDENT_INFO to "查询个人信息|学籍信息|个人信息查询|个人信息",
        WARN_STUDY to "学业预警|学业预警查询|学业预警处理查询|预警查询",
        WARN_TRUANT to "旷课预警|旷课查询|考勤查询",
        ELECTIVE_CREDIT to "公选课学分|公选课|通识课学分|学分查询",
        // 别名的键是**不带前缀、不带学年学期**的那条路径（fetchQuery 解析时就是这么拆的）
        EXAM_PATH to "考试安排|考试安排查询|考试信息|考试查询|考试时间安排"
    )

    fun byKey(key: String): Catalog? = ALL.firstOrNull { it.key == key }
}
