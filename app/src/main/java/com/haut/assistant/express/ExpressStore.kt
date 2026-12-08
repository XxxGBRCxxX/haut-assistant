package com.haut.assistant.express

import android.content.Context
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.prefs.Prefs

/**
 * 快递平台的凭据与「上次查的单号」（2026-12-08）。
 *
 * ## 凭据不进 prefs
 *
 * key / appCode 这些是钱（按次计费），一律进 [CredentialVault]（AES 加密，见 `Prefs.kt` 头注的
 * 那条硬规矩）。prefs 里只放**非敏感**的东西：上次用的平台、上次的单号。
 *
 * ## `missing` 是界面唯一入口
 *
 * 界面不自己拼「有没有配过」的判断，统一问 [missing]：回空表 = 这家能用；
 * 回非空 = 缺哪几个，界面把缺的那几个字段标红。这样「Key 填了但 customer 没填」
 * 不会走到发请求那一步才失败。
 */
object ExpressStore {

    private const val KEY_FMT = "express_%s_%s"        // 平台名 + 字段名
    private const val PREF_PLATFORM = "express_platform"
    private const val PREF_LAST_NO = "express_last_no"

    /** 某一家已配好的字段（只回非空的那几个）。 */
    fun config(ctx: Context, p: ExpressPlatform): Map<String, String> {
        val out = HashMap<String, String>()
        for (f in p.needs) {
            val v = CredentialVault.load(ctx, KEY_FMT.format(p.name.lowercase(), f))
            if (!v.isNullOrBlank()) out[f] = v
        }
        return out
    }

    fun save(ctx: Context, p: ExpressPlatform, values: Map<String, String>) {
        for (f in p.needs) {
            val v = values[f].orEmpty().trim()
            val key = KEY_FMT.format(p.name.lowercase(), f)
            if (v.isEmpty()) CredentialVault.delete(ctx, key) else CredentialVault.save(ctx, key, v)
        }
    }

    /** 缺哪几个字段；空表 = 这家齐了。 */
    fun missing(ctx: Context, p: ExpressPlatform): List<String> {
        val have = config(ctx, p)
        return p.needs.filter { have[it].isNullOrBlank() }
    }

    /** 已经能用的平台，按 [ExpressPlatform.order] 排。 */
    fun ready(ctx: Context): List<ExpressPlatform> = ExpressPlatform.order.filter { missing(ctx, it).isEmpty() }

    fun lastPlatform(ctx: Context): ExpressPlatform? =
        Prefs.raw(ctx).getString(PREF_PLATFORM, null)?.let { n ->
            ExpressPlatform.entries.firstOrNull { it.name == n }
        }

    fun setLastPlatform(ctx: Context, p: ExpressPlatform) {
        Prefs.raw(ctx).edit().putString(PREF_PLATFORM, p.name).apply()
    }

    fun lastNumber(ctx: Context): String = Prefs.raw(ctx).getString(PREF_LAST_NO, "").orEmpty()

    fun setLastNumber(ctx: Context, no: String) {
        Prefs.raw(ctx).edit().putString(PREF_LAST_NO, no).apply()
    }

    /**
     * 本机记住的「上一次状态」（2026-12-08）。
     *
     * 只用来判「变没变」，所以按单号分开存；认不出的旧值一律回 `null`
     * （`Stage` 的枚举名变了就当没记过 —— 宁可多提醒一次，也不拿错值把真变化盖掉）。
     */
    fun lastStage(ctx: Context, no: String): Stage? {
        val v = Prefs.raw(ctx).getString(PREF_STAGE + no, null) ?: return null
        return Stage.entries.firstOrNull { it.name == v }
    }

    fun setLastStage(ctx: Context, no: String, stage: Stage) {
        Prefs.raw(ctx).edit().putString(PREF_STAGE + no, stage.name).apply()
    }

    private const val PREF_STAGE = "express_stage_"
}
