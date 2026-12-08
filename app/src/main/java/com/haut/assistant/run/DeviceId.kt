package com.haut.assistant.run

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import java.security.MessageDigest
import java.util.Locale

/**
 * 闪动校园的**设备指纹**（`deviceId`）。
 *
 * ## 为什么不能用随机数
 * 闪动后台按「账号 + 设备」记账：**一个账号一学期最多绑 3 台设备**。
 * 随机生成一个 id 等于每次都冒充一台新手机 —— 试三次以后这个账号就绑不上了，
 * 而且那种失败是**静默的**（接口只回一句认证错误，不告诉你是设备数满了）。
 * 所以本类只做两件事：拿这台手机**真实且稳定**的标识去派生，以及允许用户把
 * 真机上抓到的那一串原样填进来。
 *
 * ## 派生方式
 * `android_id`（`Settings.Secure.ANDROID_ID`）在同一台设备 + 同一套签名下是固定的，
 * 卸载重装不变、系统升级一般不变。再混一个固定盐做 MD5，得到 32 位十六进制 ——
 * 与闪动自己那串 `deviceId` 的形态一致（`7a3f91c2d8e64b5fa104ce7392bd6e81`）。
 *
 * **注意**：这串值不是闪动服务器认的那一串（那是从真机 App 里抓的）。
 * 它的作用只有一个：让「这台手机」在多次使用之间保持同一个身份，
 * 不至于每次都变成新设备。真要跟手机上的闪动 App 完全一致，
 * 用 [set] 把抓到的原值填进来（见界面上的说明）。
 *
 * ## 为什么单独存一份而不是每次现算
 * 用户可能把 `deviceId` 改成从真机抓到的那一串；下次打开必须还是那一串。
 * 现算会把它覆盖回去，于是账号又被当成新设备。
 */
object DeviceId {

    /** 派生用的固定盐。改它等于让所有人的设备身份变一次 —— 别改。 */
    private const val SALT = ":shandong:device:v1"

    /** 闪动那串 deviceId 是「8~32 位十六进制」，这里生成 32 位。 */
    private val SHAPE = Regex("^[0-9a-f]{8,32}$")

    /**
     * 从 `android_id` 派生一个稳定的 32 位十六进制串。
     *
     * 纯函数，单测直接喂输入。
     */
    fun derive(androidId: String): String {
        val src = androidId.trim().lowercase(Locale.ROOT) + SALT
        val md = MessageDigest.getInstance("MD5")
        val out = md.digest(src.toByteArray(Charsets.UTF_8))
        return out.joinToString("") { b -> "%02x".format(b) }
    }

    /**
     * 当前这台机器该用的 deviceId。
     *
     * 优先用户填过的（[Prefs] 里那份），没有才用派生的。
     * 拿不到 `android_id`（极少数 ROM 会回空串）时回空串，界面据此提示用户手填 ——
     * **绝不退回随机数**（理由见类头）。
     */
    /**
     * 几种常见的「设备号派生法」——闪动自己那串拿不到源码，**唯一可靠的办法是
     * 拿真机原值来对**（root 读它的 prefs，或抓包看请求体里的 deviceId）。
     * 对不上时这里给出最常见的几种形态，逐个试：哪一串不再触发 1532/1537，就说明撞对了。
     */
    fun candidates(androidId: String, model: String = ""): List<Pair<String, String>> {
        val aid = androidId.trim().lowercase(Locale.ROOT)
        if (aid.isBlank()) return emptyList()
        fun md5(s: String): String {
            val out = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            return out.joinToString("") { b -> "%02x".format(b) }
        }
        val m = model.trim()
        return listOf(
            "android_id 原样" to aid,
            "MD5(android_id)" to md5(aid),
            "MD5(android_id + 机型)" to md5(aid + m),
            "MD5(android_id + 厂商)" to md5(aid + "samsung"),
            "旧抓包值（历史对照）" to "8bb48fee2cdc3b05ce645bf9d6a562c8",
            "MD5(android_id + 本机盐)" to derive(aid)
        )
    }

    fun current(ctx: Context): String = resolve(ctx).id

