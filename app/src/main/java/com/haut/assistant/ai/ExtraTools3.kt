package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * **8.32.0 的一批新工具**（2026-12-02）。
 *
 * 与 [ExtraTools] / [ExtraTools2] 一样：**认不出的名字回 null**，让 [AgentTools] 继续往后走。
 *
 * | 组 | 工具 |
 * | --- | --- |
 * | 导航 | `app.map` |
 * | 流程编排 | `flow.add` / `flow.list` / `flow.remove` / `flow.run` |
 * | 后台值守 | `watch.add` / `watch.list` / `watch.remove` / `watch.report` |
 * | 协议提交 | `protocol.list` / `protocol.submit` |
 * | 多模态 | `media.probe` |
 * | 网页 | `web.browse` / `web.feed` |
 * | 生成 | `draw.image` / `audio.make` |
 * | 反推 | `prompt.back` |
 * | 多文件 | `file.writeMany` / `file.zipopen` |
 * | 子代理 | `agent.spawn` |
 *
 * 三条贯穿全组的规矩（与项目其它部分一致）：
 * 1. **做不到就说做不到**（没会话、没权限、没解码器），绝不回「已完成」；
 * 2. **写操作都要确认**（由 `AgentSpec.needsConfirm` 决定，这一层不再判授权）；
 * 3. **落盘的东西给绝对路径**，界面与用户都能直接打开。
 */
object ExtraTools3 {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? =
        withContext(Dispatchers.IO) {
            when (tool) {
                "app.map" -> appMap(args)
                "flow.add" -> flowAdd(ctx, args)
                "flow.list" -> flowList(ctx)
                "flow.remove" -> flowRemove(ctx, args)
                "flow.run" -> flowRun(ctx, args)
                "flow.recordStart" -> flowRecordStart()
                "flow.recordStop" -> flowRecordStop(ctx, args)
                "flow.recordStatus" -> flowRecordStatus()
                "watch.add" -> watchAdd(ctx, args)
                "watch.list" -> watchList(ctx)
                "watch.remove" -> watchRemove(ctx, args)
                "watch.report" -> watchReport(ctx)
                "protocol.list" -> protocolList()
                "protocol.submit" -> protocolSubmit(ctx, args)
                "media.probe" -> mediaProbe(ctx, args)
                "web.browse" -> webBrowse(ctx, args)
                "web.feed" -> webFeed(ctx, args)
                "draw.image" -> drawImage(ctx, args)
                "audio.make" -> audioMake(ctx, args)
                "video.make" -> videoMake(ctx, args)
                "project.check" -> projectCheck(args)
                "prompt.back" -> promptBack(ctx, args)
                "file.writeMany" -> writeMany(ctx, args)
                "file.multi" -> MultiFileTool.run(ctx, args)
                "file.invalid" -> invalidFiles(ctx, args)
                "file.zipopen" -> zipOpen(ctx, args)
                "agent.spawn" -> spawn(ctx, args)
                else -> null
            }
        }

    // ────────────────────────── 导航 ──────────────────────────

    private fun appMap(args: JSONObject): AgentTools.Result {
        val q = args.optString("q").ifBlank { args.optString("query") }.trim()
        val limit = args.optInt("limit", 60).coerceIn(1, 400)
        return AgentTools.Result(true, AppMap.text(q, limit))
    }

    // ────────────────────────── 流程编排 ──────────────────────────

