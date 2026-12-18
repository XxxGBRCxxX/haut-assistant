package com.haut.assistant.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM account ORDER BY lastLoginAt DESC, id ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM account ORDER BY lastLoginAt DESC, id ASC")
    suspend fun all(): List<AccountEntity>

    @Query("SELECT * FROM account WHERE id = :id")
    suspend fun byId(id: Long): AccountEntity?

    @Query("SELECT * FROM account WHERE studentNo = :no AND host = :host LIMIT 1")
    suspend fun byNo(no: String, host: String): AccountEntity?

    @Insert
    suspend fun insert(a: AccountEntity): Long

    @Update
    suspend fun update(a: AccountEntity)

    @Query("DELETE FROM account WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE account SET lastLoginAt = :at WHERE id = :id")
    suspend fun touchLogin(id: Long, at: Long)
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM course WHERE accountId = :accountId ORDER BY id ASC")
    fun observeCourses(accountId: Long): Flow<List<CourseEntity>>

    @Query("SELECT * FROM course WHERE accountId = :accountId ORDER BY id ASC")
    suspend fun courses(accountId: Long): List<CourseEntity>

    @Query("SELECT * FROM course WHERE id = :courseId LIMIT 1")
    suspend fun byId(courseId: Long): CourseEntity?

    @Query("SELECT * FROM course WHERE accountId = :accountId AND semesterKey = :semesterKey ORDER BY id ASC")
    suspend fun coursesIn(accountId: Long, semesterKey: String): List<CourseEntity>

    @Query("SELECT * FROM course_section WHERE accountId = :accountId ORDER BY courseId ASC, day ASC, startPeriod ASC")
    suspend fun sections(accountId: Long): List<SectionEntity>

    /**
     * 分段表的观察流。**新增（原文件只有 suspend 版）** ——
     * 课表页要把「课程」与「分段」两个 Flow 合起来，只观察 course 表会在
     * 写完分段的瞬间渲染出「有课、没时间」的中间态。
     */
    @Query("SELECT * FROM course_section WHERE accountId = :accountId ORDER BY courseId ASC, day ASC, startPeriod ASC")
    fun observeSections(accountId: Long): Flow<List<SectionEntity>>

    @Query("SELECT * FROM course_section WHERE courseId = :courseId ORDER BY day ASC, startPeriod ASC")
    suspend fun sectionsOf(courseId: Long): List<SectionEntity>

    @Insert
    suspend fun insertCourse(c: CourseEntity): Long

    @Update
    suspend fun updateCourse(c: CourseEntity)

    @Insert
    suspend fun insertSections(list: List<SectionEntity>)

    @Query("DELETE FROM course_section WHERE courseId = :courseId")
    suspend fun deleteSections(courseId: Long)

    @Query("DELETE FROM course WHERE id = :courseId")
    suspend fun deleteCourse(courseId: Long)

    /** 重新拉教务课表：只清掉「来自教务」的课，本地手加的一门都不动 */
    @Query("DELETE FROM course WHERE accountId = :accountId AND isLocal = 0")
    suspend fun deleteRemoteCourses(accountId: Long)

    @Query("SELECT id FROM course WHERE accountId = :accountId AND isLocal = 0")
    suspend fun remoteCourseIds(accountId: Long): List<Long>

    @Transaction
    suspend fun replaceRemote(accountId: Long, courses: List<CourseEntity>, sections: List<SectionEntity>) {
        val oldIds = remoteCourseIds(accountId)
        for (id in oldIds) deleteSections(id)
        deleteRemoteCourses(accountId)
        for (c in courses) {
            val newId = insertCourse(c)
            val mine = sections.filter { it.courseId == c.id }.map { it.copy(id = 0, courseId = newId, accountId = accountId) }
            if (mine.isNotEmpty()) insertSections(mine)
        }
    }

    /** 课表页打开时要一次性拿全（课程 + 每段的安排） */
    @Transaction
    suspend fun bundle(accountId: Long): Pair<List<CourseEntity>, List<SectionEntity>> =
        courses(accountId) to sections(accountId)

    @Query("DELETE FROM course WHERE accountId = :accountId")
    suspend fun deleteCourses(accountId: Long)

    @Query("DELETE FROM course_section WHERE accountId = :accountId")
    suspend fun deleteAllSections(accountId: Long)

    /**
     * 删账号时把它的课表连分段一起清干净（新增）。
     *
     * **分段必须先删**：这两张表之间没有外键（[com.haut.assistant.data.db.AppDb] 故意不配
     * CASCADE，见那里的 KDoc），先删课再删分段的话，中途任何一次失败留下的都是
     * 「课没了、分段还在」的孤儿残局。顺序反过来只会在同一瞬间留下「分段没了、课还在」，
     * 而那只表现为课程暂时没有时间 —— 轻得多。
     */
    @Transaction
    suspend fun purgeAccount(accountId: Long) {
        deleteAllSections(accountId)
        deleteCourses(accountId)
    }
}

