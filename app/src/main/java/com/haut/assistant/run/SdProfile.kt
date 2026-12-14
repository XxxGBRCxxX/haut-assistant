package com.haut.assistant.run

import android.annotation.SuppressLint
import android.content.Context

/**
 * 可伪造的「App 身份」：型号 / 版本 / 渠道 / 系统版本 / 平台 / 包代号。
 *
 * 为什么需要它：闪动对「同一设备、同一 App 版本」比较敏感 ——
 * 抓包时见过同一账号在不同 `modelName` / `appVersion` 下被判成不同设备。
 * 这些值原先写死在 [SdApi.common] 与 UA 里，改一次要重编；
 * 现在集中到这份按账号分份的偏好里，改了立即对**下一次请求**生效。
 *
 * 默认值就是真机抓包里的那一套（三星 SM-A5460 / Android 13 / 8.7.9 / xiaomi 渠道），
 * 所以「什么都不改」时行为与以前完全一致。
 *
 * @see SdApi.common 请求体公共参数
 * @see SdApi.post 里拼 User-Agent 的地方
 */
data class SdProfile(
    /** 型号，抓包里是「厂商|型号」这种带竖线的写法 */
    val modelName: String = "samsung|SM-A5460",
    /** 厂商 */
    val brand: String = "samsung",
    /** App 版本（UA 里也用它） */
    /**
     * App 版本（UA 里也用它）。
     *
     * **2026-11-20 修**：这里原来写的是 8.7.9 / 26101910，而 `SdCrypto.PROFILE_209`
     * 早已改成 8.8.1 / 26102914 —— 但 `SdApi` 用的是**本类的默认值**，于是实际发出去的
     * 一直是 8.7.9，服务端回「请安装最新的 V8.8.1 及以上版本」（提交快照里看得到）。
     * 两份版本号必须一起改，只改 PROFILE_209 等于没改。
     */
    val appVersion: String = "8.8.1",
    /** 构建号 */
    val buildVersion: String = "26102914",
    /** 渠道 */
    val channel: String = "xiaomi",
    /** 包代号 */
    val appCode: String = "SD001",
    /** 系统版本（Android 13 = "13"） */
    val systemVersion: String = "13",
    /** 平台（2 = Android） */
    val platform: String = "2"
) {
    /** User-Agent，与真机格式一字不差：`ShanDong/8.7.9 (samsung;Android 13)` */
    fun userAgent(): String = "ShanDong/$appVersion ($brand;Android $systemVersion)"

    /** 请求体里的公共字段（顺序与真机一致）。 */
    fun commonFields(deviceId: String, timestampMs: Long): Map<String, String> = linkedMapOf(
        "modelName" to modelName,
        "appVersion" to appVersion,
        "buildVersion" to buildVersion,
        "channel" to channel,
        "appCode" to appCode,
        "deviceId" to deviceId,
        "systemVersion" to systemVersion,
        "platform" to platform,
        "timestamp" to timestampMs.toString()
    )

    companion object {
        private const val P = "sd_profile_"

        /** 应用级上下文：SdApi 拿不到 Context，靠这里挂一份（[attach] 只会被调用一次）。 */
        // attach() 只会收到 applicationContext（自己又 .applicationContext 了一次），不钉 Activity
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var appCtx: android.content.Context? = null

        fun attach(c: android.content.Context) {
            appCtx = c.applicationContext
        }

        /** 无参版本：给 SdApi 用（没 attach 过就回默认值）。 */
        fun load(): SdProfile = appCtx?.let { load(it) } ?: SdProfile()

        /** 读当前伪造配置；没设过就是真机那套默认值。 */
        /**
         * 服务端要求的**最低版本**（2026-11-20）。
         *
         * 低于它一律抬到这一档：偏好里存过 8.7.9 的人（升级前用过 App 的都会存），
         * 光改默认值没用 —— `load()` 会从 `haut_prefs` 把旧值读回来，
         * 于是提交时又发 8.7.9，服务端回「请安装最新的 V8.8.1 及以上版本」。
         */
        private const val MIN_APP_VERSION = "8.8.1"
        private const val MIN_BUILD_VERSION = "26102914"

        /** 版本号比较（只认 x.y.z 数字段，够用）。 */
        private fun versionLess(a: String, b: String): Boolean {
            val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
            val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val x = pa.getOrElse(i) { 0 }
                val y = pb.getOrElse(i) { 0 }
                if (x != y) return x < y
            }
            return false
        }

        fun load(ctx: Context): SdProfile {
            val sp = ctx.getSharedPreferences("haut_prefs", Context.MODE_PRIVATE)
            val d = SdProfile()
            // **版本下限**（2026-11-20）：偏好里存着 8.7.9 的老用户，光改默认值没用 ——
            // 这里会把旧值读回来，提交时又发 8.7.9，服务端回「请安装最新的 V8.8.1 及以上版本」。
            // 低于下限的一律抬上去（buildVersion 跟着一起抬，它是与 appVersion 配套的）。
            val avRaw = sp.getString(P + "version", d.appVersion) ?: d.appVersion
            val bvRaw = sp.getString(P + "build", d.buildVersion) ?: d.buildVersion
            val useMin = versionLess(avRaw, MIN_APP_VERSION)
            val av = if (useMin) MIN_APP_VERSION else avRaw
            val bv = if (useMin) MIN_BUILD_VERSION else bvRaw
            return SdProfile(
                modelName = sp.getString(P + "model", d.modelName) ?: d.modelName,
                appVersion = av,
                buildVersion = bv,
                channel = sp.getString(P + "channel", d.channel) ?: d.channel,
                appCode = sp.getString(P + "code", d.appCode) ?: d.appCode,
                systemVersion = sp.getString(P + "sys", d.systemVersion) ?: d.systemVersion,
                platform = sp.getString(P + "platform", d.platform) ?: d.platform
            )
        }

        fun save(ctx: Context, p: SdProfile) {
            ctx.getSharedPreferences("haut_prefs", Context.MODE_PRIVATE).edit()
                .putString(P + "model", p.modelName)
                .putString(P + "brand", p.brand)
                .putString(P + "version", p.appVersion)
                .putString(P + "build", p.buildVersion)
                .putString(P + "channel", p.channel)
                .putString(P + "code", p.appCode)
                .putString(P + "sys", p.systemVersion)
                .putString(P + "platform", p.platform)
                .apply()
        }

        /** 恢复默认（真机那套）。 */
        fun reset(ctx: Context) {
            ctx.getSharedPreferences("haut_prefs", Context.MODE_PRIVATE).edit()
                .apply {
                    listOf("model", "brand", "version", "build", "channel", "code", "sys", "platform")
                        .forEach { remove(P + it) }
                }
                .apply()
        }
    }
}
