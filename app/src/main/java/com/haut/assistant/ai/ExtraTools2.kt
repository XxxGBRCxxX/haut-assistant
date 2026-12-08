package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * **第三批工具**（2026-12-01 用户要求「其余候选全部加上」），外加**定时任务**。
 *
 * 与 [ExtraTools] 一样：认不出的工具回 null，让 [AgentTools] 继续往后走。
 *
 * 名单（12 + 3）：
 * - 登录：`security.login`
 * - 批量：`file.batch`
 * - 校历：`app.calendar`
 * - 备份：`file.watch` / `file.restore`
 * - 候选：`device.hostname` `net.ping` `app.gradequery` `app.examtomorrow` `file.sync`
 *         `phone.longpress` `phone.scroll` `ai.summarize`
 * - 定时任务：`task.add` `task.list` `task.remove`
 */
object ExtraTools2 {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? =
        withContext(Dispatchers.IO) {
            when (tool) {
                "security.login" -> login(ctx, args)
                "file.batch" -> batch(ctx, args)
                "app.calendar" -> calendar(ctx, args)
                "file.watch" -> watch(ctx, args)
                "file.restore" -> restore(ctx, args)
                "device.hostname" -> hostname(ctx)
                "net.ping" -> ping(ctx, args)
                "app.gradequery" -> gradeQuery(ctx, args)
                "app.examtomorrow" -> examTomorrow(ctx)
                "file.sync" -> sync(ctx, args)
                "phone.longpress" -> longPress(args)
                "phone.scroll" -> scroll(args)
                "ai.summarize" -> summarize(args)
                "task.add" -> taskAdd(ctx, args)
                "task.agent" -> taskAgent(ctx, args)
                "task.list" -> taskList(ctx)
                "task.remove" -> taskRemove(ctx, args)
                "event.add" -> eventAdd(ctx, args)
                "event.list" -> eventList(ctx)
                "event.remove" -> eventRemove(ctx, args)
                "app.open" -> appOpen(ctx, args)
                "phone.deeplink" -> deepLink(ctx, args)
                "app.appsize" -> appSize(ctx, args)
                "app.uninstall" -> appUninstall(ctx, args)
                "app.extractapk" -> appExtract(ctx, args)
                "app.install" -> appInstall(ctx, args)
                "net.fetch" -> netFetch(ctx, args)
                // 办公（2026-12-01）：Word / Excel / PPT 读写 + Word→PDF
                "office.new" -> com.haut.assistant.ai.OfficeTools.newEmpty(
                    ctx, args.optString("kind"), args.optString("name")
                )
                "office.doc" -> com.haut.assistant.ai.OfficeTools.writeDoc(
                    ctx, args.optString("name"), args.optString("title"), linesOf(args)
                )
                "office.sheet" -> com.haut.assistant.ai.OfficeTools.writeSheet(
                    ctx, args.optString("name"), rowsOf(args), args.optString("sheet")
                )
                "office.slides" -> com.haut.assistant.ai.OfficeTools.writeSlides(
                    ctx, args.optString("name"), slidesOf(args), args.optString("title")
                )
                "office.read" -> com.haut.assistant.ai.OfficeTools.read(
                    ctx, args.optString("path").ifBlank {
                        com.haut.assistant.ui.Files.resolve(ctx, args.optString("name"))
                    }
                )
                "office.toPdf" -> com.haut.assistant.ai.OfficeTools.toPdf(
                    ctx, args.optString("path").ifBlank {
                        com.haut.assistant.ui.Files.resolve(ctx, args.optString("name"))
                    }
                )
                "office.toWord" -> com.haut.assistant.ai.OfficeTools.pdfToDoc()
                "cal.ics" -> exportIcs(ctx, args)
                "file.renameRule" -> renameRule(ctx, args)
                "file.search" -> fileSearch(ctx, args)
                "log.export" -> logExport(ctx)
                "app.runstats" -> runStats(ctx, args)
                "app.xxtgrades" -> xxtGrades(ctx)
                "app.xueshi" -> xueshi(ctx, args)
                // 协议文档 + 平台凭据（2026-12-01）
                "doc.list" -> com.haut.assistant.ai.DocTools.list(ctx)
                "doc.search" -> com.haut.assistant.ai.DocTools.search(
                    ctx, args.optString("q").ifBlank { args.optString("text") }, args.optInt("max", 20)
                )
                "doc.read" -> com.haut.assistant.ai.DocTools.read(
                    ctx, args.optString("doc").ifBlank { args.optString("name") },
                    args.optInt("from", 1), args.optInt("lines", 200)
                )
                "cookie.list" -> com.haut.assistant.ai.DocTools.listCookies(ctx)
                "cookie.get" -> com.haut.assistant.ai.DocTools.getCookie(
                    ctx, args.optString("platform"), args.optBoolean("raw", false),
                    // 只有「完全信任（免授权）」才给明文；「每次询问 / 不允许」一律打码
                    allowRaw = com.haut.assistant.ai.AgentSpec.Permission
                        .of(com.haut.assistant.data.prefs.Prefs.agentPermission(ctx)) ==
                        com.haut.assistant.ai.AgentSpec.Permission.TRUST
                )
                else -> null
            }
        }

    // ───────────────────────── 登录 ─────────────────────────