@Dao
interface GradeDao {
    @Query("SELECT * FROM grade WHERE accountId = :accountId ORDER BY xnm DESC, xqm DESC, kch ASC")
    fun observeAll(accountId: Long): Flow<List<GradeEntity>>

    @Query("SELECT * FROM grade WHERE accountId = :accountId ORDER BY xnm DESC, xqm DESC, kch ASC")
    suspend fun all(accountId: Long): List<GradeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(list: List<GradeEntity>)

    @Query("DELETE FROM grade WHERE accountId = :accountId AND xnm = :xnm AND xqm = :xqm")
    suspend fun clearTerm(accountId: Long, xnm: String, xqm: String)

    @Query("UPDATE grade SET mark = :mark WHERE accountId = :accountId AND kch = :kch AND xnm = :xnm AND xqm = :xqm")
    suspend fun setMark(accountId: Long, kch: String, xnm: String, xqm: String, mark: String)

    @Query("DELETE FROM grade WHERE accountId = :accountId")
    suspend fun clearAccount(accountId: Long)
}

@Dao
interface InfoPageDao {
    @Query("SELECT * FROM info_page WHERE accountId = :accountId ORDER BY pageKey ASC")
    fun observeAll(accountId: Long): Flow<List<InfoPageEntity>>

    /** 新增（原文件只有 Flow 版），给一次性读取用 */
    @Query("SELECT * FROM info_page WHERE accountId = :accountId ORDER BY pageKey ASC")
    suspend fun all(accountId: Long): List<InfoPageEntity>

    @Query("SELECT * FROM info_page WHERE accountId = :accountId AND pageKey = :key")
    suspend fun byKey(accountId: Long, key: String): InfoPageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: InfoPageEntity)

    @Query("DELETE FROM info_page WHERE accountId = :accountId")
    suspend fun clearAccount(accountId: Long)
}

@Dao
interface GrabDao {
    @Query("SELECT * FROM grab_task WHERE accountId = :accountId ORDER BY createdAt DESC")
    fun observeTasks(accountId: Long): Flow<List<GrabTaskEntity>>

    @Query("SELECT * FROM grab_task WHERE accountId = :accountId ORDER BY createdAt DESC")
    suspend fun tasks(accountId: Long): List<GrabTaskEntity>

    @Query("SELECT * FROM grab_task WHERE id = :id")
    suspend fun task(id: Long): GrabTaskEntity?

    /**
     * 「还有几个任务在跑」用的**任务级**视图。`grab_task.status` 是多账号场景下的
     * **汇总值**，所以这里 `status IN ('RUNNING','PENDING')` 的意思是
     * 「这个任务下还有账号在抢」；`ui/MoreScreen.kt` 的 `isTaskActive` 与这一段逐字一致。
     *
     * 引擎**不要**用它：它一个任务只返回一行，多账号下必然漏账号（见 [activeLinks]）。
     */
    @Query("SELECT * FROM grab_task WHERE status IN ('RUNNING','PENDING')")
    suspend fun activeTasks(): List<GrabTaskEntity>

