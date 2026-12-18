package com.haut.assistant.data.repo

import android.annotation.SuppressLint
import android.content.Context
import com.haut.assistant.data.db.AppDb

/**
 * 数据层的唯一入口。
 *
 * ## 为什么要一个门面，而不是让界面各自 `AppDb.get(ctx).xxxDao()`
 * 三个理由，按重要性排：
 *   1. **事务边界**：跨两张表写（课程 + 分段）的收口点在 repo 里。界面直接拿 DAO
 *      迟早会写出「插了 course、忘了 section」的半截数据。
 *   2. **副作用**：删账号要连带删加密凭据与 Cookie，这种「一处写、三处改」的事
 *      散在界面里一定会漏（漏了就是密码密文留在盘上）。
 *   3. **可替换**：以后要给成绩加一层内存缓存、或加一个 Fake 给 UI 测试，
 *      只改这一个类的构造。
 *
 * ## 单例语义
 * [get] 传进来的 Context **一律先取 applicationContext**：Activity 级别的 Context
 * 被静态持有就是内存泄漏，而这里存的是进程级单例。
 *
 * ## 线程
 * 所有 `suspend` 方法都应当从 `Dispatchers.IO` 或 Room 自己的 executor 上调用，
 * 本类不做线程切换；观察类方法返回的 Flow 由收集方决定调度器。
 */
class AppRepository private constructor(ctx: Context) {

    private val appCtx: Context = ctx.applicationContext

    /** 应用级 Context，给需要 Context 的 repo 方法（如 `Prefs`、`CredentialVault`）用 */
    val context: Context get() = appCtx

    val db: AppDb = AppDb.get(appCtx)

    val accounts: AccountRepo = AccountRepo(db)
    val timetable: TimetableRepo = TimetableRepo(db)
    val grades: GradeRepo = GradeRepo(db)
    val info: InfoRepo = InfoRepo(db)
    val grab: GrabRepo = GrabRepo(db)

    /** 校历（教务首页区域五/六里的 `rcStr`），进 Room 而不是偏好，理由见 [CalendarRepo] */
    val calendar: CalendarRepo = CalendarRepo(db)

    companion object {
        // 单例里只有 applicationContext（构造时就取的 app 上下文），不会钉住 Activity
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: AppRepository? = null

        /**
         * 取单例。双检锁与 [AppDb.get] 保持同一套写法：
         * 首个线程建完之后，后续线程读 `@Volatile` 字段直接返回，不进锁。
         */
        fun get(ctx: Context): AppRepository = instance ?: synchronized(this) {
            instance ?: AppRepository(ctx.applicationContext).also { instance = it }
        }
    }
}
