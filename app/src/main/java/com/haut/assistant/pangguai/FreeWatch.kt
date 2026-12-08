package com.haut.assistant.pangguai

import android.content.Context
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.prefs.Prefs
import org.json.JSONObject

/**
 * 胖乖「设备空出来就告诉我」（2026-12-08，用户要的「胖乖预约」）。
 *
 * ## 用户说的「预约」是什么意思
 *
 * 原话是「正在使用的设备 变成空闲后 通知一条」—— 胖乖官方并没有「排队/预约」这个入口
 * （H5 里那几条接口全是查询与开锁，见 `ui/PangguaiScreen.kt` 顶上那段协议说明）。
 * 所以这里做的是**看守**：盯着某台机器，一旦从「使用中」变成「空闲」，立刻记一条消息 + 弹通知。
 * 界面上不许写成「已预约」—— 那会让人以为机器被留住了。
 *
 * ## 判据只认一个数
 *
 * `deviceWorkStatus == 10` 是空闲（抓包对照官方界面确认过，见 `ui/ShopDevicesPane.kt`
 * 的 `deviceStateText`）。**别的值一律不算空闲**：21/30 是使用中，认不出的值是「未知」，
 * 把未知说成空闲会让人白跑一趟。
 */
object FreeWatch {

    /** 轮询间隔。30 秒足够（洗衣机动辄半小时），再密就费电了。 */
    const val POLL_MS = 30_000L

    /** 最多盯 3 小时，之后自己停（防止用户忘了关、后台一直转）。 */
    const val MAX_WATCH_MS = 3 * 60 * 60 * 1000L

    private const val PREF_ON = "pg_watch_on"
    private const val PREF_ID = "pg_watch_id"
    private const val PREF_NAME = "pg_watch_name"
    private const val PREF_AT = "pg_watch_at"

    /** token 与页面共用同一个 key（见 `ui/PangguaiScreen.kt` 的 KEY_PG_TOKEN）。 */
    const val TOKEN_KEY = "pangguai_token"

    fun token(ctx: Context): String = CredentialVault.load(ctx, TOKEN_KEY).orEmpty()

    fun isOn(ctx: Context): Boolean = Prefs.raw(ctx).getBoolean(PREF_ON, false)

    fun machineId(ctx: Context): String = Prefs.raw(ctx).getString(PREF_ID, "").orEmpty()

    fun machineName(ctx: Context): String = Prefs.raw(ctx).getString(PREF_NAME, "").orEmpty()

    fun startedAt(ctx: Context): Long = Prefs.raw(ctx).getLong(PREF_AT, 0L)

    fun start(ctx: Context, machineId: String, name: String) {
        Prefs.raw(ctx).edit()
            .putBoolean(PREF_ON, true)
            .putString(PREF_ID, machineId.trim())
            .putString(PREF_NAME, name.trim())
            .putLong(PREF_AT, System.currentTimeMillis())
            .apply()
    }

    fun stop(ctx: Context) {
        Prefs.raw(ctx).edit().putBoolean(PREF_ON, false).apply()
    }

    /**
     * 从 `machine/detail` 的回包里取 `deviceWorkStatus`。
     *
     * 官方把字段放在顶层或 `data` 里都出现过（不同版本），所以两处都找；
     * **两处都没有就回 null**，而不是回 0 或 10。
     */
    fun statusOf(detail: JSONObject?): Int? {
        if (detail == null) return null
        fun read(o: JSONObject?): Int? {
            if (o == null) return null
            if (o.has("deviceWorkStatus")) return o.optInt("deviceWorkStatus", -1).takeIf { it >= 0 }
            return null
        }
        read(detail)?.let { return it }
        return read(detail.optJSONObject("data"))
    }

    /** 只有 10 是空闲。 */
    fun isFree(status: Int?): Boolean = status == 10

    /** 界面上一句话（`status` 为 null 时说「查不到状态」，不许说成空闲）。 */
    fun statusLine(status: Int?): String = when {
        status == null -> "查不到这台设备的状态"
        status == 10 -> "现在空闲"
        status == 20 || status == 21 || status == 30 -> "现在有人用"
        else -> "状态未知（$status）"
    }

    /** 提醒的标题与正文。 */
    fun freeTitle(name: String): String = "胖乖的设备空出来了"

    fun freeBody(name: String, machineId: String): String {
        val who = name.ifBlank { machineId }
        return "「$who」刚变成空闲，要洗就现在去。这条提醒只发一次。"
    }

    /** 打开开关时的确认语（不含「预约」二字）。 */
    fun watchHint(name: String): String {
        val who = name.ifBlank { "这台设备" }
        return "正在盯着「$who」：一空出来就提醒你一次，最多盯 3 小时。"
    }
}
