package com.haut.assistant.ai

/**
 * **学习通以外的第二个「学校 AI」：chat.haut.edu.cn（Dify 私有部署）**（2026-11-30）。
 *
 * 这一层只放**纯逻辑**：SSE 解析、请求体拼装、凭据名挑选。
 * 网络与登录在 [AiLogin] / [AiChat]，这样可以单测「回包怎么拼」而不碰真服务器。
 *
 * ## 协议要点（来自工作区 `协议文档/05-河南工业大学教务图书馆AI协议.md` 与 qqbot 的实现）
 * - 登录走学校统一身份认证（CAS `mapp.haut.edu.cn`），`service` 指向
 *   `chat.haut.edu.cn/console/api/auth/cas/callback`，其中 `current` 是
 *   **Base64(URL 编码后的目标页)**；
 * - Dify 接口：`POST /v1/chat-messages`，`Authorization: Bearer <JWT>`；
 * - 回包是 **SSE**：`data: {"event":"message","answer":"增量"}`，`answer` 是**增量**，要拼；
 * - 这个站的 Dify 应用普遍要 `inputs.text`，缺了会 400 `text is required`。
 */
object AiText {

    /** CAS 与 Dify 的地址（协议文档里有）。 */
    const val CAS_HOST = "https://mapp.haut.edu.cn"
    const val AI_HOST = "https://chat.haut.edu.cn"
    const val CALLBACK = AI_HOST + "/console/api/auth/cas/callback"
    const val TARGET_PAGE = AI_HOST + "/ai-capability-center"
    const val CHAT_PATH = "/api/chat-messages"

    /** 工大 AI 主应用的 X-App-Code（2026-11-30 用户给的聊天地址 /chat/8CwKb6wDWZvP5NzQ 末段）。 */
    const val APP_CODE = "8CwKb6wDWZvP5NzQ"

    /**
     * 从一条落点 URL 里抠出站点默认应用码（`/chat/<code>` 那一段）。
     *
     * 真相源是站点的 301：`GET {AI}/` → `301 → {AI}/chat/<code>`（2026-12-01 实测）。
     * **不要拿 `/console/api/apps` 列表的第一项**：那是另一个应用，
     * 用它换票会让 `chat-messages` 回 400（票绑错应用）。认不出就回空串，由调用方退回 [APP_CODE]。
     */
    fun appCodeOfUrl(url: String): String =
        Regex("/chat/([A-Za-z0-9_\\-]{4,})").find(url)?.groupValues?.get(1).orEmpty()

    /** webvpn 的 CAS 服务地址：先登它才会种域级 TGC（2026-11-30 实测，缺这一步 chat 的票拿不到）。 */
    const val WEBVPN_SERVICE = "https://webvpn.haut.edu.cn/rump_frontend/loginFromCas/"

    /**
     * **从服务端历史里还原「用户原本问的那句」**（2026-12-01 真机/模拟器都看到）。
     *
     * 我们发给 Dify 的 `query` 是「系统提示词 + `[用户问题]` + 用户那句话」——
     * 因为那样模型才拿得到工具名单。代价是：服务端历史里存的也是整段，
     * 恢复会话时会把**提示词**当成人说的话显示出来（用户看到一整页工具清单）。
     *
     * 这里按最后一个 `[用户问题]` 标记切一刀；没有标记（老数据 / 别的客户端写的）就原样返回，
     * 不猜、不删。
     */
    fun questionOf(raw: String, marker: String = "[用户问题]"): String =
        raw.substringAfterLast(marker, raw).trim()

    /**
     * **上传前把文件名消毒**（2026-12-01 真机 debug 包：`HTTP 400 invalid_param /
     * "Filename contains invalid characters"`）。
     *
     * 根因：文件名直接用了 `Uri.lastPathSegment`，SAF 给的是 `primary:Download/a.png`、
     * `image:1234`、`msf:1000` 这类**带冒号**的内部 ID —— 服务端只接受「普通文件名」。
     *
     * 规则：取最后一段 → 去掉 `:` `/` `\` 与控制字符 → 压掉多余空白 → 太长截断；
     * 丢了扩展名就补一个 `.bin`；全空就叫 `upload-<时间戳>`。**绝不返回空串**。
     */
    fun safeFileName(raw: String, fallbackExt: String = "bin"): String {
        var name = (raw.substringAfterLast('/').substringAfterLast('\\')).trim()
        name = name.map { ch -> if (ch.isISOControl() || ch in ":/\\*?\"<>|") '_' else ch }.joinToString("")
        name = name.replace(Regex("\\s{2,}"), " ").trim().trimStart('.')
        if (name.length > 80) {
            val ext = name.substringAfterLast('.', "")
            val base = name.substringBeforeLast('.')
            name = base.take(70) + (if (ext.isBlank()) "" else "." + ext.take(8))
        }
        if (name.isBlank()) name = "upload-" + System.currentTimeMillis()
        if (!name.contains('.')) name = "$name.$fallbackExt"
        return name
    }

