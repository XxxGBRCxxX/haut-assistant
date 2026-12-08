package com.haut.assistant.ui

import com.haut.assistant.net.LoginApi

/**
 * 登录进度那句中文。
 *
 * 单独放在这里（而不是写在 [RootViewModel] 里）有两个原因：
 *   · 它是纯字符串映射，零 Android 依赖，可以直接被 JVM 单测钉住；
 *   · 文案是登录页唯一会变的「进度」信息，集中在一条 when 里改起来不会漏。
 *
 * ## 口径
 * 只描述**此刻在做什么**，不写百分比、不写「即将完成」。这几步各自要多久完全看学校那台
 * 服务器（统一身份认证那一跳实测要 1~3 秒），编一个 40% / 80% 出来就是在骗用户。
 *
 * [LoginApi.Stage.PAGE] 这句说的是**学校统一身份认证**那一步：2026-10-13 真账号实测，
 * 河工大能登录的入口是 `/sso/jhlogin` → `mapp.haut.edu.cn/cas/login`，教务自带的登录页
 * 已经不能登录（只作回落），所以进度文案不能再说「打开登录页」那件已经作废的事。
 * [LoginApi.Stage.KEY] 只有回落那条路才会出现（正方公钥加密），保留原文。
 *
 * [LoginApi.Stage.VERIFY] 这句要写清「正在确认」：提交之后教务那边到底受不受理，
 * 光看提交请求的返回值是判不出来的（正方失败时也回 200），必须真打一次教务首页才知道。
 */
internal fun loginStepText(stage: LoginApi.Stage): String = when (stage) {
    LoginApi.Stage.PAGE -> "正在打开学校统一身份认证…"
    LoginApi.Stage.KEY -> "正在取教务的加密公钥…"
    LoginApi.Stage.SUBMIT -> "正在提交账号密码…"
    LoginApi.Stage.VERIFY -> "正在确认登录状态…"
}

/** 登录成功之后、落盘之前那一句（密码密文、Cookie、route 都要写进本机）。 */
internal const val LOGIN_STEP_SAVING = "正在保存登录状态…"

/** 登录失败时进度行的收尾：不留一句看起来还在跑的进度。 */
internal const val LOGIN_STEP_DONE = ""
