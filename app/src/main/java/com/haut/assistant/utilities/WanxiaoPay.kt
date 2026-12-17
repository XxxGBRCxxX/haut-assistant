package com.haut.assistant.utilities

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/**
 * 完美校园电费充值的**本地准备逻辑**。
 *
 * 为什么这里不直接下单：完美校园的 `placeorder` / `payApi` 要它自己的 H5 登录态
 * （outid、openid，以及微信小程序 / 完美校园 App 内的支付环境），公开接口拿不到这些；
 * 实测直接调用会被综合平台拒绝。所以 HAUT 只负责把房间、金额、支付方式准备清楚，
 * 然后打开官方客户端或下载页，由用户在官方环境里完成支付 —— 不伪造支付成功，
 * 也不在本机收集支付密码。
 *
 * 纯函数放这里，界面与单测共用同一套金额校验与文案。
 */
object WanxiaoPay {

    /** 完美校园 Android 客户端包名。 */
    const val PACKAGE = "com.newcapec.mobile.ncp"

    const val MIN_YUAN = 1.0
    const val MAX_YUAN = 1000.0

    /** 常用面额，点击后仍可改成任意金额。 */
    val PRESETS = listOf(50.0, 100.0, 200.0)

    val MARKET_URI = "market://details?id=$PACKAGE"
    const val WEB_URL = "https://www.17wanxiao.com/"
    /** 完美校园官方 H5 水电页；App 内用 WebView 打开，登录与支付仍由官方页面完成。 */
    const val H5_URL = "https://xqh5.17wanxiao.com/userwaterelecmini/index.html"

    enum class Channel(val label: String) {
        WECHAT("微信支付"),
        ALIPAY("支付宝")
    }

    /**
     * 把输入框文字解析成金额；不合法回 null（调用方负责提示，不拿 0 顶替）。
     * 最多两位小数，范围 [MIN_YUAN, MAX_YUAN]。
     */
    fun parseAmount(raw: String): Double? {
        val t = raw.trim()
        if (!Regex("^\\d{1,4}(\\.\\d{1,2})?$").matches(t)) return null
        val v = t.toDoubleOrNull() ?: return null
        if (v < MIN_YUAN || v > MAX_YUAN) return null
        return v
    }

    /** 两位小数，避免界面出现 100.0 元这种不整齐的写法。 */
    fun amountText(yuan: Double): String = String.format(Locale.CHINA, "%.2f", yuan)

    /** 复制给用户带到完美校园里核对的一段话。 */
    fun summary(room: String, amount: Double, channel: Channel): String =
        "HAUT 电费充值准备\n房间：${room.ifBlank { "未命名房间" }}\n" +
            "金额：${amountText(amount)} 元\n支付方式：${channel.label}\n" +
            "请在完美校园里核对房间与金额后完成支付。"

    /** 在 App 内 WebView 打开官方 H5；返回 false 表示启动失败。 */
    fun openInApp(ctx: Context): Boolean = runCatching {
        com.haut.assistant.ui.OfficialWebActivity.open(ctx, "完美校园 · 宿舍水电", H5_URL)
        true
    }.getOrDefault(false)

    /**
     * 打开完美校园客户端；没装就跳应用市场，再不行打开官网。
     * 返回实际走了哪条路，供界面说清楚（不假装已经打开客户端）。
     */
    fun openOfficial(ctx: Context): String {
        val launch = ctx.packageManager.getLaunchIntentForPackage(PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(launch) }.isSuccess) return "已打开完美校园"
        }
        val market = Intent(Intent.ACTION_VIEW, Uri.parse(MARKET_URI))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(market) }.isSuccess) return "没有找到完美校园，已打开应用市场"
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(web) }.isSuccess) return "没有找到完美校园，已打开官网"
        return "本机没有可打开的应用或浏览器"
    }
}