    /**
     * **只把 chat 域该带的 Cookie 发过去**（2026-12-01 真机 debug 包查出来的）。
     *
     * 登录时我们用的是同一个内存 Cookie 罐，`jar.header()` 会把 CAS 的
     * `CASTGC / JSESSIONID / my_client_ticket / CASPRIVACY` 也拼进去，于是每一条
     * `chat.haut.edu.cn` 的请求都带着「另一个域的登录票据」。学校的 WAF 对
     * `POST /api/chat-messages` 直接回 `waf拦截` 页 —— 该带的票不带、不该带的带一堆，
     * 这正是最容易被风控判成重放/伪造的形态。
     *
     * 这里只留 chat 侧真正有用的（名字里带 token 的），其余一律不发。认不出就回空串
     * （宁可少带 Cookie：票在 Authorization 头里，Cookie 只是兼容用）。
     */
    fun chatCookieOf(cookieHeader: String): String =
        cookieHeader.split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { kv ->
                val name = kv.substringBefore('=').trim().lowercase()
                (name.contains("token") || name.contains("session")) &&
                    !name.contains("castgc") && !name.contains("jsessionid") && !name.contains("client_ticket")
            }
            .joinToString("; ")

    /**
     * **精简版提示词**：WAF 拦下来之后的重试用它。
     *
     * 只保留「用户那句话」与一行工具名，去掉长例子与说明 —— 请求体从 ~15 KB 掉到 ~1 KB。
     * 这不是万能药（真机上 WAF 是按客户端指纹拦的也可能），但**成本只有一次重试**，
     * 而且缩小请求体对任何「内容型」风控都有用。
     */
    fun slimQuery(fullQuery: String, marker: String = "[用户问题]"): String {
        val q = questionOf(fullQuery, marker)
        val tools = Regex("- ([a-z]+\\.[a-zA-Z.]+)").findAll(fullQuery).map { it.groupValues[1] }
            .distinct().take(12).joinToString("、")
        return "你是HAUT。可用工具（只能调这些）：" + tools + "\n" +
            "需要数据就按 ```tool {\"tool\":\"名字\",\"args\":{}} ``` 单独给一个调用块。\n" +
            "\n[用户问题]\n" + q
    }

    /**
     * **把回答洗成人话再显示**（2026-12-01 用户反馈：气泡里出现 `**加粗**` 和 ```` ```tool ```` 块）。
     *
     * 聊天接口回来的是 Markdown 风格文本，我们的气泡是纯文本，于是：
     * - `**粗**` 会原样显示成星号 → 去掉成对的 `**`；
     * - ```` ```tool {…} ```` 是给我们看的「工具调用指令」，不该念给用户 → 整段删掉；
     * - 行内 `code` 的反引号去掉。
     *
     * 只做这三件事（**不猜**别的语法）：规则越少越不会把正文吃坏。
     */
    // ── 预编译正则（2026-12-01 算法优化）──
    // 这些原来写在 `plainAnswer` 里：每次生成回答、每帧都可能调用一次，
    // 每次都重新编译一遍正则既费 CPU 又费 GC。提到常量后只在类初始化时编译一次。
    private val RE_TOOL_BLOCK = Regex("```tool[\\s\\S]*?```")
    private val RE_FENCE_LANG = Regex("```[a-zA-Z]*\\n?")
    private val RE_FENCE = Regex("```")
    private val RE_STYLE = Regex("(?is)<style[^>]*>.*?</style>")
    private val RE_SCRIPT = Regex("(?is)<script[^>]*>.*?</script>")
    private val RE_BODY_TAG = Regex("(?i)<(div|span|img|table|ul|li|h[1-6]|a|p)\\b[^>]{0,300}>")
    private val RE_ANY_TAG = Regex("<[a-zA-Z][^>]{0,300}>")
    private val RE_TAG = Regex("(?s)<[^>]{1,400}>")
    private val RE_CSS_LINE = Regex("^[a-z-]+\\s*:\\s*[^;{}]{0,90};?$")
    private val RE_HEADING_MARK = Regex("(?m)^#{1,6}\\s+")