    /**
     * 还在跑的「**任务 × 账号**」关联行 —— 引擎每一轮就看这一份（多账号抢同一门课）。
     *
     * ## 判据是关联行自己的状态，不是任务的总状态
     * `grab_task.status` 现在只是一个**汇总显示值**（由 `GrabDecision.rollupStatus`
     * 从各账号的状态算出来，见 `data/repo/GrabRepo.kt` 的 `rollUp`）。
     * 拿它当判据会漏：一门课上「甲选上了、乙还在试」时汇总值是终态或含糊值，
     * 整条任务就会被漏掉，乙的抢课在一轮之后无声无息地停了。
     * 所以这里只认 `grab_task_account.enabled` 与 `grab_task_account.status`。
     *
     * `enabled = 1` 是硬条件：用户在任务列表里关掉的账号**一秒钟都不许碰**。
     *
     * ## 为什么两处都是 `INNER JOIN`
     * 账号没了的关联行直接不返回 —— 没有账号就没有会话，本来也抢不了；
     * 换成 `LEFT JOIN` 就会把 `NULL` 塞进 `accStudentNo` 这种非空 String，
     * 那是「编译期没事、运行期字段是 null」的那类问题，不值得为它省一次 join。
     *
     * 每一列都显式取别名（`t.status AS taskStatus`）：两张表有同名列，
     * 靠位置或者靠 `@Embedded` 去猜，猜错的表现是把账号的进度写到任务上。
     */
    @Query(
        "SELECT t.id AS taskId, a.accountId AS accountId, t.jxbId AS jxbId, " +
            "t.courseName AS courseName, t.teacher AS teacher, t.timeText AS timeText, " +
            "t.intervalMs AS intervalMs, t.maxAttempts AS maxAttempts, t.status AS taskStatus, " +
            "t.createdAt AS createdAt, t.updatedAt AS taskUpdatedAt, " +
            "a.enabled AS linkEnabled, a.status AS linkStatus, a.attempts AS linkAttempts, " +
            "a.lastMessage AS linkLastMessage, a.nextAt AS linkNextAt, " +
            "ac.studentNo AS accStudentNo, ac.realName AS accRealName, " +
            "ac.displayName AS accDisplayName " +
            "FROM grab_task t " +
            "INNER JOIN grab_task_account a ON a.taskId = t.id " +
            "INNER JOIN account ac ON ac.id = a.accountId " +
            "WHERE a.enabled = 1 AND a.status IN ('RUNNING','PENDING')"
    )
    suspend fun activeLinks(): List<ActiveGrabRow>

    /** 一个任务下**所有账号**的关联行（含被关掉的）。引擎判定队列、界面画每一行都要用。 */
    @Query("SELECT * FROM grab_task_account WHERE taskId = :taskId ORDER BY accountId ASC")
    suspend fun links(taskId: Long): List<GrabTaskAccountEntity>

    /**
     * 某账号**名下任务**的全部关联行（含被关掉的），连账号一起查回来。
     *
     * 抢课任务页是按当前账号列出任务的，但一个任务下可能挂着好几个账号；
     * 只按 `accountId = :accountId` 去查关联行，页面上就只看得到当前账号自己那一行，
     * 用户没法知道这门课还有谁在抢、也没法把别人关掉 —— 而「按账号开关」正是这一页要干的事。
     * 所以判据是「任务的归属」（`grab_task.accountId`），不是「关联行的账号」。
     *
     * 与 [activeLinks] 的三点不同，都是有意的：
     *   - **不过滤** `enabled` / `status`：关掉的、暂停的、已经出结果的都要画出来，
     *     否则用户关掉一个账号之后它那一行就消失了，再也没法打开；
     *   - 账号学号/姓名一起查回来（界面要写「哪个账号」），所以 join 了 `account`；
     *   - 是 Flow：用户在别处改了状态，这一页要自己刷。
     */
    @Query(
        "SELECT t.id AS taskId, a.accountId AS accountId, t.jxbId AS jxbId, " +
            "t.courseName AS courseName, t.teacher AS teacher, t.timeText AS timeText, " +
            "t.intervalMs AS intervalMs, t.maxAttempts AS maxAttempts, t.status AS taskStatus, " +
            "t.createdAt AS createdAt, t.updatedAt AS taskUpdatedAt, " +
            "a.enabled AS linkEnabled, a.status AS linkStatus, a.attempts AS linkAttempts, " +
            "a.lastMessage AS linkLastMessage, a.nextAt AS linkNextAt, " +
            "ac.studentNo AS accStudentNo, ac.realName AS accRealName, " +
            "ac.displayName AS accDisplayName " +
            "FROM grab_task t " +
            "INNER JOIN grab_task_account a ON a.taskId = t.id " +
            "INNER JOIN account ac ON ac.id = a.accountId " +
            "WHERE t.accountId = :accountId ORDER BY a.taskId ASC, a.accountId ASC"
    )
    fun observeLinkRows(accountId: Long): Flow<List<ActiveGrabRow>>

    @Query("SELECT * FROM grab_task_account WHERE taskId = :taskId AND accountId = :accountId")
    suspend fun link(taskId: Long, accountId: Long): GrabTaskAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLink(l: GrabTaskAccountEntity)

    @Query("UPDATE grab_task_account SET enabled = :enabled WHERE taskId = :taskId AND accountId = :accountId")
    suspend fun setLinkEnabled(taskId: Long, accountId: Long, enabled: Boolean)

