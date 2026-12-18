package com.haut.assistant.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.haut.assistant.net.AccountCookieJar

/**
 * 每个账号的教务 Cookie 串。
 *
 * ## 为什么单独一个 prefs 文件、还按账号分 key
 *   - **单独文件**：退出登录/切换账号要能把某一个账号的登录态干净地清掉，
 *     跟主题、周次这些「跟人不跟账号」的偏好混在一个文件里，
 *     迟早会出现「清了 Cookie 顺手把用户的主题也清了」或者反过来清不干净。
 *   - **按账号分 key**：`ck_<accountId>`。同一个手机上有两个同学各自的教务
 *     登录态是常态（比如帮同学代抢），共用一个 key 会互相顶掉，
 *     表现是「刚切过去就说登录过期」。
 *
 * ## 这里存的是**会话凭据**，不是密码
 * Cookie 串本身等价于一次登录的有效凭证，所以：
 *   - 它**不进** [Prefs]（那是个「随便看」的文件），也不进 CredentialVault
 *     （Keystore 那层是给密码这种「长期、要反复用」的东西准备的；
 *     Cookie 每次登录都会换新、还需要能按账号快速整体清空）。
 *   - 系统备份（`allowBackup`）会把它一起带走的风险由清单决定，不在本文件处理范围。
 *
 * ## dump/restore 的格式
 * 完全交给 [AccountCookieJar]：它 dump 出的每行是
 * `domain \t path \t name \t value \t expiresAt`。[load] 只是把整串喂回去，
 * **[AccountCookieJar.restore] 自己会丢掉字段不足或时间解析不了的行**（不猜）。
 * 所以这里不做任何解析 —— 解析逻辑只有一份，放在 CookieJar 里。
 */
object SessionRepo {

    /** 会话 Cookie 的 prefs 文件名（**只放 `ck_` 开头的 cookie 串**） */
    private const val FILE = "gongda_sessions"

    /** key 前缀，完整形式 `ck_<accountId>` */
    private const val PREFIX = "ck_"

    private fun pref(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun keyOf(accountId: Long): String = PREFIX + accountId

    /**
     * 保存某个账号的全部 Cookie。
     *
     * `jar.dump()` 为空（这个 jar 里一条都没有）时**照样写一个空串**：
     * 「这个账号有记录但是空的」与「这个账号从来没有记录」在 [has] 上要能区分开，
     * 前者说明我们确实登录过一次又被清了 —— 直接 `remove` 会让这两种情况混在一起。
     */
    fun save(ctx: Context, accountId: Long, jar: AccountCookieJar) {
        if (accountId <= 0L) return
        pref(ctx).edit().putString(keyOf(accountId), jar.dump()).apply()
    }

    /**
     * 把这个账号的 Cookie 灌进 [jar]。
     *
     * @return 打算灌进去的行数（`>=1` 表示这个账号大概率还是登录态）。
     *   数的是**非空且字段数够（>=5）的行**，与 [AccountCookieJar.restore] 的判据一致
     *   —— 它自己的返回类型是 Unit，我们没法知道它实际收了几条，所以在这里按同样的
     *   规则先数一遍。没有记录、记录是空串、整串都坏掉 —— 一律回 0，**不抛异常**。
     *   调用方用 0 判断「要重新登录」，不要用 [has] 判断
     *   （`has` 只说明字节在盘上，不代表能用）。
     */
    fun load(ctx: Context, accountId: Long, jar: AccountCookieJar): Int {
        if (accountId <= 0L) return 0
        val text = pref(ctx).getString(keyOf(accountId), null) ?: return 0
        if (text.isBlank()) return 0
        return try {
            jar.restore(text)
            text.lineSequence().count { line ->
                line.isNotBlank() && line.split('\t').size >= 5
            }
        } catch (e: Exception) {
            // restore 里已经逐行兜底，这里只是最后一道：宁可当成没登录，也不让坏数据崩掉启动流程
            0
        }
    }

    /** 清掉一个账号的登录态。退出登录 / 账号被删时调。 */
    fun clear(ctx: Context, accountId: Long) {
        if (accountId <= 0L) return
        pref(ctx).edit().remove(keyOf(accountId)).apply()
    }

    /**
     * 清掉**所有**账号的登录态（设置页「清除本机登录信息」用）。
     *
     * 注意这**不等于**「清掉全部本机数据」：加密密码在 CredentialVault、
     * 课表成绩在 Room，各自有各自的清理入口。这个方法只管 Cookie。
     */
    fun clearAll(ctx: Context) {
        pref(ctx).edit().clear().apply()
    }

    /**
     * 盘上到底有没有这个账号的记录（不论内容能不能用）。
     * 只用于「设置页里显示有哪些账号存过登录态」这类展示，**不要用它判断登录状态**。
     */
    fun has(ctx: Context, accountId: Long): Boolean {
        if (accountId <= 0L) return false
        return pref(ctx).contains(keyOf(accountId))
    }

    /** 盘上记录过的账号 id 列表（从小到大），供调试/清理界面列出 */
    fun storedAccounts(ctx: Context): List<Long> {
        val out = ArrayList<Long>()
        for (k in pref(ctx).all.keys) {
            if (!k.startsWith(PREFIX)) continue
            val id = k.removePrefix(PREFIX).toLongOrNull() ?: continue
            out.add(id)
        }
        return out.sorted()
    }
}