    fun plainAnswer(raw: String): String {
        var t = raw
        // ① 工具调用块：```tool … ```（可能有多段）
        t = RE_TOOL_BLOCK.replace(t, "")
        // ② 其它代码围栏：留着里面的内容，只去掉围栏那两行
        t = RE_FENCE_LANG.replace(t, "")
        t = RE_FENCE.replace(t, "")
        // ③ **HTML / CSS 洪水**（2026-12-01 用户截图：气泡里整段 `<div style="…">` 和 CSS 声明）。
        //    模型把网页源码（多半来自联网检索）粘进回答，界面是纯文本，于是满屏标签。
        //    先把 style/script 整块删掉，再从第一处「正文标签」起把尾巴剪掉（源码通常粘在末尾）。
        t = RE_STYLE.replace(t, "")
        t = RE_SCRIPT.replace(t, "")
        val cutAt = RE_BODY_TAG.find(t)?.range?.first ?: -1
        if (cutAt > 0) {
            val tail = t.substring(cutAt)
            // 只有「尾巴里标签不少」才当源码剪掉 —— 正常回答偶尔提到 `<div>` 不会被误伤
            val tags = RE_ANY_TAG.findAll(tail).count()
            if (tags >= 3) t = t.take(cutAt).trimEnd() + "\n（后面的网页源码已隐藏）"
        }
        // ④ 剩下的零星标签、HTML 实体
        t = RE_TAG.replace(t, "")
        t = t.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        // ⑤ 只剩 CSS 声明的那种行（`color: #666;`、`font-size: 11px;`）
        t = t.lines().filterNot { RE_CSS_LINE.matches(it.trim()) }.joinToString("\n")
        // ⑥ 成对的 **、行内反引号、行首的 # 标题记号（保留文字）
        t = t.replace("**", "")
        t = t.replace("`", "")
        t = RE_HEADING_MARK.replace(t, "")
        // **不再把多个空格压成一个**（2026-12-01）：模型常把代码用 4 空格缩进写出来，
        // 压平之后 Python 的缩进全没了，代码看着能跑其实跑不了。缩进原样留着。
        t = t.replace(Regex("\\n{3,}"), "\n\n").trim()
        // ⑦ 再长也有限度（一条气泡撑满整屏时，用户既看不见输入框也没法滚）
        return if (t.length <= MAX_ANSWER_CHARS) t
        else t.take(MAX_ANSWER_CHARS) + "\n…（内容太长，已截断）"
    }