    /**
     * **替用户登录**（`security.login`，2026-12-01）。
     *
     * 前提：本机存着密码（统一登录时勾过「记住」）。没有密码就回「先去统一登录存一次」——
     * 我**不会**去问你要密码，也不会拿别的密码试。
     */
    private suspend fun login(ctx: Context, args: JSONObject): AgentTools.Result {
        val target = args.optString("target").trim().ifBlank { "图书馆" }
        val no = Prefs.studentNo(ctx).trim()
        if (no.isBlank()) return AgentTools.Result(false, "本机还没有学号：先去「统一登录」登一次")
        val pwd = runCatching {
            com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no + ".lib").ifBlank {
                com.haut.assistant.data.prefs.SecureStore.passwordOf(ctx, no)
            }
        }.getOrDefault("")
        if (pwd.isBlank()) {
            return AgentTools.Result(
                false,
                "本机没有存过密码（$no）。去「统一登录」把图书馆密码填一次并勾上记住，我下次就能替你登。"
            )
        }
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return AgentTools.Result(false, "还没有登录账号，无从下手")
        val lib = com.haut.assistant.lib.LibClients(ctx)
        val out = com.haut.assistant.lib.LibAutoLogin.run(lib, id, no, pwd)
        val ok = out.opacOk || out.wslibOk
        return AgentTools.Result(ok, if (ok) "已登录 $target（学号 $no）" else "登录失败：" + out.line())
    }

    // ───────────────────────── 批量与备份 ─────────────────────────

    /**
     * **一次调用干 N 件事**（`file.batch`，2026-12-01）。
     *
     * 为什么要有它：`AgentLoop.MAX_ROUNDS = 12`，一步一个工具调用的话，40 个 mp3 根本搬不完。
     * `ops` 是一个数组，每项 `{op, from, to, dir, toDir}`，逐条执行，最后报「成功 X / 失败 Y」。
     */
    private suspend fun batch(ctx: Context, args: JSONObject): AgentTools.Result {
        val arr = args.optJSONArray("ops") ?: return AgentTools.Result(false, "给 ops 数组")
        if (arr.length() == 0) return AgentTools.Result(false, "ops 是空的")
        if (arr.length() > 200) return AgentTools.Result(false, "一次最多 200 个操作（现在是 ${arr.length()}）")
        var ok = 0
        val fail = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val r = AgentTools.run(ctx, "file." + o.optString("op").trim(), o.toString())
            if (r.ok) ok++ else fail.add((o.optString("from").ifBlank { o.optString("op") }) + "：" + r.text.take(40))
        }
        val sb = StringBuilder("合计 ${arr.length()} 个操作：成功 $ok，失败 ${fail.size}")
        if (fail.isNotEmpty()) sb.append("\n失败的：\n").append(fail.take(8).joinToString("\n"))
        return AgentTools.Result(fail.isEmpty(), sb.toString().trim())
    }

    /** **改动前先备份清单**（`file.watch`）：把当前目录的快照写进 exports。 */
    private fun watch(ctx: Context, args: JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = args.optString("dir").trim().trim('/')
        val list = Workspace.listIn(ctx, tree, sub)
        if (list.isEmpty()) return AgentTools.Result(true, "这个目录现在是空的，没什么可备份")
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        val dir = java.io.File(ctx.filesDir, "exports/backup").apply { mkdirs() }
        val f = java.io.File(dir, "workspace-$stamp.txt")
        val head = "# 工作区备份 " + Prefs.agentWorkspaceName(ctx) + (if (sub.isBlank()) "" else " / $sub") + "\n"
        val ok = runCatching { f.writeText(head + list.joinToString("\n"), Charsets.UTF_8); true }.getOrDefault(false)
        return if (ok) AgentTools.Result(true, "已备份清单（${list.size} 项）：${f.name}。要回滚就说「用 file.restore 恢复 ${f.name}」")
        else AgentTools.Result(false, "备份写不进去（应用私有目录都写不了，可能是存储满了）")
    }

    /** **按备份清单回滚提示**：清单里有的、现在没有的，就是「丢了」的那些。 */
    private fun restore(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要恢复哪份备份？给 name（file.watch 返回的那个文件名）")
        val f = java.io.File(java.io.File(ctx.filesDir, "exports/backup"), name)
        if (!f.isFile) return AgentTools.Result(false, "没有这份备份：$name")
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val old = f.readText(Charsets.UTF_8).lines().drop(1).filter { it.isNotBlank() }.map { it.removeSuffix("/") }
        val now = Workspace.listIn(ctx, tree, "").map { it.removeSuffix("/") }.toSet()
        val missing = old.filter { it.substringAfter("（") !in now && it !in now }
        return if (missing.isEmpty()) AgentTools.Result(true, "清单里的 ${old.size} 项现在都还在，不需要恢复")
        else AgentTools.Result(
            true,
            "清单里有 ${old.size} 项，现在缺 ${missing.size} 项：\n" + missing.take(20).joinToString("\n") +
                "\n（本工具只报差异，不自动重建 —— 原文件在哪儿只有你知道；要恢复请告诉我源目录）"
        )
    }

    // ───────────────────────── 校历 ─────────────────────────

    /** **校历**（`app.calendar`）：第几周、这周起止、开学日。 */
    private fun calendar(ctx: Context, args: JSONObject): AgentTools.Result {
        val start = Prefs.schoolStartDate(ctx)
        if (start.isBlank()) {
            return AgentTools.Result(
                false,
                "本机还没设过校历（开学日）。告诉我「本学期 9 月 2 日开学」，我就记下来，以后第几周算得准。"
            )
        }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val startDate = runCatching { fmt.parse(start) }.getOrNull()
            ?: return AgentTools.Result(false, "记着的开学日「$start」不合法，改一下再试")
        val days = ((System.currentTimeMillis() - startDate.time) / 86400000L).toInt()
        // **还没开学时说「还没开学」**（2026-12-02 修）：以前 days 为负时 `days / 7 + 1`
        // 会算成第 1 周（Kotlin 的整数除法向 0 截断），再被 coerceIn 夹一下，看着像已开学一周。
        if (days < 0) {
            return AgentTools.Result(
                true,
                "还没开学：开学日是 " + start + "，还有 " + (-days) + " 天。" +
                    "（学期共 " + Prefs.schoolWeeks(ctx) + " 周；开学后我再算第几周。）"
            )
        }
        val week = days / 7 + 1
        val weeks = Prefs.schoolWeeks(ctx)
        val sb = StringBuilder()
        sb.append("开学日：").append(start).append("，本学期 ").append(weeks).append(" 周\n")
        sb.append("现在是第 ").append(week.coerceIn(1, weeks)).append(" 周")
        if (week > weeks) sb.append("（已经超过学期周数，是不是改过校历？）")
        sb.append("\n")
        val dow = com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance())
        sb.append("今天：周").append("一二三四五六日"[dow - 1]).append("\n")
        args.optInt("week", 0).takeIf { it > 0 }?.let { w ->
            val ws = startDate.time + (w - 1) * 7L * 86400000L
            val we = ws + 6L * 86400000L
            sb.append("第 ").append(w).append(" 周：").append(fmt.format(java.util.Date(ws)))
                .append(" ~ ").append(fmt.format(java.util.Date(we))).append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ───────────────────────── 网络 / 设备 ─────────────────────────

    /** 本机 IP 与网络接口名。 */
    private fun hostname(ctx: Context): AgentTools.Result {
        val ips = ArrayList<String>()
        runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList().forEach { ni ->
                if (!ni.isUp || ni.isLoopback) return@forEach
                ni.inetAddresses.toList().forEach { a ->
                    if (!a.isLoopbackAddress) ips.add(ni.name + " " + a.hostAddress)
                }
            }
        }
        if (ips.isEmpty()) return AgentTools.Result(false, "读不到本机 IP（可能没联网，或被系统限制）")
        return AgentTools.Result(true, "本机地址：\n" + ips.joinToString("\n") { "· $it" })
    }

    /** 连通性探测（TCP 连接，不用 ping 命令 —— 免 root 拿不到 raw socket）。 */
    private fun ping(ctx: Context, args: JSONObject): AgentTools.Result {
        val host = args.optString("host").trim().ifBlank { "chat.haut.edu.cn" }
        val port = args.optInt("port", 443)
        val t0 = System.currentTimeMillis()
        val ok = runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 3000); true } }
            .getOrDefault(false)
        val ms = System.currentTimeMillis() - t0
        return AgentTools.Result(
            ok,
            if (ok) "$host:$port 连得上（${ms}ms）" else "$host:$port 连不上（${ms}ms 内没连上）"
        )
    }

    /** 按课程名查单科成绩。 */
    private suspend fun gradeQuery(ctx: Context, args: JSONObject): AgentTools.Result {
        val key = args.optString("course").trim()
        if (key.isEmpty()) return AgentTools.Result(false, "要查哪门课？给 course（支持部分名字）")
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return AgentTools.Result(false, "还没有登录教务")
        val list = AppRepository.get(ctx).grades.allGrades(id)
        if (list.isEmpty()) return AgentTools.Result(false, "本机还没有缓存成绩（去「成绩」页拉一次）")
        val hit = list.filter { it.kcmc.contains(key, true) }
        if (hit.isEmpty()) return AgentTools.Result(true, "没有名字含「$key」的课程成绩")
        return AgentTools.Result(
            true,
            hit.joinToString("\n") { g ->
                "· " + g.kcmc + "  " + (g.cj.ifBlank { "没出成绩" }) +
                    (if (g.xf.isNotBlank()) "  " + g.xf + " 学分" else "") +
                    (if (g.jd.isNotBlank()) "  绩点 " + g.jd else "")
            }
        )
    }

    /** 明天有没有考试。 */
    private fun examTomorrow(ctx: Context): AgentTools.Result {
        val id = Prefs.curAccountId(ctx)
        val text = Prefs.examTexts(ctx, id)
        if (text.isBlank()) return AgentTools.Result(false, "本机还没有考试安排")
        val tomorrow = java.time.LocalDate.now().plusDays(1)
        val hits = text.split("\n").filter { it.isNotBlank() }.filter { line ->
            line.contains(tomorrow.toString().substring(5)) ||
                line.contains(tomorrow.monthValue.toString() + "月" + tomorrow.dayOfMonth + "日")
        }
        return if (hits.isEmpty()) AgentTools.Result(true, "明天（" + tomorrow + "）没有考试")
        else AgentTools.Result(true, "明天（" + tomorrow + "）有 ${hits.size} 场：\n" + hits.joinToString("\n") { "· $it" })
    }

    /**
     * **工作区 ↔ 下载目录 同步**（`file.sync`）。
     *
     * 只做「把一边多出来的文件复制到另一边」，**不删任何东西**（删是另一个动作，得单独确认）。
     */
    private fun sync(ctx: Context, args: JSONObject): AgentTools.Result {
        if (!com.haut.assistant.files.AllFiles.can(ctx)) {
            return AgentTools.Result(false, com.haut.assistant.files.AllFiles.deniedHint())
        }
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val toWorkspace = args.optBoolean("toWorkspace", true)
        val target = java.io.File("/sdcard/Download")
        if (!target.isDirectory) return AgentTools.Result(false, "/sdcard/Download 不存在")
        val onDisk = target.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet().orEmpty()
        val inWs = Workspace.listIn(ctx, tree, "").filterNot { it.endsWith("/") }
            .map { it.substringBefore("（") }.toSet()
        val diff = if (toWorkspace) onDisk - inWs else inWs - onDisk
        if (diff.isEmpty()) return AgentTools.Result(true, "两边文件一致（各 ${onDisk.size} / ${inWs.size} 个）")
        var copied = 0
        for (name in diff.take(50)) {
            val ok = if (toWorkspace) {
                val bytes = runCatching { java.io.File(target, name).readBytes() }.getOrNull()
                bytes != null && Workspace.writeBytesIn(ctx, tree, "", name, bytes)
            } else {
                val bytes = Workspace.readBytesIn(ctx, tree, "", name)
                bytes != null && runCatching { java.io.File(target, name).writeBytes(bytes) }.isSuccess
            }
            if (ok) copied++
        }
        return AgentTools.Result(
            true,
            "只有一边有的 ${diff.size} 个，已复制 $copied 个（方向：" +
                (if (toWorkspace) "下载 → 工作区" else "工作区 → 下载") + "）。只复制不删除。"
        )
    }

    // ───────────────────────── 手机手势 ─────────────────────────

    private fun longPress(args: JSONObject): AgentTools.Result {
        val x = args.optInt("x", -1)
        val y = args.optInt("y", -1)
        val text = args.optString("text").ifBlank { args.optString("desc") }
        val hold = args.optInt("holdMs", 800).toLong()
        val svc = com.haut.assistant.service.AgentA11yService.get()
            ?: return AgentTools.Result(false, com.haut.assistant.ai.PhonePlan.NO_A11Y)
        if (x >= 0 && y >= 0) {
            val r = svc.longPress(x, y, hold)
            return AgentTools.Result(r.startsWith("已在"), r)
        }
        if (text.isBlank()) return AgentTools.Result(false, "长按要给 x,y（屏幕坐标），或者给 text（先找到它再长按）")
        // 按文字找控件中心再长按
        val center = svc.findCenterOfText(text)
            ?: return AgentTools.Result(false, "屏幕上没找到「$text」")
        val r = svc.longPress(center.first, center.second, hold)
        return AgentTools.Result(r.startsWith("已在"), r)
    }

    private fun scroll(args: JSONObject): AgentTools.Result {
        val dir = args.optString("dir").ifBlank { "down" }
        val ratio = args.optDouble("ratio", 0.6).toFloat()
        val svc = com.haut.assistant.service.AgentA11yService.get()
            ?: return AgentTools.Result(false, com.haut.assistant.ai.PhonePlan.NO_A11Y)
        val r = svc.scroll(dir, ratio)
        return AgentTools.Result(r.startsWith("已向"), r)
    }

    // ───────────────────────── 长文压缩 ─────────────────────────

    /**
     * **长文本压缩**（`ai.summarize`）：不调模型，纯规则抽取。
     *
     * 为什么不用模型：这工具的目的就是「省 token」，再调一次模型就白省了。
     * 规则：按段落切，取前 N 段 + 每段首句，去重；总长超过 [maxChars] 就截断并标注。
     */
    private fun summarize(args: JSONObject): AgentTools.Result {
        val text = args.optString("text")
        if (text.isBlank()) return AgentTools.Result(false, "要压缩什么？给 text")
        val maxChars = args.optInt("maxChars", 600).coerceIn(120, 4000)
        val paras = text.split(Regex("\\n{1,}")).map { it.trim() }.filter { it.isNotEmpty() }
        val pick = ArrayList<String>()
        var used = 0
        for (p in paras) {
            val first = p.split(Regex("[。！？.!?]")).firstOrNull()?.trim().orEmpty()
            val line = if (first.length >= 12) first + "。" else p.take(80)
            if (used + line.length > maxChars) break
            if (pick.none { it == line }) {
                pick.add(line)
                used += line.length
            }
        }
        if (pick.isEmpty()) return AgentTools.Result(false, "这段文本抽不出摘要（太碎）")
        return AgentTools.Result(
            true,
            "摘要（原文 ${text.length} 字 → ${used} 字，${paras.size} 段取 ${pick.size} 句）：\n" +
                pick.joinToString("\n")
        )
    }

    // ───────────────────────── 学时（2026-12-01 用户要求「粘贴活动通知+文件」） ─────────────────────────

    /**
     * `app.xueshi`：学时统计 + **粘贴活动通知入库**。
     *
     * 两个用法：
     * - 不给 `text`：汇总（总学时、按分类、最近几条）—— 数据来自本机学时库（与「学时」页同一份）；
     * - 给 `text`（活动通知原文）：先**只解析不写**，回「分类 / 活动名 / 学时 / 凭什么这么判」；
     *   `apply=true` 才真写进学时库（`XsStore`），并把附件名记进这一条的图片列表。
     *
     * 为什么"先预览再写"：学时是要交给学校的材料，写错一条要手工返工；
     * 也让模型有机会把分类/学时跟用户对一遍。
     */
    private fun xueshi(ctx: Context, args: JSONObject): AgentTools.Result {
        val id = com.haut.assistant.data.prefs.Prefs.curAccountId(ctx)
        if (id <= 0) return AgentTools.Result(false, "还没有登录账号，读不到学时库")
        val book = com.haut.assistant.xueshi.XsStore.load(ctx, id)
        val text = args.optString("text").trim()
        if (text.isEmpty()) {
            if (book.entries.isEmpty()) {
                return AgentTools.Result(true, "学时库现在是空的。把活动通知原文发我（或说「粘贴学时」），我解析后再入库。")
            }
            val sb = StringBuilder("学时合计 " + com.haut.assistant.xueshi.XsRule.hoursText(book.totalHours) + " 学时，共 "
                + book.entries.size + " 条：\n")
            for ((cat, h) in book.hoursByCategory()) {
                if (h > 0) sb.append("· ").append(cat).append("：")
                    .append(com.haut.assistant.xueshi.XsRule.hoursText(h)).append(" 学时\n")
            }
            sb.append("最近 ").append(minOf(5, book.entries.size)).append(" 条：\n")
            for (e in book.entries.takeLast(5)) {
                sb.append("· ").append(e.title).append("（").append(e.category).append("，")
                    .append(com.haut.assistant.xueshi.XsRule.hoursText(e.hours)).append(" 学时）\n")
            }
            return AgentTools.Result(true, sb.toString().trim())
        }
        // 解析（不写）
        val v = com.haut.assistant.xueshi.XsClassify.classify(text)
        val title = v.title.ifBlank { com.haut.assistant.xueshi.XsClassify.titleOf(text) }
        val hours = v.hintHours ?: com.haut.assistant.xueshi.XsClassify.hoursOf(text)
        val catText = if (v.decided) v.category else "判断不了（请自己指定分类）"
        val head = "解析结果：\n· 分类：" + catText + "\n· 活动名：" + title.ifBlank { "（没认出来）" } +
            "\n· 学时：" + (hours?.let { com.haut.assistant.xueshi.XsRule.hoursText(it) } ?: "（正文没写，需你补）")
        if (!v.decided || title.isBlank() || hours == null) {
            return AgentTools.Result(
                false,
                head + "\n\n**没有入库**：至少有一样没拿准。把「活动名称 + 学时数 + 分类」直接说给我，" +
                    "或者说「就按这个入库」我再写。"
            )
        }
        if (!args.optBoolean("apply", false)) {
            return AgentTools.Result(true, head + "\n\n**这只是预览，还没写**：确定要记这条就说 apply=true。")
        }
        val files = ArrayList<String>()
        args.optJSONArray("files")?.let { a -> for (i in 0 until a.length()) files.add(a.optString(i)) }
        val entry = com.haut.assistant.xueshi.XsEntry(
            id = "xs-" + System.currentTimeMillis(),
            category = v.category,
            title = title,
            hours = hours,
            note = text.take(200),
            date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date()),
            images = files
        )
        com.haut.assistant.xueshi.XsStore.save(ctx, id, book.copy(entries = book.entries + entry))
        return AgentTools.Result(
            true,
            head + "\n\n已入库（第 " + (book.entries.size + 1) + " 条）。" +
                (if (files.isEmpty()) "" else "附件记了 " + files.size + " 个。") +
                "\n要导出材料包，去「学时 → 导出」。"
        )
    }

    // ───────────────────────── 闪动跑步统计 / 学习通课程（2026-12-01） ─────────────────────────

    /**
     * `app.runstats`：**闪动校园跑了多少次**。
     *
     * 用现成的 `SdApi`（和"自动校园跑"同一套登录态）：`todayDone()` 判今天跑没跑，
     * `sunRecords()` 拉记录列表，统计次数 / 有效里程 / 最近几条。
     *
     * 参数：`limit`（最近几条，默认 10，最大 30）。
     * 没登录时**如实说**去「统一登录」或「登录状态」里登一次，不编数据。
     */
    private fun runStats(ctx: Context, args: JSONObject): AgentTools.Result {
        val token = com.haut.assistant.data.prefs.Prefs.shandongToken(ctx)
        val satoken = com.haut.assistant.data.prefs.Prefs.shandongSatoken(ctx)
        if (token.isBlank() && satoken.isBlank()) {
            return AgentTools.Result(false, "闪动校园还没登录：去「登录状态」页给闪动登录一次，再问我就有数据了")
        }
        val limit = args.optInt("limit", 10).coerceIn(1, 30)
        val api = com.haut.assistant.run.SdApi(
            token = token,
            satoken = satoken,
            deviceId = com.haut.assistant.run.DeviceId.current(ctx)
        )
        val today = api.todayDone()
        val todayText = when (today) {
            is com.haut.assistant.net.NetResult.Ok ->
                if (today.data.first) "今天已跑：" + today.data.second else "今天还没跑"
            is com.haut.assistant.net.NetResult.NeedLogin -> "登录过期了（要重新登录闪动）"
            else -> "今天跑没跑没查出来：" + today.message("")
        }
        val rec = api.sunRecords(1, limit)
        val arr = rec.valueOrNull()?.let { j ->
            j.optJSONArray("data") ?: j.optJSONObject("data")?.optJSONArray("list") ?: j.optJSONArray("list")
        }
        if (arr == null) {
            return AgentTools.Result(
                false,
                todayText + "\n跑步记录没拉到：" + rec.message("服务端没给列表（可能没登录或接口改了）")
            )
        }
        var valid = 0
        var meters = 0L
        val lines = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val d = o.optInt("validDistance", o.optInt("distance", 0))
            val st = o.optInt("sunRunRecordStatus", 0)
            val t = o.optString("startTime").toLongOrNull() ?: 0L
            val whenText = if (t > 0)
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(t))
            else "时间不详"
            val ok = st == 1 && d > 0
            if (ok) { valid++; meters += d }
            lines.add("· " + whenText + "　" + d + " 米　" + (if (ok) "计入成绩" else "未计入（状态 " + st + "）"))
        }
        val head = todayText + "\n本次拉到 " + arr.length() + " 条（最近 " + limit + " 条里）：" +
            "计入成绩 " + valid + " 条，合计 " + meters + " 米。"
        return AgentTools.Result(true, head + (if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")))
    }

    /**
     * `app.xxtgrades`：学习通的课程与活动统计（**不是分数**）。
     *
     * 为什么这么写：超星（学习通）**没有公开的"我的成绩"接口** —— 分数要么在各门课的
     * `考试/作业` 详情里逐条查，要么在教务系统里。所以这里给的是能确定拿到的东西：
     * 你有哪些课（`mycourse/backclazzdata`），并把"要真成绩该去哪"说清楚。
     * 真成绩走 `app.gradequery`（教务）。
     */
    private suspend fun xxtGrades(ctx: Context): AgentTools.Result {
        // 学习通会话按账号存在 filesDir 下；取**最近存的那份可用会话**
        val header = runCatching {
            val now = System.currentTimeMillis()
            com.haut.assistant.xxt.XxtAccountStore.list(ctx)
                .mapNotNull { e -> com.haut.assistant.xxt.XxtAccountStore.session(ctx, e.uname, now) }
                .filter { com.haut.assistant.net.api.XxtSession.usable(it, now) }
                .maxByOrNull { it.savedAt }?.header.orEmpty()
        }.getOrDefault("")
        if (header.isBlank()) {
            return AgentTools.Result(
                false,
                "学习通还没登录：去「统一登录」给学习通登一次（HAUT里那条），再来问。\n" +
                    "另外：**学习通没有公开的成绩接口**，课程分数请在教务查（我可以直接帮你查教务成绩）。"
            )
        }
        val xxt = com.haut.assistant.net.api.XxtApi()
        xxt.restore(header)
        val r = xxt.courses()
        val list = r.valueOrNull()
            ?: return AgentTools.Result(false, "拉学习通课程失败：" + r.message("会话可能过期了"))
        if (list.isEmpty()) return AgentTools.Result(true, "学习通里没有课程（或者会话过期了）")
        val sb = StringBuilder("学习通里你有 " + list.size + " 门课：\n")
        for (c in list.take(30)) {
            sb.append("· ").append(c.name)
            if (c.teacher.isNotBlank()) sb.append("（").append(c.teacher).append("）")
            sb.append("\n")
        }
        sb.append("\n说明：**学习通没有开放「我的成绩」接口** —— 分数在各门课的考试/作业里逐条看。" +
            "要课程成绩/绩点，用 `app.gradequery` 查教务（那条是通的）。")
        return AgentTools.Result(true, sb.toString())
    }

    // ───────────────────────── 课表 / 文件 / 日志（2026-12-01） ─────────────────────────

    /**
     * `cal.ics`：把课表导出成 .ics（可导入系统日历/Outlook）。
     *
     * 参数：`termStart="2026-09-07"`（学期第一周周一）、可选 `weeks`、`path`（不给就写到工作区）。
     * 课表数据从本机课表库读（`TimeEngine`/课表仓储），读不到就说清楚。
     */
    /** 子目录参数（`dir`/`sub`），去掉首尾斜杠。 */
    private fun dirOf(args: JSONObject): String =
        args.optString("dir").ifBlank { args.optString("sub") }.trim().trim('/')

    private suspend fun exportIcs(ctx: Context, args: JSONObject): AgentTools.Result {
        val raw = args.optString("termStart").trim().ifBlank { com.haut.assistant.data.prefs.Prefs.termStartDate(ctx) }
        val m = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(raw)
            ?: return AgentTools.Result(false, "要给学期第一周周一的日期，例如 termStart=\"2026-09-07\"")
        val start = runCatching {
            java.time.LocalDate.of(
                m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()
            )
        }.getOrNull() ?: return AgentTools.Result(false, "日期认不出来：" + raw)
        com.haut.assistant.data.prefs.Prefs.setTermStartDate(ctx, raw)
        val id = com.haut.assistant.data.prefs.Prefs.curAccountId(ctx)
        if (id <= 0) return AgentTools.Result(false, "还没有登录账号，读不到课表")
        val courses = com.haut.assistant.data.repo.TimetableRepo(
            com.haut.assistant.data.db.AppDb.get(ctx)
        ).courses(id)
        if (courses.isEmpty()) return AgentTools.Result(false, "本机课表是空的（先去课表页同步一次）")
        val rule = com.haut.assistant.data.prefs.Prefs.timeRule(ctx)
        val events = com.haut.assistant.timetable.IcsExport.events(courses, rule, start)
        val text = com.haut.assistant.timetable.IcsExport.build(events, "工大课表")
        val dir = com.haut.assistant.ai.OfficeTools.outDir(ctx)
        val f = java.io.File(dir, "课表-" + raw + ".ics")
        val ok = runCatching { f.writeText(text); f.length() > 0 }.getOrDefault(false)
        return if (ok) AgentTools.Result(
            true,
            "已导出 " + courses.size + " 门课（" + events.size + " 个事件）到：" + f.absolutePath +
                "\n（导入系统日历 / Outlook / 苹果日历都行）"
        ) else AgentTools.Result(false, "写不进去：" + f.absolutePath)
    }

    /**
     * `file.renameRule`：**批量重命名（先预览、再执行）**。
     *
     * 参数：`dir`（子目录，可空）、`pattern`（默认 `{name}_{n}`）、`start`、`pad`、`apply=true/false`。
     * 不给 `apply` 就只回一份"旧名 → 新名"的清单，**不动文件**（安全第一）。
     */
    private fun renameRule(ctx: Context, args: JSONObject): AgentTools.Result {
        val tree = com.haut.assistant.data.prefs.Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = dirOf(args)
        // listIn 回的是给人看的字符串（`a.txt（1.2 KB）`），这里要裸名字
        val names = com.haut.assistant.ai.Workspace.namesIn(ctx, tree, sub).filter { !it.endsWith("/") }
        if (names.isEmpty()) return AgentTools.Result(false, "这个目录里没有文件")
        val rule = com.haut.assistant.ai.FileOpsEx.Rule(
            pattern = args.optString("pattern").ifBlank { "{name}_{n}" },
            start = args.optInt("start", 1),
            pad = args.optInt("pad", 2),
            keepExt = !args.has("keepExt") || args.optBoolean("keepExt", true)
        )
        val plan = com.haut.assistant.ai.FileOpsEx.planRename(names, rule, java.text.SimpleDateFormat(
            "yyyyMMdd", java.util.Locale.CHINA).format(java.util.Date()))
        val head = "共 " + plan.size + " 个文件：\n" + plan.take(30).joinToString("\n") { "· " + it.first + " → " + it.second }
        if (!args.optBoolean("apply", false)) {
            return AgentTools.Result(true, head + "\n（只是预览；要真改就说 apply=true）")
        }
        var ok = 0
        for ((from, to) in plan) {
            if (from == to) continue
            if (com.haut.assistant.ai.Workspace.moveIn(ctx, tree, sub, from, to)) ok++
        }
        return AgentTools.Result(ok > 0, "已改名 " + ok + "/" + plan.size + " 个\n" + head)
    }

    /** `file.search`：工作区（或指定子目录）**全文搜索**，回「文件:行号 那一行」。 */
    private fun fileSearch(ctx: Context, args: JSONObject): AgentTools.Result {
        val tree = com.haut.assistant.data.prefs.Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val q = args.optString("q").trim().ifBlank { args.optString("keyword").trim() }
        if (q.length < 2) return AgentTools.Result(false, "关键词至少 2 个字")
        val sub = dirOf(args)
        val max = args.optInt("max", 40).coerceIn(1, 200)
        val files = com.haut.assistant.ai.Workspace.namesIn(ctx, tree, sub)
            .filter { !it.endsWith("/") && com.haut.assistant.ai.FileOpsEx.isTextExt(it.substringAfterLast('.', "")) }
        val hits = ArrayList<com.haut.assistant.ai.FileOpsEx.Hit>()
        for (f in files) {
            if (hits.size >= max) break
            val bytes = com.haut.assistant.ai.Workspace.readBytesIn(ctx, tree, sub, f, 2 * 1024 * 1024) ?: continue
            val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: continue
            hits.addAll(com.haut.assistant.ai.FileOpsEx.searchIn(f, text, q, max - hits.size))
        }
        if (hits.isEmpty()) return AgentTools.Result(true, "在 " + files.size + " 个文本文件里没搜到「" + q + "」")
        return AgentTools.Result(
            true, "找到 " + hits.size + " 处（搜了 " + files.size + " 个文本文件）：\n" +
                hits.joinToString("\n") { it.path + ":" + it.line + "  " + it.text }
        )
    }

    /**
     * `log.export`：把诊断信息打包成一个 zip（网络日志 + 崩溃 + 审计 + 版本信息）。
     *
     * 不给服务器地址、不上传：只写到本地并回路径，用户自己发给我。
     */
    private fun logExport(ctx: Context): AgentTools.Result {
        val dir = java.io.File(ctx.cacheDir, "diag").apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA).format(java.util.Date())
        val zip = java.io.File(dir, "diag-" + stamp + ".zip")
        val entries = LinkedHashMap<String, String>()
        entries["info.txt"] = buildString {
            append("包名：").append(ctx.packageName).append("\n")
            append("版本：").append(
                runCatching {
                    val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    (pi.versionName ?: "?") + " (" + pi.longVersionCode + ")"
                }.getOrDefault("?")
            ).append("\n")
            append("设备：").append(android.os.Build.MANUFACTURER).append(" ").append(android.os.Build.MODEL)
                .append(" / Android ").append(android.os.Build.VERSION.RELEASE).append("\n")
            append("导出时间：").append(stamp).append("\n")
        }
        entries["net.log"] = runCatching { com.haut.assistant.net.NetLog.export() }.getOrDefault("").take(200_000)
        entries["audit.log"] = com.haut.assistant.data.prefs.Prefs.auditLog(ctx)
        val crash = java.io.File(ctx.filesDir, "crash.txt")
        if (crash.isFile) entries["crash.txt"] = runCatching { crash.readText().take(100_000) }.getOrDefault("")
        val ok = com.haut.assistant.ai.OfficeCore.zip(zip, entries)
        return if (ok) AgentTools.Result(true, "已打包诊断信息：" + zip.absolutePath + "（" + (zip.length() / 1024) + " KB）")
        else AgentTools.Result(false, "打包失败（缓存目录不可写）")
    }

    // ───────────────────────── 办公：参数整理 ─────────────────────────

    /** `lines`：可以是 JSON 数组，也可以是一整个多行字符串（按行切）。 */
    private fun linesOf(args: JSONObject): List<String> {
        val arr = args.optJSONArray("lines")
        if (arr != null) {
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) out.add(arr.optString(i))
            return out
        }
        val text = args.optString("text").ifBlank { args.optString("lines") }
        return text.split("\n").map { it.trimEnd() }.filter { it.isNotEmpty() }
    }

    /** `rows`：二维数组，或「制表符分隔的多行文本」，或「逗号分隔」。 */
    private fun rowsOf(args: JSONObject): List<List<String>> {
        val arr = args.optJSONArray("rows")
        if (arr != null) {
            val out = ArrayList<List<String>>()
            for (i in 0 until arr.length()) {
                val row = arr.optJSONArray(i)
                if (row != null) {
                    val cells = ArrayList<String>()
                    for (j in 0 until row.length()) cells.add(row.optString(j))
                    out.add(cells)
                } else {
                    out.add(splitRow(arr.optString(i)))
                }
            }
            return out
        }
        val text = args.optString("text")
        return text.split("\n").filter { it.isNotBlank() }.map { splitRow(it) }
    }

    private fun splitRow(line: String): List<String> =
        if (line.contains("\t")) line.split("\t") else line.split(",")

    /** `slides`：[{title, bullets:[…]}, …]；也接受「## 标题」分段的多行文本。 */
    private fun slidesOf(args: JSONObject): List<com.haut.assistant.ai.OfficeCore.Slide> {
        val arr = args.optJSONArray("slides")
        val out = ArrayList<com.haut.assistant.ai.OfficeCore.Slide>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val bullets = ArrayList<String>()
                o.optJSONArray("bullets")?.let { b -> for (j in 0 until b.length()) bullets.add(b.optString(j)) }
                out.add(com.haut.assistant.ai.OfficeCore.Slide(o.optString("title"), bullets))
            }
            return out
        }
        var title = ""
        val cur = ArrayList<String>()
        for (raw in args.optString("text").split("\n")) {
            val line = raw.trim()
            if (line.startsWith("##")) {
                if (title.isNotBlank() || cur.isNotEmpty()) out.add(com.haut.assistant.ai.OfficeCore.Slide(title, cur.toList()))
                title = line.trimStart('#', ' ').trim()
                cur.clear()
            } else if (line.startsWith("-") || line.startsWith("•")) {
                cur.add(line.trimStart('-', '•', ' ').trim())
            } else if (line.isNotBlank() && title.isBlank()) {
                title = line
            } else if (line.isNotBlank()) {
                cur.add(line)
            }
        }
        if (title.isNotBlank() || cur.isNotEmpty()) out.add(com.haut.assistant.ai.OfficeCore.Slide(title, cur.toList()))
        return out
    }

    // ───────────────────────── 应用与下载 ─────────────────────────

    /** `app.appsize`：列出已装应用与体积（可按名字筛），默认给最大的 15 个。 */
    private fun appSize(ctx: Context, args: JSONObject): AgentTools.Result {
        val filter = args.optString("name").trim()
        val n = args.optInt("n", 15).coerceIn(1, 60)
        val list = com.haut.assistant.ai.AppOps.apps(ctx, filter)
        if (list.isEmpty()) return AgentTools.Result(false, "没找到匹配的应用（或者读不到已装列表）")
        val sb = StringBuilder("共 " + list.size + " 个应用" + (if (filter.isBlank()) "" else "（筛：" + filter + "）") + "，按体积排前 " + minOf(n, list.size) + "：\n")
        for (a in list.take(n)) {
            sb.append("· ").append(a.label).append("（").append(a.pkg).append("）")
                .append("  ").append(com.haut.assistant.ai.AppOps.sizeText(a.bytes))
            if (a.version.isNotBlank()) sb.append("  v").append(a.version)
            if (a.system) sb.append("  [系统]")
            sb.append("\n")
        }
        sb.append("\n卸载：app.uninstall{pkg=…}；提取安装包：app.extractapk{pkg=…}")
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** `app.uninstall`：交给系统确认框。 */
    private fun appUninstall(ctx: Context, args: JSONObject): AgentTools.Result {
        val pkg = args.optString("pkg").trim().ifBlank {
            // 允许给名字，按名字找包名（唯一才动手）
            val name = args.optString("name").trim()
            if (name.isBlank()) return AgentTools.Result(false, "要卸哪个？给 pkg 或 name")
            val hit = com.haut.assistant.ai.AppOps.apps(ctx, name)
            if (hit.size != 1) return AgentTools.Result(
                false, "匹配到 " + hit.size + " 个应用，请给确切包名：" + hit.take(6).joinToString("、") { it.pkg }
            )
            hit[0].pkg
        }
        val msg = com.haut.assistant.ai.AppOps.uninstall(ctx, pkg)
        return AgentTools.Result(msg.startsWith("已在系统弹窗"), msg)
    }

    /** `app.extractapk`：把安装包提取到下载目录（或应用外部目录）。 */
    private fun appExtract(ctx: Context, args: JSONObject): AgentTools.Result {
        val pkg = args.optString("pkg").trim().ifBlank {
            val name = args.optString("name").trim()
            if (name.isBlank()) return AgentTools.Result(false, "要提取哪个应用的安装包？给 pkg 或 name")
            val hit = com.haut.assistant.ai.AppOps.apps(ctx, name)
            if (hit.size != 1) return AgentTools.Result(
                false, "匹配到 " + hit.size + " 个，请给包名：" + hit.take(6).joinToString("、") { it.pkg }
            )
            hit[0].pkg
        }
        val msg = com.haut.assistant.ai.AppOps.extractApk(ctx, pkg)
        return AgentTools.Result(msg.startsWith("已提取"), msg)
    }

    /** `app.install`：装本地 apk（弹系统安装器）。 */
    private fun appInstall(ctx: Context, args: JSONObject): AgentTools.Result {
        val path = args.optString("path").trim()
            .ifBlank { com.haut.assistant.ui.Files.resolve(ctx, args.optString("name").trim()) }
        val msg = com.haut.assistant.ai.AppOps.install(ctx, path)
        return AgentTools.Result(msg.startsWith("已打开系统安装器"), msg)
    }

    /**
     * `net.fetch`：**多线程分段下载**并报出保存路径（2026-12-01 用户要求）。
     *
     * 落点：开了「所有文件访问」→ `/sdcard/Download`；否则应用外部目录 `downloads/`。
     * 参数：`url`、可选 `name`、`threads`（1–8，默认 4）。
     */
    private fun netFetch(ctx: Context, args: JSONObject): AgentTools.Result {
        val url = args.optString("url").trim()
        if (!url.startsWith("http")) return AgentTools.Result(false, "要给 http(s) 链接")
        val dir = com.haut.assistant.ai.AppOps.downloadDir(ctx)
        val threads = args.optInt("threads", 4).coerceIn(1, 8)
        val r = com.haut.assistant.ai.NetFetch.fetch(url, dir, args.optString("name"), threads)
        return if (r.ok) AgentTools.Result(
            true,
            "下载完成：" + com.haut.assistant.ai.AppOps.sizeText(r.bytes) +
                "（" + r.threads + " 个线程）\n已保存到：" + r.path
        ) else AgentTools.Result(false, "下载失败：" + r.why)
    }

    // ───────────────────────── 打开页面 / 深链 ─────────────────────────

    /**
     * **打开本应用内的某一页**（`app.open`，2026-12-01 用户要求「帮我打开自动校园跑页面/图书馆系统页面」）。
     *
     * 只认 [AppPages] 里那张表：认不是「看起来像」就随便跳 —— 认不出会把可选清单给回去。
     * 真正的跳转靠 `AppNav` 信箱，由 `Shell` 消费（见 `ui/PageTable.kt`）。
     */
    private fun appOpen(ctx: Context, args: JSONObject): AgentTools.Result {
        val want = args.optString("page").trim().ifBlank { args.optString("name").trim() }
        if (want.isEmpty()) {
            return AgentTools.Result(false, "要打开哪一页？可用的页面有：" + com.haut.assistant.ai.AppPages.catalog())
        }
        val page = com.haut.assistant.ai.AppPages.resolve(want)
            ?: return AgentTools.Result(
                false,
                "应用里没有叫「" + want + "」的页面。可用的有：" + com.haut.assistant.ai.AppPages.catalog()
            )
        com.haut.assistant.ui.AppNav.request(page.key)
        return AgentTools.Result(true, "已打开「" + page.label + "」这一页")
    }

    /**
     * **打开深链**（`phone.deeplink`，2026-12-01）：`bilibili://`、`weixin://`、`snssdk1128://` 这类。
     *
     * 三条规矩：
     * 1. 只收带 scheme 的地址（`http/https` 也允许，走浏览器）；
     * 2. 先 `ACTION_VIEW` 直接开；抛 `ActivityNotFoundException` 时**如果给了 pkg** 就退回「启动那个包」；
     * 3. 都没有就**如实说**「这台手机没有能响应这个链接的应用」，不静默失败。
     */
    private fun deepLink(ctx: Context, args: JSONObject): AgentTools.Result {
        var raw = args.optString("url").trim().ifBlank { args.optString("link").trim() }
        var pkg = args.optString("pkg").trim()
        // 说应用名也行（2026-12-02 D15）：`app="微信扫一扫"` → 查表翻成 scheme
        if (raw.isEmpty()) {
            val hit = com.haut.assistant.ai.DeepLinkPlan.resolve(args.optString("app").trim())
            if (hit != null) {
                raw = hit.url
                if (pkg.isEmpty()) pkg = hit.pkg
            }
        }
        if (raw.isEmpty()) {
            return AgentTools.Result(
                false,
                "要打开什么链接？给 url（如 bilibili://video）或 app（如 微信扫一扫）。" +
                    "认识的：" + com.haut.assistant.ai.DeepLinkPlan.all().joinToString("、") { it.app }
            )
        }
        if (!raw.contains("://")) return AgentTools.Result(false, "这不是深链（缺 scheme），比如 bilibili:// 或 weixin://")
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(raw))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg.isNotEmpty()) intent.setPackage(pkg)
        val ok = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
        if (ok) return AgentTools.Result(true, "已打开深链：" + raw)
        // 退回「启动那个包」
        if (pkg.isNotEmpty()) {
            val launch = runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            if (launch != null) {
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok2 = runCatching { ctx.startActivity(launch); true }.getOrDefault(false)
                if (ok2) return AgentTools.Result(true, "深链没应用认，已直接打开「" + pkg + "」")
            }
        }
        return AgentTools.Result(
            false,
            "这台手机没有能响应「" + raw + "」的应用" + (if (pkg.isBlank()) "（也没给 pkg）" else "（" + pkg + " 也起不来，可能没装）")
        )
    }

    // ───────────────────────── 事件触发 ─────────────────────────

    /**
     * **加一条事件规则**（`event.add`，2026-12-01 用户要求「有人发消息/有通知/电量低时」）。
     *
     * `event` 取值：`notify`（有通知）/ `battery_low` / `charging`（`mode=on|off`）/
     * `screen_on` / `screen_off` / `boot` / `net`。
     * `action`：`notify`（默认，发提醒）/ `ask`（点开才问）/ `remember`（记进记忆）。
     */
    private fun eventAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val ev = args.optString("event").trim()
        if (!com.haut.assistant.schedule.EventRules.isValidEvent(ev)) {
            return AgentTools.Result(
                false,
                "「$ev」不是支持的事件。可用：notify（有通知）/ battery_low / charging（mode=on|off）/" +
                    " screen_on / screen_off / boot / net"
            )
        }
        val action = args.optString("action").trim().ifBlank { com.haut.assistant.schedule.EventRules.ACT_NOTIFY }
        if (!com.haut.assistant.schedule.EventRules.isValidAction(action)) {
            return AgentTools.Result(false, "action 只能是 notify（提醒）/ ask（点开问）/ remember（记下来）")
        }
        val text = args.optString("text").trim().ifBlank {
            if (action == com.haut.assistant.schedule.EventRules.ACT_ASK) "跟我说说刚才是怎么回事"
            else "有件事发生了"
        }
        val list = com.haut.assistant.schedule.EventRules.decode(Prefs.eventRules(ctx))
        val rule = com.haut.assistant.schedule.EventRules.Rule(
            id = com.haut.assistant.schedule.EventRules.nextId(list),
            event = ev,
            app = args.optString("app").trim(),
            keyword = args.optString("keyword").trim(),
            mode = args.optString("mode").trim().lowercase(),
            action = action,
            text = text
        )
        Prefs.setEventRules(
            ctx,
            com.haut.assistant.schedule.EventRules.encode(com.haut.assistant.schedule.EventRules.add(list, rule))
        )
        val note = if (ev == com.haut.assistant.schedule.EventRules.EV_NOTIFY &&
            !notifyAccessGranted(ctx)
        ) "\n注意：还没给「通知使用权」，这条现在不会触发 —— 去系统设置里给本应用开一下。" else ""
        return AgentTools.Result(true, "已加事件规则：" + com.haut.assistant.schedule.EventRules.describe(rule) + note)
    }

    /** 通知使用权有没有开（没开就直说，别让用户以为配好就会响）。 */
    private fun notifyAccessGranted(ctx: Context): Boolean = runCatching {
        val flat = android.provider.Settings.Secure.getString(
            ctx.contentResolver, "enabled_notification_listeners"
        ).orEmpty()
        flat.contains(ctx.packageName)
    }.getOrDefault(false)

    /** 列事件规则。 */
    private fun eventList(ctx: Context): AgentTools.Result {
        val list = com.haut.assistant.schedule.EventRules.decode(Prefs.eventRules(ctx))
        if (list.isEmpty()) {
            return AgentTools.Result(
                true,
                "还没有事件规则。可以说：\n· 「有人给我发微信消息时提醒我」（要通知使用权）\n" +
                    "· 「电量低时提醒我少玩手机」\n· 「插上电时记一下」"
            )
        }
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        val sb = StringBuilder("共 ${list.size} 条：\n")
        for (r in list) {
            sb.append("· #").append(r.id).append("  ").append(com.haut.assistant.schedule.EventRules.describe(r))
            if (r.lastAt > 0) sb.append("  上次 ").append(fmt.format(java.util.Date(r.lastAt)))
            sb.append("\n")
        }
        if (list.any { it.event == com.haut.assistant.schedule.EventRules.EV_NOTIFY } && !notifyAccessGranted(ctx)) {
            sb.append("\n注意：通知类规则现在不会触发 —— 还没给「通知使用权」。")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 删/暂停一条事件规则。 */
    private fun eventRemove(ctx: Context, args: JSONObject): AgentTools.Result {
        val id = args.optLong("id", -1L)
        if (id <= 0) return AgentTools.Result(false, "要删哪条？给 id（event.list 里有）")
        val list = com.haut.assistant.schedule.EventRules.decode(Prefs.eventRules(ctx))
        val one = list.firstOrNull { it.id == id } ?: return AgentTools.Result(false, "没有 #$id 这条规则")
        if (args.optBoolean("pause", false)) {
            Prefs.setEventRules(ctx, com.haut.assistant.schedule.EventRules.encode(
                com.haut.assistant.schedule.EventRules.toggle(list, id, false)
            ))
            return AgentTools.Result(true, "已暂停 #$id（${com.haut.assistant.schedule.EventRules.describe(one)}）")
        }
        Prefs.setEventRules(ctx, com.haut.assistant.schedule.EventRules.encode(
            com.haut.assistant.schedule.EventRules.remove(list, id)
        ))
        return AgentTools.Result(true, "已删除 #$id")
    }

    // ───────────────────────── 定时任务 ─────────────────────────

    /** 加一个定时任务（`task.add`）：`at=07:50`、`days=1,3,5`（空=每天）、`text`、`kind=remind|ask`。 */
    private fun taskAdd(ctx: Context, args: JSONObject): AgentTools.Result {
        val at = args.optString("at").trim()
        if (com.haut.assistant.schedule.ScheduleTasks.parseAt(at) == null) {
            return AgentTools.Result(false, "时间要写成 07:50 这种（现在给的是「$at」）")
        }
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "到点要说什么？给 text")
        val days = args.optString("days").split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }
        val kind = if (args.optString("kind").trim() == "ask") "ask" else "remind"
        val list = com.haut.assistant.schedule.ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        val task = com.haut.assistant.schedule.ScheduleTasks.Task(
            id = com.haut.assistant.schedule.ScheduleTasks.nextId(list),
            at = at, days = days, text = text, kind = kind
        )
        val next = com.haut.assistant.schedule.ScheduleTasks.add(list, task)
        Prefs.setScheduleTasks(ctx, com.haut.assistant.schedule.ScheduleTasks.encode(next))
        val r = com.haut.assistant.schedule.TaskAlarm.schedule(ctx, task)
        return AgentTools.Result(
            true,
            "已加：${com.haut.assistant.schedule.ScheduleTasks.describe(task)}\n$r"
        )
    }

    /**
     * `task.agent`（2026-12-02 C9）：到点**直接跑一个工具**，结果发通知。
     *
     * 只跑一个工具（不是整轮 Agent）：锁屏时模型不一定在线，多步推理不可靠。
     * 要跑一串就用 `tool="workflow.run"` + `args.steps` —— 那条路是本地执行的。
     */
    private fun taskAgent(ctx: Context, args: JSONObject): AgentTools.Result {
        val at = args.optString("at").trim()
        if (com.haut.assistant.schedule.ScheduleTasks.parseAt(at) == null) {
            return AgentTools.Result(false, "时间要写成 07:50 这种（现在给的是「$at」）")
        }
        val tool = args.optString("tool").trim()
        if (tool.isEmpty()) return AgentTools.Result(false, "到点跑哪个工具？给 tool")
        val toolArgs = args.optJSONObject("args")?.toString() ?: "{}"
        val days = args.optString("days").split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }
        val name = args.optString("name").trim().ifBlank { tool }
        val list = com.haut.assistant.schedule.ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        val task = com.haut.assistant.schedule.ScheduleTasks.Task(
            id = com.haut.assistant.schedule.ScheduleTasks.nextId(list),
            at = at, days = days, text = name,
            kind = com.haut.assistant.schedule.ScheduleTasks.KIND_AGENT,
            tool = tool, args = toolArgs
        )
        Prefs.setScheduleTasks(
            ctx,
            com.haut.assistant.schedule.ScheduleTasks.encode(
                com.haut.assistant.schedule.ScheduleTasks.add(list, task)
            )
        )
        val r = com.haut.assistant.schedule.TaskAlarm.schedule(ctx, task)
        return AgentTools.Result(
            true,
            "已加定时任务：" + com.haut.assistant.schedule.ScheduleTasks.describe(task) +
                "\n到点会直接跑 " + tool + "，结果发通知。\n" + r
        )
    }

    /** 列定时任务。 */
    private fun taskList(ctx: Context): AgentTools.Result {
        val list = com.haut.assistant.schedule.ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        if (list.isEmpty()) return AgentTools.Result(true, "还没有定时任务。说「每天 7:50 提醒我上课」我就建一条")
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        val sb = StringBuilder("共 ${list.size} 条：\n")
        for (t in list) {
            val next = com.haut.assistant.schedule.ScheduleTasks.nextRunOf(t)
            sb.append("· #").append(t.id).append("  ")
                .append(com.haut.assistant.schedule.ScheduleTasks.describe(t))
            if (next != null) sb.append("  → 下次 ").append(fmt.format(java.util.Date(next)))
            sb.append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 删/暂停一个定时任务。 */
    private fun taskRemove(ctx: Context, args: JSONObject): AgentTools.Result {
        val id = args.optLong("id", -1L)
        if (id <= 0) return AgentTools.Result(false, "要删哪条？给 id（task.list 里有）")
        val list = com.haut.assistant.schedule.ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        val one = list.firstOrNull { it.id == id } ?: return AgentTools.Result(false, "没有 #$id 这条任务")
        val pause = args.optBoolean("pause", false)
        if (pause) {
            Prefs.setScheduleTasks(ctx, com.haut.assistant.schedule.ScheduleTasks.encode(
                com.haut.assistant.schedule.ScheduleTasks.toggle(list, id, false)
            ))
            com.haut.assistant.schedule.TaskAlarm.cancel(ctx, one)
            return AgentTools.Result(true, "已暂停 #$id（${one.text}），要恢复就 task.add 一条新的")
        }
        Prefs.setScheduleTasks(ctx, com.haut.assistant.schedule.ScheduleTasks.encode(
            com.haut.assistant.schedule.ScheduleTasks.remove(list, id)
        ))
        com.haut.assistant.schedule.TaskAlarm.cancel(ctx, one)
        return AgentTools.Result(true, "已删除 #$id（${one.text}）")
    }
}
