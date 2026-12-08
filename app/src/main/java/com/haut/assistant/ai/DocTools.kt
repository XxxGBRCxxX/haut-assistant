package com.haut.assistant.ai

import android.content.Context

/**
 * **协议文档库 + 平台凭据**（2026-12-01 用户要求「给 AI 加全平台协议文档 + 账号 cookie 工具」）。
 *
 * ## 协议文档从哪来
 * 工程根目录 `协议文档/` 里那 11 份（教务/图书馆/AI、学习通、闪动、完美校园、胖乖、狐友…）
 * **原样打进 APK 的 `assets/protocol/`**。AI 通过 `doc.list / doc.search / doc.read` 现查现用 ——
 * 不用把上千行塞进提示词（那样既贵又容易截断）。
 *
 * ## 凭据工具（`cookie.*`）
 * 只**汇总本机已经存着**的登录态，不新抓、不猜：
 * | 平台 | 来源 |
 * |---|---|
 * | `ai_web` / `ai_console` / `ai_webvpn` | `Prefs.aiWebToken` / `aiConsoleToken` / `aiWebVpnCookie` |
 * | `lib_opac` / `lib_wslib` | `LibSession.cookies(...)`（图书馆书目系统 / 智慧空间） |
 * | `wanxiao` | `Prefs.wanxiaoSid` + 房间校验串（宿舍水电） |
 * | `shandong` | `Prefs.shandongSatoken`（闪动） |
 *
 * **默认打码**（只露前 6 位与长度），要明文必须 `raw=true` 且当前授权不是「不允许」。
 * 这是故意的：模型随时可能把凭据写进回答里，打码能挡住绝大多数误泄。
 */
object DocTools {

    /** 文档目录（assets 下）。 */
    private const val DIR = "protocol"

    /** 列出 assets 里的文档文件名。 */
    fun docs(ctx: Context): List<String> = runCatching {
        (ctx.assets.list(DIR) ?: emptyArray()).filter { it.endsWith(".md") }.sorted()
    }.getOrDefault(emptyList())