    @Query("UPDATE grab_task_account SET status = :status WHERE taskId = :taskId AND accountId = :accountId")
    suspend fun setLinkStatus(taskId: Long, accountId: Long, status: String)

    @Query("UPDATE grab_task_account SET lastMessage = :message WHERE taskId = :taskId AND accountId = :accountId")
    suspend fun setLinkMessage(taskId: Long, accountId: Long, message: String)

    /** 这个账号又试了一次：次数 +1 并把「第 N 次」写进去，一次 UPDATE 完成，免得读到别人写了一半的状态。 */
    @Query(
        "UPDATE grab_task_account SET attempts = attempts + 1, lastMessage = :message " +
            "WHERE taskId = :taskId AND accountId = :accountId"
    )
    suspend fun bumpLinkAttempt(taskId: Long, accountId: Long, message: String)

    @Query("UPDATE grab_task_account SET nextAt = :nextAt WHERE taskId = :taskId AND accountId = :accountId")
    suspend fun setLinkNextAt(taskId: Long, accountId: Long, nextAt: Long)

    /**
     * 任务级的暂停 / 恢复：**所有开着**的账号一起改（`enabled = 1`）。
     * 关掉的账号不跟着动 —— 用户关掉它就是不想让它再抢，暂停一下再恢复不该把它偷偷打开。
     */
    @Query("UPDATE grab_task_account SET status = :status, lastMessage = :message WHERE taskId = :taskId AND enabled = 1")
    suspend fun setStatusOfLinks(taskId: Long, status: String, message: String)

    /**
     * 自动接抢轮到下一门了：只把这**一个账号**的那一行叫醒，并把 `nextAt` 清零。
     * 清零是必须的：上一门是「抢到了」才轮到下一门，那一刻很可能刚写完一个很大的
     * `nextAt`，不清零就要白等一整个间隔（最长几分钟）才开始抢下一门。
     */
    @Query(
        "UPDATE grab_task_account SET status = :status, lastMessage = :message, nextAt = 0 " +
            "WHERE taskId = :taskId AND accountId = :accountId"
    )
    suspend fun promoteLink(taskId: Long, accountId: Long, status: String, message: String)

    /**
     * 某个账号抢到了某一门，它后面排的那几门就不用抢了：把**这个账号**的关联行改成取消。
     * `status NOT IN ('SUCCESS','FAILED','CANCELLED')` 是挡板：不许把已经拿到的成功
     * 覆盖成「取消」（那个账号真真切切抢到过，通知也发过了）。
     */
    @Query(
        "UPDATE grab_task_account SET status = :status, lastMessage = :message " +
            "WHERE taskId = :taskId AND accountId = :accountId AND status NOT IN ('SUCCESS','FAILED','CANCELLED')"
    )
    suspend fun cancelLinkIfOpen(taskId: Long, accountId: Long, status: String, message: String)

    @Query("DELETE FROM grab_task_account WHERE taskId = :taskId")
    suspend fun deleteLinks(taskId: Long)

    @Query("DELETE FROM grab_task_account WHERE accountId = :accountId")
    suspend fun deleteLinksOfAccount(accountId: Long)

    @Query(
        "DELETE FROM grab_task_account WHERE taskId IN " +
            "(SELECT id FROM grab_task WHERE accountId = :accountId AND status IN ('SUCCESS','FAILED','CANCELLED'))"
    )
    suspend fun deleteLinksOfFinishedTasks(accountId: Long)

    @Insert
    suspend fun insertTask(t: GrabTaskEntity): Long

    @Update
    suspend fun updateTask(t: GrabTaskEntity)

    @Query("DELETE FROM grab_task WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("UPDATE grab_task SET status = :status, updatedAt = :at WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, at: Long)

    @Query("SELECT * FROM grab_log WHERE taskId = :taskId ORDER BY at DESC LIMIT :limit")
    suspend fun logs(taskId: Long, limit: Int = 200): List<GrabLogEntity>

    /**
     * 多个任务的日志一次取回（新增）。`IN (:taskIds)` 是 Room 支持的可变参数绑定；
     * 列表为空**不要**调这里 —— Room 会生成 `IN ()` 并报语法错，调用方先挡空。
     * `LIMIT` 是**这批任务合计**的上限（SQL 的 LIMIT 不分分组），
     * 所以调用方拿到后按 taskId 分组时，个别任务可能一条都没有。
     */
    @Query("SELECT * FROM grab_log WHERE taskId IN (:taskIds) ORDER BY at DESC LIMIT :limit")
    suspend fun logsFor(taskIds: List<Long>, limit: Int = 50): List<GrabLogEntity>