    /**
     * **朗读前再洗一遍**（2026-12-01 用户要求「朗读功能继续完善」）。
     *
     * 系统 TTS 会把 `**`、`#`、反引号、URL、HTML 实体逐个念出来（「星号星号」），
     * 所以念之前先：
     * 1. 去掉代码块（念代码没意义，还会卡顿）→ 换成「这里有一段代码，共 N 行」；
     * 2. 去掉 Markdown 记号与链接（`[文字](url)` 只念文字）；
     * 3. 把 URL、多余空白压掉。
     */
    fun speakable(raw: String): String {
        var t = Regex("```[\\s\\S]*?```").replace(raw) { m ->
            " 这里有一段代码，共 " + m.value.lines().size + " 行 "
        }
        // **网页源码/整段 CSS 不念**（2026-12-03 用户图 13：朗读把 `<div style=…` 与 CSS 一起念了）
        t = com.haut.assistant.ai.HtmlClean.forSpeech(t)
        t = Regex("\\[([^\\]]*)]\\([^)]*\\)").replace(t, "$1")
        t = t.replace(Regex("(?i)https?://\\S+"), " 链接 ")
        t = t.replace(Regex("#{1,6}\\s*"), "")
        t = t.replace("**", "").replace("`", "").replace("~~", "")
        // 行内代码/网址残留的尖括号（短标签），长的已经被 HtmlClean 整段吃掉
        t = t.replace(Regex("<[^>]{1,200}>"), "")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * **流式回答那一屏用的文本**（2026-12-03）。
     *
     * 流式期间每 16ms 揭示一次，不可能每次都跑一遍 `plainAnswer`（正则太重）。
     * 但**也不能原样显示**：用户截图里气泡正中间就是 `**限制说明**` 和 `<div style="…`。
     * 所以这里只做两件便宜事：像源码就先走 [HtmlClean]（有 `<` 或 `{` 才跑），再去掉
     * Markdown 的 `**` 与反引号。答案落定之后统一由 `MarkdownText` 重新排。
     */
    fun streamDisplay(raw: String): String {
        if (raw.isBlank()) return raw
        var t = if (raw.contains('<') || (raw.contains('{') && raw.contains(':'))) {
            runCatching { com.haut.assistant.ai.HtmlClean.clean(raw) }.getOrDefault(raw)
        } else raw
        t = t.replace("**", "").replace("`", "").replace("~~", "")
        return t
    }

    /** 回答里看起来像「文件」的几段（给文件卡片用；认不出就回空表，不猜）。 */
    /**
     * 回答里「要渲染成文件卡片」的路径（2026-12-01 用户要求：**只有完整路径才出卡片**）。
     *
     * 为什么不再收裸文件名：模型列举协议文档、说「请打开 note.txt」这类句子时，
     * 裸名字会被当成文件渲染成卡片，点开又提示"找不到"（截图里 `03-闪动校园协议.md` 就是）。
     * 现在只认两种：
     * - 绝对路径：`/sdcard/Download/a.mp3`
     * - 带目录的相对路径：`hautws/a.mp3`、`素材/图/1.jpg`
     */
    /**
     * 回答里「要渲染成文件卡片」的路径（2026-12-02 收紧 + 放宽各一处）。
     *
     * ## 以前的两个毛病
     * - **漏**：模型写「已保存到 note.txt」这种**裸文件名**（没有目录），一张卡片都不出；
     * - **误**：代码里的 `gen_js.py`、配置里的 `a/b` 这类也冒出卡片，点开是空的。
     *
     * ## 现在的规则
     * 1. 绝对路径（`/sdcard/...`）与带目录的相对路径（`素材/图/1.jpg`）**直接收**；
     * 2. 裸文件名**只有在前面 30 个字里出现过「保存到 / 写入 / 文件 / 路径 / 打开 / 导出 …」时才收** ——
     *    这就是「它真的在说一个文件」与「它只是写了个带后缀的标识符」的分界；
     * 3. 最多 6 个，重复只留一次。
     */
    fun filesIn(text: String): List<String> {
        val out = LinkedHashSet<String>()
        // ① 绝对路径 / 带目录的相对路径
        val withDir = Regex(
            "(/[^\\s，。；、）)】\\]\"'`]+|(?:[\\w\\u4e00-\\u9fa5.-]+/){1,}[\\w\\u4e00-\\u9fa5.-]+)" +
                "\\.(?:txt|md|json|js|ts|kt|java|py|html|css|xml|zip|apk|pdf|docx?|xlsx?|pptx?|csv|png|jpe?g|mp4|mp3|flac|wav|m4a|log)"
        )
        for (m in withDir.findAll(text)) {
            // URL 里的 `/x.txt` 不是文件卡片（2026-12-02）
            if (isUrlTail(text, m.range.first)) continue
            val tok = cleanToken(m.value)
            if (tok == null) continue
            out.add(tok)
            if (out.size >= 6) return out.toList()
        }
        // ② 裸文件名：必须被「文件类动词」带着出现（见上面的第 2 条）
        val bare = Regex(
            "([\\w\\u4e00-\\u9fa5-]{1,60}\\.(?:txt|md|json|js|ts|kt|java|py|html|css|xml|zip|apk|pdf|docx?|xlsx?|pptx?|csv|png|jpe?g|mp4|mp3|flac|wav|m4a|log))" +
                "(?![\\w.])"
        )
        for (m in bare.findAll(text)) {
            val start = m.range.first
            // 前面紧挨着 `/` 的，说明它只是某条路径的尾巴（已经在①里收过）
            if (start > 0 && (text[start - 1] == '/' || text[start - 1] == '\\')) continue
            val before = text.substring(maxOf(0, start - 30), start)
            if (FILE_HINTS.none { before.contains(it) }) continue
            val tok = cleanToken(m.value) ?: continue
            out.add(tok)
            if (out.size >= 6) break
        }
        return out.toList()
    }

    /** 这个位置前面紧挨着 `http:` / `https:` 吗（URL 里的路径尾巴）。 */
    private fun isUrlTail(text: String, start: Int): Boolean {
        val from = maxOf(0, start - 8)
        val before = text.substring(from, start)
        return before.endsWith("http:") || before.endsWith("https:") || before.endsWith("//")
    }

    /** 去掉尾部标点、挡掉太短/太长/网址；不合格回 null。 */
    private fun cleanToken(raw: String): String? {
        val tok = raw.trim().trimEnd('.', ',', '，', '。', '）', ')', '、', '；', ';')
        if (tok.length < 4 || tok.length > 240) return null
        if (tok.startsWith("http")) return null
        return tok
    }

    /** 「这句话在说一个文件」的动词/名词（裸文件名要靠它们确认）。 */
    private val FILE_HINTS = listOf(
        "保存到", "存到", "存入", "写入", "写到", "导出到", "下载到", "生成", "创建",
        "文件", "路径", "打开", "改名", "重命名", "移到", "复制到"
    )

    /** 一条回答最多显示多少字（约 60 行长文；超出截断并说明）。 */
    const val MAX_ANSWER_CHARS = 4000


    /** 从一条落点 URL 里抠 console 票（?access_token=eyJ…）。 */
    /** 日志里打 URL 前先抹掉票（2026-11-30）。 */
    fun maskUrl(url: String, keep: Int = 120): String =
        Regex("(?i)(access_token|token|ticket|code)=([^&]+)").replace(url) { m -> m.groupValues[1] + "=***" }.take(keep)

    fun tokenFromUrl(url: String): String =
        Regex("[?&]access_token=([A-Za-z0-9_.\\-]+)").find(url)?.groupValues?.get(1) ?: ""

    /** 登 webvpn 用的 CAS 入口。 */
    fun webvpnLoginUrl(): String =
        AI_HOST.replace(AI_HOST, "https://mapp.haut.edu.cn") + "/cas/login?service=" +
            java.net.URLEncoder.encode(WEBVPN_SERVICE, "UTF-8")

    /** 换 Web 票：/api/passport?access_token=<console>&user_id=<id>。 */
    const val PASSPORT_PATH = "/api/passport"

    /** 会话列表（2026-12-01 电脑端实测 200）：GET /api/conversations?limit=100&pinned=false。 */
    /** Console 侧的应用列表（用来动态取 app_code）：GET /console/api/apps?page=1&limit=30。 */
    const val APPS_PATH = "/console/api/apps"

    const val CONVERSATIONS_PATH = "/api/conversations"

    /** 某个会话的历史消息：GET /api/messages?conversation_id=…&limit=20。 */
    const val MESSAGES_PATH = "/api/messages"

    /** Console 侧接口（拿 user_id / 应用信息）。 */
    const val PROFILE_PATH = "/console/api/account/profile"

    /** 一次 SSE 事件。 */
    /**
     * 一条 SSE 事件。
     *
     * 2026-12-01 加后四个字段：Dify 的 **`agent_thought`** 事件里带着模型的思考与工具调用，
     * 以前整条被丢掉（所以界面上"没有深度思考的内容"）。现在把它们接出来：
     * - [thought]：模型的思考文字；
     * - [tool] / [toolInput]：它要调的工具与参数；
     * - [observation]：工具返回了什么。
     */
    data class SseEvent(
        val event: String,
        val answer: String,
        val conversationId: String,
        val raw: String,
        val thought: String = "",
        val tool: String = "",
        val toolInput: String = "",
        val observation: String = "",
        /** 工作流节点名（`node_started/node_finished` 的 `data.title`，例：代码执行 / 用户范围限制）。 */
        val node: String = ""
    )

    /**
     * 目标页的百分号编码：照 Python `quote(target, safe="/")` / QQBot 的写法。
     *
     * 只放行字母数字与 `-_.~/`，其余（`:` 也包括）一律 %XX、UTF-8 逐字节。
     * **不能用 `URLEncoder` 代替**：那是表单编码，空格变 `+`、语义不同。
     */
    fun quoteTarget(target: String): String {
        val sb = StringBuilder()
        for (ch in target) {
            val c = ch.code
            if (c < 128 && (ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~' || ch == '/')) {
                sb.append(ch)
            } else {
                for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
                    val v = b.toInt() and 0xFF
                    sb.append('%').append(HEX[v shr 4]).append(HEX[v and 0x0F])
                }
            }
        }
        return sb.toString()
    }

    /** `current` = Base64(quoteTarget(目标页))。**它就是 Base64 的原文，不许再编码一次**（见 [loginUrl]）。 */
    fun currentOf(target: String = TARGET_PAGE): String =
        java.util.Base64.getEncoder().encodeToString(quoteTarget(target).toByteArray(Charsets.UTF_8))

    /** 交给 CAS 的 service 原文：`{callback}?current={b64}`。 */
    fun callbackService(target: String = TARGET_PAGE): String = CALLBACK + "?current=" + currentOf(target)

    /**
     * 登录地址：`{CAS}/cas/login?service=<encode(service 原文)>`。
     *
     * ## 这里踩过一个把手机端卡了整整一版的坑（2026-12-01 定位，已复现）
     * 老写法是「`current` 先 `URLEncoder.encode` 一次，再把整条 service 编码一次」，
     * 于是 `current` 里的 `=`（Base64 的填充）变成 `%3D`、`+` 变 `%2B`。
     * CAS 认这张票，但 **Dify 的 callback 会先 302 跳回 `/cas/login?service=…/callback`（不认票）**，
     * 第二跳 CAS 再发一张不带 `current` 的票，callback 拿 `current=None` 去解码 ⇒
     * `{"message":"Internal Server Error","code":"unknown","status":500}`。
     *
     * 电脑上 Node / curl / QQBot 之所以一直是 200，是因为它们**只编码一次**：
     * ```
     * cur     = base64(quote(target, safe="/"))       ← 原样插进 service
     * service = CALLBACK + "?current=" + cur          ← 不预先编码
     * url     = CAS + "/cas/login?service=" + quote(service, safe="")
     * ```
     * 所以这里只保留一次编码，且只编码整条 service。
     */
    fun loginUrl(target: String = TARGET_PAGE): String =
        CAS_HOST + "/cas/login?service=" + java.net.URLEncoder.encode(callbackService(target), "UTF-8")

    private val HEX = "0123456789ABCDEF".toCharArray()

    /** 从 Dify 的 JSON 错误体里抠一句人话（认不出就回原文前 80 字，不编）。 */
    fun jsonMessageOf(body: String): String {
        val t = body.trim()
        if (t.isEmpty()) return ""
        val m = Regex("\"message\"\\s*:\\s*\"([^\"]*)\"").find(t)?.groupValues?.get(1)
        if (!m.isNullOrBlank()) return m
        return t.replace(Regex("\\s+"), " ").take(80)
    }

    /**
     * 发消息的请求体。
     *
     * @param inputs 额外输入；这个站的 Dify 应用要 `text`，缺了会 400，所以默认补一条
     */
    fun chatBody(
        query: String,
        conversationId: String = "",
        inputs: Map<String, String> = emptyMap(),
        fileIds: List<String> = emptyList(),
        /**
         * 与 [fileIds] 一一对应的文件名（2026-12-02）。
         *
         * 为什么需要它：Dify 的 `files[]` 里 **`type` 要按真实类型给**（图片给 `image`、
         * 其它给 `document`），而我们手里只有 id。以前一律写 `document`，图片被当成文档，
         * 上游解不出来就会回 `Invalid upload file id`（用户截图里的 400 就是这条）。
         */
        fileNames: List<String> = emptyList(),
        /** 上一轮回答的 message_id（2026-12-03）；空串 = 新会话，写 null。 */
        parentMessageId: String = ""
    ): String {
        val o = org.json.JSONObject()
        // 流式：首字出来得快，长回答不用等整段
        o.put("response_mode", "streaming")
        o.put("conversation_id", conversationId)
        o.put("query", query)
        val inp = org.json.JSONObject()
        for ((k, v) in inputs) inp.put(k, v)
        // 2026-11-30 实测：主应用的表单只有一个 online（是/否）；
        // 传了 inputs.text 反而会让它的代码节点拆错东西（400 "not enough values to unpack"）。
        if (!inp.has("online")) inp.put("online", "否")
        // 学校网关自己加的字段：不带会 500（实测）
        o.put("teaching_task_ids", "")
        // 浏览器抓包里还有这一条（2026-12-01 协议验证时对照过）：新会话传 null；
        // 续聊时传上一轮的 message_id（2026-12-03）。
        o.put(
            "parent_message_id",
            if (parentMessageId.isBlank()) org.json.JSONObject.NULL else parentMessageId
        )
        o.put("inputs", inp)
        // 上传过的文件：Dify 要的是 `type/transfer_method/url`，url 填 file_id
        // （2026-12-02）**两个键都写**：新版 Dify 认 `upload_file_id`，学校那台 fork 认 `url`；
        // 只写一个时另一头会回 `Invalid upload file id`。
        val files = org.json.JSONArray()
        for ((i, id) in fileIds.withIndex()) {
            val name = fileNames.getOrElse(i) { "" }
            val isImage = looksLikeImageName(name)
            files.put(
                org.json.JSONObject().apply {
                    put("type", if (isImage) "image" else "document")
                    put("transfer_method", "local_file")
                    put("upload_file_id", id)
                    put("url", id)
                }
            )
        }
        o.put("files", files)
        return o.toString()
    }

    /** 扩展名是不是图片（决定 `files[].type`）。 */
    fun looksLikeImageName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")
    }

