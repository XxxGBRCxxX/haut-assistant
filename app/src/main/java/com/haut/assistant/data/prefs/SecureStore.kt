package com.haut.assistant.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 加密偏好（2026-11-19）——给学习通多账号的**密码**用。
 *
 * ## 为什么不用普通 SharedPreferences
 * 批量登录要能读出密码，所以密码必须落盘。而 `shared_prefs` 目录下的 xml 在 root 机器上
 * 直接可读 —— 明文存密码等于把七个同学的号白送。
 *
 * ## EncryptedSharedPreferences 做了什么
 * - **钥匙**（MasterKey）存在 Android Keystore 里，硬件级、不出设备；
 * - 每个键值用 AES256-GCM 加密，键名也用 AES256-SIV 加密（连「有哪些手机号」都看不出）；
 * - 文件被拷走到别的机器上也解不开（钥匙不在文件里）。
 *
 * ## 它挡不住什么（必须说清）
 * - **能 root 且能在本机上跑代码的人**：他可以从 Keystore 里取钥匙再解密。
 *   这层是「防拷走」，不是「防本机 root」。
 * - 用户自己备份出来的 `files/` 目录（钥匙在 Keystore、不进备份）⇒ 换机后读不出来，
 *   这是设计使然，**换机要重新输密码**。
 *
 * ## 读失败怎么办
 * Keystore 被系统重置（改锁屏密码、恢复出厂）后，旧文件解不开，会抛异常。
 * 这时**回空串而不是崩** —— 用户重新输一次密码即可，不该让整个页面打不开。
 */
object SecureStore {

    private const val FILE = "haut_secure"

    @Volatile
    private var cached: SharedPreferences? = null

    /** 拿到加密偏好；初始化失败回 null（调用方据此降级成「不记住密码」）。 */
    private fun prefsOf(ctx: Context): SharedPreferences? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val p = runCatching {
                val key = MasterKey.Builder(ctx.applicationContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    ctx.applicationContext,
                    FILE,
                    key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            }.getOrNull()
            cached = p
            return p
        }
    }

    /** 存一个密码。存不进去回 false（调用方应提示用户「这台设备记不住」）。 */
    fun putPassword(ctx: Context, uname: String, password: String): Boolean {
        val p = prefsOf(ctx) ?: return false
        return runCatching {
            p.edit().putString("pwd_" + uname.trim(), password).apply()
            true
        }.getOrDefault(false)
    }

    /** 读一个密码；没有或读不出来回空串。 */
    fun passwordOf(ctx: Context, uname: String): String {
        val p = prefsOf(ctx) ?: return ""
        return runCatching { p.getString("pwd_" + uname.trim(), "").orEmpty() }.getOrDefault("")
    }

    /** 删一个密码（删除账号时必须调，不然密码留在加密库里没人认领）。 */
    fun removePassword(ctx: Context, uname: String) {
        val p = prefsOf(ctx) ?: return
        runCatching { p.edit().remove("pwd_" + uname.trim()).apply() }
    }

    /** 清空所有密码（批量退登时可选）。 */
    fun clearAll(ctx: Context) {
        val p = prefsOf(ctx) ?: return
        runCatching { p.edit().clear().apply() }
    }

    // ── 平台网页的 Cookie（2026-12-14）───────────────────────────────────────

    /**
     * 存某个平台的 Cookie 头（`a=1; b=2` 那种整串）。
     *
     * 为什么要加密存：U校园 / iTest 的 `jwt` cookie **等同于登录态**，
     * 抄到别人机器上就能直接上课、翻题、提答案；明文落 `shared_prefs` 等于送号。
     *
     * 只按 host 存一份（同一 host 后登录的覆盖先登录的）—— 这个应用是「一个学生一台手机」，
     * 多账号场景留给学习通的多账号体系，这里不重复造。
     */
    fun putCookie(ctx: Context, host: String, header: String): Boolean {
        val p = prefsOf(ctx) ?: return false
        val h = host.trim().lowercase()
        if (h.isBlank() || header.isBlank()) return false
        return runCatching {
            p.edit().putString("ck_" + h, header).apply()
            true
        }.getOrDefault(false)
    }

    /** 读某个 host 的 Cookie；没有或读不出来回空串。 */
    fun cookieOf(ctx: Context, host: String): String {
        val p = prefsOf(ctx) ?: return ""
        val h = host.trim().lowercase()
        if (h.isBlank()) return ""
        return runCatching { p.getString("ck_" + h, "").orEmpty() }.getOrDefault("")
    }

    /** 删某个 host 的 Cookie（退登时用）。 */
    fun removeCookie(ctx: Context, host: String) {
        val p = prefsOf(ctx) ?: return
        val h = host.trim().lowercase()
        if (h.isBlank()) return
        runCatching { p.edit().remove("ck_" + h).apply() }
    }
}