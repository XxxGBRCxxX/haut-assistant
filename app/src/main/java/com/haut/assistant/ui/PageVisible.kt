package com.haut.assistant.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * **这一页此刻是不是"看得见"**（2026-12-02，Tab 常驻的前置）。
 *
 * Tab 常驻后五个页面都留在组合里，但只有一个是可见的。凡是"定时刷新 / 自动登录 / 轮询"
 * 这类副作用，都应该先读它：不可见就别跑，否则后台白烧电、还会在用户没看的页面上弹东西。
 *
 * 默认 `true`（不在 TabHost 里的页面——二级页、独立路由——一直算可见）。
 */
val LocalPageVisible = compositionLocalOf { true }