    /**
     * 这台机器该用的 deviceId + 它是哪来的。
     *
     * 顺序（**一旦定下来就不再变**，这是"无损登录"的全部要点）：
     *   1. 用户手填 / 之前落盘的那一份；
     *   2. 从本机 `android_id` 派生，并**立刻落盘** ——
     *      以前是每次现算，虽然结果一样，但换 ROM / 重装后 `android_id` 变了就悄悄变成"新设备"；
     *      落盘之后这台机器的身份就固定了，闪动后台只认这一串。
     *
     * 为什么要落盘：闪动后台按「账号 + 设备」记账，身份一变就占一个新名额（一天/一学期都有闸门）。
     * 落盘 = 同一台手机永远同一串 = 相当于"本机登录"。
     */
    fun resolve(ctx: Context): Info {
        val saved = Prefs.shandongDeviceId(ctx)
        if (saved.isNotBlank()) return Info(saved, if (isDerived(ctx, saved)) "本机派生（已固化）" else "手填/导入")

        val raw = runCatching {
            android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()
        if (raw.isBlank()) return Info("", "读不到 android_id（请手填）")

        val id = derive(raw)
        runCatching { Prefs.setShandongDeviceId(ctx, id) }   // 第一次算出来就固化
        return Info(id, "按本机 android_id 派生")
    }

    /** 这一串是不是「本机派生」的那一份（用同样的 android_id 再算一次比对）。 */
    fun isDerived(ctx: Context, id: String): Boolean {
        if (id.isBlank()) return false
        val raw = runCatching {
            android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()
        return raw.isNotBlank() && derive(raw) == id.trim().lowercase(Locale.ROOT)
    }

    /** deviceId + 来源说明，界面直接用。 */
    data class Info(val id: String, val source: String)

    /**
     * App 启动时调一次：把"这台机器的身份"定下来并落盘（幂等）。
     *
     * 三级兜底，全程不返回随机值给服务器：
     *   1. 已有落盘值 → 直接用；
     *   2. `android_id` 可读 → 派生并落盘；
     *   3. `android_id` 读不到（极少数 ROM）→ 生成一次并落盘（**只在这一次随机**，
     *      之后永远是它；总比每次登录都变成新设备好），界面会标注来源为「兜底生成」。
     */
    fun ensure(ctx: Context): String {
        val saved = Prefs.shandongDeviceId(ctx)
        if (saved.isNotBlank()) return saved

        val raw = runCatching {
            android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()

        val id = if (raw.isNotBlank()) derive(raw) else fallbackRandom()
        runCatching { Prefs.setShandongDeviceId(ctx, id) }
        return id
    }

    /** 只在 android_id 读不到时用一次；落盘后就固定了。 */
    private fun fallbackRandom(): String {
        val rnd = java.security.SecureRandom()
        val bytes = ByteArray(16)
        rnd.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 用户手填/改回自动：空串表示「回到按本机派生」。 */
    fun set(ctx: Context, id: String) {
        Prefs.setShandongDeviceId(ctx, id.trim().lowercase(Locale.ROOT))
    }

    /**
     * 校验一个 id 能不能用（与闪动服务器同口径：8~32 位十六进制）。
     *
     * @return 能用回 true；不能用回 false，界面据此提示而不是发出去让服务器拒。
     */
    fun isValid(id: String): Boolean = SHAPE.matches(id.trim().lowercase(Locale.ROOT))

    /** 界面展示用：把中间打码，只留前 4 后 4。 */
    fun mask(id: String): String {
        val t = id.trim()
        if (t.length <= 8) return t
        return t.take(4) + "……" + t.takeLast(4)
    }
}

/**
 * 从**本机已装的闪动 App**里读它自己用的 deviceId（需要 root）。
 *
 * ## 为什么非要去读它
 * `Settings.Secure.ANDROID_ID` 从 Android 8 起是**按「应用签名 + 用户 + 设备」派生的**：
 * 我们和闪动两个 App 读到的是两个不同的值。所以「拿 android_id 自己算」永远算不出
 * 闪动那一串 —— 那只能保证「我们这台机器每次都一样」，不等于「和闪动认为的同一台」。
 *
 * 要真正「无损」（服务端看到的就是它原来那台手机），只有两条路：
 *   1. 本方法：有 root，直接把闪动私有偏好里的 deviceId 读出来；
 *   2. 抓一次闪动 App 的请求（请求体里的 `deviceId` 就是它），贴进来（界面上的「导入」）。
 *
 * 读不到就返回空串 + 原因，界面照实说，**不拿别的值冒充**。
 */
object OfficialDevice {
    private const val PKG = "com.huachenjie.shandong_school_pro"
    private val HEX = Regex("[0-9a-fA-F]{16,32}")

    /** @return 找到的 deviceId；读不到返回空串。第二个值是给人看的原因。 */
    fun read(): Pair<String, String> {
        // 1) 直接列 prefs 目录，再逐个 cat，交给正则挑
        val sh = "for f in /data/data/$PKG/shared_prefs/*.xml; do echo \"== \$f\"; cat \"\$f\" 2>/dev/null; done"
        val out = execSu(sh) ?: return "" to "没有 root（su 不可用），读不到闪动的私有目录"
        if (out.isBlank()) return "" to "读到了目录但内容为空（闪动 App 本机还没登录过）"

        // 优先找名字里带 device 的行
        out.lineSequence().forEach { line ->
            if (line.contains("device", ignoreCase = true)) {
                HEX.find(line)?.let { return it.value to "从闪动 prefs 读到（" + PKG + "）" }
            }
        }
        // 退一步：整个文件里第一个像 deviceId 的 32/16 位十六进制
        HEX.find(out)?.let { return it.value to "从闪动 prefs 兜底匹配到" }
        return "" to "闪动 prefs 里没有像 deviceId 的值"
    }

    private fun execSu(cmd: String): String? = runCatching {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        val done = p.waitFor()
        if (done == 0) text else null
    }.getOrNull()
}