    private fun flowAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = FlowPlan.cleanName(args.optString("name"))
        if (name.isBlank()) return AgentTools.Result(false, "这条流程叫什么？给个 name。")
        val arr = args.optJSONArray("steps") ?: return AgentTools.Result(false, "要记哪些步骤？给 steps 数组（每项一句，或 {app,action,expect}）")
        val steps = ArrayList<FlowPlan.Step>()
        for (i in 0 until arr.length()) {
            val one = arr.opt(i)
            when (one) {
                is JSONObject -> steps.add(
                    FlowPlan.Step(
                        one.optString("app").trim(), one.optString("action").trim(),
                        one.optString("expect").trim()
                    )
                )
                is String -> if (one.trim().isNotEmpty()) steps.add(FlowPlan.Step("", one.trim()))
            }
        }
        FlowPlan.validate(steps)?.let { return AgentTools.Result(false, it) }
        val list = FlowPlan.decode(Prefs.agentFlows(ctx))
        val flow = FlowPlan.Flow(FlowPlan.nextId(list), name, steps, System.currentTimeMillis())
        Prefs.setAgentFlows(ctx, FlowPlan.encode(FlowPlan.add(list, flow)))
        val note = if (AgentA11yConnected()) "" else "\n（提醒：这些步骤要操作手机，得先开无障碍服务。）"
        return AgentTools.Result(
            true, "已记下流程「" + name + "」（" + steps.size + " 步）：\n" +
                steps.withIndex().joinToString("\n") { (i, s) ->
                    (i + 1).toString() + ". " + (if (s.app.isBlank()) "" else "[" + s.app + "] ") + s.action
                } + note
        )
    }

    // ── 操作录制（D14）──

    private fun flowRecordStart(): AgentTools.Result {
        FlowRecorder.start()
        return AgentTools.Result(true, "开始录：接下来我点屏幕/开关应用的每一步都会记下来（最多 40 步）。")
    }

    private fun flowRecordStop(ctx: Context, args: JSONObject): AgentTools.Result {
        val steps = FlowRecorder.stop()
        if (steps.isEmpty()) {
            return AgentTools.Result(false, "这一段没记到动作（要么没点屏幕，要么都失败了）。")
        }
        val name = FlowPlan.cleanName(args.optString("name")).ifBlank { "录制的流程" }
        val list = FlowPlan.decode(Prefs.agentFlows(ctx))
        val flow = FlowPlan.Flow(
            FlowPlan.nextId(list), name, steps.map { FlowPlan.Step("", it) }, System.currentTimeMillis()
        )
        Prefs.setAgentFlows(ctx, FlowPlan.encode(FlowPlan.add(list, flow)))
        return AgentTools.Result(
            true,
            "已存成流程「" + name + "」（" + steps.size + " 步）：\n" +
                steps.withIndex().joinToString("\n") { (i, s) -> (i + 1).toString() + ". " + s } +
                "\n以后 flow.run{name:\"" + name + "\"} 就能重放（要开无障碍）。"
        )
    }

    private fun flowRecordStatus(): AgentTools.Result = AgentTools.Result(true, FlowRecorder.status())

    private fun flowList(ctx: Context): AgentTools.Result {
        val list = FlowPlan.decode(Prefs.agentFlows(ctx))
        if (list.isEmpty()) {
            return AgentTools.Result(
                true,
                "还没有记下的流程。可以这样记：\n" +
                    "```tool\n{\"tool\":\"flow.add\",\"args\":{\"name\":\"早八前\",\"steps\":" +
                    "[{\"app\":\"学习通\",\"action\":\"打开签到列表\"},{\"app\":\"微信\",\"action\":\"看有没有人找我\"}]}}\n```"
            )
        }
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        val sb = StringBuilder("共 " + list.size + " 条流程：\n")
        for (f in list) {
            sb.append("· #").append(f.id).append(" ").append(f.name).append("（").append(f.steps.size).append(" 步）")
            if (f.lastRunAt > 0) sb.append("  上次 ").append(fmt.format(java.util.Date(f.lastRunAt)))
            sb.append("\n   ").append(f.steps.joinToString(" → ") { it.action }).append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    private fun flowRemove(ctx: Context, args: JSONObject): AgentTools.Result {
        val list = FlowPlan.decode(Prefs.agentFlows(ctx))
        val id = args.optInt("id", -1)
        val name = args.optString("name").trim()
        val target = (if (id > 0) FlowPlan.byId(list, id) else FlowPlan.byName(list, name))
            ?: return AgentTools.Result(false, "没有这条流程（不带参数的话，可以用 flow.list 看一眼）")
        Prefs.setAgentFlows(ctx, FlowPlan.encode(FlowPlan.remove(list, target.id)))
        return AgentTools.Result(true, "已删掉流程「" + target.name + "」。")
    }

    /**
     * 取一条流程给模型**照着做**。
     *
     * 这里**一步都不执行**：只把它读出来、告诉模型第一步做什么。
     * 真正的操作仍由模型一步一步调 `phone.*`（用户要的「看一步走一步」）。
     */
    private fun flowRun(ctx: Context, args: JSONObject): AgentTools.Result {
        val list = FlowPlan.decode(Prefs.agentFlows(ctx))
        val id = args.optInt("id", -1)
        val name = args.optString("name").trim()
        val flow = (if (id > 0) FlowPlan.byId(list, id) else FlowPlan.byName(list, name))
            ?: return AgentTools.Result(
                false,
                "没有这条流程。已经记下的有：" + if (list.isEmpty()) "（一条都没有）" else list.joinToString("、") { it.name }
            )
        Prefs.setAgentFlows(ctx, FlowPlan.encode(FlowPlan.touched(list, flow.id, System.currentTimeMillis())))
        val head = if (AgentA11yConnected()) "" else
            "\n\n注意：这次没开无障碍服务，手机动作做不了 —— 先把「无障碍自检」打开。"
        return AgentTools.Result(true, FlowPlan.stepPrompt(flow) + head)
    }

    // ────────────────────────── 值守 ──────────────────────────

    private fun watchAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val app = args.optString("app").trim()
        val keys = args.optString("keywords").ifBlank { args.optString("keyword") }.trim()
        val from = minuteArg(args, "from", 0)
        val to = minuteArg(args, "to", 1439)
        val notify = if (args.has("notify")) args.optBoolean("notify", true) else true
        if (from < 0 || to < 0 || from > 1439 || to > 1439) {
            return AgentTools.Result(false, "时段要写成「08:00」这种，或者 0–1439 的分钟数。")
        }
        val list = WatchPlan.decodeRules(Prefs.watchRules(ctx))
        val rule = WatchPlan.Rule(
            id = WatchPlan.nextId(list), app = app, keywords = keys,
            fromMin = from, toMin = to, notify = notify
        )
        if (list.size >= WatchPlan.MAX_RULES &&
            list.none { it.app == app && it.fromMin == from && it.toMin == to && it.keywords == keys }
        ) {
            return AgentTools.Result(false, "值守规则最多 " + WatchPlan.MAX_RULES + " 条，先删掉几条。")
        }
        Prefs.setWatchRules(ctx, WatchPlan.encodeRules(WatchPlan.add(list, rule)))
        val note = if (notifyAccess(ctx)) "" else
            "\n注意：还没给「通知使用权」，这条现在收不到东西 —— 去系统设置里给本应用开一下。"
        return AgentTools.Result(
            true, "已加值守 #" + rule.id + "：" + WatchPlan.describe(rule) +
                "\n要说「值守报告」时我读 watch.report。" + note
        )
    }

    /** `from`/`to` 既认 `08:30` 也认 `8`（小时）与纯数字分钟。 */
    private fun minuteArg(args: JSONObject, key: String, def: Int): Int {
        if (!args.has(key)) return def
        val raw = args.opt(key)
        if (raw is Number) {
            val n = raw.toInt()
            return if (n in 0..23 && key.isNotBlank()) n * 60 else n
        }
        val t = args.optString(key).trim()
        if (t.isEmpty()) return def
        if (t.contains(':')) {
            val h = t.substringBefore(':').toIntOrNull() ?: return def
            val m = t.substringAfter(':').toIntOrNull() ?: 0
            return WatchPlan.minuteOfDay(h, m)
        }
        val n = t.toIntOrNull() ?: return def
        return if (n in 0..23) n * 60 else n
    }

    private fun watchList(ctx: Context): AgentTools.Result {
        val list = WatchPlan.decodeRules(Prefs.watchRules(ctx))
        if (list.isEmpty()) {
            return AgentTools.Result(
                true,
                "还没有值守规则。可以这样说：\n· 「晚上 8 点到 11 点盯着微信，有人找我就记下来」\n" +
                    "· 「白天盯着学习通的通知，关键词是签到」"
            )
        }
        val sb = StringBuilder("共 " + list.size + " 条值守：\n")
        for (r in list) sb.append("· #").append(r.id).append(" ").append(WatchPlan.describe(r)).append("\n")
        if (!notifyAccess(ctx)) sb.append("\n注意：没有「通知使用权」，这些规则现在收不到通知。")
        return AgentTools.Result(true, sb.toString().trim())
    }

    private fun watchRemove(ctx: Context, args: JSONObject): AgentTools.Result {
        val list = WatchPlan.decodeRules(Prefs.watchRules(ctx))
        val id = args.optInt("id", -1)
        if (id <= 0) return AgentTools.Result(false, "要删哪条？给 id（watch.list 里有）。")
        if (list.none { it.id == id }) return AgentTools.Result(false, "没有 #" + id + " 这条值守。")
        Prefs.setWatchRules(ctx, WatchPlan.encodeRules(WatchPlan.remove(list, id)))
        return AgentTools.Result(true, "已删掉值守 #" + id + "。")
    }

    private fun watchReport(ctx: Context): AgentTools.Result {
        val log = WatchPlan.decodeLog(Prefs.watchLog(ctx))
        val rules = WatchPlan.decodeRules(Prefs.watchRules(ctx))
        if (rules.isEmpty()) {
            return AgentTools.Result(true, "还没配值守规则，所以什么都没记。要不要我加一条？")
        }
        val note = if (notifyAccess(ctx)) "" else "\n（没有「通知使用权」：这份报告多半是空的。）"
        return AgentTools.Result(true, WatchPlan.report(log) + note)
    }

    private fun notifyAccess(ctx: Context): Boolean = runCatching {
        val flat = android.provider.Settings.Secure.getString(
            ctx.contentResolver, "enabled_notification_listeners"
        ).orEmpty()
        flat.contains(ctx.packageName)
    }.getOrDefault(false)

    private fun AgentA11yConnected(): Boolean = runCatching {
        com.haut.assistant.service.AgentA11yService.connected()
    }.getOrDefault(false)

    /** 清空值守日志（设置页用得到；工具不暴露，免得模型随手把证据删了）。 */
    fun clearWatchLog(ctx: Context) = Prefs.setWatchLog(ctx, "")

    // ────────────────────────── 协议提交 ──────────────────────────

    private fun protocolList(): AgentTools.Result {
        val sb = StringBuilder("协议文档里的提交类接口：\n")
        sb.append(ProtocolSubmit.catalog()).append("\n\n")
        sb.append("已接通的：" + ProtocolSubmit.wiredIds().joinToString("、"))
        sb.append("\n调用写法：`protocol.submit {action:\"xxt.sign\"}`（缺参数会告诉你缺什么）。")
        return AgentTools.Result(true, sb.toString())
    }

    /**
     * 统一提交入口。
     *
     * 已接通的两条**真发请求**：
     * - `xxt.sign` / `xxt.signOne`：用本机存的学习通会话（`files/xxt_session.json`）拉活动并签到；
     * - `run.free`：用闪动 token 生成一条轨迹并提交自由跑。
     *
     * 其余动作**如实说没接通**（这是 [ProtocolSubmit] 登记表里的 `wired=false`）。
     */
    private fun protocolSubmit(ctx: Context, args: JSONObject): AgentTools.Result {
        var actionId = args.optString("action").ifBlank { args.optString("id") }.trim()
        if (actionId.isBlank()) {
            val a = ProtocolSubmit.resolve(args.optString("platform"), args.optString("do"))
            if (a != null) actionId = a.id
        }
        if (actionId.isBlank()) {
            return AgentTools.Result(false, "要提交哪一条？可用的：\n" + ProtocolSubmit.catalog())
        }
        val map = HashMap<String, String>()
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "action" || k == "platform" || k == "do") continue
            map[k] = args.opt(k)?.toString().orEmpty()
        }
        val check = ProtocolSubmit.check(actionId, map)
        if (check.action == null) return AgentTools.Result(false, check.why)
        if (!check.why.isBlank()) return AgentTools.Result(false, check.why)
        if (check.missing.isNotEmpty()) {
            return AgentTools.Result(false, ProtocolSubmit.missingText(check.action, check.missing))
        }
        return when (actionId) {
            "xxt.sign", "xxt.signOne" -> signXxt(ctx, args, actionId == "xxt.signOne")
            "run.free" -> submitFreeRun(ctx, args)
            else -> AgentTools.Result(
                false,
                "「" + actionId + "」本机还没接通：" + (check.action.why.ifBlank { "没有实现" }) +
                    "\n能提交的有：" + ProtocolSubmit.wiredIds().joinToString("、")
            )
        }
    }

    /**
     * 学习通签到（与 [com.haut.assistant.notify.AutoSignReceiver] 同一套流程，只是把结果回给模型）。
     *
     * 判据两边必须一致：类型是签到（2/42/45）或者标题里有「签到」。
     */
    private fun signXxt(ctx: Context, args: JSONObject, single: Boolean): AgentTools.Result {
        val now = System.currentTimeMillis()
        val saved = runCatching {
            com.haut.assistant.net.api.XxtSession.parse(
                File(ctx.filesDir, com.haut.assistant.net.api.XxtSession.FILE_NAME).readText(Charsets.UTF_8)
            )
        }.getOrNull()
        if (!com.haut.assistant.net.api.XxtSession.usable(saved, now)) {
            return AgentTools.Result(
                false,
                "学习通会话不可用：" + com.haut.assistant.net.api.XxtSession.describe(saved, now) +
                    "。去「账号」页登录一次再来，我不拿半个会话去签。"
            )
        }
        val session = saved!!
        val api = com.haut.assistant.net.api.XxtApi()
        val restored = api.restore(session.header)
        if (restored <= 0) return AgentTools.Result(false, "存下来的请求头塞不回去（格式可能变了），重新登录一次。")
        val sign = com.haut.assistant.net.api.XxtSignApi(
            cookie = api.cookieHeader(), uid = session.uid, fid = session.fid.ifBlank { "0" }
        )
        val one = args.optString("activeId").trim()
        val targets = ArrayList<Pair<String, String>>()
        if (single || one.isNotBlank()) {
            if (one.isBlank()) return AgentTools.Result(false, "xxt.signOne 要 activeId。")
            targets.add(one to "")
        } else {
            val cr = api.courses()
            if (cr !is com.haut.assistant.net.NetResult.Ok) {
                return AgentTools.Result(false, "拉课程失败：" + cr.message())
            }
            for (c in cr.data) {
                val ar = sign.activeList(c.courseId, c.classId)
                if (ar !is com.haut.assistant.net.NetResult.Ok) continue
                for (a in signActsOf(ar.data)) if (Prefs.xxtSignedRecently(ctx, a.first).not()) targets.add(a)
            }
        }
        if (targets.isEmpty()) return AgentTools.Result(true, "现在没有待签的签到活动（拉过课程了）。")
        var ok = 0
        var fail = 0
        var lastErr = ""
        val lines = StringBuilder()
        for ((aid, title) in targets) {
            val res = sign.sign(kind = com.haut.assistant.net.api.Kind.NORMAL, activeId = aid)
            if (res is com.haut.assistant.net.NetResult.Ok) {
                ok++
                Prefs.markXxtSigned(ctx, aid)
                lines.append("· 签上了：").append(if (title.isBlank()) aid else title).append("\n")
            } else {
                fail++
                lastErr = res.message()
                lines.append("· 没签上：").append(if (title.isBlank()) aid else title)
                    .append("（").append(lastErr).append("）\n")
            }
        }
        val head = ProtocolSubmit.doneText("xxt.sign", "成功 " + ok + " 个，失败 " + fail + " 个") + "\n"
        return AgentTools.Result(ok > 0 || fail == 0, head + lines.toString().trim())
    }

    /** 从活动列表回包里挑「签到类」（与 AutoSignReceiver 同一判据，改一边必须改另一边）。 */
    private fun signActsOf(root: JSONObject): List<Pair<String, String>> {
        val data = root.optJSONObject("data") ?: root
        val arr = data.optJSONArray("activeList") ?: data.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("activeId") }
            if (id.isBlank()) continue
            val title = o.optString("nameOne").ifBlank { o.optString("name") }.ifBlank { o.optString("title") }
            val typeRaw = o.optString("activeType").ifBlank { o.optString("type") }
            if (typeRaw == "2" || typeRaw == "42" || typeRaw == "45" || title.contains("签到")) out.add(id to title)
        }
        return out
    }

    /**
     * 闪动自由跑：生成轨迹 → 起跑 → 完赛提交。
     *
     * 阈值故意收得紧（1–5 公里、2–12 分钟配速区间），**不接「跑 20 公里」这种离谱请求**；
     * 提交走官方那条 `pushFreeRun`（它自己会先作废上次没结束的记录）。
     */
    private fun submitFreeRun(ctx: Context, args: JSONObject): AgentTools.Result {
        val token = Prefs.shandongToken(ctx)
        if (token.isBlank()) {
            return AgentTools.Result(false, "闪动还没登录（「校园跑」页登录一次），没有 token 提交不了。")
        }
        val distance = args.optDouble("distance", 2005.0).coerceIn(1000.0, 5000.0)
        val lat = args.optDouble("lat", com.haut.assistant.run.CampusMap.CENTER_LAT)
        val lng = args.optDouble("lng", com.haut.assistant.run.CampusMap.CENTER_LNG)
        val api = com.haut.assistant.run.SdApi(
            token = token,
            satoken = Prefs.shandongSatoken(ctx),
            deviceId = com.haut.assistant.run.DeviceId.current(ctx)
        )
        val center = com.haut.assistant.run.RunTrack.LatLng(lat, lng)
        val loop = com.haut.assistant.run.RunTrack.buildShape(
            com.haut.assistant.run.RunTrack.Shape.LANE, center, 55.0
        )
        val result = com.haut.assistant.run.RunTrack.simulate(
            loop, com.haut.assistant.run.RunTrack.Config(targetDistanceM = distance)
        )
        if (result.samples.size < 3) return AgentTools.Result(false, "轨迹没生成出来（参数不对？）")
        val r = api.pushFreeRun(result, lat, lng)
        return when (r) {
            is com.haut.assistant.net.NetResult.Ok ->
                AgentTools.Result(true, ProtocolSubmit.doneText("run.free", r.data))
            is com.haut.assistant.net.NetResult.NeedLogin ->
                AgentTools.Result(false, "闪动登录失效了（" + r.hint + "），重新登录一次。")
            else -> AgentTools.Result(false, "提交没成功：" + r.message())
        }
    }

    // ────────────────────────── 多模态 ──────────────────────────

    private fun mediaProbe(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").ifBlank { args.optString("file") }.trim()
        val path = args.optString("path").trim()
        val f = MediaDigTool.staged(ctx, name, path)
            ?: return AgentTools.Result(
                false,
                "找不到这个文件（" + (if (path.isNotBlank()) path else name) +
                    "）。要给工作区里的名字，或者开了「全部文件访问」后给绝对路径。"
            )
        val frames = File(ctx.cacheDir, "frames").apply { mkdirs() }
        val r = MediaDigTool.probe(f, frames)
        val sb = StringBuilder(MediaDig.summaryOf(r))
        if (r.facts != null) {
            sb.append("\n\n").append(PromptBack.imagePrompt(r.facts))
        }
        sb.append("\n\n").append(MediaDig.HONEST_LIMIT)
        // 视频的第一帧当附件（模型能不能看由上游决定；不能看就以文字为准）
        val shot = r.frames.firstOrNull().orEmpty()
        return AgentTools.Result(true, sb.toString().trim(), shotPath = shot)
    }

    // ────────────────────────── 网页 ──────────────────────────

    /**
     * 打开网页（`open=true`）或抓成文字。
     *
     * 抓取与 `net.read` 同一套（去 script/style、去标签、压空白）；**不执行 JS**，
     * 纯前端渲染的页面会读不到正文 —— 那时如实说，并建议用 `web.feed` 看屏幕。
     */
    private fun webBrowse(ctx: Context, args: JSONObject): AgentTools.Result {
        val url = args.optString("url").trim()
        if (!url.startsWith("http")) return AgentTools.Result(false, "要给 http(s) 链接")
        if (args.optBoolean("open", false)) {
            val ok = runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
            return if (ok) AgentTools.Result(true, "已用浏览器打开：" + url)
            else AgentTools.Result(false, "打不开这个链接（没有能处理它的应用）。")
        }
        val limit = args.optInt("limit", 4000).coerceIn(400, 12000)
        val html = runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.requestMethod = "GET"
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) HautAssistant")
            c.inputStream.bufferedReader(Charsets.UTF_8).readText()
        }.getOrElse { e ->
            return AgentTools.Result(false, "抓不到这个页面：" + (e.message ?: e.javaClass.simpleName))
        }
        var text = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = com.haut.assistant.campus.CampusNewsText.unescape(text)
        text = text.replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) {
            return AgentTools.Result(
                false,
                "页面里没读到正文（多半是纯前端渲染）。可以改用 web.feed 打开它、像真人一样滑着看。"
            )
        }
        return AgentTools.Result(true, "来自 " + url + "（截取前 " + limit + " 字）：\n" + text.take(limit))
    }

    /**
     * **像真人一样刷信息流**：打开应用/网页 → 连续上滑 → 把每一屏读到的字收集起来。
     *
     * 这是「刷抖音/刷小红书」在无障碍层面能做到的样子：**看**（读屏文字）、**翻**（上滑），
     * 但不点赞、不评论、不私信 —— 那是[PromptBack]说的「只做用户说的事」的边界。
     *
     * @param args app/pkg（要给一个）· url · n（滑几次，1–12）
     */
    private suspend fun webFeed(ctx: Context, args: JSONObject): AgentTools.Result {
        val svc = com.haut.assistant.service.AgentA11yService.get()
            ?: return AgentTools.Result(false, "刷信息流要读屏与滑动，得先开「无障碍服务」（设置 → 无障碍自检）。")
        val n = args.optInt("n", 5).coerceIn(1, 12)
        val url = args.optString("url").trim()
        val pkg = args.optString("pkg").trim()
        val app = args.optString("app").trim()
        if (url.isNotBlank()) {
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        } else if (app.isNotBlank() || pkg.isNotBlank()) {
            // 用现成的 phone.open（它自己会做别名匹配、包可见性、启动失败的原因）
            val opened = AgentTools.run(
                ctx, "phone.open",
                JSONObject().put("pkg", pkg).put("app", app).put("name", app).toString()
            )
            if (!opened.ok) return AgentTools.Result(false, opened.text)
        } else {
            return AgentTools.Result(false, "要给 app / pkg / url 里的一个：要刷哪个？")
        }
        Thread.sleep(1800)
        val seen = LinkedHashSet<String>()
        val perScreen = StringBuilder()
        for (i in 0 until n) {
            val text = runCatching { svc.screenText(1500) }.getOrDefault("")
            for (line in text.split("\n")) {
                val t = line.trim()
                if (t.length >= 4 && seen.add(t)) perScreen.append(t).append("\n")
            }
            if (i < n - 1) {
                runCatching { svc.scroll("down", 0.72f) }
                Thread.sleep(1200)
            }
        }
        if (seen.isEmpty()) return AgentTools.Result(false, "滑了 " + n + " 屏，一个字都没读到（页面可能是视频/图片为主）。")
        val sb = StringBuilder("刷了 " + n + " 屏，收集到 " + seen.size + " 行新内容：\n")
        sb.append(perScreen.toString().take(2500))
        sb.append("\n（只读到了屏幕上的文字，没说看懂了画面。）")
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ────────────────────────── 生成 ──────────────────────────

    private fun drawImage(ctx: Context, args: JSONObject): AgentTools.Result {
        val kind = DrawSpec.kindOf(args.optString("kind"))
        val title = args.optString("title").ifBlank { args.optString("name") }
        val labels = ArrayList<String>()
        val values = ArrayList<Double>()
        args.optJSONArray("labels")?.let { arr -> for (i in 0 until arr.length()) labels.add(arr.optString(i)) }
        args.optJSONArray("values")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                val d = when (v) {
                    is Number -> v.toDouble()
                    is String -> v.toDoubleOrNull() ?: 0.0
                    else -> 0.0
                }
                values.add(d)
            }
        }
        val steps = ArrayList<String>()
        args.optJSONArray("steps")?.let { arr -> for (i in 0 until arr.length()) steps.add(arr.optString(i)) }
        val chart = DrawSpec.Chart(kind, title, labels, values, steps)
        DrawSpec.validate(chart)?.let { return AgentTools.Result(false, it) }
        val dir = com.haut.assistant.ai.AppOps.downloadDir(ctx)
        val out = DrawTool.render(ctx, chart, dir)
            ?: return AgentTools.Result(false, "画不出来（内存不够或者下载目录不可写）。")
        val kindText = when (kind) {
            DrawSpec.Kind.BARS -> "柱状图"
            DrawSpec.Kind.LINE -> "折线图"
            DrawSpec.Kind.PIE -> "饼图"
            DrawSpec.Kind.FLOW -> "流程图"
        }
        return AgentTools.Result(
            true, "已画好" + kindText + "：" + out.absolutePath + "\n（" + out.length() / 1024 + " KB，1080×1440 PNG）"
        )
    }

    private fun audioMake(ctx: Context, args: JSONObject): AgentTools.Result {
        val preset = args.optString("preset").trim()
        val melody = args.optString("melody").trim()
        val wave = when (args.optString("wave").trim().lowercase()) {
            "square", "方波" -> ToneSpec.Wave.SQUARE
            "triangle", "三角" -> ToneSpec.Wave.TRIANGLE
            "noise", "噪声" -> ToneSpec.Wave.NOISE
            else -> ToneSpec.Wave.SINE
        }
        var notes: List<ToneSpec.Note> = emptyList()
        var label = ""
        when {
            preset.lowercase() == "noise" || preset == "白噪声" || preset == "雨声" -> {
                val sec = args.optInt("seconds", 20).coerceIn(1, 120)
                val pcm = ToneSpec.noise(sec)
                val f = writeAudio(ctx, ToneSpec.wav(pcm), "白噪声-" + sec + "秒")
                return AgentTools.Result(true, "已生成白噪声 " + sec + " 秒：" + f.absolutePath + "（" + f.length() / 1024 + " KB）")
            }
            preset.lowercase() == "metronome" || preset == "节拍器" -> {
                val bpm = args.optInt("bpm", 90).coerceIn(30, 240)
                val sec = args.optInt("seconds", 20).coerceIn(1, 120)
                notes = ToneSpec.metronome(bpm, sec)
                label = "节拍器 " + bpm + " 拍/分"
            }
            melody.isNotBlank() -> {
                notes = ToneSpec.parseMelody(melody)
                    ?: return AgentTools.Result(false, "melody 看不懂。写成「C4:300 E4:300 G4:600」这种（音名:毫秒）。")
                label = "旋律"
            }
            else -> {
                notes = ToneSpec.preset(preset)
                    ?: return AgentTools.Result(
                        false,
                        "要生成什么声音？preset 可选 done/hint/error/heart/type、metronome、noise，" +
                            "或者直接给 melody（如 C4:300 E4:300 G4:600）。"
                    )
                label = "提示音 " + preset
            }
        }
        val pcm = ToneSpec.render(notes, wave)
        if (pcm.isEmpty()) return AgentTools.Result(false, "没生成出采样（音符是不是全空的？）")
        val f = writeAudio(ctx, ToneSpec.wav(pcm), label)
        return AgentTools.Result(
            true,
            "已生成" + label + "：" + f.absolutePath + "\n" + ToneSpec.describe(notes) +
                "（" + f.length() / 1024 + " KB，16 位单声道 WAV）"
        )
    }

    private fun writeAudio(ctx: Context, bytes: ByteArray, label: String): File {
        val dir = com.haut.assistant.ai.AppOps.downloadDir(ctx)
        if (!dir.isDirectory) dir.mkdirs()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA).format(java.util.Date())
        val safe = label.map { if (it in "\\/:*?\"<>| " || it.code < 0x20) '_' else it }.joinToString("").take(24)
        val out = File(dir, safe + "-" + stamp + ".wav")
        FileOutputStream(out).use { it.write(bytes) }
        return out
    }

    // ────────────────────────── 视频 ──────────────────────────

    /**
     * **图片序列 → MP4**（2026-12-02 用户要求「生成视频」）。
     *
     * 参数：`images`（数组：绝对路径或工作区文件名）、`seconds`（每张秒数）、`fps`、
     * `title`、`size`（`竖屏`/`横屏`，或显式给 `width`/`height`）、`caption`。
     * **只做图片轮播**：没有文生视频、没有配乐 —— 回话里会直说。
     */
    private fun videoMake(ctx: Context, args: JSONObject): AgentTools.Result {
        val arr = args.optJSONArray("images")
            ?: return AgentTools.Result(false, "要给 images 数组（每项一个图片路径或工作区文件名）。")
        val paths = ArrayList<String>()
        val bad = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val one = arr.optString(i).trim()
            if (one.isEmpty()) continue
            val f = MediaDigTool.staged(ctx, one, if (one.startsWith("/")) one else "")
            if (f == null) bad.add(one) else paths.add(f.absolutePath)
        }
        if (paths.isEmpty()) {
            return AgentTools.Result(
                false,
                "一张图都没读到：" + bad.joinToString("、").take(200) +
                    "（要给绝对路径，或者先把图放进工作区）"
            )
        }
        val size = args.optString("size").trim()
        val plan = VideoSpec.Plan(
            images = paths,
            perImageSec = args.optInt("seconds", 3),
            fps = args.optInt("fps", 24),
            width = args.optInt("width", if (size == "横屏") 1920 else 1080),
            height = args.optInt("height", if (size == "横屏") 1080 else 1920),
            title = args.optString("title").trim(),
            caption = if (args.has("caption")) args.optBoolean("caption", true) else true
        )
        VideoSpec.validate(VideoSpec.normalize(plan))?.let { return AgentTools.Result(false, it) }
        val dir = com.haut.assistant.ai.AppOps.downloadDir(ctx)
        if (!dir.isDirectory) dir.mkdirs()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
            .format(java.util.Date())
        val out = File(dir, VideoSpec.fileName(plan.title, stamp))
        val made = VideoTool.make(plan, out)
        if (made == null) {
            return AgentTools.Result(false, "没生成出视频：" + VideoTool.lastError)
        }
        val mb = String.format(java.util.Locale.US, "%.1f", made.length() / 1048576.0)
        return AgentTools.Result(
            true,
            "已生成视频：" + made.absolutePath + "\n" +
                VideoSpec.describe(plan) + "，" + mb + " MB\n" +
                (if (bad.isEmpty()) "" else "（这几张没读到、跳过了：" + bad.joinToString("、").take(120) + "）\n") +
                "说明：这只是**图片轮播 + 字幕**，没有文生视频、也没有配音；要配乐得另做一条音轨。"
        )
    }

    /**
     * **找出 / 清掉 `(invalid)` 这类系统兜底文件**（`file.invalid`，2026-12-02）。
     *
     * 它们是「写文件时 displayName 为空」留下的垃圾（见 [WorkspacePath] 的坑）。
     * 现在写入已经不会再产生，但用户手机上可能还留着旧的：
     * 不带 `delete` 只列，带 `delete:true` 才删（写操作，按授权策略确认）。
     */
    private fun invalidFiles(ctx: Context, args: JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val dir = args.optString("dir").trim()
        val names = Workspace.listIn(ctx, tree, dir)
        val bad = names.filter { !it.endsWith("/") && WorkspacePath.isInvalidName(it) }
        if (bad.isEmpty()) return AgentTools.Result(true, "工作区里没有 (invalid) 这类兜底文件。")
        if (!args.optBoolean("delete", false)) {
            return AgentTools.Result(
                true,
                "找到 " + bad.size + " 个系统兜底文件（当初写文件时名字丢了）：\n" +
                    bad.joinToString("\n") { "· " + it } +
                    "\n要删就说「删掉这些」，我再带 delete 执行（会先问你）。"
            )
        }
        var ok = 0
        val failed = ArrayList<String>()
        for (n in bad) {
            if (Workspace.deleteIn(ctx, tree, dir, n)) ok++ else failed.add(n)
        }
        return AgentTools.Result(
            failed.isEmpty(),
            "删掉 " + ok + " 个" + (if (failed.isEmpty()) "" else "，失败 " + failed.size + " 个：" + failed.joinToString("、"))
        )
    }

    // ────────────────────────── 工程体检 ──────────────────────────

    /**
     * **工程体检**（`project.check`）：看结构、缺什么、在电脑上怎么打。
     *
     * 手机不代编（没有 JDK/SDK/dotnet），但「编译失败最多的是结构问题」这件事可以就地查。
     * 只读，不改任何文件。
     */
    private fun projectCheck(args: JSONObject): AgentTools.Result {
        val raw = args.optString("path").trim().ifBlank { args.optString("dir").trim() }
        if (raw.isEmpty()) return AgentTools.Result(false, "要给工程目录的绝对路径（如 /sdcard/AndroidApp）。")
        val root = File(raw)
        if (!root.isDirectory) return AgentTools.Result(false, "这不是一个目录：" + raw)
        val names = runCatching { root.list()?.toList().orEmpty() }.getOrDefault(emptyList())
        val kind = ProjectCheck.detect(names)
        val csproj = names.firstOrNull { it.endsWith(".csproj") }
        fun exists(rel: String): Boolean {
            if (rel == "__any_csproj__") return csproj != null
            return File(root, rel).exists()
        }
        fun read(rel: String): String? {
            val f = if (rel == "__any_csproj__") (csproj?.let { File(root, it) } ?: return null) else File(root, rel)
            if (!f.isFile) return null
            return runCatching {
                f.inputStream().use { ins ->
                    val buf = ByteArray(8192)
                    val n = ins.read(buf)
                    if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
                }
            }.getOrNull()
        }
        val findings = ProjectCheck.checks(kind, ::exists, ::read)
        val sb = StringBuilder()
        sb.append("工程：").append(root.absolutePath).append("\n")
        sb.append("类型：").append(kind.label).append("（").append(names.size).append(" 个顶层条目）\n")
        sb.append("体检：").append(ProjectCheck.summary(findings)).append("\n")
        for (f in findings) sb.append(ProjectCheck.line(f)).append("\n")
        sb.append("\n怎么打：").append(ProjectCheck.buildHint(kind)).append("\n")
        sb.append("（这台手机只能体检，不能真的编译打包 —— 没有 JDK / Android SDK / .NET SDK。）")
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ────────────────────────── 反推提示词 ──────────────────────────
    private fun promptBack(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").trim()
        if (text.isNotEmpty()) return AgentTools.Result(true, PromptBack.textPrompt(text))
        val name = args.optString("name").ifBlank { args.optString("file") }.trim()
        val path = args.optString("path").trim()
        if (name.isBlank() && path.isBlank()) {
            return AgentTools.Result(
                false,
                "要反推什么？给我 text（一段文字）、或者 name/path（图片/音视频）。"
            )
        }
        val f = MediaDigTool.staged(ctx, name, path)
            ?: return AgentTools.Result(false, "找不到这个文件：" + (if (path.isNotBlank()) path else name))
        val kind = MediaDig.kindOf(f.name)
        if (kind == MediaDig.Kind.IMAGE) {
            val facts = MediaDigTool.imageFacts(f)
                ?: return AgentTools.Result(false, "这张图解不开，读不到像素。")
            return AgentTools.Result(true, PromptBack.imagePrompt(facts))
        }
        if (kind == MediaDig.Kind.AUDIO || kind == MediaDig.Kind.VIDEO) {
            val r = MediaDigTool.probe(f, File(ctx.cacheDir, "frames").apply { mkdirs() })
            return AgentTools.Result(true, PromptBack.mediaPrompt(r.name, r.kind, r.durationMs, r.env, r.frames.size))
        }
        return AgentTools.Result(false, "这种文件（" + kind.name.lowercase() + "）反推不了提示词。")
    }

    // ────────────────────────── 多文件 / 压缩包 ──────────────────────────

    /** 一次写多个文件（工作区）。 */
    private fun writeMany(ctx: Context, args: JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区（设置 → 工作区）。")
        val arr = args.optJSONArray("files") ?: return AgentTools.Result(false, "给 files 数组：[{name,text}]")
        if (arr.length() == 0) return AgentTools.Result(false, "files 是空的。")
        if (arr.length() > 20) return AgentTools.Result(false, "一次最多写 20 个文件。")
        var ok = 0
        val failed = StringBuilder()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                failed.append("· 第 ").append(i + 1).append(" 项不是对象，跳过\n")
                continue
            }
            val name = o.optString("name").trim().ifBlank { o.optString("path").trim() }
            val body = if (o.has("text")) o.optString("text") else o.optString("content")
            val dir = o.optString("dir").trim()
            if (name.isBlank()) {
                failed.append("· 第 ").append(i + 1).append(" 项没给 name，跳过\n")
                continue
            }
            val done = Workspace.writeTextIn(ctx, tree, dir, name, body, o.optBoolean("append", false))
            if (done) ok++ else failed.append("· 写不进去：").append(name).append("\n")
        }
        val head = "写了 " + ok + "/" + arr.length() + " 个文件"
        return AgentTools.Result(ok > 0, if (failed.isEmpty()) head else head + "\n没成功的：\n" + failed)
    }

    /**
     * 把压缩包**临时**解到缓存目录，直接读里面的文件（不往工作区落）。
     *
     * 与 `file.zipread` 的区别：那个只能读一个文本条目；这个能列全部、能读多个、
     * 也能把抽出来的文件路径交给后续工具（看图、转文档）。
     * 缓存目录系统自己会清，**这里不承诺永久保留**。
     */
    private fun zipOpen(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要打开哪个压缩包？给 name")
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val bytes = Workspace.readBytesIn(ctx, tree, args.optString("dir").trim(), name, 256 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 " + name + "（可能不在工作区根目录）")
        val z = com.haut.assistant.files.ArchiveTool.unzip(bytes)
        if (!z.ok) return AgentTools.Result(false, "不是 zip 或已损坏")
        val root = ZipPlan.stripCommonRoot(z.entries.map { it.name })
        val base = File(ctx.cacheDir, "zip/" + ZipPlan.folderNameOf(name)).apply { deleteRecursively(); mkdirs() }
        var n = 0
        val list = ArrayList<String>()
        for (e in z.entries) {
            if (ZipPlan.isDirEntry(e.name)) continue
            val segs = ZipPlan.entryPathOf(ZipPlan.stripRoot(e.name, root))
            if (segs.isEmpty()) continue
            val target = File(base, segs.joinToString("/"))
            runCatching {
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { it.write(e.bytes) }
            }
            if (target.isFile) {
                n++
                if (list.size < 80) list.add(target.absolutePath + "（" + MediaDig.sizeText(target.length()) + "）")
            }
        }
        val want = args.optString("entry").trim()
        if (want.isNotBlank()) {
            val hit = File(base, want)
            if (hit.isFile && hit.length() <= 512 * 1024) {
                val text = runCatching { String(hit.readBytes(), Charsets.UTF_8) }.getOrNull()
                if (text != null && text.none { it == '\u0000' }) {
                    return AgentTools.Result(true, "临时解到 " + base.absolutePath + "\n" + want + " 的内容：\n" + text)
                }
            }
        }
        return AgentTools.Result(
            true,
            "把 " + name + " 临时解到：" + base.absolutePath + "（" + n + " 个文件）\n" +
                list.joinToString("\n") { "· " + it } +
                (if (n > list.size) "\n…还有 " + (n - list.size) + " 个" else "") +
                "\n（缓存目录，系统会自己清；要长期留着就用 file.unzip 解到工作区。）"
        )
    }

    // ────────────────────────── 子代理 ──────────────────────────

    /**
     * **并行问几个互不相干的小问题**（子代理）。
     *
     * 自 8.34.0 起：子代理**可以用只读工具**（查课表/读文件/搜文档/抓网页文字…），
     * 但**不许碰屏幕、不许改删文件、不许开子代理** —— 见 [SubAgentPlan.toolAllowed]。
     * 每个子代理最多 [SubAgentPlan.MAX_ROUNDS] 轮、每轮只做一个工具（和主代理一样「看一步走一步」）。
     *
     * 每个子代理自己开一条**临时会话**（上下文互不污染），跑完就把那条会话删掉，
     * 不在用户的会话列表里留 8 条「子代理任务」。
     */
    private suspend fun spawn(ctx: Context, args: JSONObject): AgentTools.Result {
        val on = Prefs.agentSubAgentOn(ctx)
        val limit = SubAgentPlan.limitOf(on, Prefs.agentSubAgentLimit(ctx))
        val arr = args.optJSONArray("tasks")
            ?: return AgentTools.Result(false, "要给 tasks 数组，每个是一句独立的小问题。")
        val tasks = ArrayList<String>()
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { tasks.add(it) }
        SubAgentPlan.validate(tasks, limit)?.let { return AgentTools.Result(false, it) }
        val clean = SubAgentPlan.clean(tasks, limit)
        val token = Prefs.aiWebToken(ctx)
        val console = Prefs.aiConsoleToken(ctx)
        if (token.isBlank()) return AgentTools.Result(false, "子代理也要用「工大 AI」的票：先去 AI 页登录。")
        val contextText = args.optString("context").trim()
        val appCode = Prefs.aiAppCode(ctx)

        // 子代理能用的工具：主代理那套白名单里再筛「只读 + 不抢操作」
        val mode = AgentSpec.Mode.entries.firstOrNull { it.key == Prefs.agentMode(ctx) } ?: AgentSpec.Mode.PRO
        val tier = AgentSpec.Tier.entries.firstOrNull { it.key == Prefs.agentTier(ctx) } ?: AgentSpec.Tier.NO_ROOT
        val perm = AgentSpec.Permission.of(Prefs.agentPermission(ctx))
        val all = AgentSpec.availableTools(mode, tier, perm, shellOn = false, askOn = false, subAgentsOn = false)
        val allowWrite = args.optBoolean("write", false)
        val names = if (Prefs.agentSubAgentToolsOn(ctx)) SubAgentPlan.toolNames(all, allowWrite) else emptyList()
        val tools = all.filter { it.name in names }
        val toolNames = tools.map { it.name }

        val children = coroutineScope {
            clean.mapIndexed { idx, task ->
                async(Dispatchers.IO) {
                    // 一个子代理卡死不能拖住整组（2026-12-03）：最多 3 分钟
                    kotlinx.coroutines.withTimeoutOrNull(180_000) {
                        runChild(ctx, token, console, appCode, contextText, task, idx + 1, clean.size, tools, toolNames)
                    } ?: SubAgentPlan.Child(
                        idx + 1, task, "子代理超时（3 分钟没答完）", false, emptyList(), 0
                    )
                }
            }.awaitAll()
        }
        val okCount = children.count { it.ok }
        val used = children.sumOf { it.tools.size }
        val tail = if (used > 0) "\n（子代理一共查了 " + used + " 次工具）" else ""
        return AgentTools.Result(okCount > 0, SubAgentPlan.merge(children) + tail)
    }

    /** 跑一个子代理：最多几轮，每轮只做一个只读工具。 */
    private suspend fun runChild(
        ctx: Context,
        token: String,
        console: String,
        appCode: String,
        contextText: String,
        task: String,
        index: Int,
        total: Int,
        tools: List<AgentSpec.Tool>,
        toolNames: List<String>
    ): SubAgentPlan.Child {
        var conv = ""
        var carry = ""
        var answer = ""
        var ok = false
        var rounds = 0
        var lastHadCalls = false
        val used = ArrayList<String>()
        while (rounds < SubAgentPlan.MAX_ROUNDS) {
            rounds++
            val base = SubAgentPlan.promptOf(task, contextText, index, total, toolNames)
            // **第一轮教格式，后面只给工具返回**（2026-12-03）：子代理也是同一条会话，
            // 每轮重发工具清单只会更慢。
            val q = if (rounds == 1) base else "[子任务]\n" + task + "\n\n[前几轮工具返回]\n" + carry +
                "\n\n还差数据就再调一个工具；够了就直接回答，别再调。"
            val r = AiChat.send(
                token = token, cookieHeader = "", query = q, conversationId = conv,
                fileIds = emptyList(), consoleToken = console, online = "否", appCode = appCode
            )
            if (r.conversationId.isNotBlank()) conv = r.conversationId
            if (!r.ok) {
                answer = r.why
                ok = false
                break
            }
            answer = r.answer
            ok = true
            val calls = AgentSpec.parseCalls(r.answer, tools)
            lastHadCalls = calls.isNotEmpty()
            if (calls.isEmpty()) break
            val call = calls.first()
            if (!SubAgentPlan.toolAllowed(call.tool)) {
                carry = AgentLoop.carryOf(carry, "「" + call.tool + "」子代理不许用，换个只读工具或直接回答")
                continue
            }
            val why = SubAgentPlan.argsAllowed(call.tool, call.argsJson)
            if (why != null) {
                return SubAgentPlan.Child(index, task, why, false, used, rounds)
            }
            val res = runCatching { AgentTools.run(ctx, call.tool, call.argsJson) }.getOrNull()
                ?: AgentTools.Result(false, "这个工具在这台手机上跑不了")
            used.add(call.tool)
            carry = AgentLoop.carryOf(carry, call.tool + " → " + res.text.take(500))
        }
        if (rounds >= SubAgentPlan.MAX_ROUNDS && lastHadCalls) {
            // 最后一轮还在调工具 = 没答完，别把它当成功（用户要的是答案，不是「它还在查」）
            ok = false
            answer = (answer + "\n（子代理用完了 " + SubAgentPlan.MAX_ROUNDS + " 轮工具，还没答完）").trim()
        } else if (rounds >= SubAgentPlan.MAX_ROUNDS && answer.isBlank()) {
            answer = "子代理连着调了 " + SubAgentPlan.MAX_ROUNDS + " 轮工具还没答完"
        }
        // 临时会话用完就删（删不掉也不影响结果，只是服务端会留一条空会话）
        if (conv.isNotBlank()) runCatching { AiChat.deleteConversation(token, console, conv, appCode) }
        return SubAgentPlan.Child(index, task, answer, ok, used, rounds)
    }
}