    fun readDoc(ctx: Context, name: String): String? = runCatching {
        ctx.assets.open("$DIR/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()

    /** `doc.list`：标题 + 行数（标题取第一行 `# …`）。 */
    fun list(ctx: Context): AgentTools.Result {
        val files = docs(ctx)
        if (files.isEmpty()) return AgentTools.Result(false, "安装包里没有协议文档（assets/protocol 是空的）")
        val sb = StringBuilder("共有 " + files.size + " 份协议文档：\n")
        for (f in files) {
            val text = readDoc(ctx, f).orEmpty()
            val title = text.lineSequence().firstOrNull { it.trim().startsWith("#") }
                ?.trim()?.trimStart('#')?.trim().orEmpty()
            sb.append("· ").append(f)
            if (title.isNotBlank()) sb.append("  — ").append(title)
            sb.append("（").append(text.count { it == '\n' } + 1).append(" 行）\n")
        }
        sb.append("\n查具体内容：doc.search{q=\"CAS\"}；读某一篇：doc.read{doc=\"05-…md\"}")
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** `doc.search`：所有文档里搜关键词，回「文件:行号 那一行」（最多 [max] 条）。 */
    fun search(ctx: Context, q: String, max: Int = 20): AgentTools.Result {
        val key = q.trim()
        if (key.isEmpty()) return AgentTools.Result(false, "要搜什么？给 q")
        if (key.length < 2) return AgentTools.Result(false, "关键词太短（至少 2 个字），会搜出海量结果")
        val files = docs(ctx)
        val hits = ArrayList<String>()
        for (f in files) {
            val text = readDoc(ctx, f) ?: continue
            text.lineSequence().forEachIndexed { i, line ->
                if (hits.size < max && line.contains(key, ignoreCase = true)) {
                    hits.add(f + ":" + (i + 1) + "  " + line.trim().take(140))
                }
            }
            if (hits.size >= max) break
        }
        if (hits.isEmpty()) return AgentTools.Result(true, "协议文档里没有含「$key」的内容")
        return AgentTools.Result(true, "找到 " + hits.size + " 处（关键词：$key）：\n" + hits.joinToString("\n"))
    }

    /** `doc.read`：读某一篇的一段（默认从第 1 行起 200 行，最多 400 行）。 */
    fun read(ctx: Context, name: String, from: Int = 1, lines: Int = 200): AgentTools.Result {
        val target = name.trim().ifBlank {
            return AgentTools.Result(false, "要读哪一篇？先 doc.list 看清单")
        }
        val files = docs(ctx)
        val hit = files.firstOrNull { it == target }
            ?: files.firstOrNull { it.contains(target, ignoreCase = true) }
            ?: return AgentTools.Result(
                false,
                "没有「" + target + "」这篇。现有：" + files.joinToString("、")
            )
        val text = readDoc(ctx, hit) ?: return AgentTools.Result(false, "读不到 " + hit)
        val all = text.split("\n")
        val start = (from - 1).coerceIn(0, maxOf(0, all.size - 1))
        val take = lines.coerceIn(20, 400)
        val slice = all.drop(start).take(take)
        val head = "《" + hit + "》第 " + (start + 1) + "–" + (start + slice.size) + " 行 / 共 " + all.size + " 行：\n"
        val tail = if (start + slice.size < all.size) "\n（后面还有 " + (all.size - start - slice.size) + " 行，用 from=… 继续读）" else ""
        return AgentTools.Result(true, head + slice.joinToString("\n") + tail)
    }

    // ───────────────────────── 平台凭据 ─────────────────────────

    /** 打码：`eyJhbGciOi…(236 字)`。 */
    fun mask(v: String): String {
        val t = v.trim()
        if (t.isEmpty()) return "（空）"
        if (t.length <= 10) return t.take(2) + "****（" + t.length + " 字）"
        return t.take(6) + "…（" + t.length + " 字）"
    }

    /**
     * `cookie.list`：本机存着哪些平台的登录态（**默认打码**）。
     */
    fun listCookies(ctx: Context): AgentTools.Result {
        val id = com.haut.assistant.data.prefs.Prefs.curAccountId(ctx)
        val rows = ArrayList<Triple<String, String, String>>()   // 平台 / 说明 / 值
        fun add(p: String, note: String, v: String) {
            if (v.isNotBlank()) rows.add(Triple(p, note, v))
        }
        val p = com.haut.assistant.data.prefs.Prefs
        add("ai_web", "工大 AI 的 Web 票", p.aiWebToken(ctx))
        add("ai_console", "工大 AI 的 Console 票", p.aiConsoleToken(ctx))
        add("ai_webvpn", "WebVPN 网关会话", p.aiWebVpnCookie(ctx))
        add("wanxiao", "宿舍水电 sid", p.wanxiaoSid(ctx))
        add("wanxiao_room", "宿舍房间校验串", p.wanxiaoRoomVerify(ctx))
        add("shandong", "闪动校园 satoken", p.shandongSatoken(ctx))
        if (id > 0) {
            val opac = com.haut.assistant.lib.LibSession.cookies(ctx, id, com.haut.assistant.lib.LibSession.SITE_OPAC)
            if (opac.isNotEmpty()) add("lib_opac", "图书馆书目系统 Cookie", opac.joinToString("; "))
            val ws = com.haut.assistant.lib.LibSession.cookies(ctx, id, com.haut.assistant.lib.LibSession.SITE_WSLIB)
            if (ws.isNotEmpty()) add("lib_wslib", "智慧空间 Cookie", ws.joinToString("; "))
        }
        if (rows.isEmpty()) {
            return AgentTools.Result(true, "本机还没有任何平台的登录态（先去各页面登录一次）")
        }
        val sb = StringBuilder("本机存着 " + rows.size + " 份登录态（默认打码，要看明文用 cookie.get{raw=true}）：\n")
        for ((k, note, v) in rows) {
            sb.append("· ").append(k).append("（").append(note).append("）：").append(mask(v)).append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    /**
     * `cookie.get{platform, raw}`：取某个平台的凭据。
     *
     * `raw=true` 时才回明文，而且**当前授权不能是「不允许」**（`Permission.DENY` 由白名单层挡住，
     * 这里再兜一道：调用方没传权限就按打码处理）。
     */
    fun getCookie(ctx: Context, platform: String, raw: Boolean, allowRaw: Boolean): AgentTools.Result {
        val key = platform.trim().lowercase()
        if (key.isEmpty()) return AgentTools.Result(false, "要哪个平台？先 cookie.list 看清单")
        val p = com.haut.assistant.data.prefs.Prefs
        val id = p.curAccountId(ctx)
        val value = when (key) {
            "ai_web" -> p.aiWebToken(ctx)
            "ai_console" -> p.aiConsoleToken(ctx)
            "ai_webvpn", "webvpn" -> p.aiWebVpnCookie(ctx)
            "wanxiao" -> p.wanxiaoSid(ctx)
            "wanxiao_room" -> p.wanxiaoRoomVerify(ctx)
            "shandong" -> p.shandongSatoken(ctx)
            "lib_opac" -> if (id > 0)
                com.haut.assistant.lib.LibSession.cookies(ctx, id, com.haut.assistant.lib.LibSession.SITE_OPAC)
                    .joinToString("; ") else ""
            "lib_wslib" -> if (id > 0)
                com.haut.assistant.lib.LibSession.cookies(ctx, id, com.haut.assistant.lib.LibSession.SITE_WSLIB)
                    .joinToString("; ") else ""
            else -> return AgentTools.Result(
                false,
                "不认识这个平台：「" + platform + "」。可用：ai_web / ai_console / ai_webvpn / " +
                    "wanxiao / wanxiao_room / shandong / lib_opac / lib_wslib"
            )
        }
        if (value.isBlank()) return AgentTools.Result(false, key + " 现在是空的（这个平台还没登录）")
        if (!raw) {
            val hint = if (allowRaw) "要明文就说 raw=true" else "当前授权档位不允许取明文"
            return AgentTools.Result(true, key + "：" + mask(value) + "（" + hint + "）")
        }
        if (!allowRaw) {
            return AgentTools.Result(
                false,
                "当前授权是「不允许」，不能取明文。要取就在设置里把授权改成「完全信任」或「免授权」。"
            )
        }
        return AgentTools.Result(true, key + " 的明文（" + value.length + " 字）：\n" + value)
    }
}