    /**
     * 解析一行 SSE。
     *
     * - `data: {...}` → 取 JSON；
     * - `data: [DONE]` 或空行 → 回 null（不是错误，流结束的标记而已）；
     * - 非 `data:` 开头（`event:` / 注释 / 心跳）也回 null。
     */
    fun parseLine(line: String): SseEvent? {
        // 2026-12-02：BOM / CR / 前后空白都吃掉（有的网关会给带 BOM 的首行）
        val t = line.trim().trimStart('\uFEFF')
        if (t.isEmpty() || !t.startsWith("data:")) return null
        val payload = t.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        val o = runCatching { org.json.JSONObject(payload) }.getOrNull() ?: return null
        val event = o.optString("event")
        // 增量：message 与 agent_message 都是这个形状
        val answer = o.optString("answer")
        val conv = o.optString("conversation_id")
        // 深度思考（Dify: agent_thought；有些部署叫 reasoning_content / thought）
        val thought = o.optString("thought")
            .ifBlank { o.optString("reasoning_content") }
            .ifBlank { o.optString("reasoning") }
        val tool = o.optString("tool")
        val toolInput = o.optString("tool_input")
        val obs = o.optString("observation")
        // 工作流节点的标题（node_started / node_finished 的 data.title）——2026-12-01 实测这台服务器发的就是它
        val node = o.optJSONObject("data")?.optString("title").orEmpty()
        if (event.isEmpty() && answer.isEmpty() && conv.isEmpty() && thought.isEmpty() &&
            tool.isEmpty() && obs.isEmpty() && node.isEmpty()
        ) return null
        return SseEvent(event, answer, conv, payload, thought, tool, toolInput, obs, node)
    }