    @Insert
    suspend fun insertLog(l: GrabLogEntity)

    @Query("DELETE FROM grab_log WHERE taskId = :taskId")
    suspend fun clearLogs(taskId: Long)

    @Query("SELECT * FROM grab_task WHERE accountId = :accountId AND status IN ('SUCCESS','FAILED','CANCELLED') ORDER BY updatedAt DESC")
    suspend fun finished(accountId: Long): List<GrabTaskEntity>

    @Query("DELETE FROM grab_task WHERE accountId = :accountId AND status IN ('SUCCESS','FAILED','CANCELLED')")
    suspend fun clearFinished(accountId: Long)

    @Query("DELETE FROM grab_task WHERE accountId = :accountId")
    suspend fun deleteTasks(accountId: Long)

    /**
     * 删某个账号名下全部任务的日志。用子查询而不是先取 id 列表再 `IN (...)`：
     * 后者在「这个账号一个任务都没有」时会生成 `IN ()`（Room 的 `IN` 绑空列表是语法错，
     * 见 [logsFor] 的 KDoc），子查询形态天然没这个问题。
     */
    @Query("DELETE FROM grab_log WHERE taskId IN (SELECT id FROM grab_task WHERE accountId = :accountId)")
    suspend fun deleteLogsOfAccount(accountId: Long)

    /**
     * 账号注销 / 删除时的本机清理。顺序有讲究：`deleteLogsOfAccount` 用的是子查询，
     * 要靠 `grab_task` 的行才能定位到日志，所以必须排在 [deleteTasks] 前面；
     * 关联行（`grab_task_account`）也要一起删 —— 留着它会让别的账号的任务下
     * 永远挂着一个「已经不在本机的账号」，那行状态再也不会变。
     */
    @Transaction
    suspend fun purgeAccount(accountId: Long) {
        deleteLogsOfAccount(accountId)
        deleteLinksOfAccount(accountId)
        deleteTasks(accountId)
    }
}

/**
 * 校历（事件 + 拉取时刻）。两件事写在同一张 DAO 里，因为它们必须一起变：
 * 「有事件、没有时刻」或反过来都对应不到界面上的任何一句话。
 */
@Dao
interface CalendarDao {

    @Query("SELECT * FROM calendar_event WHERE accountId = :accountId ORDER BY startDate ASC, endDate ASC, name ASC")
    fun observeEvents(accountId: Long): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_event WHERE accountId = :accountId ORDER BY startDate ASC, endDate ASC, name ASC")
    suspend fun events(accountId: Long): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(list: List<CalendarEventEntity>)

    @Query("DELETE FROM calendar_event WHERE accountId = :accountId")
    suspend fun clearEvents(accountId: Long)

    /** 没记录时回 null（**不是** 0：0 表示「有记录但时刻是 0」） */
    @Query("SELECT * FROM calendar_fetch WHERE accountId = :accountId")
    suspend fun fetchAt(accountId: Long): CalendarFetchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setFetchAt(e: CalendarFetchEntity)

    @Query("DELETE FROM calendar_fetch WHERE accountId = :accountId")
    suspend fun clearFetchAt(accountId: Long)

    /**
     * 整份替换。调用的前提是「这次从教务拉到了完整的一份校历」——
     * 所以先清后插，而不是合并；中途失败也只会剩下一份空表，不会新旧混在一起。
     * 传空列表同样要把拉取时刻写下去，那次「已经拉过、只是没有事件」的事实要留住。
     */
    @Transaction
    suspend fun replace(accountId: Long, events: List<CalendarEventEntity>, at: Long) {
        clearEvents(accountId)
        if (events.isNotEmpty()) insertEvents(events)
        setFetchAt(CalendarFetchEntity(accountId = accountId, at = at))
    }

    @Transaction
    suspend fun purgeAccount(accountId: Long) {
        clearEvents(accountId)
        clearFetchAt(accountId)
    }
}


@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedule_event WHERE accountId = :accountId ORDER BY day ASC, startPeriod ASC, id ASC")
    fun observeSchedules(accountId: Long): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedule_event WHERE id = :id AND accountId = :accountId")
    suspend fun schedule(accountId: Long, id: Long): ScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(e: ScheduleEntity): Long

    @Query("DELETE FROM schedule_event WHERE id = :id AND accountId = :accountId")
    suspend fun deleteSchedule(accountId: Long, id: Long): Int
}
