package com.haut.assistant.xxt

import android.content.Context
import com.haut.assistant.net.api.XxtSession
import java.io.File

/**
 * 多账号的落盘（2026-11-19）。
 *
 * 两份东西分开存：
 * - **账号列表**：`filesDir/xxt_accounts.json`（谁在这台手机上、设备号是什么）；
 * - **每个账号的会话**：`filesDir/xxt_session_<登录名>.json`（Cookie 请求头 + uid + fid）。
 *
 * 为什么不合成一个文件：会话是「可以单独过期/清掉」的，而账号列表是「用户手动维护」的。
 * 混在一起的话，一个会话过期就要重写整份列表，容易把别的账号一起写坏。
 */
object XxtAccountStore {

    const val LIST_FILE = "xxt_accounts.json"

    private fun listFile(ctx: Context) = File(ctx.filesDir, LIST_FILE)

    /** 某个账号的会话文件（登录名里的特殊字符换成下划线，防路径穿越）。 */
    private fun sessionFile(ctx: Context, uname: String): File {
        val safe = uname.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        return File(ctx.filesDir, "xxt_session_" + safe + ".json")
    }

    /** 读账号列表；文件不在就回空表。 */
    fun list(ctx: Context): List<XxtAccount.Entry> = runCatching {
        val f = listFile(ctx)
        if (!f.isFile) emptyList() else XxtAccount.parseList(f.readText())
    }.getOrDefault(emptyList())

    /** 整份写回。 */
    fun save(ctx: Context, list: List<XxtAccount.Entry>) {
        runCatching { listFile(ctx).writeText(XxtAccount.encodeList(list)) }
    }

    /** 添加或更新一个账号（自动补 deviceId）。 */
    fun upsert(ctx: Context, e: XxtAccount.Entry): List<XxtAccount.Entry> {
        val fixed = if (e.deviceId.isBlank()) e.copy(deviceId = XxtAccount.deviceIdOf(e.uname)) else e
        val next = XxtAccount.upsert(list(ctx), fixed)
        save(ctx, next)
        return next
    }

    /** 删除账号，**同时删掉它的会话**（不然留着凭据没意义）。 */
    fun remove(ctx: Context, uname: String): List<XxtAccount.Entry> {
        val next = XxtAccount.remove(list(ctx), uname)
        save(ctx, next)
        runCatching { sessionFile(ctx, uname).delete() }
        // 密码也一起清（2026-11-19）：留着它没有账号认领，只是白占加密库
        runCatching { com.haut.assistant.data.prefs.SecureStore.removePassword(ctx, uname) }
        return next
    }

    /** 批量退登：把每个账号的 uid/loginAt 清空，并删掉会话文件（**保留**账号条目）。 */
    fun logoutAll(ctx: Context): List<XxtAccount.Entry> {
        val cur = list(ctx)
        for (e in cur) runCatching { sessionFile(ctx, e.uname).delete() }
        val next = cur.map { it.copy(uid = "", loginAt = 0L) }
        save(ctx, next)
        return next
    }

    /** 单个退登（保留账号条目，只清会话）。 */
    fun logout(ctx: Context, uname: String): List<XxtAccount.Entry> {
        runCatching { sessionFile(ctx, uname).delete() }
        val next = list(ctx).map { if (it.uname == uname) it.copy(uid = "", loginAt = 0L) else it }
        save(ctx, next)
        return next
    }

    /** 存某个账号的会话（登录成功后调）。 */
    fun saveSession(ctx: Context, uname: String, session: XxtSession.Saved) {
        runCatching {
            sessionFile(ctx, uname).writeText(
                XxtSession.encode(session.header, session.uid, session.fid, session.savedAt)
            )
        }
    }

    /** 读某个账号的会话；没有/过期就回 null。 */
    fun session(ctx: Context, uname: String, nowMs: Long = System.currentTimeMillis()): XxtSession.Saved? {
        val s = runCatching {
            val f = sessionFile(ctx, uname)
            if (!f.isFile) null else XxtSession.parse(f.readText())
        }.getOrNull()
        return if (XxtSession.usable(s, nowMs)) s else null
    }

    /** 有几个账号的会话还有效（界面上显示「3/5 个可用」）。 */
    fun usableCount(ctx: Context, nowMs: Long = System.currentTimeMillis()): Int =
        list(ctx).count { session(ctx, it.uname, nowMs) != null }
}
