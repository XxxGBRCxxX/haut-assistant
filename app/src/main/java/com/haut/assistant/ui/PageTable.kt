package com.haut.assistant.ui

import androidx.compose.runtime.mutableStateOf

/**
 * **页面 key → Route**（2026-12-01）。与 `ai/AppPages` 的 key 一一对应。
 *
 * 分成两个文件是因为：词条要能在 JVM 单测里钉住（`AppPages` 零依赖），
 * 而 `Route` 在 ui 层。认不出的 key 回 null，调用方如实说「没有这一页」。
 */
object PageTable {

    fun routeOf(key: String): Route? = when (key) {
        "timetable" -> Route.Timetable
        "grades" -> Route.Grades
        "lib" -> Route.Lib
        "jw" -> Route.Jw
        "grab" -> Route.Grab
        "free" -> Route.FreeRoom
        "calendar" -> Route.Calendar
        "allcourses" -> Route.AllCourses
        "xueshi" -> Route.Xueshi
        "news" -> Route.NewsWeather
        "schoolapps" -> Route.SchoolApps
        "platform" -> Route.PlatformStatus
        "files" -> Route.FileTools
        "downloads" -> Route.Downloads
        "reminders" -> Route.Reminders
        "grabtasks" -> Route.GrabTasks
        "stats" -> Route.Stats
        "accounts" -> Route.Accounts
        "settings" -> Route.Settings
        "theme" -> Route.Theme
        "about" -> Route.About
        "a11y" -> Route.A11yCheck
        "permissions" -> Route.Permissions
        "cookie" -> Route.CookiePage
        "ai" -> Route.AiChat
        "扫一扫", "扫码", "二维码" -> Route.QrScan
        "home" -> Route.Home
        "more" -> Route.More
        "campusmap" -> Route.CampusMap
        "utilities" -> Route.Utilities
        else -> null
    }
}

/**
 * **工具想让界面跳到某页**时的信箱（2026-12-01）。
 *
 * 为什么用信箱而不是直接调 nav：工具跑在 `AgentTools`（没有 vm/nav 的引用），
 * 而导航栈在 `Shell` 里。留一个状态，`Shell` 看见就消费掉 —— 单向、可测、不会互相拽。
 */
object AppNav {
    /** 待跳转的页面 key（null = 没有）。 */
    val pending = mutableStateOf<String?>(null)

    fun request(key: String) {
        pending.value = key
    }

    /** 请求打开某个文件的**内建预览**（2026-12-01）。 */
    fun requestPreview(path: String) {
        pending.value = "preview:" + path
    }

    /** 取走并清空。 */
    fun consume(): String? {
        val k = pending.value
        pending.value = null
        return k
    }
}
