package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.campusnet.TrafficMonth
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.service.AgentA11yService
import com.haut.assistant.timetable.FreeRoom
import com.haut.assistant.xxt.HomeworkCheck
import com.haut.assistant.xxt.XxtAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * **AI 的工具执行层**（2026-11-30）。
 *
 * ## 一条铁规矩：只做工具表里写的事
 * 每个分支都对应 [AgentSpec.TOOLS] 里一个名字；**没名单的直接回「不认识这个工具」**。
 * 执行前由界面把 [AgentSpec.needsConfirm] 的确认做过一次，这一层不再自己判断授权。
 *
 * ## 诚实边界（2026-11-30 第三批更新）
 * 真接通的是：**`app.*` 本机数据**、**`file.*` 工作区文件（能进子目录、能新建文件夹、能复制、能改名、能删、能压/解压）**、
 * **`shell.*` 白名单脚本**、**`phone.*` 屏幕操作（要用户自己在系统里开启无障碍服务）**。
 * 唯一仍然「回做不到」的是 **`sys.file`**：那要 ROOT，这一版没接。做不到就明说，**不假装做过**。
 */
object AgentTools {

    /**
     * 一次执行结果。
     *
     * @param pendingDelete 需要**用户点系统确认框**才删的照片（AI 只挑、不删）
     * @param shotPath 这一调用截下来的图（界面负责上传给模型看）
     */
    data class Result(
        val ok: Boolean,
        val text: String,
        val pendingDelete: List<android.net.Uri> = emptyList(),
        val shotPath: String = ""
    )

    /** 上一次 `media.scan` 挑中的照片（`media.delete` 用它，免得把 uri 从模型嘴里过一遍）。 */
    @Volatile
    private var lastPick: List<android.net.Uri> = emptyList()

    /**
     * 执行一次调用。
     *
     * @param argsJson 模型给的参数（各工具见下面每个函数的 KDoc）
     */
    suspend fun run(ctx: Context, tool: String, argsJson: String = "{}"): Result {
        val spec = AgentSpec.TOOLS.firstOrNull { it.name == tool }
        // 计划模式（2026-12-14）：写工具在名单里就不给；万一被硬调，这里是第二道闸
        if (spec != null && !PlanMode.allows(spec.effect) && PlanMode.on(ctx)) {
            return Result(false, PlanMode.refusal(tool))
        }
        // 生命周期钩子（before/block）：命中就直接回绝，不执行
        val hookRules = Hooks.rulesOf(ctx)
        Hooks.blocking(hookRules, tool)?.let { r ->
            return Result(false, r.text.ifBlank { "被钩子拦下了：$tool" })
        }
        // 写入类先问一句（2026-12-14）：拒绝就把原话回给模型，不执行
        // 真机操作（phone./device.）界面上本来就有确认框，这里不重复问
        if (spec != null && spec.effect == AgentSpec.Effect.WRITE &&
            !tool.startsWith("phone.") && !tool.startsWith("device.")) {
            val ok = Approval.request(ctx, tool, spec.title, argsJson)
            if (!ok) {
                return Result(false, "用户拒绝了这次「${spec.title}」。别重试同一件事，先问他想怎么做。")
            }
        }
        // 超长结果落盘，只回头部 + 续读说明（短结果原样返回）
        val out = Spill.fold(ctx, tool, runRaw(ctx, tool, argsJson))
        // 钩子的提示（before/after note）拼在结果后面，模型下一轮就能看见
        val pre = Hooks.preNotes(hookRules, tool)
        val post = Hooks.postNotes(hookRules, tool)
        val extra = listOf(pre, post).filter { it.isNotBlank() }.joinToString("\n")
        if (extra.isEmpty()) return out
        return out.copy(text = out.text + "\n\n[钩子] " + extra)
    }

    private suspend fun runRaw(ctx: Context, tool: String, argsJson: String = "{}"): Result = withContext(Dispatchers.IO) {
        val args = runCatching { org.json.JSONObject(argsJson) }.getOrNull() ?: org.json.JSONObject()
        // 整段放 IO 线程：截屏（phone.look / phone.shot）要等系统回调，最长 5 秒；
        // 无障碍的点击/读屏自己会往主线程投递，所以从 IO 线程调它们也是对的。
        try {
            // 第二批工具（读数与整理）先问一遍，认不出的再走下面这张表（2026-12-01）
            // 落盘结果的分页读（spill.read / spill.list）先认，免得被别的分支抢走
            Spill.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.ExtraTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.ExtraTools2.run(ctx, tool, args)?.let { return@withContext it }
            // 8.32.0 的一批（导航/流程/值守/协议提交/多模态/生成/反推/多文件/子代理）
            com.haut.assistant.ai.ExtraTools3.run(ctx, tool, args)?.let { return@withContext it }
            // 校园平台读/签（学习通签到、教室坐标、完美校园、胖乖、本机经纬度）
            com.haut.assistant.ai.PortalTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.FileToolsEx.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.AgentPlanTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.NotifyTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.McpTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.QrTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.SensorTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.DeviceExtras.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.PluginToolApi.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.PluginTools.run(ctx, tool, args)?.let { return@withContext it }
            com.haut.assistant.ai.DeviceTools.run(ctx, tool, args)?.let { return@withContext it }
            when (tool) {
                "app.timetable" -> timetable(ctx)
                "app.grades" -> grades(ctx)
                "app.exams" -> exams(ctx)
                "app.homework" -> homework(ctx)
                "app.nextclass" -> nextClass(ctx, args)
                "app.dayplan" -> dayPlan(ctx, args)
                "app.freeroom" -> freeRoom(ctx, args)
                "app.weather" -> weather()
                "xueshi.classify" -> classify(ctx, args)
                "xueshi.parse" -> parseXueshi(args)
                "app.campusnet" -> campusNet(ctx)
                "app.power" -> power(ctx)
                "file.list" -> workspaceList(ctx, args)
                "file.read" -> workspaceRead(ctx, args)
                "file.find" -> workspaceFind(ctx, args)
                "file.readPath" -> readPath(args)
                // 文件卡片（2026-12-03）：只校验、不读内容；真正画卡片的是聊天页
                "card.show" -> cardShow(args)
                // 整盘读写（要「所有文件访问权限」，2026-12-01 用户要求）
                "file.abs" -> absFile(ctx, args)
                // 读文件属性：大小 / 权限 / 修改时间 / 路径（2026-12-01 用户要求）
                "file.stat" -> fileStat(ctx, args)
                // 递归统计一个目录占多少空间
                "file.du" -> dirUsage(ctx, args)
                "file.rename" -> workspaceRename(ctx, args)
                // 设备信息（时间 / 电量 / 日期 …）与上课进度
                "device.info" -> deviceInfo(ctx)
                "app.progress" -> classProgress(ctx)
                "app.gpa" -> gpa(ctx)
                "file.move" -> workspaceMove(ctx, args)
                "file.mkdir" -> workspaceMkdir(ctx, args)
                "file.copy" -> workspaceCopy(ctx, args)
                "media.list" -> mediaList(ctx, args)
                "media.scan" -> mediaScan(ctx, args)
                "media.delete" -> mediaDelete(args)
                "media.count" -> mediaCount(ctx)
                "file.write" -> workspaceWrite(ctx, args)
                "file.delete" -> workspaceDelete(ctx, args)
                "file.zip" -> workspaceZip(ctx, args)
                "file.unzip" -> workspaceUnzip(ctx, args)
                "file.zipread" -> zipRead(ctx, args)
                "net.download" -> download(ctx, args)
                "shell.run" -> shell(ctx, args)
                "shell.runFile" -> shellRunFile(ctx, args)
                "phone.open" -> phoneOpen(ctx, args)
                "phone.screen" -> phoneScreen(args)
                "phone.wait" -> phoneWait(args)
                "phone.shot" -> phoneShot(ctx)
                "phone.look" -> phoneLook(ctx, args)
                "phone.tap" -> phoneTap(args)
                "phone.type" -> phoneType(args)
                "phone.swipe" -> phoneSwipe(args)
                "phone.back" -> phoneBack()
                "sys.file" -> Result(false, "系统文件读写需要 ROOT，这一版没有接通。")
                else -> Result(false, "不认识这个工具：" + tool)
            }
        } catch (e: Exception) {
            Result(false, "执行 " + tool + " 时出错：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    // ────────────────────────── app.*（只读本机数据） ──────────────────────────

    private suspend fun timetable(ctx: Context): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录教务，查不到课表")
        val repo = AppRepository.get(ctx)
        val courses = repo.timetable.courses(id)
        if (courses.isEmpty()) return@withContext Result(false, "本机这个学期还没有课表")
        val sb = StringBuilder("课表共 ").append(courses.size).append(" 门：\n")
        for (c in courses) {
            sb.append("· ").append(c.name)
            if (c.teacher.isNotBlank()) sb.append("（").append(c.teacher).append("）")
            val days = c.sections.joinToString("；") { s ->
                val d = com.haut.assistant.data.model.Weekday.of(s.day)?.label ?: ("第" + s.day + "天")
                d + " " + s.startPeriod + "-" + s.endPeriod + " 节" +
                    (if (s.room.isBlank()) "" else " " + s.room)
            }
            if (days.isNotBlank()) sb.append("：").append(days)
            sb.append("\n")
        }
        Result(true, sb.toString().trim())
    }

    private suspend fun grades(ctx: Context): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录教务，查不到成绩")
        val repo = AppRepository.get(ctx)
        val list = repo.grades.allGrades(id)
        if (list.isEmpty()) return@withContext Result(false, "本机还没有缓存成绩")
        val stat = GpaStat.compute(list)
        val sb = StringBuilder()
        sb.append("已出成绩 ").append(stat.count).append(" 门")
        stat.gpa?.let { sb.append("，加权平均绩点 ").append(String.format(java.util.Locale.US, "%.2f", it)) }
        sb.append("。\n")
        for (g in list.take(20)) {
            sb.append("· ").append(g.kcmc).append("  ").append(g.cj)
            if (g.xf.isNotBlank()) sb.append("  ").append(g.xf).append(" 学分")
            sb.append("\n")
        }
        if (list.size > 20) sb.append("（只列前 20 门）")
        Result(true, sb.toString().trim())
    }

    private fun exams(ctx: Context): Result {
        val id = Prefs.curAccountId(ctx)
        val text = Prefs.examTexts(ctx, id)
        if (text.isBlank()) return Result(false, "本机还没有考试安排（后台每天查一次教务）")
        val today = java.time.LocalDate.now()
        val items = text.split("\n").filter { it.isNotBlank() }
            .map { ExamCountdown.parseItem(ExamPlan.Item(it, it), today) }
        val up = ExamCountdown.upcoming(items, today)
        if (up.isEmpty()) return Result(true, "这一学期的考试都已经考完或还没排出来。")
        val sb = StringBuilder("最近还有 ").append(up.size).append(" 场：\n")
        for (e in up.take(6)) sb.append("· ").append(ExamCountdown.lineOf(e, today))
            .append("  ").append(e.name).append("\n")
        return Result(true, sb.toString().trim())
    }

    private fun homework(ctx: Context): Result {
        val cache = HomeworkCheck.decodeCache(Prefs.homeworkCache(ctx))
        if (cache.isEmpty()) return Result(false, "还没有抓到作业数据（去「学习通待办」点一次「取一次」）")
        val sb = StringBuilder("未交作业：\n")
        for ((course, n) in cache) sb.append("· ").append(course).append("：").append(n).append(" 项\n")
        return Result(true, sb.toString().trim())
    }

    private suspend fun freeRoom(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录，查不到课表")
        val courses = AppRepository.get(ctx).timetable.courses(id)
        val day = args.optInt("day", com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance()))
        val start = args.optInt("start", 1)
        val end = args.optInt("end", 2)
        val week = Prefs.currentWeek(ctx)
        val list = FreeRoom.statusAt(courses, day, start, end, week)
        if (list.isEmpty()) return@withContext Result(false, "课表里没有教室信息")
        val free = list.filter { it.free }.map { it.room }
        val sb = StringBuilder(FreeRoom.summary(list)).append("\n")
        if (free.isNotEmpty()) sb.append("空着：").append(free.joinToString("、")).append("\n")
        for (st in list.filter { !it.free }) sb.append("· ").append(FreeRoom.lineOf(st)).append("\n")
        sb.append("（只按你课表里出现过的教室反推，不含别的班的课）")
        Result(true, sb.toString().trim())
    }

