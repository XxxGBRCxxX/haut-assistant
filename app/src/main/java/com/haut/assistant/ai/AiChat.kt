package com.haut.assistant.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * **工大 AI 发消息**（2026-11-30）。
 *
 * ## 流式怎么读
 * Dify 回 `text/event-stream`：一行一条 `data: {...}`。这里**边读边回调**，
 * 首字出来就能显示，不用等整段回答（长回答能等十几秒，不流式的话界面像卡死）。
 *
 * ## 两条不假装
 * 1. **区分「没登录」与「回答失败」**：HTTP 401/403 说明凭据过期，
 *    要让用户重新登录；其它错误按原文报。
 * 2. 服务端给 `event: error` 时把那句 `message` 原文交出去，不统一说「回答失败」。
 */
object AiChat {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    /** 一次发送的结果。 */
    data class Result(
        /** 检索来源（上游给了才有；这台服务器目前不给） */
        val sources: List<com.haut.assistant.ai.RetrievalSources.Source> = emptyList(),
        val taskId: String = "",
        /** 这一轮回答的 message_id（2026-12-03）：下一轮当 `parent_message_id` 带上。 */
        val messageId: String = "",
        val answer: String = "",
        val conversationId: String = "",
        /** 失败原因（成功空串）。 */
        val why: String = "",
        /** 需要重新登录（凭据过期）。 */
        val needLogin: Boolean = false,
        /** 被学校网关（WAF）拦了 —— **不是**凭据问题（2026-12-01 真机 debug 包查明）。 */
        val waf: Boolean = false,
        /**
         * **用户按了「停止」**（2026-12-02）。区别于失败：这不是错误，
         * 界面要说「你叫停的」，而不是弹一条红色的失败信息。
         */
        val stopped: Boolean = false
    ) {
        val ok: Boolean get() = why.isBlank() && !stopped
    }

    /** 用户点了「停止输出」：让正在读的这条流**尽快**收尾（不是强杀线程）。 */
    @Volatile
    private var stopRequested = false

    /** 每次发新消息前清掉停止标记。 */
    fun beginStream() {
        stopRequested = false
    }

    /** 请求停止：SSE 读循环下一次检查就会结束并回 `stopped = true`。 */
    fun requestStop() {
        stopRequested = true
    }

    fun isStopRequested(): Boolean = stopRequested

    /**
     * 这个 403 的正文是不是学校网关的拦截页（2026-12-01 真机 debug 包：正文是 `<title>waf拦截</title>`）。
     *
     * 判据只认两样：出现「waf拦截」字样，或者整段是 HTML 而没有 SSE 的 `event:`。
     * 认不出就当不是-WAF（宁可多说一句「HTTP 403」，也不把 WAF 说成票过期）。
     */
    private fun isWaf(body: String): Boolean {
        if (body.isEmpty()) return false
        if (body.contains("waf拦截") || body.contains("WAF拦截", true)) return true
        return body.contains("<html", true) && !body.contains("event:")
    }

