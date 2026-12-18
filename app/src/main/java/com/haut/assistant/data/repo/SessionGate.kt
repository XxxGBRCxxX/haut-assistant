package com.haut.assistant.data.repo

import android.content.Context
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SessionRepo
import com.haut.assistant.grab.RootViewModelKeys
import com.haut.assistant.net.AccountCookieJar
import com.haut.assistant.net.LoginApi
import com.haut.assistant.net.SessionStore

/**
 * 「拿到一个能用的教务会话」——**全工程只此一份**。
 *
 * 后台检查（考试提醒 [com.haut.assistant.exam.ExamCheck]、成绩提醒
 * [com.haut.assistant.data.repo.GradeCheck]）以前各自抄了一份一模一样的 20 行，
 * 那是同一条业务规则的**两份拷贝**：改一处漏一处，表现就是「其中一个后台任务永远说登录过期」，
 * 而且这种错不会编译失败、不会跑挂，只会安静地不工作。
 *
 * 顺序是**有讲究的，别调换**：
 *   1. 内存里已经有会话（这次进程里刚登录过）→ 直接用，一次网络都不出；
 *   2. 内存没有 → 用账号 + 持久化的 Cookie 罐开一个，再试 `SessionRepo.load`（罐里有票就免密）；
 *   3. 罐里也没有 → 才去保险柜取密码走一次登录；登录成功顺手把 Cookie 存回罐、把路由记进偏好。
 *
 * [forceLogin] = true 表示「上一次请求被判成会话过期了，别信内存与罐，直接重登一次」。
 * **它不会跳过第 3 步之前的任何检查**，只是让前两步失效 —— 这样在教务「踢人」之后还能自动救回来一次。
 */
object SessionGate {

    /**
     * 拿会话；拿不到（没账号 / 保险柜里没密码 / 登录被拒）一律回 **null**，
     * 由调用方决定怎么把这句「没登上」说人话 —— 这里不编理由。
     */
    suspend fun open(
        ctx: Context,
        accountId: Long,
        forceLogin: Boolean = false
    ): SessionStore.Session? {
        val sessions = SessionStore()
        if (!forceLogin) {
            sessions.session(accountId)?.let {
                it.route = Prefs.route(ctx, accountId)
                return it
            }
        }
        val account = AppRepository.get(ctx).accounts.byId(accountId) ?: return null
        val jar = AccountCookieJar()
        val session = sessions.open(accountId, account.studentNo, account.host, jar)
        session.route = Prefs.route(ctx, accountId)
        if (!forceLogin && SessionRepo.load(ctx, accountId, jar) > 0) return session

        val password = try {
            CredentialVault.load(ctx, RootViewModelKeys.credential(accountId))
        } catch (e: Exception) {
            null
        } ?: return null
        val input = LoginApi.Input(studentNo = account.studentNo, password = password)
        return when (val outcome = LoginApi(session).login(input)) {
            is LoginApi.Outcome.Ok -> {
                try {
                    SessionRepo.save(ctx, accountId, session.cookieJar)
                } catch (e: Exception) {
                    // 存不下来不影响这一次检查
                }
                Prefs.setRoute(ctx, accountId, session.route)
                session
            }
            else -> null
        }
    }
}