    /**
     * **学时归类**（2026-11-30 用户要求「学时自动化接入 AI，更准确判断」）。
     *
     * 规则来自 [com.haut.assistant.xueshi.XsClassify]（六大类关键词 + 学时解析 + 说明），
     * AI 通过这个工具拿结论，而不是自己猜 —— 猜错的代价是交上去被打回。
     */
    private fun classify(ctx: Context, args: org.json.JSONObject): Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return Result(false, "要判断哪段活动文案？给个 text")
        val v = com.haut.assistant.xueshi.XsClassify.classify(text)
        val title = com.haut.assistant.xueshi.XsClassify.titleOf(text)
        val hours = com.haut.assistant.xueshi.XsClassify.hoursOf(text)
        val sb = StringBuilder()
        sb.append("类别：").append(v.category)
        sb.append("\n名称：").append(title.ifBlank { "（认不出）" })
        sb.append("\n学时：").append(hours?.let { com.haut.assistant.xueshi.XsRule.hoursText(it) } ?: "（文案里没有「N学时」，要人工确认）")
        val why = com.haut.assistant.xueshi.XsClassify.explain(v)
        if (why.isNotBlank()) sb.append("\n依据：").append(why)
        return Result(true, sb.toString())
    }

    /** 整段文案 → 多条待入库记录（学时自动化的入口）。 */
    private fun parseXueshi(args: org.json.JSONObject): Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return Result(false, "要解析哪段文案？给个 text")
        val o = com.haut.assistant.xueshi.XsAuto.parse(text)
        if (o.drafts.isEmpty()) return Result(false, "这段文案里没解析出活动")
        val sb = StringBuilder(com.haut.assistant.xueshi.XsAuto.summary(o)).append("\n")
        for (d in o.drafts) {
            sb.append("· ").append(d.title).append(" → ").append(d.category)
            sb.append("，").append(d.hours?.let { com.haut.assistant.xueshi.XsRule.hoursText(it) } ?: "学时待填")
            if (d.materials.isNotEmpty()) sb.append("（材料 ").append(d.materials.size).append(" 份）")
            sb.append("\n")
        }
        if (o.orphans.isNotEmpty()) sb.append("没挂上的材料：").append(o.orphans.joinToString("、"))
        return Result(true, sb.toString().trim())
    }

    private suspend fun weather(): Result = withContext(Dispatchers.IO) {
        val w = CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA)
        if (!w.ok) return@withContext Result(false, w.why)
        val line = CampusNewsText.weatherLine(
            CampusNewsText.CAMPUS_LIANHUA, w.code, w.temp, w.tMin, w.tMax, w.humidity, w.wind, w.rainProb
        )
        val advice = CampusNewsText.adviceText(w.tMin ?: 0.0, w.tMax ?: 0.0, w.code)
        Result(true, line + "\n" + advice)
    }

    private suspend fun campusNet(ctx: Context): Result = withContext(Dispatchers.IO) {
        val info = CampusNetApi.info()
        if (!info.ok) return@withContext Result(false, info.why)
        val samples = TrafficMonth.decode(Prefs.trafficSamples(ctx))
        val month = TrafficMonth.report(samples, TrafficMonth.monthKey(System.currentTimeMillis()))
        Result(
            true,
            CampusNetText.summaryLine(info) + "\n" + CampusNetText.totalLine(info) + "\n" +
                TrafficMonth.text(month)
        )
    }

    private suspend fun power(ctx: Context): Result = withContext(Dispatchers.IO) {
        val sid = Prefs.wanxiaoSid(ctx)
        val verify = Prefs.wanxiaoRoomVerify(ctx)
        if (sid.isBlank() || verify.isBlank()) {
            return@withContext Result(false, "还没记住宿舍房间：去「宿舍水电」查一次")
        }
        val r = com.haut.assistant.net.api.WanxiaoApi().water(sid, verify)
        val w = (r as? com.haut.assistant.net.NetResult.Ok)?.data
            ?: return@withContext Result(false, "查电费没成功：" + r.message("未知原因"))
        val trend = com.haut.assistant.utilities.PowerTrend.report(
            com.haut.assistant.utilities.PowerTrend.decode(Prefs.powerSamples(ctx))
        )
        Result(
            true,
            (Prefs.wanxiaoRoomName(ctx).ifBlank { w.room }) + " 剩 " +
                com.haut.assistant.utilities.UtilityAlert.trimNum(w.remainYuan ?: 0.0) + " 元\n" +
                com.haut.assistant.utilities.PowerTrend.text(trend)
        )
    }

    // ────────────────────────── file.*（工作区） ──────────────────────────

    /**
     * 可选的 `dir` 参数：相对工作区的子目录（不带就是根）。
     *
     * 只做格式归一（去首尾斜杠、反斜杠转正斜杠）；**合法性由 [Workspace] 那层把关**
     * （带 `..` 的一律解析成 null，出不了工作区）。
     */
    private fun dirArg(args: org.json.JSONObject): String =
        args.optString("dir").trim().trim('/').replace('\\', '/')

    private fun workspaceList(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区：去「工大 AI → 设置」里选一个目录")
        val dir = dirArg(args)
        if (dir.isNotBlank() && !Workspace.hasDir(ctx, tree, dir)) {
            return Result(false, "工作区里没有目录「" + dir + "」（先用 file.list 看看根目录有什么）")
        }
        val children = Workspace.listIn(ctx, tree, dir)
        if (children.isEmpty()) {
            return Result(true, "这个目录里没有文件" + (if (dir.isBlank()) "" else "（" + dir + "）"))
        }
        val sb = StringBuilder("工作区（").append(Prefs.agentWorkspaceName(ctx))
        if (dir.isNotBlank()) sb.append(" / ").append(dir)
        sb.append("）：\n")
        for (c in children.take(80)) sb.append("· ").append(c).append("\n")
        if (children.size > 80) sb.append("（还有 ").append(children.size - 80).append(" 个没列）")
        return Result(true, sb.toString().trim())
    }

    /** 在工作区里按名字找文件（「帮我在某个路径下面找到某个文件」）。 */
    private fun workspaceFind(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区：去「工大 AI → 设置」里选一个目录")
        val key = args.optString("name").trim()
        val glob = args.optString("glob").trim()
        if (key.isEmpty() && glob.isEmpty()) {
            return Result(false, "要找什么文件？给 name（部分名字）或 glob（如 **/*.kt）")
        }
        val dir = dirArg(args)
        val all = Workspace.listIn(ctx, tree, dir)
        // glob（B3）：`**/*.kt`、`src/*.js`；不带 glob 时按「名字包含」走
        val pattern = glob.ifBlank { if (key.contains('*') || key.contains('?')) key else "" }
        val hit = if (pattern.isNotEmpty()) {
            all.filter { GlobPlan.match(pattern, it.trimEnd('/')) }
        } else {
            all.filter { it.contains(key, ignoreCase = true) }
        }
        if (hit.isEmpty()) {
            return Result(
                true,
                "工作区" + (if (dir.isBlank()) "" else "「" + dir + "」") + "里没有匹配「" +
                    (if (pattern.isNotEmpty()) pattern else key) + "」的文件"
            )
        }
        return Result(true, "找到 " + hit.size + " 个：\n" + hit.joinToString("\n") { "· " + it })
    }

    /**
     * 改名（同一目录内）。
     *
     * SAF 的 `renameTo` 只在同一父目录下可靠，跨目录请两步：`file.copy`（带 `toDir`）再 `file.delete`。
     */
    private fun workspaceMove(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val from = args.optString("from").trim()
        val to = args.optString("to").trim()
        if (from.isEmpty() || to.isEmpty()) return Result(false, "要给 from 与 to")
        val dir = dirArg(args)
        val toDir = args.optString("toDir").trim().trim('/')
        // 跨目录「移动」= 复制 + 删源（2026-12-01 用户要求「移动至某文件夹」）
        if (toDir.isNotBlank() && toDir != dir) {
            if (!Workspace.hasDir(ctx, tree, toDir)) {
                return Result(false, "目标目录「" + toDir + "」不存在（先用 file.mkdir 建它）")
            }
            val ok = Workspace.copy(ctx, tree, dir, from, toDir, to) && Workspace.deleteIn(ctx, tree, dir, from)
            return if (ok) Result(true, "已把 " + from + " 移动进 " + toDir + "/" + to)
            else Result(false, "移动失败（源文件不在、目标重名，或者超过 8 MB）")
        }
        return if (Workspace.moveIn(ctx, tree, dir, from, to)) {
            Result(true, "已把 " + from + " 改名为 " + to)
        } else {
            Result(false, "改名失败（文件不在" + (if (dir.isBlank()) "工作区根目录" else "「" + dir + "」") + "里，或目标重名）")
        }
    }

    /** 新建文件夹。 */
    private fun workspaceMkdir(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "新文件夹叫什么？给个 name")
        val dir = dirArg(args)
        return if (Workspace.createDir(ctx, tree, dir, name)) Result(true, "已新建文件夹 " + name)
        else Result(false, "没建成：名字里可能有非法字符，或者同名文件夹已经有了")
    }

    /** 复制文件（同目录换名，或复制进子目录）。 */
    private fun workspaceCopy(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val from = args.optString("from").trim()
        if (from.isEmpty()) return Result(false, "要复制哪个文件？给 from")
        val dir = dirArg(args)
        val toDir = args.optString("toDir").trim().trim('/')
        val to = args.optString("to").trim().ifBlank { from }
        if (toDir.isNotBlank() && !Workspace.hasDir(ctx, tree, toDir)) {
            return Result(false, "目标目录「" + toDir + "」不存在（先用 file.mkdir 建它）")
        }
        return if (Workspace.copy(ctx, tree, dir, from, toDir, to)) {
            Result(true, "已把 " + from + " 复制为 " + (if (toDir.isBlank()) to else toDir + "/" + to))
        } else {
            Result(false, "复制失败（源文件不在、目标重名，或者超过 8 MB）")
        }
    }

    /**
     * **挑照片**（只读）：按口径挑一批，把名字与大小说给模型听。
     *
     * 挑中的 uri 存在 [lastPick] 里，[mediaDelete] 直接用它 ——
     * 不让模型把 content:// 那一长串从嘴里过一遍（它一定会写错）。
     */
    private fun mediaScan(ctx: Context, args: org.json.JSONObject): Result {
        val mode = MediaPick.modeOf(args.optString("mode"))
        val limit = args.optInt("limit", 20)
        val p = MediaPick.pick(ctx, mode.key, limit)
        if (p.empty) return Result(false, p.why)
        lastPick = p.uris
        val sb = StringBuilder()
        sb.append("按「").append(mode.label).append("」挑出 ").append(p.uris.size)
            .append(" 张，合计 ").append(MediaPick.sizeText(p.totalBytes)).append("：\n")
        for ((i, n) in p.names.withIndex()) {
            sb.append(i + 1).append(". ").append(n).append("\n")
        }
        sb.append("\n要删就说一声（media.delete），界面会弹系统的删除确认框，**用户点「删除」才真删**。")
        return Result(true, sb.toString().trim())
    }

    /**
     * **请求删除**：把上一步挑中的照片交给界面 → 界面弹系统确认框。
     *
     * 这一层**不删任何东西**（只把 uri 交出去），删除动作在 UI 的
     * `MediaStore.createDeleteRequest` 里，用户点确认才发生。
     */
    private fun mediaDelete(args: org.json.JSONObject): Result {
        if (lastPick.isEmpty()) {
            return Result(false, "还没挑照片：先 media.scan 挑一批（按截图 / 最早 / 最大），再删")
        }
        val count = args.optInt("count", lastPick.size).coerceIn(1, lastPick.size)
        val uris = lastPick.take(count)
        return Result(
            true,
            "准备删 " + uris.size + " 张。系统会弹一个删除确认框，用户点「删除」才算数。",
            pendingDelete = uris
        )
    }

    /** 相册里现在还剩多少张（删完核对用；没权限时如实说）。 */
    private suspend fun mediaCount(ctx: Context): Result = withContext(Dispatchers.IO) {
        val p = MediaPick.pick(ctx, MediaPick.Mode.OLD.key, 1)
        if (p.scanned == 0) Result(false, p.why)
        else Result(true, "相册里现在还有 " + p.scanned + " 张图片")
    }

    /**
     * **列出相册**（只读）。
     *
     * 用户明确要求「先列出、逐张确认」，所以这里**不删**，只报数量与最近的文件名；
     * 删除那一步要 `MANAGE_MEDIA`，等确认流程做好再开。
     */
    private suspend fun mediaList(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        val limit = args.optInt("limit", 20).coerceIn(1, 100)
        val out = ArrayList<String>()
        var total = 0
        runCatching {
            val proj = arrayOf(
                android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                android.provider.MediaStore.Images.Media.DATE_ADDED
            )
            ctx.contentResolver.query(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj, null, null,
                android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC"
            )?.use { c ->
                val iName = c.getColumnIndex(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
                while (c.moveToNext()) {
                    total++
                    if (out.size < limit) out.add(
                        if (iName >= 0) c.getString(iName) ?: "" else ""
                    )
                }
            }
        }
        if (total == 0) return@withContext Result(false, "相册里没读到图片（可能没给读媒体权限）")
        Result(
            true,
            "相册里一共 " + total + " 张图片，最近 " + out.size + " 个：\n" +
                out.joinToString("\n") { "· " + it } +
                "\n（只列出，不删。删照片要逐张确认，这一步还没开）"
        )
    }

    /**
     * **按绝对路径读文本**（2026-11-30 用户要求「按路径让 AI 读任意文件」）。
     *
     * 前提是系统里开了「全部文件访问」。三条限制：
     * 1. 只读**文本**（前 4 KB 里出现 NUL 就当二进制拒绝）；
     * 2. 单文件上限 256 KB（再大就只读开头，并说明「只读了前 256 KB」）；
     * 3. 读不到就回**系统给的原因**（不存在 / 没权限 / 是目录）。
     */
    /**
     * **整盘读写**（2026-12-01 用户要求：像 MT 管理器那样访问整个 `/sdcard/`）。
     *
     * 前置两道闸：
     * 1. 用户在本应用设置里打开「所有文件访问」开关（`Prefs.allFilesOn`）；
     * 2. 系统里真的给了 `MANAGE_EXTERNAL_STORAGE`（`AllFiles.can`，用户自己在系统设置里开）。
     * 任何一道没开都**如实说清楚**，不假装成功 —— 这也是 MT 管理器那种"权限问题"的真实答案：
     * 它靠的就是这个权限，不是 root。
     *
     * `op`：`list` / `read` / `write` / `append` / `mkdir` / `delete` / `copy` / `move`。
     * `path` 必须是绝对路径（`/sdcard/Download/a.txt`），`to` 给 copy/move 的目标。
     */
    private fun absFile(ctx: Context, args: org.json.JSONObject): Result {
        if (!com.haut.assistant.data.prefs.Prefs.allFilesOn(ctx)) {
            return Result(false, "「所有文件访问」没开：去「工大 AI → 设置 → 所有文件访问」打开开关并授权"
                + "（开了之后我才能读写 /sdcard 下任意路径）")
        }
        if (!com.haut.assistant.files.AllFiles.can(ctx)) {
            return Result(false, com.haut.assistant.files.AllFiles.deniedHint())
        }
        val op = args.optString("op", "list").trim().lowercase()
        val path = args.optString("path").trim()
        if (path.isEmpty() || !path.startsWith("/")) return Result(false, "要给绝对路径，比如 /sdcard/Download")
        // 路径策略（2026-12-02 H2）：系统区、密钥目录、应用私有区一律不许写/删
        if (op in setOf("write", "append", "mkdir", "delete", "move", "copy")) {
            if (!com.haut.assistant.ai.PathPolicy.canWrite(path)) {
                return Result(false, com.haut.assistant.ai.PathPolicy.denyHint(path))
            }
            if (op == "copy" || op == "move") {
                val to = args.optString("to").trim()
                if (to.isNotEmpty() && !com.haut.assistant.ai.PathPolicy.canWrite(to)) {
                    return Result(false, com.haut.assistant.ai.PathPolicy.denyHint(to))
                }
            }
        }
        val f = java.io.File(path)
        return try {
            when (op) {
                "list" -> {
                    if (!f.exists()) return Result(false, "没有这个路径：" + path)
                    if (!f.isDirectory) return Result(false, "这是文件不是目录：" + path)
                    val kids = f.listFiles()?.sortedWith(
                        compareByDescending<java.io.File> { it.isDirectory }.thenBy { it.name.lowercase() }
                    ).orEmpty()
                    if (kids.isEmpty()) return Result(true, path + " 是空的")
                    val sb = StringBuilder(path).append("（").append(kids.size).append(" 项）：\n")
                    for (k in kids.take(100)) {
                        sb.append(if (k.isDirectory) "[dir] " else "      ").append(k.name)
                        if (!k.isDirectory) sb.append("  ").append(k.length()).append(" B")
                        sb.append('\n')
                    }
                    if (kids.size > 100) sb.append("（还有 ").append(kids.size - 100).append(" 项没列）")
                    Result(true, sb.toString().trim())
                }
                "read" -> {
                    if (!f.exists() || f.isDirectory) return Result(false, "读不了：" + path)
                    if (f.length() > 2L * 1024 * 1024) return Result(false, "文件太大（" + f.length() + " 字节），只读 2 MB 以内的")
                    val bytes = f.readBytes()
                    if (bytes.any { it == 0.toByte() }) return Result(false, "这是二进制文件，不按文本读")
                    Result(true, String(bytes, Charsets.UTF_8).take(8000))
                }
                "write", "append" -> {
                    val text = args.optString("text")
                    if (text.isEmpty()) return Result(false, "要写什么？给 text")
                    f.parentFile?.mkdirs()
                    if (op == "append") f.appendText(text, Charsets.UTF_8) else f.writeText(text, Charsets.UTF_8)
                    Result(true, "已" + (if (op == "append") "追加" else "写入") + "：" + path + "（" + f.length() + " 字节）")
                }
                "mkdir" -> {
                    val ok = f.mkdirs() || f.isDirectory
                    Result(ok, if (ok) "目录已就绪：" + path else "建不了目录：" + path)
                }
                "delete" -> {
                    if (!f.exists()) return Result(false, "没有这个路径：" + path)
                    val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                    Result(ok, if (ok) "已删除：" + path else "删不掉：" + path)
                }
                "copy", "move" -> {
                    val to = args.optString("to").trim()
                    if (to.isEmpty()) return Result(false, "要给 to（目标路径）")
                    val dst = java.io.File(to)
                    if (!f.exists()) return Result(false, "没有这个路径：" + path)
                    dst.parentFile?.mkdirs()
                    if (f.isDirectory) f.copyRecursively(dst, overwrite = true) else f.copyTo(dst, overwrite = true)
                    if (op == "move") f.deleteRecursively()
                    Result(true, (if (op == "move") "已移动" else "已复制") + "：" + path + " → " + to)
                }
                else -> Result(false, "不认识的 op：" + op + "（list/read/write/append/mkdir/delete/copy/move）")
            }
        } catch (e: Exception) {
            Result(false, "操作失败：" + (e.message ?: e.javaClass.simpleName) + "（路径 " + path + "）")
        }
    }

    /**
     * **直接读压缩包里的一个文本文件**（`file.zipread`，2026-12-01「支持阅读压缩包」）。
     *
     * 不解压、不落盘：把条目内容读出来（文本、≤64 KB、有 NUL 就当二进制）。
     * `entry` 是压缩包内路径（`a/b/c.txt`）；不给就列出条目让人挑。
     */
    private fun zipRead(ctx: Context, args: org.json.JSONObject): Result {
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "要读哪个压缩包？给 name")
        val entry = args.optString("entry").trim()
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val sub = dirArg(args)
        val bytes = Workspace.readBytesIn(ctx, tree, sub, name, 64 * 1024 * 1024)
            ?: return Result(false, "读不到 " + name)
        val r = com.haut.assistant.files.ArchiveTool.unzip(bytes)
        if (!r.ok) return Result(false, "不是 zip 或已损坏")
        if (entry.isBlank()) {
            val names = r.entries.filter { !com.haut.assistant.ai.ZipPlan.isDirEntry(it.name) }
                .map { it.name }.take(60)
            return Result(
                true,
                name + " 里有 " + names.size + " 个条目：\n" + names.joinToString("\n") { "· " + it } +
                    "\n要读哪个就把 entry 填成它的路径"
            )
        }
        val hit = r.entries.firstOrNull { it.name.trim() == entry.trim() }
            ?: return Result(false, "压缩包里没有「" + entry + "」这个条目（先不带 entry 调一次看清单）")
        if (hit.bytes.size > 64 * 1024) return Result(false, "这个条目 " + hit.bytes.size + " 字节，太大，只读 64 KB 以内的文本")
        if (hit.bytes.any { it == 0.toByte() }) return Result(false, "这是二进制条目，不按文本读")
        return Result(true, entry + " 的内容：\n" + String(hit.bytes, Charsets.UTF_8))
    }

    /**
     * **读文件的属性**：大小、权限、修改时间、路径（2026-12-01 用户要求「支持读取文件大小 权限 路径」）。
     *
     * 两种目标：
     * - `path`（绝对路径）：要在「所有文件访问」开着的机器上才有意义，直接 java.io 读；
     * - `name`（工作区里的相对名）：走 SAF，**SAF 给不出真实文件系统路径**，这一点如实写出来，
     *   不拿 `content://` 冒充 `/sdcard/...`。
     */
    private fun fileStat(ctx: Context, args: org.json.JSONObject): Result {
        val path = args.optString("path").trim()
        val name = args.optString("name").trim()
        if (path.isEmpty() && name.isEmpty()) return Result(false, "给 path（绝对路径）或 name（工作区里的文件名）")

        if (path.isNotEmpty()) {
            if (!com.haut.assistant.files.AllFiles.can(ctx)) {
                return Result(false, com.haut.assistant.files.AllFiles.deniedHint())
            }
            val f = java.io.File(path)
            if (!f.exists()) return Result(false, "没有这个路径：" + path)
            val kind = if (f.isDirectory) "目录" else "文件"
            val perm = buildString {
                append(if (f.canRead()) "r" else "-")
                append(if (f.canWrite()) "w" else "-")
                append(if (f.canExecute()) "x" else "-")
            }
            val mt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(f.lastModified()))
            // 符号链接与 POSIX 权限位（B11，2026-12-02）：`File.canExecute` 看不出来是不是链接
            val link = runCatching {
                if (java.nio.file.Files.isSymbolicLink(f.toPath())) {
                    "符号链接 → " + java.nio.file.Files.readSymbolicLink(f.toPath())
                } else ""
            }.getOrDefault("")
            val mode = runCatching {
                java.nio.file.Files.getPosixFilePermissions(f.toPath())
                    .joinToString("") { p ->
                        when (p) {
                            java.nio.file.attribute.PosixFilePermission.OWNER_READ -> "r"
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE -> "w"
                            java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE -> "x"
                            java.nio.file.attribute.PosixFilePermission.GROUP_READ -> "r"
                            java.nio.file.attribute.PosixFilePermission.GROUP_WRITE -> "w"
                            java.nio.file.attribute.PosixFilePermission.GROUP_EXECUTE -> "x"
                            java.nio.file.attribute.PosixFilePermission.OTHERS_READ -> "r"
                            java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE -> "w"
                            java.nio.file.attribute.PosixFilePermission.OTHERS_EXECUTE -> "x"
                            else -> ""
                        }
                    }
            }.getOrDefault("")
            return Result(
                true,
                listOfNotNull(
                    "路径：" + f.absolutePath,
                    "类型：" + kind,
                    "大小：" + f.length() + " 字节（" + humanSize(f.length()) + "）",
                    "权限：" + perm + (if (mode.isNotBlank()) "（" + mode + "）" else ""),
                    link.ifBlank { null },
                    "修改时间：" + mt
                ).joinToString("\n")
            )
        }

        // 工作区里的名字
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val dir = dirArg(args)
        val text = Workspace.readTextIn(ctx, tree, dir, name)
        val isDir = Workspace.hasDir(ctx, tree, if (dir.isBlank()) name else dir + "/" + name)
        if (text == null && !isDir) return Result(false, "工作区里没有「" + name + "」")
        val bytes = if (text != null) text.toByteArray(Charsets.UTF_8).size else 0
        return Result(
            true,
            buildString {
                append("名称：").append(name).append('\n')
                append("位置：工作区（").append(Prefs.agentWorkspaceName(ctx)).append(')')
                if (dir.isNotBlank()) append(" / ").append(dir)
                append('\n')
                append("类型：").append(if (isDir) "目录" else "文本文件").append('\n')
                if (!isDir) append("大小：").append(bytes).append(" 字节（").append(humanSize(bytes.toLong())).append("）\n")
                append("权限：由系统 SAF 授权决定（本应用对工作区有读写权）\n")
                append("真实路径：SAF 不提供文件系统路径，只有 content:// 授权；")
                append("要在手机文件管理器里找到它，按上面「位置」逐级点进去")
            }
        )
    }

    /** 递归统计目录占用（2026-12-01：用户问「工作区占了多少空间」时工具答不上来）。 */
    private fun dirUsage(ctx: Context, args: org.json.JSONObject): Result {
        val path = args.optString("path").trim()
        if (path.startsWith("/")) {
            if (!com.haut.assistant.files.AllFiles.can(ctx)) {
                return Result(false, com.haut.assistant.files.AllFiles.deniedHint())
            }
            val root = java.io.File(path)
            if (!root.isDirectory) return Result(false, "这不是目录：" + path)
            var total = 0L
            var files = 0
            var dirs = 0
            root.walkTopDown().forEach { f -> if (f.isFile) { total += f.length(); files++ } else dirs++ }
            return Result(true, path + "：共 " + files + " 个文件、" + (dirs - 1).coerceAtLeast(0) +
                " 个子目录，合计 " + total + " 字节（" + humanSize(total) + "）")
        }
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        // 工作区：逐层 listIn 递归（SAF 给不出长度，靠 listIn 里那条「（4.2 MB）」解析）
        var total = 0L
        var files = 0
        var dirs = 0
        val queue = ArrayDeque<String>()
        queue.add("")
        var guard = 0
        val parsed = Regex("（([0-9.]+) ?(B|KB|MB|GB)）$")
        while (queue.isNotEmpty() && guard < 4000) {
            guard++
            val sub = queue.removeFirst()
            for (entry in Workspace.listIn(ctx, tree, sub)) {
                val isDir = entry.endsWith("/")
                val itemName = entry.removeSuffix("/")
                if (isDir) { dirs++; queue.add(if (sub.isEmpty()) itemName else sub + "/" + itemName) }
                else {
                    files++
                    val m = parsed.find(entry)
                    if (m != null) {
                        val v = m.groupValues[1].toDoubleOrNull() ?: 0.0
                        total += when (m.groupValues[2]) {
                            "KB" -> (v * 1024).toLong()
                            "MB" -> (v * 1024 * 1024).toLong()
                            "GB" -> (v * 1024 * 1024 * 1024).toLong()
                            else -> v.toLong()
                        }
                    }
                }
            }
        }
        return Result(true, "工作区（" + Prefs.agentWorkspaceName(ctx) + "）：共 " + files + " 个文件、" +
            dirs + " 个子目录，合计约 " + humanSize(total) + "（" + total + " 字节）")
    }

    /** 人看的体积。 */
    private fun humanSize(b: Long): String = when {
        b >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.2f GB", b / 1073741824.0)
        b >= 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB", b / 1048576.0)
        b >= 1024 -> String.format(java.util.Locale.ROOT, "%.1f KB", b / 1024.0)
        else -> b.toString() + " B"
    }

    /** **重命名**（2026-12-01 用户要求：整理文件时只能移动、不能改名）。 */
    private fun workspaceRename(ctx: Context, args: org.json.JSONObject): Result {
        val from = args.optString("from").trim()
        val to = args.optString("to").trim()
        if (from.isEmpty() || to.isEmpty()) return Result(false, "要给 from 与 to")
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val dir = dirArg(args)
        val ok = Workspace.copy(ctx, tree, dir, from, dir, to) && Workspace.deleteIn(ctx, tree, dir, from)
        return if (ok) Result(true, "已重命名：" + from + " → " + to)
        else Result(false, "重命名失败（同名已存在，或这个文件不让你改）")
    }

    /** **设备信息**：时间 / 日期 / 电量 / 充电状态 / 网络（2026-12-01 用户要求）。 */
    private fun deviceInfo(ctx: Context): Result {
        val now = java.util.Calendar.getInstance()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", java.util.Locale.CHINA)
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
        val level = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging ?: false
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val net = runCatching {
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "没联网"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
                else -> "其它网络"
            }
        }.getOrDefault("认不出")
        return Result(
            true,
            listOf(
                "现在时间：" + fmt.format(now.time),
                "时区：" + java.util.TimeZone.getDefault().id,
                "电量：" + (if (level >= 0) level.toString() + "%" else "读不到") +
                    (if (charging) "（正在充电）" else ""),
                "网络：" + net,
                "机型：" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL +
                    "（Android " + android.os.Build.VERSION.RELEASE + "）"
            ).joinToString("\n")
        )
    }

    /**
     * **绩点**（2026-12-01 用户要求「支持读取绩点」）。
     *
     * 口径用工程里现成的 [GpaStat]（与「成绩」页同一套算法，不另造一份）：
     * 只统计**已出成绩**的课，缺学分的课跳过并说明跳了几门。
     */
    private suspend fun gpa(ctx: Context): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录教务，算不了绩点")
        val list = AppRepository.get(ctx).grades.allGrades(id)
        if (list.isEmpty()) return@withContext Result(false, "本机还没有缓存成绩（去「成绩」页拉一次）")
        val stat = GpaStat.compute(list)
        if (stat.count <= 0) {
            return@withContext Result(false, "有 " + list.size + " 门课的成绩，但都缺学分，算不出加权绩点")
        }
        val sb = StringBuilder()
        sb.append("已出成绩 ").append(stat.count).append(" 门")
        stat.gpa?.let { sb.append("，加权平均绩点 ").append(String.format(java.util.Locale.US, "%.2f", it)) }
        stat.weighted?.let { sb.append("，加权平均分 ").append(String.format(java.util.Locale.US, "%.1f", it)) }
        sb.append("。\n")
        sb.append("已修学分 ").append(String.format(java.util.Locale.US, "%.1f", stat.earnedCredit))
            .append(" / 本学期 ").append(String.format(java.util.Locale.US, "%.1f", stat.totalCredit)).append("。\n")
        if (stat.failedCount > 0) sb.append("挂科 ").append(stat.failedCount).append(" 门。\n")
        if (stat.formula.isNotBlank()) sb.append("口径：").append(stat.formula).append("\n")
        val best = list.filter { it.jd.isNotBlank() }.sortedByDescending { it.jd.toDoubleOrNull() ?: 0.0 }.take(3)
        if (best.isNotEmpty()) {
            sb.append("绩点最高的几门：")
            sb.append(best.joinToString("、") { it.kcmc + "(" + it.jd + ")" })
            sb.append("\n")
        }
        Result(true, sb.toString().trim())
    }

    /**
     * **上课进度**：现在是第几节、这节课还剩多久、下一节几点（2026-12-01 用户要求）。
     *
     * 全部按本机课表算；今天没课就直说「今天没课」，不编。
     */
    private suspend fun classProgress(ctx: Context): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录教务，查不到课表")
        val courses = AppRepository.get(ctx).timetable.courses(id)
        if (courses.isEmpty()) return@withContext Result(false, "本机这个学期还没有课表")
        val rule = Prefs.timeRule(ctx)
        val week = Prefs.currentWeek(ctx)
        val cal = java.util.Calendar.getInstance()
        val today = com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(cal)
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val lessons = DayPlan.lessonsOn(courses, rule, week, today)
        if (lessons.isEmpty()) {
            return@withContext Result(true, "今天（周" + "一二三四五六日"[today - 1] + "）没有课。")
        }
        val cur = lessons.firstOrNull { nowMin >= toMin(it.start) && nowMin < toMin(it.end) }
        val next = lessons.firstOrNull { toMin(it.start) > nowMin }
        val sb = StringBuilder()
        if (cur != null) {
            sb.append("现在在上「").append(cur.name).append("」（").append(cur.start).append("-").append(cur.end)
                .append("，").append(cur.room.ifBlank { "地点没给" }).append("），还剩约 ")
                .append(toMin(cur.end) - nowMin).append(" 分钟。\n")
        } else {
            sb.append("现在没在上课。\n")
        }
        if (next != null) {
            sb.append("下一节：").append(next.start).append(" 开始「").append(next.name).append("」，还有约 ")
                .append(toMin(next.start) - nowMin).append(" 分钟。\n")
        } else {
            sb.append("今天的课都上完了。\n")
        }
        sb.append("今天共 ").append(lessons.size).append(" 节。")
        Result(true, sb.toString().trim())
    }

    private fun toMin(hhmm: String): Int {
        val p = hhmm.split(":")
        return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
    }

    private fun readPath(args: org.json.JSONObject): Result {
        val raw = args.optString("path").trim()
        if (raw.isEmpty()) return Result(false, "要给 path（绝对路径）")
        if (!raw.startsWith("/")) return Result(false, "要给绝对路径，比如 /sdcard/Download/a.txt")
        val f = java.io.File(raw)
        if (!f.exists()) return Result(false, "没有这个文件：" + raw)
        if (f.isDirectory) return Result(false, "这是目录，不是文件：" + raw)
        val len = f.length()
        val head = runCatching { f.inputStream().use { s -> ByteArray(minOf(len, 4096L).toInt()).also { s.read(it) } } }
            .getOrNull() ?: return Result(false, "读不了（可能没开「全部文件访问」）")
        if (head.any { it == 0.toByte() }) return Result(false, "这是二进制文件，不读（只读文本）")
        val take = minOf(len, 256 * 1024L)
        val text = runCatching { f.inputStream().use { s -> ByteArray(take.toInt()).also { s.read(it) } } }
            .getOrNull()?.toString(Charsets.UTF_8)
            ?: return Result(false, "读不了（可能没开「全部文件访问」）")
        val tail = if (len > take) "\n（只读了前 256 KB，原文 " + len + " 字节）" else ""
        return Result(true, text + tail)
    }

    private fun workspaceRead(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "要读哪个文件？给个 name")
        val dir = dirArg(args)
        val text = Workspace.readTextIn(ctx, tree, dir, name)
            ?: return Result(
                false,
                "读不到 " + name + "（不在" + (if (dir.isBlank()) "工作区" else "「" + dir + "」") + "里，或者不是文本文件）"
            )
        return Result(true, text.take(6000))
    }

    /** 「明天第一节/今天下一节」——直接给结论，不让用户自己翻课表。 */
    private suspend fun nextClass(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录，查不到课表")
        val courses = AppRepository.get(ctx).timetable.courses(id)
        if (courses.isEmpty()) return@withContext Result(false, "本机这个学期还没有课表")
        val rule = Prefs.timeRule(ctx)
        val week = Prefs.currentWeek(ctx)
        val today = com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance())
        val which = args.optString("when").ifBlank { "tomorrow" }
        // 「明天第一节什么课」走专用回答（自己算明天周几 + 第几周，2026-12-01 用户要求）
        if (which != "today") {
            val line = com.haut.assistant.ai.NextClass.tomorrowFirstAnswer(courses, rule, week, today)
            return@withContext if (line != null) Result(true, line)
            else Result(true, "明天（" + (((today) % 7) + 1) + " 对应的那天）没有排课")
        }
        val lesson = if (which == "today") {
            val nowMin = com.haut.assistant.ui.StatsPhaseText.minutesOfDay(java.util.Calendar.getInstance())
            // 用「时间还没到」判断今天下一节：把已经开始的排除掉
            com.haut.assistant.ai.NextClass.firstOn(courses, rule, week, today)
                ?.takeIf { l ->
                    val startMin = com.haut.assistant.core.time.TimeEngine.toMinutes(l.start)
                    startMin == null || startMin >= nowMin
                }
                ?: com.haut.assistant.ai.NextClass.tomorrowFirst(courses, rule, week, today)
        } else {
            com.haut.assistant.ai.NextClass.tomorrowFirst(courses, rule, week, today)
        }
        if (lesson == null) return@withContext Result(true, "这几天没有课（或者这一周的课都上完了）")
        val prefix = if (which == "today") "今天下一节" else "明天（" + lesson.dayLabel + "）第一节课"
        Result(true, com.haut.assistant.ai.NextClass.answer(lesson, prefix))
    }

    /**
     * **某一天的全部课**（`app.dayplan`，2026-12-01 用户要求）。
     *
     * 参数：`when` = today / tomorrow / monday…sunday / 周X（缺省 tomorrow）。
     * 判据全在 [DayPlan]（纯逻辑，有单测）；这里只负责把本机数据喂给它。
     */
    private suspend fun dayPlan(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return@withContext Result(false, "还没有登录教务，查不到课表")
        val courses = AppRepository.get(ctx).timetable.courses(id)
        if (courses.isEmpty()) return@withContext Result(false, "本机这个学期还没有课表（先去课表页同步一次）")
        val rule = Prefs.timeRule(ctx)
        val week = Prefs.currentWeek(ctx)
        val today = com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance())
        val whenArg = args.optString("when").ifBlank { "tomorrow" }
        val day = DayPlan.whenDayOf(whenArg, today)
            ?: return@withContext Result(
                false,
                "不知道「" + whenArg + "」是哪一天：给 today / tomorrow / monday…sunday / 周X 里的一个"
            )
        Result(
            true,
            DayPlan.answer(
                day, DayPlan.lessonsOn(courses, rule, week, day), week,
                rel = DayPlan.relLabel(whenArg)
            )
        )
    }

    /**
     * 跑一段 sh（免 root）。
     *
     * **工作目录固定是应用私有的 `filesDir/scripts/`**：SAF 给不出真实路径，
     * 脚本没法直接在「工作区」那个目录里跑。要动工作区的文件请用 file.* 工具 ——
     * 这一句会随结果一起交给模型，免得它以为脚本能把工作区整理好。
     */
    private suspend fun shell(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        if (!Prefs.agentShellOn(ctx)) return@withContext Result(false, "「允许执行脚本」没打开：去 AI 设置里打开")
        val script = args.optString("script")
        if (script.isBlank()) return@withContext Result(false, "script 是空的")
        val sec = args.optInt("timeoutSec", 8).coerceIn(1, 30)
        val r = com.haut.assistant.files.ShellRunner.run(script, scriptDir(ctx), sec * 1000L)
        Result(r.ok, r.text() + "\n（脚本在应用私有目录 scripts/ 里跑；工作区里的文件请用 file.* 工具）")
    }

    /**
     * `card.show` 的路径解析（2026-12-03）。
     *
     * 认两种写法：`path` 一个字符串，或 `paths` 一个数组；最多 8 个。
     * **只收真实存在的绝对路径**：相对路径让模型先用 `file.list` 找，别猜。
     */
    fun cardPaths(args: org.json.JSONObject): List<String> {
        val out = LinkedHashSet<String>()
        args.optString("path").trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
        args.optJSONArray("paths")?.let { a ->
            for (i in 0 until a.length()) {
                a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
        }
        // 模型偶尔把路径写在 files 里，也认
        args.optJSONArray("files")?.let { a ->
            for (i in 0 until a.length()) {
                a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
        }
        return out.take(8)
    }

    private fun cardShow(args: org.json.JSONObject): Result {
        val paths = cardPaths(args)
        if (paths.isEmpty()) {
            return Result(false, "card.show 要给 path 或 paths（本机绝对路径）")
        }
        val ok = ArrayList<String>()
        val bad = ArrayList<String>()
        for (p in paths) {
            if (!p.startsWith("/")) {
                bad.add(p + "（不是绝对路径）")
                continue
            }
            if (java.io.File(p).exists()) ok.add(p) else bad.add(p + "（不存在）")
        }
        if (ok.isEmpty()) {
            return Result(false, "这些路径都用不了：" + bad.joinToString("、") +
                "。先用 file.list / file.find 找到真实路径再调 card.show。")
        }
        val title = args.optString("title").trim()
        val sb = StringBuilder()
        sb.append(if (title.isBlank()) "已显示 " else "已显示「" + title + "」")
        sb.append(ok.size).append(" 张卡片：").append(ok.joinToString("、") { java.io.File(it).name })
        if (bad.isNotEmpty()) sb.append("\n没显示：").append(bad.joinToString("、"))
        return Result(true, sb.toString())
    }

    /** 脚本工作目录：`filesDir/scripts/`（没有就建）。 */
    private fun scriptDir(ctx: Context): java.io.File =
        java.io.File(ctx.filesDir, "scripts").apply { mkdirs() }

    /** 跑工作区里的一个 .sh 脚本文件（读出来再执行）。 */
    private fun shellRunFile(ctx: Context, args: org.json.JSONObject): Result {
        if (!Prefs.agentShellOn(ctx)) return Result(false, "「允许执行脚本」没打开：去 AI 设置里打开")
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "先选工作区：脚本文件要放在工作区里")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "要跑哪个脚本？给 name（比如 整理.sh）")
        val dir = dirArg(args)
        val body = Workspace.readTextIn(ctx, tree, dir, name)
            ?: return Result(false, "读不到脚本 " + name + "（不在工作区里，或者超过 1 MB）")
        val sec = args.optInt("timeoutSec", 15).coerceIn(1, 30)
        val r = com.haut.assistant.files.ShellRunner.run(body, scriptDir(ctx), sec * 1000L)
        return Result(r.ok, r.text())
    }

    /**
     * 写文件（`file.write`）。参数：`name` / `text`（也认 `content`）/ `dir` / `append`。
     *
     * `append=true` 是**追加**（用户原话「帮我把 xx 追加写入 xx 文件」）。
     * 追加与覆盖走的是两个不同的 open mode，写错就是「追加十次只剩最后一次」，界面上看不出来。
     */
    private fun workspaceWrite(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val name = args.optString("name").trim().ifBlank { args.optString("path").trim() }
        val text = if (args.has("text")) args.optString("text") else args.optString("content")
        if (name.isEmpty()) return Result(false, "要写哪个文件？给个 name")
        val append = args.optBoolean("append", false)
        val dir = dirArg(args)
        return if (Workspace.writeTextIn(ctx, tree, dir, name, text, append)) {
            Result(
                true,
                (if (append) "已追加到 " else "已写入 ") + name + "（" + text.length + " 字）"
            )
        } else {
            Result(false, "写入失败：工作区没写权限，或者这个名字系统不认（比如全是符号）。名字里可以带 / 表示子目录，我会自动建目录。")
        }
    }

    private fun workspaceDelete(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "要删哪个文件？给个 name")
        val dir = dirArg(args)
        return if (Workspace.deleteIn(ctx, tree, dir, name)) Result(true, "已删 " + name)
        else Result(false, "删不掉 " + name + "（不在" + (if (dir.isBlank()) "工作区" else "「" + dir + "」") + "里，或者是文件夹）")
    }

    private fun workspaceZip(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val arr = args.optJSONArray("names") ?: return Result(false, "要压哪几个文件？给 names 数组")
        val names = ArrayList<String>()
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { names.add(it) }
        val zipName = args.optString("zip").ifBlank {
            args.optString("name").ifBlank { args.optString("out").ifBlank { "打包.zip" } }
        }.let { if (it.endsWith(".zip")) it else it + ".zip" }
        return if (Workspace.zip(ctx, tree, names, zipName)) Result(true, "已压成 " + zipName)
        else Result(false, "压缩失败（文件不存在或没有写权限）")
    }

    private fun workspaceUnzip(ctx: Context, args: org.json.JSONObject): Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return Result(false, "要解哪个 zip？给个 name")
        val n = Workspace.unzip(ctx, tree, name)
        return if (n > 0) Result(true, "解出 " + n + " 个文件到工作区") else Result(false, "解压失败（不是 zip 或没有权限）")
    }

    /** 下载一个网址到「下载」目录（用系统下载器，不走本进程内存）。 */
    private suspend fun download(ctx: Context, args: org.json.JSONObject): Result = withContext(Dispatchers.IO) {
        val url = args.optString("url").trim()
        if (!url.startsWith("http")) return@withContext Result(false, "url 要是 http(s) 开头")
        val name = args.optString("name").ifBlank { url.substringAfterLast('/').ifBlank { "download.bin" } }
        val r = runCatching {
            val mgr = ctx.getSystemService(android.app.DownloadManager::class.java)
                ?: return@runCatching null
            val req = android.app.DownloadManager.Request(android.net.Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
            mgr.enqueue(req)
        }.getOrNull()
        if (r == null) Result(false, "交系统下载器时失败") else Result(true, "已交给系统下载：「" + name + "」")
    }

    // ────────────────────────── phone.*（无障碍服务） ──────────────────────────

    /**
     * 已装应用：包名 + 桌面上的名字。
     *
     * Android 11 起包可见性默认关着，能列出来靠的是清单 `<queries>` 里那条 MAIN/LAUNCHER 意图
     * （**没有**申请全量可见的 QUERY_ALL_PACKAGES）；
     * 没声明时这里会回空表，[phoneOpen] 会如实说「读不到已装应用」而不是说「没装」。
     */
    private fun installedApps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val probe = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val list = runCatching { pm.queryIntentActivities(probe, 0) }.getOrNull().orEmpty()
        val out = ArrayList<Pair<String, String>>()
        for (ri in list) {
            val pkg = ri.activityInfo?.packageName ?: continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull().orEmpty()
            if (label.isBlank()) continue
            if (out.none { it.first == pkg }) out.add(pkg to label)
        }
        return out
    }

    /** 打开应用：用 app（应用名）或 pkg（包名），二选一。 */
    private fun phoneOpen(ctx: Context, args: org.json.JSONObject): Result {
        val pkgArg = args.optString("pkg").trim()
        val nameArg = args.optString("app").trim().ifBlank { args.optString("name").trim() }
        if (pkgArg.isNotEmpty()) return launchPkg(ctx, pkgArg, pkgArg)
        // 系统页面（设置 / WLAN / 蓝牙 / 无障碍…）不是「应用名」，先走别名表（2026-12-01）
        val action = PhonePlan.systemActionOf(nameArg)
        if (action.isNotEmpty()) {
            val ok = runCatching {
                ctx.startActivity(
                    android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
            return if (ok) Result(true, "已打开系统页面「" + nameArg + "」。要看现在屏幕上有什么，接着调 phone.look。")
            else Result(false, "这台手机上打不开「" + nameArg + "」这个系统页面")
        }
        if (nameArg.isEmpty()) return Result(false, "要打开哪个应用？给 app（应用名）或 pkg（包名）")
        val apps = installedApps(ctx)
        if (apps.isEmpty()) return Result(false, "读不到已装应用（可能被系统的包可见性挡住了）")
        val m = PhonePlan.matchApp(nameArg, apps.map { it.second })
        if (!m.hit) return Result(false, m.why)
        val one = apps[m.index]
        return launchPkg(ctx, one.first, one.second)
    }

    private fun launchPkg(ctx: Context, pkg: String, label: String): Result {
        val intent = runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            ?: return Result(false, "「" + label + "」没有可启动的界面（没装，或者它只有后台服务）")
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            ctx.startActivity(intent)
            Result(true, "已打开「" + label + "」（" + pkg + "）。要看现在屏幕上有什么，接着调 phone.screen。")
        }.getOrElse { e ->
            Result(false, "启动「" + label + "」失败：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * 读当前屏幕上的文字（给模型当眼睛）。
     *
     * 前提是**无障碍服务真连着**：只在系统设置里打开还不够，服务被系统杀掉时要重新连一次。
     */
    private fun phoneScreen(args: org.json.JSONObject): Result {
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val max = args.optInt("max", 1200).coerceIn(200, 4000)
        return Result(true, "当前屏幕：\n" + svc.screenText(max))
    }

    /**
     * **一步看清界面**（`phone.look`，2026-12-01 用户要求「截图给 AI」）。
     *
     * 与 [phoneShot] 的分工：那个只截图、并把图交给界面去上传；这个**同时**把屏幕文字读出来，
     * 于是「模型看不懂图」时也有东西可依据 —— 两条路一起给，模型自己挑能用的那条。
     */
    private fun phoneLook(ctx: Context, args: org.json.JSONObject): Result {
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val max = args.optInt("max", 1200).coerceIn(200, 4000)
        val shot = svc.captureScreen(ctx)
        val path = if (shot.startsWith("已截屏")) shot.removePrefix("已截屏：").trim() else ""
        val text = svc.screenText(max)
        val head = if (path.isBlank()) {
            "截图没成功（" + shot + "），只拿到文字。\n"
        } else {
            "截了图（图会作为附件给你看），同时读出屏幕文字如下。\n"
        }
        return Result(true, head + "当前屏幕：\n" + text, shotPath = path)
    }

    /** 截一张当前屏幕（无障碍 takeScreenshot，Android 11+）。 */
    private fun phoneShot(ctx: Context): Result {
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val report = svc.captureScreen(ctx)
        if (!report.startsWith("已截屏")) return Result(false, report)
        val path = report.removePrefix("已截屏：").trim()
        return Result(
            true,
            "已截屏并存在手机里。界面会把这张图上传给模型看（模型支不支持看图取决于学校那套）。",
            shotPath = path
        )
    }

    /** 等某个字出现（点之前先等页面加载完）。 */
    private fun phoneWait(args: org.json.JSONObject): Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return Result(false, "要等什么字？给个 text")
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val ms = args.optInt("timeoutMs", 4000).coerceIn(300, 15000).toLong()
        val report = svc.waitForText(text, ms)
        return Result(report.startsWith("已等到"), report)
    }

    /**
     * 点：text / desc / id / point 四选一（`PhonePlan.parseTap` 判定，见那边的 KDoc）。
     *
     * `desc` 是「控件的无障碍描述」——微信右上角那个＋没有文字，只有描述，
     * 所以它必须能用；实现上它和 text 走同一条路（`findByText` 本来就把描述一起匹）。
     */
    private fun phoneTap(args: org.json.JSONObject): Result {
        val textArg = args.optString("text").ifBlank { args.optString("desc") }
        val spec = PhonePlan.parseTap(
            textArg,
            args.optString("id"),
            args.optString("point")
        )
        val target = spec.target ?: return Result(false, spec.why)
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val report = svc.tap(target)
        return Result(report.startsWith("已点"), report)
    }

    /** 往当前输入框写字（先点一下输入框拿到焦点，再写）。 */
    private fun phoneType(args: org.json.JSONObject): Result {
        val text = args.optString("text").ifBlank { args.optString("value") }
        if (text.isBlank()) return Result(false, "要写什么？给 text")
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val report = svc.typeText(text)
        return Result(report.startsWith("已"), report)
    }

    /** 滑动（翻页/拖动）。 */
    private fun phoneSwipe(args: org.json.JSONObject): Result {
        val x1 = args.optInt("x1", -1)
        val y1 = args.optInt("y1", -1)
        val x2 = args.optInt("x2", -1)
        val y2 = args.optInt("y2", -1)
        if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) {
            return Result(false, "滑动要给 x1,y1,x2,y2（屏幕像素坐标）")
        }
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val report = svc.swipe(x1, y1, x2, y2)
        return Result(report.startsWith("已"), report)
    }

    /** 系统返回。 */
    private fun phoneBack(): Result {
        val svc = AgentA11yService.get() ?: return Result(false, PhonePlan.NO_A11Y)
        val report = svc.back()
        return Result(report.startsWith("已"), report)
    }

    /** 一句话总结工具集给人看（设置页用）。 */
    fun summary(tools: List<AgentSpec.Tool>): String =
        if (tools.isEmpty()) "当前没有任何工具可用"
        else "当前可用 " + tools.size + " 个工具：" + tools.joinToString("、") { XxtAlign.normalize(it.title) }
}