    /**
     * 从一条 `event: error` 的原始 JSON 里挑出**给人看的那句话**（2026-12-02）。
     *
     * 认 `message` / `msg` / `error`；都挑不到就把原文截短（**不编**「未知错误」，
     * 那会让用户没法据此搜原因）。
     */
    fun errorMessageOf(raw: String): String {
        val o = runCatching { org.json.JSONObject(raw) }.getOrNull()
            ?: return raw.trim()
        for (k in listOf("message", "msg", "error", "detail")) {
            val v = o.optString(k).trim()
            if (v.isNotBlank()) return v
        }
        val data = o.optJSONObject("data")
        if (data != null) {
            for (k in listOf("message", "msg", "error")) {
                val v = data.optString(k).trim()
                if (v.isNotBlank()) return v
            }
        }
        return raw.trim()
    }

    /** 把一串事件拼成完整回答（**增量拼接**，不是覆盖）。 */
    fun accumulate(events: List<SseEvent>): String {
        val sb = StringBuilder()
        for (e in events) sb.append(e.answer)
        return sb.toString()
    }

    /** 会话 id：取最后一个非空的（第一条事件里就有，后面重复给）。 */
    fun conversationOf(events: List<SseEvent>): String {
        for (e in events.asReversed()) if (e.conversationId.isNotBlank()) return e.conversationId
        return ""
    }

