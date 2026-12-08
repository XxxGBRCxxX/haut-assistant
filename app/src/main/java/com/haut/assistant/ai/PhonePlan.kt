package com.haut.assistant.ai

/**
 * **「操作手机」的判定层**（纯逻辑，可单测，2026-11-30 第三批）。
 *
 * 真正动手的是 [com.haut.assistant.service.AgentA11yService]（无障碍服务）。
 * 这里只做三件不需要 android 的事：
 * 1. **点哪里**：把模型给的参数（文字 / 控件 id / 坐标）解析成一个明确的目标；
 * 2. **开哪个应用**：用户说「打开微信」，从已装应用的标签里挑一个 —— 挑不准就**不挑**；
 * 3. **屏幕上有什么**：把一串控件文字压成一段能塞进提示词的话（去重、限长、说清截断）。
 *
 * ## 为什么这几条要单独抽出来
 * 「点错一个按钮」的代价比「答错一句话」大得多。把这些判定做成纯函数，
 * 就能用单测钉住「名字像两个应用时不许瞎选」「没给目标时不许默认点第一个」。
 */
object PhonePlan {

    /** 点什么。 */
    sealed interface Target {
        /** 按屏幕上看得见的文字（含 contentDescription）点。 */
        data class ByText(val text: String) : Target

        /** 按控件的资源 id 点（`com.tencent.mm:id/btn` 或简写 `btn`）。 */
        data class ById(val id: String) : Target

        /** 按屏幕坐标点（px）。 */
        data class ByPoint(val x: Int, val y: Int) : Target
    }

    /** 解析结果：目标 + 说不清时给用户看的一句实话。 */
    data class TapSpec(val target: Target?, val why: String = "") {
        val ok: Boolean get() = target != null
    }

    /**
     * 解析一次「点哪里」。
     *
     * 优先级：**文字 → id → 坐标**。三个都没给就回 [TapSpec.ok] = false，
     * 并说清要给哪一个 —— 绝不默认点第一个控件（那是瞎点）。
     */
    fun parseTap(text: String = "", id: String = "", point: String = ""): TapSpec {
        val t = text.trim()
        if (t.isNotEmpty()) return TapSpec(Target.ByText(t))
        val i = id.trim()
        if (i.isNotEmpty()) return TapSpec(Target.ById(i))
        val p = parsePoint(point)
        if (p != null) return TapSpec(Target.ByPoint(p.first, p.second))
        return TapSpec(null, "要给 text（控件上的字）、id（控件 id）或 point（如 540,1200）里的一个")
    }

    /** `540,1200` → (540, 1200)；写错回 null（不猜）。 */
    fun parsePoint(raw: String): Pair<Int, Int>? {
        val parts = raw.trim().split(',', '，', ' ')
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val x = parts[0].toIntOrNull() ?: return null
        val y = parts[1].toIntOrNull() ?: return null
        if (x < 0 || y < 0) return null
        return x to y
    }

    /**
     * **系统页面的别名**（2026-12-01 用户要求「帮我打开设置」）。
     *
     * 返回 `Intent` 的 action（放进 `Intent(action)` 就是那个系统页）；
     * 认不出回空串，交给「按已装应用名找」那条路，**不猜**。
     *
     * 为什么单列一张表：设置、蓝牙、WLAN 这些不是「应用名」，桌面图标上也搜不到，
     * 而模型会按用户原话说「设置」；不给它一条明路，它就只能乱试包名。
     */
    fun systemActionOf(query: String): String {
        val q = normalize(query)
            .replace("打开", "").replace("帮我", "").replace("系统", "")
            .replace("界面", "").replace("页面", "")
        return when {
            q == "" || q == "设置" || q == "系统设置" -> android.provider.Settings.ACTION_SETTINGS
            q.contains("wlan") || q.contains("无线") || q.contains("wifi") || q.contains("网络设置") ->
                android.provider.Settings.ACTION_WIFI_SETTINGS
            q.contains("蓝牙") -> android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
            q.contains("显示") || q.contains("亮度") -> android.provider.Settings.ACTION_DISPLAY_SETTINGS
            q.contains("声音") || q.contains("音量") -> android.provider.Settings.ACTION_SOUND_SETTINGS
            q.contains("电池") || q.contains("省电") -> android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS
            q.contains("应用管理") || q.contains("应用信息") -> android.provider.Settings.ACTION_APPLICATION_SETTINGS
            q.contains("存储") -> android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            q.contains("定位") || q.contains("位置") -> android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS
            q.contains("无障碍") -> android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
            q.contains("通知") -> "android.settings.NOTIFICATION_SETTINGS"
            else -> ""
        }
    }

