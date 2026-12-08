package com.haut.assistant.ai

/**
 * **「帮我打开 XX 页面」的对照表**（2026-12-01 用户要求：直接打开本应用内页面）。
 *
 * 只做「用户说法 → 页面 key」的映射，**不碰 Route**（那是 ui 层的事，见 `ui/PageTable.kt`）。
 * 这样这张表能在 JVM 单测里钉住，改词条不需要跑模拟器。
 *
 * 匹配规则：**包含**即命中、多个命中取「关键词最长」的那个（`图书馆借阅` 优先于 `图书馆`）。
 */
object AppPages {

    /** 一条：key（内部用）/ 说明（给模型看）/ 用户可能怎么说 */
    data class Page(val key: String, val label: String, val words: List<String>)

    val ALL: List<Page> = listOf(
        Page("timetable", "课表", listOf("课表", "课程表", "本周课", "今天有什么课", "周几的课")),
        Page("grades", "成绩", listOf("成绩", "查分", "分数", "绩点")),
        Page("lib", "图书馆", listOf("图书馆", "借书", "书目", "馆藏", "借阅")),
        Page("jw", "教务", listOf("教务", "教务系统", "教务信息")),
        Page("grab", "抢课", listOf("抢课", "选课")),
        Page("free", "空教室", listOf("空教室", "空着", "自习室")),
        Page("calendar", "校历", listOf("校历", "第几周", "学期安排")),
        Page("allcourses", "全部课程", listOf("全部课程", "所有课")),
        Page("xueshi", "学时", listOf("学时", "第二课堂")),
        Page("news", "新闻天气", listOf("新闻", "天气", "校历通知")),
        Page("schoolapps", "学校常用软件（校园跑等）",
            listOf("校园跑", "跑步", "阳光跑", "闪动", "常用软件", "学校软件", "充话费", "洗衣机", "接水")),
        Page("platform", "平台状态", listOf("平台状态", "登录状态", "哪些平台")),
        Page("files", "文件工具", listOf("文件工具", "文件管理", "工作区")),
        Page("downloads", "下载器", listOf("下载器", "下载任务", "更新下载")),
        Page("reminders", "提醒", listOf("提醒", "闹钟", "上课提醒")),
        Page("grabtasks", "抢课任务", listOf("抢课任务", "定时抢")),
        Page("stats", "使用统计", listOf("统计", "使用时长")),
        Page("accounts", "账号", listOf("账号", "切换账号")),
        Page("settings", "设置", listOf("设置", "偏好")),
        Page("theme", "主题", listOf("主题", "深色", "夜间模式")),
        Page("about", "关于", listOf("关于", "版本")),
        Page("a11y", "无障碍自检", listOf("无障碍", "自检", "读屏")),
        Page("permissions", "权限", listOf("权限", "授权")),
        Page("cookie", "网页登录", listOf("网页登录", "粘凭证", "cookie 页面")),
        Page("ai", "工大 AI", listOf("工大ai", "工大 AI", "ai 页", "助手页")),
        Page("home", "首页", listOf("首页", "主页")),
        Page("more", "更多", listOf("更多", "全部功能")),
        Page("campusmap", "校园地图", listOf("地图", "校园地图")),
        Page("utilities", "小工具", listOf("小工具", "工具集"))
    )

    /** 用户这句话想打开哪一页；认不出回 null（**不猜**）。 */
    fun resolve(text: String): Page? {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return null
        var best: Page? = null
        var bestLen = 0
        for (p in ALL) {
            for (w in p.words) {
                if (t.contains(w.lowercase()) && w.length > bestLen) {
                    best = p
                    bestLen = w.length
                }
            }
        }
        return best
    }

    /** 给模型看的可打开页面清单（一行一个，别太长）。 */
    fun catalog(): String = ALL.joinToString("、") { it.label }
}
