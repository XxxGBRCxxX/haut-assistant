package com.haut.assistant.core

/**
 * **三类日志的文件名与标题**（2026-12-02 用户要求「所有日志都支持单独导出、保存到今天」）。
 *
 * 名字只在这里拼一次：以前网络日志叫 `haut-netlog-…`、软件日志落盘叫 `app-…`、
 * 崩溃日志直接一个 `crash.txt`，导出到下载目录时三种风格混在一起，用户分不清哪份是哪份。
 *
 * 纯逻辑，零 android 依赖，单测钉着。
 */
object LogFiles {

    /** 三类日志。 */
    enum class Kind(val key: String, val title: String, val prefix: String) {
        NET("net", "网络日志", "netlog"),
        APP("app", "软件日志", "applog"),
        CRASH("crash", "崩溃日志", "crashlog")
    }

    /** 文件名里的日期（`2026-12-02`）。 */
    fun day(stampMs: Long = System.currentTimeMillis()): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date(stampMs))

    /** 紧凑日期（`20261202`），按天落盘用。 */
    fun compactDay(stampMs: Long = System.currentTimeMillis()): String =
        java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT)
            .format(java.util.Date(stampMs))

    /** 导出到「下载」的文件名：`haut-netlog-2026-12-02.txt`。 */
    fun exportName(kind: Kind, stampMs: Long = System.currentTimeMillis()): String =
        "haut-" + kind.prefix + "-" + day(stampMs) + ".txt"

    /** App 私有目录里的按天文件名：`netlog-20261202.txt`。 */
    fun dailyName(kind: Kind, stampMs: Long = System.currentTimeMillis()): String =
        kind.prefix + "-" + compactDay(stampMs) + ".txt"

    /** 调试包名：`debug-20261202-135000.zip`。 */
    fun bundleName(stampMs: Long = System.currentTimeMillis()): String =
        "debug-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(stampMs)) + ".zip"

    /** 分享面板的标题：`软件日志 · 2026-12-02`。 */
    fun shareTitle(kind: Kind, stampMs: Long = System.currentTimeMillis()): String =
        kind.title + " · " + day(stampMs)

    /** 一行摘要（按钮下面的说明用）：`网络日志 200 条 · 12-02`。 */
    fun summary(kind: Kind, count: Int, stampMs: Long = System.currentTimeMillis()): String =
        kind.title + " " + count + " 条 · " + day(stampMs)
}
