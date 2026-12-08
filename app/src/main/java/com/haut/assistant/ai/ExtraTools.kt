package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.data.repo.GpaStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * **第二批工具**（2026-12-01 用户要求「提到的常用工具全部增加」）。
 *
 * 与 [AgentTools] 的分工：那边是核心（会话、文件、屏幕），这里是**读数与整理**的补充。
 * 每个工具都遵守同一条规矩：**拿不到就说拿不到，并且说清是哪一种拿不到**
 * （没登录 / 没授权 / 学校接口不给 / 本机没缓存）。绝不拿 0 或空字符串冒充数据。
 *
 * 工具名单（28 个）：
 * - 校园：`app.credit` `app.ranking` `app.notice` `app.library` `app.card`
 * - 时间：`app.next` `app.free` `remind.add` `remind.list`
 * - 设备：`device.storage` `device.apps` `device.brightness` `device.volume` `device.clipboard` `device.notify`
 * - 文件：`file.dedupe` `file.sort` `file.renameBatch` `file.grep` `file.top` `file.ziplist` `file.hash`
 * - 网络：`net.read` `net.news` `net.share`
 * - 记忆：`memory.set` `memory.get`
 */
object ExtraTools {

    /** 认不出的工具回 null，让 [AgentTools] 继续走它自己的分支。 */
    suspend fun run(ctx: Context, tool: String, args: org.json.JSONObject): AgentTools.Result? =
        withContext(Dispatchers.IO) {
            when (tool) {
                "app.credit" -> credit(ctx)
                "app.ranking" -> ranking()
                "app.notice" -> notice(ctx, args)
                "app.library" -> library()
                "app.card" -> card()
                "app.next" -> nextNow(ctx)
                "app.free" -> freeNow(ctx)
                "remind.add" -> remindAdd(ctx, args)
                "remind.list" -> remindList(ctx)
                "device.storage" -> storage(ctx)
                "device.apps" -> apps(ctx, args)
                "device.brightness" -> brightness(ctx, args)
                "device.volume" -> volume(ctx, args)
                "device.clipboard" -> clipboard(ctx)
                "device.clipboardSet" -> clipboardSet(ctx, args)
                "device.notify" -> notifyWhy()
                "device.dnd" -> dnd(ctx, args)
                "device.ringer" -> ringer(ctx, args)
                "device.media" -> media(ctx, args)
                "file.dedupe" -> dedupe(ctx, args)
                "file.sort" -> sortByExt(ctx, args)
                "file.renameBatch" -> renameBatch(ctx, args)
                "file.grep" -> grep(ctx, args)
                "file.top" -> top(ctx, args)
                "file.ziplist" -> zipList(ctx, args)
                "file.hash" -> hash(ctx, args)
                "net.read" -> read(ctx, args)
                "net.news" -> news(args)
                "net.share" -> share(ctx, args)
                "memory.set" -> memorySet(ctx, args)
                "memory.get" -> memoryGet(ctx, args)
                else -> null
            }
        }

    // ───────────────────────── 校园数据 ─────────────────────────

    /** 学分进度：只能给「已修学分」，培养方案要求多少**学校接口没给**，如实说。 */
    private suspend fun credit(ctx: Context): AgentTools.Result {
        val id = Prefs.curAccountId(ctx)
        if (id <= 0) return AgentTools.Result(false, "还没有登录教务，算不了学分")
        val list = AppRepository.get(ctx).grades.allGrades(id)
        if (list.isEmpty()) return AgentTools.Result(false, "本机还没有缓存成绩（去「成绩」页拉一次）")
        val st = GpaStat.compute(list)
        return AgentTools.Result(
            true,
            "已修学分 " + String.format(java.util.Locale.US, "%.1f", st.earnedCredit) +
                "（本学期共 " + String.format(java.util.Locale.US, "%.1f", st.totalCredit) + "）。\n" +
                "培养方案要求多少学分，教务的课表/成绩接口都不给，本机也没有存 —— 这个数我不编。\n" +
                "要看还差多少，去「教务 → 培养方案」页看一眼，或把那张表的截图发我。"
        )
    }

    /** 专业排名：教务系统里那一页要单独登录，接口不给。 */
    private fun ranking(): AgentTools.Result = AgentTools.Result(
        false,
        "专业排名教务只在网页上显示，接口不给这个字段；本机也没有存过。\n" +
            "要拿这个数：打开「教务 → 成绩排名」那页截图发我，我帮你读出来。"
    )

