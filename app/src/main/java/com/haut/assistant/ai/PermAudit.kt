package com.haut.assistant.ai

/**
 * **权限体检清单**（2026-12-01 用户要求「首次引导与权限体检」）。
 *
 * 为什么要有它：语音、AI 操作手机、定时任务、事件提醒分别依赖不同权限，
 * 缺一个的表现都是"看起来坏了"（点了没反应），用户很难自己定位。
 * 这里只定义**检查项与话术**，取值由界面层传入（本对象不碰 android）。
 */
object PermAudit {

    /** 体检项。 */
    data class Item(
        val key: String,
        val title: String,
        val why: String,
        val how: String,
        val critical: Boolean = false
    )

    /** 每项的状态由界面算好后传进来。 */
    data class Result(val item: Item, val granted: Boolean)

    val ALL: List<Item> = listOf(
        Item(
            "record", "麦克风", "语音输入与通话模式要靠它",
            "设置 → 应用 → HAUT → 权限 → 麦克风 → 仅在使用中允许", critical = true
        ),
        Item(
            "camera", "相机", "视频通话每轮要拍一张照片",
            "同一页里把「相机」改成允许"
        ),
        Item(
            "a11y", "无障碍服务", "让 AI 能点屏幕、读界面（学习通签到、闪动这类）",
            "设置 → 无障碍 → 已下载的服务 → HAUT → 开启", critical = true
        ),
        Item(
            "notify", "通知", "定时任务、事件提醒到点要能弹出来",
            "设置 → 应用 → HAUT → 通知 → 允许"
        ),
        Item(
            "overlay", "显示在其他应用上层", "AI 在后台操作手机时要用悬浮窗显示进度",
            "设置 → 应用 → HAUT → 其他权限 → 显示在其他应用上层"
        ),
        Item(
            "allfiles", "所有文件访问", "下载/解压/整理工作区要能写外置存储",
            "设置 → 应用 → HAUT → 所有文件访问 → 允许"
        ),
        Item(
            "battery", "电池优化白名单", "不然定时任务和事件提醒会被系统掐掉",
            "设置 → 电池 → 应用耗电管理 → HAUT → 不限制"
        ),
        Item(
            "dnd", "勿扰权限", "AI 帮你开关勿扰、改静音时需要",
            "设置 → 通知 → 勿扰 → 允许HAUT修改"
        )
    )

    /** 一句话总结：`6/8 项就绪，缺：无障碍服务、电池优化白名单`。 */
    fun summary(results: List<Result>): String {
        val ok = results.count { it.granted }
        val missing = results.filter { !it.granted }
        if (missing.isEmpty()) return ok.toString() + "/" + results.size + " 项就绪，全齐了。"
        val crit = missing.filter { it.item.critical }.map { it.item.title }
        return ok.toString() + "/" + results.size + " 项就绪，缺：" + missing.joinToString("、") { it.item.title } +
            (if (crit.isEmpty()) "" else "（其中 " + crit.joinToString("、") + " 会直接影响语音与 AI 操作）")
    }

    /** 该先修哪一项：优先 critical，其次原始顺序。 */
    fun firstMissing(results: List<Result>): Item? =
        results.firstOrNull { !it.granted && it.item.critical }?.item ?: results.firstOrNull { !it.granted }?.item
}