    /**
     * **上传一个文件给 Dify**（2026-11-30 用户要求「工大 AI 支持上传文件」）。
     *
     * 回 `{"id":"file-xxx"}`，这个 id 就是发消息时 `files[].url` 要填的值。
     * 失败回空串（调用方据此说「这个文件没传上去」，不假装带上去了）。
     */
    fun upload(
        token: String,
        cookieHeader: String,
        fileName: String,
        bytes: ByteArray,
        /** Console 票：**上传接口认这个**（2026-12-01 电脑端实测：填 Web 票会 401）。 */
        consoleToken: String = "",
        /** 走不走 WebVPN 网关（2026-12-01：非校园网时上传也会被 WAF 拦）。 */
        vpn: Boolean = false,
        /** 网关那份 Cookie（登录 A 步拿到 / 或整罐）。 */
        vpnCookie: String = ""
    ): String {
        if (bytes.isEmpty()) return ""
        if (token.isBlank() && cookieHeader.isBlank()) return ""
        val http = AiHttp.upload()
        // 文件名先消毒（2026-12-01：SAF 的 `primary:xxx` 会让服务端 400 invalid filename）
        val safeName = AiText.safeFileName(fileName, com.haut.assistant.files.FileSink.guessMime(fileName).substringAfterLast('/'))
        val mime = com.haut.assistant.files.FileSink.guessMime(safeName)
        val part = okhttp3.MultipartBody.Builder()
            .setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart(
                "file", safeName,
                bytes.toRequestBody(mime.toMediaType())
            )
            .build()
        val url = if (vpn) com.haut.assistant.lib.WebVpn.url("chat.haut.edu.cn", "/api/files/upload")
        else AiText.AI_HOST + "/api/files/upload"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .apply {
                // 上传接口认 console 票（/api/files/upload 走网关的 console 侧）
                // 上传认 Console 票（实测：/api/files/upload 用 Web 票会 401）
                val bearer = consoleToken.ifBlank { token }
                if (bearer.isNotBlank()) header("Authorization", "Bearer " + bearer)
                if (consoleToken.isNotBlank()) header("authorizationother", "Bearer " + token)
                val cookie = if (vpn) vpnCookie else AiText.chatCookieOf(cookieHeader)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }
            .post(part)
            .build()
        val first = runCatching {
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@use ""
                org.json.JSONObject(text).optString("id")
            }
        }.getOrDefault("")
        if (first.isNotBlank()) return first
        // 直连没成（多半也是 WAF）：有网关会话就再走一次网关（2026-12-01）
        if (!vpn && vpnCookie.isNotBlank()) {
            return upload(token, cookieHeader, safeName, bytes, consoleToken, vpn = true, vpnCookie = vpnCookie)
        }
        return ""
    }

    /**
     * 发一条消息。
     *
     * @param onDelta 每收到一段增量就回调一次（在**后台线程**，界面自己切主线程）
     */
    /**
     * 一条远端会话（2026-12-01）。
     *
     * 接口回的 `created_at` / `updated_at` 是**秒**，这里统一换算成毫秒，
     * 与本地 `Conversations.Item.atMs` 同一口径（界面上按「今天/昨天/更早」分组就靠它）。
     */
    data class RemoteConv(val id: String, val name: String, val updatedAtMs: Long)

    /**
     * 拉会话列表。失败回空表（界面据此说「没拉到」，不编造）。
     *
     * 两个头都要：[authorization] 是 Console 票、[authorizationother] 是 Web 票，与发消息那套一致。
     */
    /**
     * 探一下「这张票到底能不能用」（2026-12-01 用户要求：调试一个接口判断是否登录成功）。
     *
     * 打 `GET /console/api/account/profile`，把 **HTTP 状态码**回给界面：
     * 200 = 票有效；401 = 票无效/为空；其它照实显示。**不猜**。
     */
    fun ping(token: String, consoleToken: String): Int {
        if (consoleToken.isBlank() && token.isBlank()) return -1
        return runCatching {
            val http = AiHttp.short()
            http.newCall(
                Request.Builder().url(AiText.AI_HOST + AiText.PROFILE_PATH)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("accept", "application/json")
                    .get().build()
            ).execute().use { it.code }
        }.getOrDefault(-2)
    }

    /**
     * **删掉云端那条会话**（2026-12-01 用户要求：删会话时本地与云端一起删）。
     *
     * `DELETE /api/conversations/{id}`（Dify 网页端就是这条），成功 204。
     * 返回 true 只代表**服务端说删了**；本地那份由界面自己清（见 `AiChatScreen`）。
     */
    fun deleteConversation(
        token: String,
        consoleToken: String,
        conversationId: String,
        appCode: String = AiText.APP_CODE
    ): Boolean {
        if (conversationId.isBlank()) return false
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.json()
        val url = AiText.AI_HOST + AiText.CONVERSATIONS_PATH + "/" +
            java.net.URLEncoder.encode(conversationId, "UTF-8")
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .header("X-App-Code", code)
                    .delete().build()
            ).execute().use { it.isSuccessful || it.code == 404 }
        }.getOrDefault(false)
    }

    /**
     * **改云端会话名**：`POST /api/conversations/{id}/name`，body `{"name":…,"auto_generate":false}`。
     *
     * 改动是**服务端权威**：成功了才改本地那份；失败就回 false，界面照实说。
     */
    fun renameConversation(
        token: String,
        consoleToken: String,
        conversationId: String,
        name: String,
        appCode: String = AiText.APP_CODE
    ): Boolean {
        if (conversationId.isBlank() || name.isBlank()) return false
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.json()
        val url = AiText.AI_HOST + AiText.CONVERSATIONS_PATH + "/" +
            java.net.URLEncoder.encode(conversationId, "UTF-8") + "/name"
        val body = org.json.JSONObject().put("name", name).put("auto_generate", false)
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Content-Type", "application/json")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .header("X-App-Code", code)
                    .post(body).build()
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /**
     * **置顶 / 取消置顶**（2026-12-03，照浏览器抓包）。
     *
     * `PATCH /api/conversations/{id}/pin` 与 `/unpin`。本机那份照旧先改，
     * 服务端成功/失败只影响"下次换手机还在不在上面"，界面如实说。
     */
    fun pinConversation(
        token: String,
        consoleToken: String,
        conversationId: String,
        pinned: Boolean,
        appCode: String = AiText.APP_CODE
    ): Boolean {
        if (conversationId.isBlank()) return false
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.short()
        val url = AiText.AI_HOST + AiText.CONVERSATIONS_PATH + "/" +
            java.net.URLEncoder.encode(conversationId, "UTF-8") + if (pinned) "/pin" else "/unpin"
        val body = "{}".toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Content-Type", "application/json")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .header("X-App-Code", code)
                    .patch(body).build()
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /**
     * **给一条回答点赞 / 点踩**（2026-12-03，照抓包 `POST /api/messages/{id}/feedbacks`）。
     *
     * @param rating `like` / `dislike`
     */
    fun feedback(
        token: String,
        consoleToken: String,
        messageId: String,
        rating: String,
        appCode: String = AiText.APP_CODE
    ): Boolean {
        if (messageId.isBlank()) return false
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.short()
        val body = org.json.JSONObject().put("rating", rating)
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            http.newCall(
                Request.Builder()
                    .url(AiText.AI_HOST + "/api/messages/" + messageId + "/feedbacks")
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Content-Type", "application/json")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .header("X-App-Code", code)
                    .post(body).build()
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /**
     * **停止生成**（2026-12-01 用户要求）。
     *
     * `POST /api/chat-messages/{task_id}/stop` —— 实测路由存在（拿假 id 会 400 `invalid_param`），
     * 所以必须带**真的 task_id**（从流里第一条事件的 `task_id` 抓）。
     * 只负责"让服务端别再算"，界面那边同时会停掉本地读取。
     */
    fun stopGeneration(token: String, taskId: String, appCode: String = AiText.APP_CODE): Boolean {
        if (taskId.isBlank()) return false
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.short()
        val body = "{}".toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            http.newCall(
                Request.Builder()
                    .url(AiText.AI_HOST + "/api/chat-messages/" + taskId + "/stop")
                    .header("authorization", "Bearer " + token)
                    .header("X-App-Code", code)
                    .header("Content-Type", "application/json")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .post(body).build()
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** 工作区里的一个应用（控制台列表 + 详情里拿到的 code）。 */
    data class RemoteApp(val code: String, val name: String, val mode: String)

    /**
     * **列出这个账号在工大 AI 里能用的应用**（2026-12-01 新探到的接口）。
     *
     * 两跳：
     * 1. `GET /console/api/apps?page=1&limit=20` —— 拿 id / 名字 / 模式；
     * 2. 每个应用再 `GET /console/api/apps/{id}` —— 详情里才有 **`code`**（网页地址 `/chat/<code>` 那个）。
     *
     * 实测这台服务器上账号里有 **9 个应用**（文件翻译 ×6、中英翻译 ×2、财务制度助手）。
     * 只回前 [limit] 个；detail 失败的跳过（不编）。
     */
    fun appList(
        consoleToken: String,
        limit: Int = 20,
        store: okhttp3.CookieJar? = null
    ): List<RemoteApp> {
        if (consoleToken.isBlank()) return emptyList()
        val http = AiHttp.withCookies(store)
        val head = fun (b: Request.Builder) = b
            .header("authorization", "Bearer " + consoleToken)
            .header("accept", "application/json")
            .header("Referer", AiText.AI_HOST + "/")
        val listBody = runCatching {
            http.newCall(head(Request.Builder().url(AiText.AI_HOST + "/console/api/apps?page=1&limit=" + limit)).get().build())
                .execute().use { r -> if (!r.isSuccessful) "" else r.body?.string().orEmpty() }
        }.getOrDefault("")
        if (listBody.isBlank()) return emptyList()
        val out = ArrayList<RemoteApp>()
        val arr = runCatching { org.json.JSONObject(listBody).optJSONArray("data") }.getOrNull() ?: return emptyList()
        for (i in 0 until minOf(arr.length(), limit)) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            val mode = o.optString("mode")
            if (id.isBlank()) continue
            val detail = runCatching {
                http.newCall(head(Request.Builder().url(AiText.AI_HOST + "/console/api/apps/" + id)).get().build())
                    .execute().use { r -> if (!r.isSuccessful) "" else r.body?.string().orEmpty() }
            }.getOrDefault("")
            val code = runCatching { org.json.JSONObject(detail).optString("code") }.getOrDefault("")
            if (code.isNotBlank()) out.add(RemoteApp(code, name.ifBlank { id.take(8) }, mode))
        }
        return out
    }

    /** 上传限制（`/api/parameters` 里的 `file_upload` / `system_parameters`）。 */
    data class Limits(
        val maxFileMb: Int = 15,
        val maxImageMb: Int = 10,
        val maxCount: Int = 10,
        val maxBatch: Int = 5,
        val allowedTypes: List<String> = listOf("image", "document")
    )

    /**
     * 取这台服务器**实际**的上传限制（2026-12-01 实测：单文件 15MB、图片 10MB、最多 10 个、一次批量 5 个）。
     * 拿不到就回默认值（与实测一致），调用方据此做前置校验并**如实说明**超限。
     */
    fun limits(token: String, appCode: String = AiText.APP_CODE, store: okhttp3.CookieJar? = null): Limits {
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.withCookies(store)
        val body = runCatching {
            http.newCall(
                Request.Builder().url(AiText.AI_HOST + "/api/parameters")
                    .header("authorization", "Bearer " + token)
                    .header("X-App-Code", code)
                    .header("accept", "application/json")
                    .get().build()
            ).execute().use { r -> if (!r.isSuccessful) "" else r.body?.string().orEmpty() }
        }.getOrDefault("")
        if (body.isBlank()) return Limits()
        return runCatching {
            val o = org.json.JSONObject(body)
            val fu = o.optJSONObject("file_upload") ?: return Limits()
            val cfg = fu.optJSONObject("fileUploadConfig") ?: org.json.JSONObject()
            val types = ArrayList<String>()
            fu.optJSONArray("allowed_file_types")?.let { for (i in 0 until it.length()) types.add(it.optString(i)) }
            Limits(
                maxFileMb = cfg.optInt("file_size_limit", 15),
                maxImageMb = cfg.optInt("image_file_size_limit", 10),
                maxCount = fu.optInt("number_limits", 10),
                maxBatch = cfg.optInt("batch_count_limit", 5),
                allowedTypes = if (types.isEmpty()) listOf("image", "document") else types
            )
        }.getOrDefault(Limits())
    }

    fun conversations(token: String, consoleToken: String, appCode: String = AiText.APP_CODE): List<RemoteConv> {
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.json()
        val url = AiText.AI_HOST + AiText.CONVERSATIONS_PATH + "?limit=100&pinned=false"
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .header("X-App-Code", code)
                    .get().build()
            ).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@use emptyList()
                val arr = org.json.JSONObject(body).optJSONArray("data") ?: return@use emptyList()
                val out = ArrayList<RemoteConv>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    out.add(
                        RemoteConv(
                            id = id,
                            name = o.optString("name"),
                            updatedAtMs = o.optLong("updated_at") * 1000L
                        )
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 拉某个会话的历史消息，回 (问, 答) 对。
     *
     * 字段名以实测为准：`query` 是用户那句、`answer` 是模型回的。
     * 认不出来就跳过这一条 —— 不拿 id 之类的占位当正文。
     */
    fun history(
        token: String,
        consoleToken: String,
        conversationId: String,
        appCode: String = AiText.APP_CODE
    ): List<Pair<String, String>> {
        if (conversationId.isBlank()) return emptyList()
        val code = appCode.ifBlank { AiText.APP_CODE }
        val http = AiHttp.json()
        val url = AiText.AI_HOST + AiText.MESSAGES_PATH +
            "?conversation_id=" + java.net.URLEncoder.encode(conversationId, "UTF-8") + "&limit=50"
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("authorization", "Bearer " + consoleToken.ifBlank { token })
                    .header("authorizationother", "Bearer " + token)
                    .header("accept", "*/*")
                    .header("Referer", AiText.AI_HOST + "/chat/" + code)
                    .get().build()
            ).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@use emptyList()
                val arr = org.json.JSONObject(body).optJSONArray("data") ?: return@use emptyList()
                val out = ArrayList<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val q = o.optString("query")
                    val a = o.optString("answer")
                    if (q.isNotBlank() || a.isNotBlank()) out.add(q to a)
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    fun send(
        token: String,
        cookieHeader: String,
        query: String,
        conversationId: String = "",
        fileIds: List<String> = emptyList(),
        /** Console 票；空串时退回用 [token]（老调用点保持能编）。 */
        consoleToken: String = "",
        /** 联网搜索：接口只认「是 / 否」（2026-12-01 实测）。 */
        online: String = "否",
        /**
         * 站点默认应用码：**必须与换 Web 票时用的那个一致**（2026-12-01）。
         *
         * 见 [AiText.appCodeOfUrl]：票绑应用，Referer / X-App-Code 写错应用会 400。
         */
        appCode: String = AiText.APP_CODE,
        /**
         * 走不走 WebVPN 通道（2026-12-01：非校园网/被 WAF 拦时的第二条路）。
         *
         * QQBot 插件的做法是「手机到不了就让**服务端那个能到的入口**去取」——
         * 它把 `ai_base` 换成了 WebVPN 上的那个 chat 地址。这里同理：把
         * `https://chat.haut.edu.cn/api/chat-messages` 换成
         * `https://webvpn.haut.edu.cn/webvpn/<编码>/api/chat-messages`，由网关代取。
         */
        vpn: Boolean = false,
        /** WebVPN 网关那一段 Cookie（登录时 A 步拿到的）。 */
        vpnCookie: String = "",
        /** 与 `fileIds` 对应的文件名（决定 `files[].type` 是 image 还是 document）。 */
        fileNames: List<String> = emptyList(),
        /**
         * 上一轮回答的 `message_id`（2026-12-03，照浏览器抓包）。
         *
         * Dify 用它把这一问挂到同一条分支上；一直传 null 也能用，但服务端每次都要
         * 重新判断"这条会话的最新消息是谁"，上下文偶发接不上。新会话传空串（= null）。
         */
        parentMessageId: String = "",
        // 深度思考：每来一条 agent_thought 就回调（kind: THINK/TOOL/RESULT, 文本）
        // 放在 onDelta **前面**，这样调用点的尾 lambda 仍然绑到 onDelta（少改一片调用）
        onThought: (String, String) -> Unit = { _, _ -> },
        onDelta: (String) -> Unit = {}
    ): Result {
        if (query.isBlank()) return Result(why = "问题是空的")
        if (token.isBlank() && cookieHeader.isBlank()) {
            return Result(why = "还没有登录工大 AI", needLogin = true)
        }
        val http = AiHttp.chat()
        // 没有 Web 票就不要发（2026-12-01）：真机包里 chat-messages 回
        // {"code":"unauthorized","message":"Authorization header is missing."} 401 —— 那是空票打出去的。
        if (token.isBlank()) {
            return Result(why = "还没有工大 AI 的 Web 票：先去 AI 页登录（或点「重登」），票齐了再发。")
        }

        val body = AiText.chatBody(
            query, conversationId, fileIds = fileIds, inputs = mapOf("online" to online),
            fileNames = fileNames, parentMessageId = parentMessageId
        )
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val code = appCode.ifBlank { AiText.APP_CODE }
        // 走 WebVPN 时，路径那段（含查询串）原样交给网关（WebVpn.path 的算法已用图书馆真打过）
        val url = if (vpn) com.haut.assistant.lib.WebVpn.url("chat.haut.edu.cn", AiText.CHAT_PATH)
        else AiText.AI_HOST + AiText.CHAT_PATH
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/event-stream")
            // 自己解 gzip 会攒包，流式就没那么灵了（2026-12-01）
            .header("Accept-Encoding", "identity")
            .header("Content-Type", "application/json")
            .header("Referer", AiText.AI_HOST + "/chat/" + code)
            .header("X-App-Code", code)
            .header("Origin", AiText.AI_HOST)
            .apply {
                // 2026-11-30 实测（浏览器 cURL）：console 票放 authorization，Web 票放 authorizationother；
                // 只放一个（尤其只放 Web 票）会被网关的业务代码节点判成空串 → 400。
                val base = consoleToken.ifBlank { token }
                if (base.isNotBlank()) header("authorization", "Bearer " + base)
                if (token.isNotBlank()) header("authorizationother", "Bearer " + token)
                // 走网关时带网关那份会话；直连只带 chat 域该带的（CAS 的票据别发）
                val cookie = if (vpn) vpnCookie else AiText.chatCookieOf(cookieHeader)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }
            .post(body)
            .build()

        // 瞬时失败重试（2026-12-02）：连接被掐、429/5xx、超时 —— 只在这些情况下再试，
        // 且**只有在还没吐字之前**（WAF/401 走各自的专门分支，不在这里重试）。
        var attempt = 0
        while (true) {
            val out = try {
            http.newCall(req).execute().use { res ->
                if (res.code == 401 || res.code == 403) {
                    val body = runCatching { res.body?.string().orEmpty() }.getOrDefault("")
                    val waf = isWaf(body)
                    // WAF 拦截页（`<title>waf拦截</title>`）**不是票的问题**：
                    // 以前把这种 403 一律当成「凭据过期」，于是把好票清掉、还让用户重登一圈。
                    if (waf) {
                        // ① 先用 WebVPN 通道重试（QQBot 的那一招：让网关代取，手机在哪张网都行）
                        if (!vpn && vpnCookie.isNotBlank()) {
                            val viaVpn = send(
                                token, cookieHeader, query, conversationId, fileIds, consoleToken,
                                online, appCode, vpn = true, vpnCookie = vpnCookie, onDelta = onDelta, onThought = onThought
                            )
                            if (viaVpn.ok) return viaVpn
                        }
                        // ② 再试一次精简提示词（请求体 15 KB → 1.5 KB）
                        if (query.length > 1500) {
                            val slim = AiText.slimQuery(query)
                            val slimVpn = vpnCookie.isNotBlank() && !vpn
                            val slimRes = send(
                                token, cookieHeader, slim, conversationId, fileIds, consoleToken,
                                online, appCode, vpn = slimVpn, vpnCookie = vpnCookie, onDelta = onDelta, onThought = onThought
                            )
                            if (slimRes.ok) return slimRes
                        }
                        return Result(
                            why = "学校网关（WAF）拦了这次请求 —— 不是票过期，票是好的。" +
                                "我已经试过「经 WebVPN 网关代取」和「精简提示词」两条路。" +
                                "如果还不行：等十几秒再发，或者换一个网络（校内 WiFi 最稳），" +
                                "也可以在 AI 设置里把通道改成「总是走 WebVPN」。",
                            waf = true
                        )
                    }
                    if (res.code == 401 || body.contains("unauthorized", true)) {
                        return Result(why = "登录凭据过期了（HTTP " + res.code + "），重新登录一次", needLogin = true)
                    }
                    return Result(why = "AI 回了 HTTP " + res.code + "：" + body.take(120))
                }
                if (res.code == 429) {
                    val wait = res.header("Retry-After").orEmpty()
                    return Result(
                        why = "AI 被限流了（HTTP 429）" +
                            (if (wait.isBlank()) "" else "，建议等 " + wait + " 秒") +
                            "：等十几秒再发，或把「联网」关掉再试。",
                        waf = false
                    )
                }
                if (res.code == 502 || res.code == 503 || res.code == 504) {
                    return Result(why = "AI 服务暂时不可用（HTTP " + res.code + "）：过一会儿再发，票不用重登。")
                }
                if (!res.isSuccessful) {
                    val err = res.body?.string().orEmpty().take(200)
                    return Result(why = "AI 回了 HTTP " + res.code + "：" + err)
                }
                val src = res.body?.source() ?: return Result(why = "回包是空的")
                val sb = StringBuilder()
                var conv = ""
                var task = ""
                var msgId = ""
                val sources = ArrayList<com.haut.assistant.ai.RetrievalSources.Source>()
                var errorText = ""
                var guard = 0
                // 思考块（2026-12-14 按实测协议）：学校这台 Dify 上游没有 reasoning 通道，模型的
                // 思考就是正文里的【思考】…【/思考】（常省略收尾）一段字。在流式收字时拆成两路：
                // 思考走 onThought("THINK", …) 进轨迹，正文才攒进 sb、才推给界面与工具围栏解析。
                val thinkStream = ThinkBlock.Stream(
                    onThink = { t -> onThought("THINK", t) },
                    onContent = { c -> sb.append(c); onDelta(c) }
                )
                while (!src.exhausted() && guard < 20000) {
                    guard++
                    // **用户点了「停止输出」**（2026-12-02）：立刻收尾，把已经拿到的字交回去。
                    // 不在这里抛异常：抛了会被外层 catch 成「回答失败」，用户看到的就成了报错。
                    if (stopRequested) {
                        thinkStream.flush()
                        return Result(answer = sb.toString(), conversationId = conv, taskId = task, messageId = msgId, stopped = true)
                    }
                    val line = src.readUtf8Line() ?: break
                    val ev = AiText.parseLine(line) ?: continue
                    if (ev.event == "error") {
                        // 服务端主动报错：把 message 原文拿出去（2026-12-02：以前直接丢原始 JSON，
                        // 用户看到的是 `{"code":"invalid_param",...}` 一整串）
                        errorText = AiText.errorMessageOf(ev.raw).take(200)
                        continue
                    }
                    // 工作流节点（2026-12-01 实测：这台服务器发的是 node_started/node_finished，
                    // 不是 agent_thought）。把节点名当"正在干什么"报上去，等待期间才有反馈。
                    // 节点进度用 NODE 类别（界面按"进度"显示，**不计入步数**）
                    if (ev.event == "workflow_started") onThought("NODE", "开始执行工作流")
                    if (ev.event == "node_started" && ev.node.isNotBlank()) {
                        onThought("NODE", ev.node)
                    }
                    if (ev.event == "node_finished" && ev.node.isNotBlank()) {
                        onThought("NODE", ev.node + " · 完成")
                    }
                    // 深度思考（agent_thought）：先报「在想什么」，再报「调了什么工具」，最后报「看到什么」
                    if (ev.thought.isNotBlank()) onThought("THINK", ev.thought)
                    if (ev.tool.isNotBlank()) {
                        onThought(
                            "TOOL",
                            ev.tool + (if (ev.toolInput.isBlank()) "" else " · " + ev.toolInput.take(160))
                        )
                    }
                    if (ev.observation.isNotBlank()) onThought("RESULT", ev.observation.take(400))
                    if (ev.answer.isNotEmpty()) {
                        thinkStream.push(ev.answer)
                    }
                    if (ev.conversationId.isNotBlank()) conv = ev.conversationId
                    if (task.isBlank()) {
                        task = runCatching { org.json.JSONObject(ev.raw).optString("task_id") }.getOrDefault("")
                    }
                    // 这一轮回答的 message_id（2026-12-03）：下一轮当 parent_message_id 带上
                    if (msgId.isBlank()) {
                        msgId = runCatching { org.json.JSONObject(ev.raw).optString("message_id") }
                            .getOrDefault("")
                    }
                    // 检索来源（message_end 的 metadata 里）
                    if (ev.event == "message_end" || ev.raw.contains("retriever_resources")) {
                        for (src in com.haut.assistant.ai.RetrievalSources.parse(ev.raw)) {
                            if (sources.none { it.url == src.url && it.title == src.title }) sources.add(src)
                        }
                    }
                }
                // 流结束：把思考块路由器里还攒着的字按规则切完（单行思考 / 切不开原样回正文）
                thinkStream.flush()
                if (errorText.isNotBlank()) {
                    Result(why = "AI 报错：" + errorText, conversationId = conv)
                } else if (sb.isEmpty()) {
                    Result(why = "AI 没有回任何内容（可能是被限流或这个应用没配好）", conversationId = conv)
                } else {
                    Result(answer = sb.toString(), conversationId = conv, sources = sources, taskId = task, messageId = msgId)
                }
            }
            } catch (e: Exception) {
                Result(why = "发消息失败：" + (e.message ?: e.javaClass.simpleName))
            }
            if (out.ok || out.stopped || attempt >= 2 || !retryable(out.why)) return out
            attempt++
            // 重试也记进网络日志（2026-12-02）：否则"为什么慢/为什么成功"看不出来
            runCatching {
                com.haut.assistant.net.NetLog.add(
                    via = "工大AI重试",
                    method = "POST",
                    url = url,
                    status = 0,
                    ms = 0,
                    error = "第 " + attempt + " 次重试：" + out.why.take(120)
                )
            }
            runCatching { Thread.sleep(if (attempt == 1) 400L else 900L) }
        }
    }

    /** 这些失败值得再试一次（其余一律如实回给用户）。 */
    fun retryable(why: String): Boolean {
        if (why.isBlank()) return false
        val w = why.lowercase()
        return w.contains("http 429") || w.contains("http 500") || w.contains("http 502") ||
            w.contains("http 503") || w.contains("http 504") ||
            w.contains("timeout") || w.contains("超时") || w.contains("timed out") ||
            w.contains("failed to connect") || w.contains("connect") ||
            w.contains("connection reset") || w.contains("unexpected end") ||
            w.contains("broken pipe") || w.contains("eof")
    }
}