    /** 校园通知 / 新闻（用学校门户的列表页，认不出条目就如实说）。 */
    private fun notice(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val url = args.optString("url").ifBlank { "https://www.haut.edu.cn/" }
        val limit = args.optInt("limit", 8).coerceIn(1, 20)
        val (items, err) = com.haut.assistant.campus.CampusApi.news(url, limit)
        if (items.isEmpty()) {
            return AgentTools.Result(false, err.ifBlank { "这个页面没解析出通知列表" })
        }
        val sb = StringBuilder("从 $url 抓到 ${items.size} 条：\n")
        for ((i, it) in items.withIndex()) {
            sb.append(i + 1).append(". ").append(it.first).append("\n   ").append(it.second).append("\n")
        }
        if (err.isNotBlank()) sb.append("（").append(err).append("）")
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 图书馆借阅：要图书馆那套登录态（OPAC / 智慧空间），没登就如实说。 */
    private fun library(): AgentTools.Result = AgentTools.Result(
        false,
        "图书馆的「我的借阅」要先用图书馆账号登录（图书馆页 → 登录）。\n" +
            "登录之后这一页的数据在本机只留了书目标题缓存，借阅列表还没有接口能读 —— " +
            "现在能做的是：告诉我书名，我用书目检索帮你查在馆/可借。"
    )

    /** 一卡通余额/消费：学校那套走的是统一门户里的内嵌页，没有公开接口。 */
    private fun card(): AgentTools.Result = AgentTools.Result(
        false,
        "一卡通余额与消费记录在学校统一门户的内嵌页里，没有可直接调的接口；" +
            "本机也没接过这套。要做的话得先抓一次那页的请求格式（和当初接水电费一样的做法）。"
    )

    // ───────────────────────── 时间与提醒 ─────────────────────────

    /** 一句话「现在该干什么」：在上课 / 还剩多久 / 下一节几点在哪。 */
    private suspend fun nextNow(ctx: Context): AgentTools.Result {
        val progress = AgentTools.run(ctx, "app.progress")
        if (!progress.ok) return progress
        return AgentTools.Result(true, progress.text)
    }

    /** 「现在哪间教室空着」：按当前节次算（不用用户报节次）。 */
    private suspend fun freeNow(ctx: Context): AgentTools.Result {
        val cal = java.util.Calendar.getInstance()
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val period = periodAt(nowMin)
        val args = org.json.JSONObject().put("start", period).put("end", period)
        return AgentTools.run(ctx, "app.freeroom", args.toString())
    }

    /** 粗略把「分钟」映射成节次（按常见作息；映射不出就取 1）。 */
    private fun periodAt(min: Int): Int = when {
        min < 8 * 60 + 30 -> 1
        min < 10 * 60 + 5 -> 1
        min < 10 * 60 + 25 -> 3
        min < 12 * 60 -> 3
        min < 14 * 60 + 30 -> 5
        min < 16 * 60 + 5 -> 5
        min < 16 * 60 + 25 -> 7
        else -> 7
    }

    /**
     * 加一个提醒。
     *
     * **交给系统时钟应用**（`ACTION_SET_ALARM`）：这样锁屏、省电、重启都不怕，
     * 也不用我们再维护一套 AlarmManager + 开机广播。界面会弹系统那个「新建闹钟」页。
     */
    private fun remindAdd(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val text = args.optString("text").trim().ifBlank { "提醒" }
        val inMin = args.optInt("inMinutes", 0)
        val hour = args.optInt("hour", -1)
        val minute = args.optInt("minute", -1)
        val at: Pair<Int, Int> = when {
            hour in 0..23 && minute in 0..59 -> hour to minute
            inMin > 0 -> {
                val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, inMin) }
                c.get(java.util.Calendar.HOUR_OF_DAY) to c.get(java.util.Calendar.MINUTE)
            }
            else -> return AgentTools.Result(false, "要什么时候提醒？给 hour+minute，或者 inMinutes")
        }
        val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, at.first)
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, at.second)
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, text)
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            ctx.startActivity(intent)
            AgentTools.Result(
                true,
                "已经打开系统闹钟页：$at 那条「$text」——在里面点一下「保存」就生效（我不替你点）。"
            )
        }.getOrElse { e ->
            AgentTools.Result(false, "打不开系统闹钟页：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /** 本应用记着的提醒（上课提醒由 ClassReminder 排的表）。 */
    private fun remindList(ctx: Context): AgentTools.Result {
        val sp = ctx.getSharedPreferences(com.haut.assistant.reminder.ClassReminder.PREF_FILE, Context.MODE_PRIVATE)
        val codes = sp.getString(com.haut.assistant.reminder.ClassReminder.KEY_PENDING_CODES, "").orEmpty()
        val n = codes.split(",").count { it.isNotBlank() }
        val plan = Prefs.remindPlan(ctx)
        val sb = StringBuilder()
        sb.append("上课提醒：已排 ").append(n).append(" 条\n")
        if (plan.isNotBlank()) sb.append("提醒规则：").append(plan).append("\n")
        sb.append("（系统闹钟里你自己加的提醒我读不到 —— 那是系统时钟应用的数据）")
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ───────────────────────── 设备 ─────────────────────────

    /** 存储：内部/外部还剩多少，外加最大的几个目录（要「所有文件访问」）。 */
    private fun storage(ctx: Context): AgentTools.Result {
        val sb = StringBuilder()
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            sb.append("内部存储：共 ").append(gb(stat.totalBytes))
                .append("，剩 ").append(gb(stat.availableBytes)).append("\n")
        }
        runCatching {
            val ext = Environment.getExternalStorageDirectory()
            if (ext != null) {
                val stat = StatFs(ext.absolutePath)
                sb.append("共享存储：共 ").append(gb(stat.totalBytes))
                    .append("，剩 ").append(gb(stat.availableBytes)).append("\n")
            }
        }
        if (com.haut.assistant.files.AllFiles.can(ctx)) {
            val top = listOf("/sdcard/Download", "/sdcard/DCIM", "/sdcard/Music", "/sdcard/Android")
                .mapNotNull { p -> runCatching { File(p).let { p to (it.walkTopDown().filter { f -> f.isFile }.sumOf { f -> f.length() }) } }.getOrNull() }
                .sortedByDescending { it.second }
                .take(4)
            if (top.isNotEmpty()) {
                sb.append("最占地方的目录：\n")
                for ((p, size) in top) sb.append("· ").append(p).append("  ").append(gb(size)).append("\n")
            }
        } else {
            sb.append("（没开「所有文件访问」：看不到各目录占用，只报总量）")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    private fun gb(b: Long): String =
        if (b >= 1024L * 1024 * 1024) String.format("%.1f GB", b / 1073741824.0)
        else String.format("%.0f MB", b / 1048576.0)

    /** 装了哪些应用（桌面能看到的那些；系统按包可见性给多少就列多少）。 */
    private fun apps(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val key = args.optString("name").trim()
        val pm = ctx.packageManager
        val probe = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(probe, 0) }.getOrNull().orEmpty()
        if (resolved.isEmpty()) return AgentTools.Result(false, "读不到已装应用（可能被系统的包可见性挡住了）")
        val out = LinkedHashMap<String, String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull().orEmpty()
            if (label.isNotBlank()) out.putIfAbsent(pkg, label)
        }
        val list = if (key.isBlank()) out.entries.toList()
        else out.entries.filter { it.value.contains(key, true) || it.key.contains(key, true) }
        if (list.isEmpty()) return AgentTools.Result(true, "没有名字含「$key」的应用")
        val sb = StringBuilder("共 " + list.size + " 个：\n")
        for ((pkg, label) in list.take(60)) sb.append("· ").append(label).append("（").append(pkg).append("）\n")
        if (list.size > 60) sb.append("（只列前 60 个）")
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 屏幕亮度：读一定行；写要 `WRITE_SETTINGS`，没授权就说清楚。 */
    private fun brightness(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val set = args.optInt("set", -1)
        val cr = ctx.contentResolver
        val cur = runCatching {
            android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS)
        }.getOrNull() ?: return AgentTools.Result(false, "读不到屏幕亮度")
        val max = runCatching {
            ctx.resources.getInteger(
                ctx.resources.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
            )
        }.getOrNull()?.takeIf { it > 0 } ?: 255
        if (set < 0) return AgentTools.Result(true, "屏幕亮度：$cur / $max")
        if (!android.provider.Settings.System.canWrite(ctx)) {
            return AgentTools.Result(
                false,
                "改亮度要「修改系统设置」权限（设置 → 应用 → 特殊权限）。现在是 $cur / $max。"
            )
        }
        val v = set.coerceIn(0, max)
        val ok = runCatching {
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, v)
        }.getOrDefault(false)
        return AgentTools.Result(ok, if (ok) "亮度已设为 $v / $max" else "改不了亮度（系统拒绝）")
    }

    /** 媒体音量：读一定行；写要「勿扰/通知策略」权限（免 root 只能改铃声流）。 */
    private fun volume(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return AgentTools.Result(false, "读不到音量")
        val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val set = args.optInt("set", -1)
        if (set < 0) return AgentTools.Result(true, "媒体音量：$cur / $max")
        return runCatching {
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, set.coerceIn(0, max), 0)
            AgentTools.Result(true, "媒体音量已设为 ${set.coerceIn(0, max)} / $max")
        }.getOrElse { e ->
            AgentTools.Result(false, "改不了音量：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * **勿扰模式**（`device.dnd`，2026-12-01 用户要求「设置亮度声音勿扰」）。
     *
     * 走 `NotificationManager.setInterruptionFilter`，需要 **「勿扰权限」**
     * （`ACCESS_NOTIFICATION_POLICY`，系统设置里那颗开关）。没授权就**如实说怎么开**，不假装设好了。
     *
     * 参数：`on=true/false`（开/关）；`mode=all|priority|none`
     * （all=全部提醒，priority=仅优先，none=全静音）。
     */
    private fun dnd(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            ?: return AgentTools.Result(false, "读不到通知服务")
        fun name(f: Int): String = when (f) {
            android.app.NotificationManager.INTERRUPTION_FILTER_ALL -> "已关闭勿扰（全部提醒）"
            android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "仅优先打扰"
            android.app.NotificationManager.INTERRUPTION_FILTER_NONE -> "全部静音（勿扰）"
            android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS -> "仅闹钟"
            else -> "未知（$f）"
        }
        if (!nm.isNotificationPolicyAccessGranted) {
            return AgentTools.Result(
                false,
                "改勿扰要「勿扰权限」：去 设置 → 通知 → 勿扰（或「通知使用权」里的勿扰开关）给「HAUT」打开。" +
                    "现在状态：" + name(nm.currentInterruptionFilter)
            )
        }
        val mode = args.optString("mode").trim().lowercase()
        val on = args.optBoolean("on", mode.isNotEmpty())
        if (!args.has("on") && mode.isEmpty()) {
            return AgentTools.Result(true, "现在：" + name(nm.currentInterruptionFilter))
        }
        val target = when {
            !on -> android.app.NotificationManager.INTERRUPTION_FILTER_ALL
            mode == "priority" -> android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
            mode == "alarms" -> android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS
            else -> android.app.NotificationManager.INTERRUPTION_FILTER_NONE
        }
        return runCatching {
            nm.setInterruptionFilter(target)
            AgentTools.Result(true, "已设为：" + name(target))
        }.getOrElse { e ->
            AgentTools.Result(false, "设置失败：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * **铃声模式**（`device.ringer`）：响铃 / 振动 / 静音。
     *
     * 参数 `mode=normal|vibrate|silent`。Android 5+ 改静音可能被「勿扰权限」挡住
     * （`setRingerMode(SILENT)` 在未授权时会被系统忽略），所以改完**回读一次**再报。
     */
    private fun ringer(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return AgentTools.Result(false, "读不到音频服务")
        fun name(m: Int) = when (m) {
            android.media.AudioManager.RINGER_MODE_NORMAL -> "响铃"
            android.media.AudioManager.RINGER_MODE_VIBRATE -> "振动"
            android.media.AudioManager.RINGER_MODE_SILENT -> "静音"
            else -> "未知（$m）"
        }
        val mode = args.optString("mode").trim().lowercase()
        if (mode.isEmpty()) return AgentTools.Result(true, "现在是：" + name(am.ringerMode))
        val target = when (mode) {
            "normal", "ring", "响铃" -> android.media.AudioManager.RINGER_MODE_NORMAL
            "vibrate", "振动" -> android.media.AudioManager.RINGER_MODE_VIBRATE
            "silent", "mute", "静音" -> android.media.AudioManager.RINGER_MODE_SILENT
            else -> return AgentTools.Result(false, "mode 只能是 normal / vibrate / silent")
        }
        return runCatching {
            am.ringerMode = target
            val now = am.ringerMode
            AgentTools.Result(
                now == target,
                if (now == target) "已切到：" + name(now)
                else "系统没让改（现在是 " + name(now) + "）；静音需要勿扰权限，试试 device.dnd{on=true}"
            )
        }.getOrElse { e ->
            AgentTools.Result(false, "改不了铃声模式：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * **音量细调**（`device.media`）：可选媒体/铃声/闹钟/通话，支持百分比与增减。
     *
     * 与老的 `device.volume` 并存：那个只动媒体音量、只收绝对值；这个按 `stream` 分，
     * `percent=0..100` 或 `delta=+1/-1`（按一格调）。
     */
    private fun media(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return AgentTools.Result(false, "读不到音频服务")
        val stream = when (args.optString("stream").trim().lowercase()) {
            "ring", "ringer", "铃声" -> android.media.AudioManager.STREAM_RING
            "alarm", "闹钟" -> android.media.AudioManager.STREAM_ALARM
            "call", "通话" -> android.media.AudioManager.STREAM_VOICE_CALL
            "notification", "通知" -> android.media.AudioManager.STREAM_NOTIFICATION
            else -> android.media.AudioManager.STREAM_MUSIC
        }
        val label = when (stream) {
            android.media.AudioManager.STREAM_RING -> "铃声"
            android.media.AudioManager.STREAM_ALARM -> "闹钟"
            android.media.AudioManager.STREAM_VOICE_CALL -> "通话"
            android.media.AudioManager.STREAM_NOTIFICATION -> "通知"
            else -> "媒体"
        }
        val max = am.getStreamMaxVolume(stream)
        val cur = am.getStreamVolume(stream)
        val percent = args.optInt("percent", -1)
        val delta = args.optInt("delta", 0)
        if (percent < 0 && delta == 0) {
            return AgentTools.Result(
                true, label + "音量：$cur / $max（" + (if (max > 0) cur * 100 / max else 0) + "%）"
            )
        }
        val target = if (percent >= 0) (max * percent / 100).coerceIn(0, max) else (cur + delta).coerceIn(0, max)
        return runCatching {
            am.setStreamVolume(stream, target, 0)
            AgentTools.Result(true, label + "音量已设为 $target / $max")
        }.getOrElse { e ->
            AgentTools.Result(false, "改不了" + label + "音量：" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /** 剪贴板：Android 10 起只有前台应用能读，后台读会回空 —— 如实说。 */
    /**
     * `device.clipboardSet`（2026-12-02 D8）：往剪贴板写一段文本。
     *
     * 用途：AI 查到的东西（一个链接、一段验证码说明）直接放进剪贴板，用户去别的应用粘贴。
     * 不读、不覆盖系统剪贴板以外的任何东西；写完回读一次确认。
     */
    private fun clipboardSet(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val text = args.optString("text").ifBlank { args.optString("content") }
        if (text.isEmpty()) return AgentTools.Result(false, "要写什么？给 text")
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return AgentTools.Result(false, "拿不到剪贴板服务")
        val ok = runCatching {
            cm.setPrimaryClip(android.content.ClipData.newPlainText("工大 AI", text))
            true
        }.getOrDefault(false)
        if (!ok) return AgentTools.Result(false, "写不进剪贴板（系统限制）")
        val back = runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: "" }
            .getOrDefault("")
        return AgentTools.Result(
            back == text,
            if (back == text) "已写入剪贴板（" + text.length + " 字）" else "写了，但回读不一致（系统可能改写了内容）"
        )
    }

    private fun clipboard(ctx: Context): AgentTools.Result {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return AgentTools.Result(false, "读不到剪贴板")
        val text = runCatching {
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) "" else clip.getItemAt(0).coerceToText(ctx).toString()
        }.getOrDefault("")
        if (text.isBlank()) {
            return AgentTools.Result(
                false,
                "剪贴板是空的，或者系统不允许后台读（Android 10 起只有前台应用能读剪贴板）。"
            )
        }
        return AgentTools.Result(true, "剪贴板内容（" + text.length + " 字）：\n" + text.take(2000))
    }

    /** 最近通知：要用户手动授「通知使用权」，没授就说明怎么授。 */
    private fun notifyWhy(): AgentTools.Result = AgentTools.Result(
        false,
        "读通知需要「通知使用权」（设置 → 通知 → 通知使用权 → HAUT）。\n" +
            "这项授权只能你手动开，开完告诉我，我再接上（读通知要常驻一个监听服务）。"
    )

    // ───────────────────────── 文件（工作区） ─────────────────────────

    /** 解析 `Workspace.listIn` 的「名字（4.2 MB）」/「目录/」两种条目。 */
    private data class Entry(val name: String, val dir: Boolean, val bytes: Long)

    private fun entries(ctx: Context, tree: String, sub: String): List<Entry> {
        val re = Regex("^(.*?)（([0-9.]+) ?(B|KB|MB|GB)）$")
        return com.haut.assistant.ai.Workspace.listIn(ctx, tree, sub).map { line ->
            if (line.endsWith("/")) Entry(line.removeSuffix("/"), true, 0)
            else {
                val m = re.find(line)
                if (m == null) Entry(line, false, 0)
                else {
                    val v = m.groupValues[2].toDoubleOrNull() ?: 0.0
                    val mult = when (m.groupValues[3]) {
                        "KB" -> 1024.0; "MB" -> 1048576.0; "GB" -> 1073741824.0; else -> 1.0
                    }
                    Entry(m.groupValues[1], false, (v * mult).toLong())
                }
            }
        }
    }

    private fun human(b: Long): String = when {
        b >= 1024L * 1024 * 1024 -> String.format("%.2f GB", b / 1073741824.0)
        b >= 1024L * 1024 -> String.format("%.1f MB", b / 1048576.0)
        b >= 1024 -> String.format("%.1f KB", b / 1024.0)
        else -> "$b B"
    }

    /** 查重：先按大小分组（不同大小的绝不重复），同大小的再比 MD5 前 128KB。 */
    private fun dedupe(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = args.optString("dir").trim().trim('/')
        val files = entries(ctx, tree, sub).filter { !it.dir && it.bytes > 0 }
        if (files.size < 2) return AgentTools.Result(true, "这个目录里文件太少，没什么可查的")
        val bySize = files.groupBy { it.bytes }.filterValues { it.size >= 2 }
        if (bySize.isEmpty()) return AgentTools.Result(true, "按大小分组后没有候选，本目录没有重复文件")
        val dups = ArrayList<List<String>>()
        for ((_, group) in bySize) {
            val byHash = HashMap<String, MutableList<String>>()
            for (f in group) {
                val bytes = com.haut.assistant.ai.Workspace.readBytesIn(ctx, tree, sub, f.name, 128 * 1024)
                    ?: continue
                val md = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
                byHash.getOrPut(md) { ArrayList() }.add(f.name)
            }
            for ((_, names) in byHash) if (names.size >= 2) dups.add(names)
        }
        if (dups.isEmpty()) return AgentTools.Result(true, "大小相同的几组里，内容都不一样 —— 没有重复文件")
        val sb = StringBuilder("发现 " + dups.size + " 组重复：\n")
        for ((i, g) in dups.withIndex()) {
            sb.append(i + 1).append(". ").append(g.joinToString("、")).append("\n")
        }
        sb.append("\n要删哪一组里的哪几个，说清楚再让我删（我不自己挑）。")
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 按扩展名归类到子目录（一次调用干完，不用模型循环 N 次）。 */
    private fun sortByExt(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = args.optString("dir").trim().trim('/')
        val map = mapOf(
            "mp3" to "音频", "m4a" to "音频", "wav" to "音频", "flac" to "音频", "ogg" to "音频",
            "jpg" to "图片", "jpeg" to "图片", "png" to "图片", "webp" to "图片", "gif" to "图片",
            "mp4" to "视频", "mkv" to "视频", "avi" to "视频",
            "pdf" to "文档", "doc" to "文档", "docx" to "文档", "xls" to "文档", "xlsx" to "文档",
            "ppt" to "文档", "pptx" to "文档", "txt" to "文档", "md" to "文档",
            "zip" to "压缩包", "rar" to "压缩包", "7z" to "压缩包",
            "apk" to "安装包"
        )
        val files = entries(ctx, tree, sub).filter { !it.dir }
        if (files.isEmpty()) return AgentTools.Result(true, "这个目录里没有文件可整理")
        val made = HashSet<String>()
        var moved = 0
        val fail = ArrayList<String>()
        for (f in files) {
            val ext = f.name.substringAfterLast('.', "").lowercase()
            val bucket = map[ext] ?: continue
            if (f.name == bucket || sub == bucket) continue
            if (made.add(bucket)) com.haut.assistant.ai.Workspace.createDir(ctx, tree, sub, bucket)
            val ok = com.haut.assistant.ai.Workspace.copy(ctx, tree, sub, f.name, if (sub.isBlank()) bucket else "$sub/$bucket", f.name) &&
                com.haut.assistant.ai.Workspace.deleteIn(ctx, tree, sub, f.name)
            if (ok) moved++ else fail.add(f.name)
        }
        val sb = StringBuilder("已归类 ").append(moved).append(" 个文件：")
        sb.append(map.values.distinct().joinToString("、")).append("\n")
        if (fail.isNotEmpty()) sb.append("失败 ").append(fail.size).append(" 个：").append(fail.take(6).joinToString("、"))
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 批量改名：`replace`（正则替换）或 `prefix`+`start`（加前缀编号）。 */
    private fun renameBatch(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = args.optString("dir").trim().trim('/')
        val find = args.optString("find").trim()
        val replaceText = args.optString("replace")
        val prefix = args.optString("prefix").trim()
        var seq = args.optInt("start", 1)
        val only = args.optString("ext").trim().lowercase()
        if (find.isEmpty() && prefix.isEmpty()) {
            return AgentTools.Result(false, "要么给 find+replace（正则替换），要么给 prefix（加前缀编号）")
        }
        val files = entries(ctx, tree, sub).filter { !it.dir }
            .filter { only.isBlank() || it.name.substringAfterLast('.', "").equals(only, true) }
        if (files.isEmpty()) return AgentTools.Result(true, "没有匹配的文件")
        var done = 0
        val fail = ArrayList<String>()
        for (f in files) {
            val newName = if (prefix.isNotEmpty()) {
                val n = seq++
                val ext = f.name.substringAfterLast('.', "")
                prefix + String.format("%02d", n) + if (ext.isBlank()) "" else "." + ext
            } else {
                runCatching { f.name.replace(Regex(find), replaceText) }.getOrDefault(f.name)
            }
            if (newName == f.name) continue
            val ok = com.haut.assistant.ai.Workspace.copy(ctx, tree, sub, f.name, sub, newName) &&
                com.haut.assistant.ai.Workspace.deleteIn(ctx, tree, sub, f.name)
            if (ok) done++ else fail.add(f.name)
        }
        val sb = StringBuilder("改名 ").append(done).append(" 个")
        if (fail.isNotEmpty()) sb.append("，失败 ").append(fail.size).append(" 个：").append(fail.take(5).joinToString("、"))
        return AgentTools.Result(true, sb.toString())
    }

    /** 在工作区的文本文件里搜关键词，回「文件 + 行号 + 那一行」。 */
    private fun grep(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val key = args.optString("q").trim().ifBlank { args.optString("text").trim() }
        if (key.isEmpty()) return AgentTools.Result(false, "要搜什么？给 q")
        val sub = args.optString("dir").trim().trim('/')
        val maxHits = args.optInt("max", 20).coerceIn(1, 60)
        // glob / 正则（B3）：`glob:"**/*.kt"` 只搜这些文件；`regex:true` 时 q 按正则
        val glob = args.optString("glob").trim()
        val useRegex = args.optBoolean("regex", false)
        val re = if (useRegex) runCatching {
            Regex(key, if (args.optBoolean("ignoreCase", true)) setOf(RegexOption.IGNORE_CASE) else emptySet())
        }.getOrNull() else null
        if (useRegex && re == null) return AgentTools.Result(false, "正则写错了：" + key)
        val files = entries(ctx, tree, sub).filter { !it.dir }
            .filter { it.bytes in 1..(2L * 1024 * 1024) }
            .filter { glob.isBlank() || GlobPlan.match(glob, it.name) }
        val sb = StringBuilder()
        var hits = 0
        for (f in files) {
            val text = com.haut.assistant.ai.Workspace.readTextIn(ctx, tree, sub, f.name) ?: continue
            for ((i, line) in text.lines().withIndex()) {
                val ok = if (re != null) re.containsMatchIn(line)
                else line.contains(key, ignoreCase = args.optBoolean("ignoreCase", true))
                if (ok) {
                    sb.append(f.name).append(":").append(i + 1).append("  ").append(line.trim().take(120)).append("\n")
                    hits++
                    if (hits >= maxHits) break
                }
            }
            if (hits >= maxHits) break
        }
        if (hits == 0) return AgentTools.Result(true, "工作区" + (if (sub.isBlank()) "" else "「$sub」") + "里没有含「$key」的文本")
        return AgentTools.Result(true, "找到 $hits 处：\n" + sb.toString().trim())
    }

    /** 体积排行 Top N。 */
    private fun top(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val sub = args.optString("dir").trim().trim('/')
        val n = args.optInt("n", 10).coerceIn(1, 30)
        val files = entries(ctx, tree, sub).filter { !it.dir }.sortedByDescending { it.bytes }.take(n)
        if (files.isEmpty()) return AgentTools.Result(true, "这个目录里没有文件")
        val sb = StringBuilder("体积最大的 $n 个：\n")
        for (f in files) sb.append("· ").append(f.name).append("  ").append(human(f.bytes)).append("\n")
        sb.append("合计 ").append(human(files.sumOf { it.bytes }))
        return AgentTools.Result(true, sb.toString().trim())
    }

    /** 列压缩包里的条目（不解压）。 */
    private fun zipList(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要列哪个压缩包？给 name")
        val sub = args.optString("dir").trim().trim('/')
        val bytes = com.haut.assistant.ai.Workspace.readBytesIn(ctx, tree, sub, name, 32 * 1024 * 1024)
            ?: return AgentTools.Result(false, "读不到 $name")
        val out = ArrayList<String>()
        runCatching {
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { z ->
                var e = z.nextEntry
                while (e != null && out.size < 120) {
                    out.add((if (e.isDirectory) "[dir] " else "") + e.name + "  " + e.size + " B")
                    e = z.nextEntry
                }
            }
        }.getOrElse { return AgentTools.Result(false, "不是 zip 或已损坏：" + (it.message ?: "")) }
        if (out.isEmpty()) return AgentTools.Result(true, "$name 是空的压缩包")
        return AgentTools.Result(true, "$name 里有 ${out.size} 项：\n" + out.joinToString("\n"))
    }

    /** 算哈希（MD5 / SHA-1 / SHA-256）。 */
    private fun hash(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val tree = Prefs.agentWorkspaceUri(ctx)
        if (tree.isBlank()) return AgentTools.Result(false, "还没有选工作区")
        val name = args.optString("name").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要给 name")
        val sub = args.optString("dir").trim().trim('/')
        val alg = args.optString("algo").trim().uppercase().ifBlank { "MD5" }
        val algo = when (alg) { "SHA256", "SHA-256" -> "SHA-256"; "SHA1", "SHA-1" -> "SHA-1"; else -> "MD5" }
        val bytes = com.haut.assistant.ai.Workspace.readBytesIn(ctx, tree, sub, name)
            ?: return AgentTools.Result(false, "读不到 $name")
        val hex = MessageDigest.getInstance(algo).digest(bytes).joinToString("") { "%02x".format(it) }
        return AgentTools.Result(true, "$name（$algo，${bytes.size} 字节）：\n$hex")
    }

    // ───────────────────────── 网络与内容 ─────────────────────────

    /** 抓网页转纯文本。 */
    private fun read(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val url = args.optString("url").trim()
        if (!url.startsWith("http")) return AgentTools.Result(false, "要给 http(s) 链接")
        val limit = args.optInt("limit", 4000).coerceIn(500, 12000)
        val html = runCatching {
            java.net.URL(url).openConnection().let { c ->
                (c as java.net.HttpURLConnection).connectTimeout = 8000
                c.readTimeout = 12000
                c.inputStream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrElse { e ->
            return AgentTools.Result(false, "抓不到这个页面：" + (e.message ?: e.javaClass.simpleName))
        }
        var text = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = com.haut.assistant.campus.CampusNewsText.unescape(text)
        text = text.replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) return AgentTools.Result(false, "页面里没读到正文（可能是纯 JS 渲染的）")
        return AgentTools.Result(true, "来自 $url（截取前 $limit 字）：\n" + text.take(limit))
    }

    /** 工大新闻列表。 */
    private fun news(args: org.json.JSONObject): AgentTools.Result {
        val limit = args.optInt("limit", 8).coerceIn(1, 20)
        val urls = listOf("https://www.haut.edu.cn/xwzx/xxyw.htm", "https://www.haut.edu.cn/")
        for (u in urls) {
            val (items, _) = com.haut.assistant.campus.CampusApi.news(u, limit)
            if (items.isNotEmpty()) {
                val sb = StringBuilder("工大新闻（$u）：\n")
                for ((i, it) in items.withIndex()) {
                    sb.append(i + 1).append(". ").append(it.first).append("\n   ").append(it.second).append("\n")
                }
                return AgentTools.Result(true, sb.toString().trim())
            }
        }
        return AgentTools.Result(false, "工大新闻页没解析出条目（可能改版了，或者这会儿网络不通）")
    }

    /** 分享文件（走 FileProvider 拷一份再发）。 */
    private fun share(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val path = args.optString("path").trim()
            .ifBlank { com.haut.assistant.ui.Files.resolve(ctx, args.optString("name").trim()) }
        if (path.isEmpty()) return AgentTools.Result(false, "要分享哪个文件？给 path 或 name")
        val ok = com.haut.assistant.files.FileActions.share(ctx, path)
        return AgentTools.Result(ok, if (ok) "已弹出分享面板：$path" else "分享失败（文件不存在或没有可接收的应用）")
    }

    // ───────────────────────── 记忆 ─────────────────────────

    /** 记住一条偏好（键值，存本机偏好）。 */
    private fun memorySet(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val key = args.optString("key").trim()
        val value = args.optString("value")
        if (key.isEmpty()) return AgentTools.Result(false, "要记什么？给 key")
        Prefs.memorySet(ctx, key, value)
        return AgentTools.Result(true, "记住了：$key = ${value.take(120)}")
    }

    /** 读一条偏好（键值）。 */
    private fun memoryGet(ctx: Context, args: org.json.JSONObject): AgentTools.Result {
        val key = args.optString("key").trim()
        if (key.isEmpty()) {
            val all = Prefs.memoryAll(ctx)
            if (all.isEmpty()) return AgentTools.Result(true, "我还没记住任何偏好")
            return AgentTools.Result(true, "记住的偏好：\n" + all.entries.joinToString("\n") { "· ${it.key} = ${it.value}" })
        }
        val v = Prefs.memoryGet(ctx, key)
        return if (v.isBlank()) AgentTools.Result(true, "没有记过「$key」") else AgentTools.Result(true, "$key = $v")
    }
}