    /** 打开应用的结果：命中的下标（-1 = 没命中）+ 一句实话。 */
    data class AppMatch(val index: Int = -1, val why: String = "") {
        val hit: Boolean get() = index >= 0
    }

    /**
     * 从已装应用的**标签**里找用户说的那个。
     *
     * 三档：完全相同 > 以它开头 > 包含它。**同一档有多个就判不唯一**（回 -1 并列出候选），
     * 因为「猜错应用」比「让你说清楚」糟得多。
     */
    fun matchApp(query: String, labels: List<String>): AppMatch {
        val q = normalize(query)
        if (q.isEmpty()) return AppMatch(-1, "要打开哪个应用？给个应用名")
        val exact = labels.indices.filter { normalize(labels[it]) == q }
        if (exact.size == 1) return AppMatch(exact[0])
        if (exact.size > 1) return AppMatch(-1, ambiguous(query, exact.map { labels[it] }))
        val starts = labels.indices.filter { normalize(labels[it]).startsWith(q) }
        if (starts.size == 1) return AppMatch(starts[0])
        if (starts.size > 1) return AppMatch(-1, ambiguous(query, starts.map { labels[it] }))
        val contains = labels.indices.filter { normalize(labels[it]).contains(q) }
        if (contains.size == 1) return AppMatch(contains[0])
        if (contains.size > 1) return AppMatch(-1, ambiguous(query, contains.map { labels[it] }))
        return AppMatch(-1, "手机上没找到名字含「" + query + "」的应用（只认桌面图标上的名字）")
    }

    /** 标签归一：去空格、去全角空格、转小写。 */
    fun normalize(s: String): String = s.trim().lowercase()
        .replace(" ", "").replace("\u3000", "")

    private fun ambiguous(query: String, candidates: List<String>): String =
        "有 " + candidates.size + " 个应用都像「" + query + "」：" +
            candidates.take(6).joinToString("、") + " —— 说全名，或者直接给包名"

    /**
     * 把屏幕上的控件文字压成一段话。
     *
     * 规则：去空行、**相邻重复只留一个**（很多系统控件文字会重复三遍）、
     * 超过 [maxChars] 就在字符边界截断并说明还有多少没读到。
     */
    fun screenText(nodes: List<String>, maxChars: Int = 1200): String {
        val lines = ArrayList<String>()
        for (raw in nodes) {
            val s = raw.replace(Regex("[\\s\\u00A0]+"), " ").trim()
            if (s.isEmpty()) continue
            if (lines.isNotEmpty() && lines.last() == s) continue
            lines.add(s)
        }
        if (lines.isEmpty()) return "屏幕上没读到文字（可能还没加载出来，或者那是图片）"
        val sb = StringBuilder()
        var used = 0
        var taken = 0
        for (s in lines) {
            val add = s.length + if (sb.length == 0) 0 else 1
            if (used + add > maxChars) break
            if (sb.length > 0) sb.append('\n')
            sb.append(s)
            used += add
            taken++
        }
        val rest = lines.size - taken
        if (rest > 0) sb.append("\n……（后面还有 ").append(rest).append(" 个控件没读）")
        return sb.toString()
    }

    // ────────────────────────── 报告文案 ──────────────────────────

    /** 点完/没点成的一句话（给模型与用户都看得懂）。 */
    fun tapReport(target: Target, found: Boolean, clicked: Boolean): String = when {
        !found -> "屏幕上没找到" + describe(target) + "（可能还没加载出来，或者它在别的页面）"
        !clicked -> "找到了" + describe(target) + "，但点不动（它不可点击，可能要点头部那颗按钮）"
        else -> "已点" + describe(target)
    }

    fun describe(target: Target): String = when (target) {
        is Target.ByText -> "文字含「" + target.text + "」的控件"
        is Target.ById -> "控件「" + target.id + "」"
        is Target.ByPoint -> "(" + target.x + "," + target.y + ") 这个位置"
    }

    /** 无障碍没开时说的话（**不许含糊**：说清要做哪一步、去哪开）。 */
    const val NO_A11Y =
        "无障碍服务没开，点屏幕这件事做不了。去「设置 → 无障碍 → 已下载的应用 → HAUT」打开它，" +
            "或者在本应用「工大 AI → 设置」里点「去开启无障碍服务」。开关由你自己确认，应用不会替你打开。"
}
