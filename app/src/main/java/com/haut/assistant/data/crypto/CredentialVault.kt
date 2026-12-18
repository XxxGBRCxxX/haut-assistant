package com.haut.assistant.data.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 教务密码的本机加密存放处。
 *
 * ## 这一层能挡住什么、挡不住什么（**请如实转述给用户，不许拔高**）
 * 能挡住：
 *   - 别的 App 直接读 `/data/data/com.haut.assistant/shared_prefs/gongda_credentials.xml`
 *     （非 root 设备上本来就读不到；即便备份被人拿走，拿到的也只是密文）。
 *   - 手机丢了、别人把 prefs 文件拷走 —— 密文绑在这台设备的安全硬件里，拷走解不开。
 * 挡不住：
 *   - **拿到 root、能在这台设备上跑我们代码的人**。密钥就在本机 Keystore 里，
 *     App 自己能解密，攻击者以 App 身份调用即可。这是「本机可用」级别，
 *     不是端到端加密，也不是「防住物理接触 + root」的级别。
 *   - 用户在通知栏/截图里看到的明文密码（不归这里管）。
 *
 * ## 为什么会解密失败（**调用方必须处理**）
 * Keystore 里的密钥可能不再可用，常见原因：
 *   1. 用户改了锁屏密码 / 指纹（本 key 用了 `setUserAuthenticationRequired(false)`，
 *      所以这一条通常不会让它失效，但厂商 ROM 上偶发会）；
 *   2. 用户「清除凭据」/ 恢复出厂 / 换主板；
 *   3. 用户在系统设置里禁用了本 App 的存储或把 App 数据从备份恢复到新机。
 * 这些情况下 [load] 一律**回 null，不抛异常**。调用方拿到 null 的唯一正确反应是
 * **引导用户重新登录一次**（重新登录会走 [save]，把值用新密钥重新加密）。
 * 千万不要把 null 当成「密码是空串」，也千万不要自己猜一个密码出来。
 *
 * ## 存储格式
 * 每个 key 一行的值是 `v1:` + Base64(iv 12 字节 + GCM 密文 + GCM tag)。
 * 带 `v1:` 前缀是为了以后换算法时能分辨旧值 —— 认不出前缀的旧值当作解不开（回 null），
 * 而不是硬当 base64 去解（那样只会得到一堆乱码或异常）。
 */
object CredentialVault {

    /** 本 App 所有加密凭据共用的 Keystore 别名 */
    private const val KEY_ALIAS = "gongda_cred_v1"

    /** Android Keystore 的固定名字 */
    private const val KEYSTORE = "AndroidKeyStore"

    /** 密码用的 SharedPreferences 文件名（**只放密文，不放明文，也不放其它东西**） */
    private const val PREFS = "gongda_credentials"

    /** GCM 推荐 IV 长度；96 bit 是唯一不需要额外派生步骤的长度 */
    private const val IV_BYTES = 12

    /** GCM 认证标签长度（bit） */
    private const val TAG_BITS = 128

    /** 值前缀，见类 KDoc */
    private const val VERSION_PREFIX = "v1:"

    // ---------------------------------------------------------------- 公开 API

    /**
     * 加密保存一个字符串。
     *
     * 失败（Keystore 不可用、生成密钥失败等）时**静默丢弃**：这一层的约定是
     * 「存不上就当没存」，绝不把异常甩给界面 —— 用户点「记住密码」，
     * 结果弹一个 `KeyStoreException` 出来是最糟的表现。存不上的后果由调用方自己
     * 处理（下次 [load] 回 null，按未保存走重新登录）。
     */
    fun save(ctx: Context, key: String, plain: String) {
        val secret = getOrCreateKey() ?: return
        val text = encrypt(secret, plain) ?: return
        prefs(ctx).edit().putString(key, text).apply()
    }

    /**
     * 取回并解密。**任何一步出问题都回 null，不抛异常**（原因见类 KDoc）：
     * 没有这条记录、密文损坏、密钥被清掉、密文是用旧密钥加密的 —— 全部回 null。
     *
     * @return 明文；拿不到就是 null
     */
    fun load(ctx: Context, key: String): String? {
        val stored = prefs(ctx).getString(key, null) ?: return null
        if (!stored.startsWith(VERSION_PREFIX)) return null
        val secret = getOrCreateKey() ?: return null
        return decrypt(secret, stored)
    }

    /**
     * 删掉一条。**即使密文已经解不开了也照样能删**（只删偏好里的那一条，不动密钥）——
     * 「退出登录要把本机密码清掉」这件事不能被「解不开」挡住。
     */
    fun delete(ctx: Context, key: String) {
        val p = prefs(ctx)
        if (!p.contains(key)) return
        p.edit().remove(key).apply()
    }

    /**
     * 清空**所有**加密凭据（用户在设置里点「清除本机数据」时用）。
     *
     * 故意**不**删除 Keystore 里的密钥：删了不会多挡住谁（表里已经空了），
     * 代价却是所有正在用旧密钥的调用方立刻全变 null，而且下次重建密钥时
     * 万一有并发（两个线程同时判断「密钥不存在」）会多生成一遍。
     */
    fun clearAll(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }

    // ---------------------------------------------------------------- 内部实现

    /**
     * 每个 Context 都取 applicationContext：SharedPreferences 会被静态缓存，
     * 传 Activity 进来就会把它泄漏到进程结束。
     */
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 取已有密钥；没有就生成一把新的。取不到（设备不支持等）回 null。 */
    private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            existing?.secretKey ?: generateKey()
        } catch (e: Exception) {
            null
        }
    }

    private fun generateKey(): SecretKey? {
        return try {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    // 故意关掉「必须解锁屏幕才能用」：抢课/自动同步要在锁屏下也能跑，
                    // 打开它会让后台任务在锁屏时全部拿不到密码。
                    .setUserAuthenticationRequired(false)
                    .build()
            )
            gen.generateKey()
        } catch (e: Exception) {
            null
        }
    }

    /** 加密成功回 `v1:<base64(iv + 密文 + tag)>`，失败回 null。 */
    private fun encrypt(secret: SecretKey, plain: String): String? {
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            val iv = cipher.iv
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val all = ByteArray(iv.size + body.size)
            System.arraycopy(iv, 0, all, 0, iv.size)
            System.arraycopy(body, 0, all, iv.size, body.size)
            VERSION_PREFIX + Base64.encodeToString(all, Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 解密。GCM 的认证标签会在这里被校验：密文被人改过一个字节，
     * `doFinal` 会抛 `AEADBadTagException`，我们捕掉回 null。
     */
    private fun decrypt(secret: SecretKey, stored: String): String? {
        return try {
            val all = Base64.decode(stored.removePrefix(VERSION_PREFIX), Base64.NO_WRAP)
            if (all.size <= IV_BYTES) return null
            val iv = all.copyOfRange(0, IV_BYTES)
            val body = all.copyOfRange(IV_BYTES, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}