    /**
     * 从回包的 JSON 里挑令牌：`access_token` / `token` / `data.token` 都认。
     *
     * 一条都没挑到就回空 —— 调用方据此说「登录好像通了但没拿到凭据」，不假装成功。
     */
    fun tokenOf(json: String): String {
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return ""
        for (k in listOf("access_token", "token", "accessToken")) {
            val v = o.optString(k)
            if (v.isNotBlank()) return v
        }
        val data = o.optJSONObject("data")
        if (data != null) {
            for (k in listOf("access_token", "token", "accessToken")) {
                val v = data.optString(k)
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    /**
     * 从 Cookie 里挑令牌：名字带 `token`（不区分大小写）的那个值。
     *
     * qqbot 那边同样是「两种都收、收到哪种用哪种」——Dify 不同版本放的位置不一样。
     */
    fun tokenFromCookies(cookieHeader: String): String {
        for (part in cookieHeader.split(";")) {
            val kv = part.trim()
            val i = kv.indexOf('=')
            if (i <= 0) continue
            val name = kv.substring(0, i).trim().lowercase()
            if (name.contains("token")) {
                val v = kv.substring(i + 1).trim()
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    /** 把 CAS 页面里的隐藏域抠出来（`username`/`lt`/`execution`/`_eventId`）。 */
    fun hiddenFields(html: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        // 2026-11-30 实测：CAS 的 input 属性顺序不固定（value 可能写在 name 前面），
        // 老写法要求 name 在前，于是 execution 抓不到 → 提交被拒、回登录页。
        val tagRe = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)
        val nameRe = Regex("name\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val valueRe = Regex("value\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        for (tag in tagRe.findAll(html)) {
            val k = nameRe.find(tag.value)?.groupValues?.get(1)?.trim().orEmpty()
            if (k.isEmpty() || out.containsKey(k)) continue
            out[k] = valueRe.find(tag.value)?.groupValues?.get(1) ?: ""
        }
        return out
    }

    /** 表单提交地址（<form action>）；没有就回 null，调用方退回入口 URL。 */
    fun formAction(html: String): String? =
        Regex("<form\\b[^>]*action\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.replace("&amp;", "&")?.trim()
            ?.takeIf { it.isNotEmpty() }

    /**
     * **把本机前几轮对话压成一段「上文」，随问题一起发过去**（2026-12-04）。
     *
     * ## 为什么需要它
     * 服务端的上下文只认 `conversation_id`。有两种情况这个 id 我们拿不到：
     * ① 从某条消息「另开一条」（本地 key 形如 `fork-…`，服务端没有这条会话）；
     * ② 服务端把会话删了 / 票换了人，旧 id 读不到。
     * 这时模型对前文一无所知，用户看到的就是「上下文丢了」。
     *
     * 把最近几轮原文截短塞进 query，模型至少知道刚才聊了什么；等这一轮回来拿到真 id，
     * 后面的轮次就恢复走服务端记忆（本机这份只在「第一次」用，不会一直重复膨胀）。
     *
     * @param turns 已按时间排好的 (谁, 文本)，只取最后 [maxTurns] 条
     * @return 空串表示没什么可带的（新会话第一条）
     */
    fun contextBlock(
        turns: List<Pair<String, String>>,
        maxTurns: Int = 6,
        maxChars: Int = 1_200
    ): String {
        val picked = turns.takeLast(maxTurns).filter { it.second.isNotBlank() }
        if (picked.size < 2) return ""
        val sb = StringBuilder("【上文（本机记录，供你接着聊）】")
        for ((who, text) in picked) {
            val t = text.replace(Regex("\\s+"), " ").trim()
            if (t.isEmpty()) continue
            val cut = if (t.length <= 200) t else t.take(200) + "…"
            sb.append("\n").append(if (who == "你") "用户：" else "助手：").append(cut)
            if (sb.length >= maxChars) break
        }
        sb.append("\n【上文到此；下面这句是用户现在问的】")
        return sb.toString()
    }

    /** 这页是不是登录页（判断密码错 / 会话过期用）。 */
    fun looksLikeLoginPage(html: String): Boolean {
        val t = html.lowercase()
        return t.contains("name=\"execution\"") || t.contains("name='execution'") ||
            t.contains("统一身份认证") || t.contains("cas/login")
    }

    /** 登录失败时页面上那句话（认不出回空，不编）。 */
    fun errorTextOf(html: String): String {
        val m = Regex("(?is)<div[^>]*class=\"[^\"]*(?:error|alert|msg)[^\"]*\"[^>]*>(.*?)</div>")
            .find(html)?.groupValues?.get(1)
            ?: return ""
        return m.replace(Regex("<[^>]+>"), "").trim().take(80)
    }
}
