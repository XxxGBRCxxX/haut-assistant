package com.haut.assistant.data.repo

import android.content.Context
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SessionRepo
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * 账号（学号 + 教务主机）。
 *
 * ## 为什么删账号要四处一起动
 * 一条账号记录牵出四类「跟人走」的数据：
 *   1. `account` 表自己 + 挂在它下面的**全部缓存**（课表、分段、成绩、教务页面、抢课任务与日志）；
 *   2. **加密密码**（[CredentialVault]，key 是实体里的 `credentialKey`）；
 *   3. **登录 Cookie**（[SessionRepo]，key 是 accountId）；
 *   4. **按账号分份的偏好**（[Prefs.clearAccount]，目前是 `sem_<accountId>`）。
 * 只删第 1 处里的 account 行的话：密码密文和 Cookie 会永远躺在盘上 —— 用户点了
 * 「删除账号」，结果换个账号还能被旧凭据顶出来，这是真实事故而不是理论问题。
 * 而缓存行会变成一堆**读不到的孤儿**（虽然 accountId 用 AUTOINCREMENT 不会复用，
 * 孤儿不会再被谁读到，但它既占空间又让「删了就真删了」这句话变成假话）。
 * 所以 [delete] **必须**传 `ctx`，把这几处一次性清干净。
 *
 * ## credentialKey 为什么是随机 uuid 而不是学号
 * key 里带学号会让「本机密码文件」本身泄露一份学号清单，而且用户改了学号
 * （教务偶尔重编）会出现 key 对不上、密码解不出来。随机 uuid 与账号一一对应，
 * 由 `acc_<uuid>` 生成，只存在数据库里。
 */
class AccountRepo(private val db: AppDb) {

    private val dao = db.accountDao()

    fun observeAll(): Flow<List<AccountEntity>> = dao.observeAll()

    suspend fun all(): List<AccountEntity> = dao.all()

    suspend fun byId(id: Long): AccountEntity? = dao.byId(id)

    /** 同一个 host 下同一个学号只该有一条。没有回 null。 */
    suspend fun byNo(no: String, host: String): AccountEntity? = dao.byNo(no, host)

    /**
     * 新建一条账号，并生成 [AccountEntity.credentialKey]。
     *
     * **不查重**：调用方先用 [byNo] 判断是否已存在（已存在应走 [touchLogin]），
     * 这里再做一次查询会在「插入」这个本就要写库的动作前多一次读，
     * 而且查重与插入之间的窗口照样会漏 —— 真要防重应该给数据库加唯一索引，
     * 那是 DAO/实体的改动，不在这一层做梦。
     *
     * @return 新行的 id
     */
    suspend fun create(studentNo: String, host: String, displayName: String = ""): Long {
        val now = System.currentTimeMillis()
        return dao.insert(
            AccountEntity(
                studentNo = studentNo,
                host = host,
                displayName = displayName,
                credentialKey = "acc_" + UUID.randomUUID().toString(),
                lastLoginAt = now,
                createdAt = now
            )
        )
    }

    /** 整行覆盖写（@Update 按主键匹配）。`id` 不存在时 Room 静默不做事。 */
    suspend fun update(a: AccountEntity) = dao.update(a)

    /**
     * 删除账号，**并清掉它的凭据、Cookie、全部缓存与按账号分份的偏好**。
     *
     * 顺序是「先清副、再删主」：主记录删掉之后就再也读不到 `credentialKey` 了，
     * 凭据会变成永远清不掉的孤儿。
     *
     * 前两步（Keystore 密文、Cookie）各自 try/catch —— 某一步失败（比如 Keystore 正忙）
     * 不该让账号删不掉，那会让用户陷入「点了删除但账号还在」的死循环。
     * 数据库那一段则**整体放进一个事务**：库里要么「账号和它的缓存全没了」，
     * 要么「原样保留」，不会留下「账号没了但缓存还在」的中间态。
     * 界面上那句「课表、成绩缓存也一并删除」说的就是这一段，它必须是真的。
     */
    suspend fun delete(ctx: Context, id: Long) {
        val a = dao.byId(id)
        if (a != null && a.credentialKey.isNotBlank()) {
            try {
                CredentialVault.delete(ctx, a.credentialKey)
            } catch (e: Exception) {
                // 密文清不掉也不能挡住删账号
            }
        }
        try {
            SessionRepo.clear(ctx, id)
        } catch (e: Exception) {
            // 同上
        }
        db.withTransaction {
            db.courseDao().purgeAccount(id)
            db.gradeDao().clearAccount(id)
            db.infoPageDao().clearAccount(id)
            db.grabDao().purgeAccount(id)
            // 校历也是这个人的数据（教务首页区域五/六拉下来的那一份），跟着一起清
            db.calendarDao().purgeAccount(id)
            dao.delete(id)
        }
        try {
            Prefs.clearAccount(ctx, id)
        } catch (e: Exception) {
            // 偏好清不掉同样不挡删账号；那几个 key 下次写入时会被覆盖
        }
    }

    /**
     * 记一次登录成功时刻。
     *
     * 故意只改 `lastLoginAt` 这一个字段（走 DAO 的定向 UPDATE），而不是
     * 「读出来 - copy - @Update」：后者会把这一瞬间数据库里别的字段
     * 用读到的旧值覆盖回去（比如同时有个后台线程在写 lastSyncAt）。
     */
    suspend fun touchLogin(id: Long, at: Long = System.currentTimeMillis()) =
        dao.touchLogin(id, at)

    /**
     * 教务返回的实名。**认不出就回 null，不要猜**：
     * 教务页面结构一改，正则抽出的是空串或者一段 HTML，那种东西
     * 写进 realName 会在界面上显示成一片乱码。
     */
    suspend fun setRealName(id: Long, name: String?): Boolean {
        val clean = cleanName(name) ?: return false
        val a = dao.byId(id) ?: return false
        dao.update(a.copy(realName = clean))
        return true
    }

    /** 头像文件路径。`null` 或空串表示「没有头像」，写进去就是清掉。 */
    suspend fun setAvatar(id: Long, path: String?): Boolean {
        val a = dao.byId(id) ?: return false
        dao.update(a.copy(avatarPath = path.orEmpty()))
        return true
    }

    /** 最近一次同步成功时刻（拉课表/成绩/信息页之后调） */
    suspend fun setLastSync(id: Long, at: Long = System.currentTimeMillis()): Boolean {
        val a = dao.byId(id) ?: return false
        dao.update(a.copy(lastSyncAt = at))
        return true
    }

    /**
     * 教务姓名的清洗：
     *   - 掐掉首尾空白与不可见的全角空格；
     *   - 含换行、制表符的（多半是把整块 HTML 抄下来了）判为认不出；
     *   - 超过 20 个字（中文姓名不可能这么长）判为认不出。
     *
     * @return 干净的名字；认不出回 null
     */
    private fun cleanName(raw: String?): String? {
        if (raw == null) return null
        val t = raw.trim().trim('\u3000').trim()
        if (t.isEmpty()) return null
        if (t.length > 20) return null
        if (t.any { it == '\n' || it == '\r' || it == '\t' }) return null
        return t
    }
}
