package com.haut.assistant.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 多账号。**同一个账号可以登录多次**，所以唯一键是 (school host + 学号)。
 * 密码不在这里 —— 密码用 Android Keystore 加密后单独存，
 * 见 data/crypto/CredentialVault.kt（Room 里只放一个引用键）。
 */
@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 学号 */
    val studentNo: String,
    /** 教务主机，如 jwglxt.haut.edu.cn；多学校时靠它区分 */
    val host: String = DEFAULT_HOST,
    /** 显示名，默认学号，用户可改 */
    val displayName: String = "",
    /** 学生姓名，登录后从教务回填 */
    val realName: String = "",
    /** 头像文件路径（教务照片或本地自定义） */
    val avatarPath: String = "",
    /** 加密后的凭据引用键 */
    val credentialKey: String = "",
    /** 上次成功登录时间 */
    val lastLoginAt: Long = 0L,
    /** 上次拉课表时间 */
    val lastSyncAt: Long = 0L,
    val createdAt: Long = 0L
) {
    val label: String get() = displayName.ifBlank { realName.ifBlank { studentNo } }

    companion object {
        const val DEFAULT_HOST = "jwglxt.haut.edu.cn"
    }
}

/**
 * 课程表。sections（某天某几节某几周）拆到 [SectionEntity]，
 * override 的五个字段在这张表里；不用 JSON 列，免得以后想「查所有开了提醒的课」还得全表扫。
 */
@Entity(
    tableName = "course",
    indices = [Index("accountId"), Index(value = ["accountId", "name", "semesterKey"], unique = false)]
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val name: String,
    val code: String = "",
    val teacher: String = "",
    val credit: String = "",
    /** "xnm@xqm"，空表示不属于任何学期（手工加的临时课） */
    val semesterKey: String = "",
    val isLocal: Boolean = false,
    // ---- 自定义时间覆盖（null = 跟随全局规则）----
    val customStart: String? = null,
    val customEnd: String? = null,
    val customDuration: Int? = null,
    val customBreakInCourse: Int? = null,
    val customBreakBetween: Int? = null,
    // ---- 提醒 ----
    val remindEnabled: Boolean = false,
    val remindMinutes: Int = 15,
    /** 0 = 按课程名哈希自动取色 */
    val colorOverride: Int = 0,
    val note: String = "",
    val updatedAt: Long = 0L
)

/** 课程的一段安排 */
@Entity(
    tableName = "course_section",
    indices = [Index("courseId"), Index("accountId")]
)
data class SectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val accountId: Long,
    /** 1..7 */
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: String = "",
    val periodsRaw: String = "",
    val room: String = "",
    val teacher: String = ""
)

/**
 * 成绩缓存。**只缓存，不当作真相** —— 用户点了刷新就以教务返回为准整体替换。
 *
 * @param marked 用户自己的标记（"争取保研" / "要重修" 这类），key 是课程代码
 */
@Entity(tableName = "grade", primaryKeys = ["accountId", "kch", "xnm", "xqm"])
data class GradeEntity(
    val accountId: Long,
    val kch: String,
    val xnm: String,
    val xqm: String,
    val kcmc: String = "",
    val xf: String = "",
    val cj: String = "",
    val jd: String = "",
    val xfjd: String = "",
    val kcxz: String = "",
    val kclb: String = "",
    val kslx: String = "",
    /** 明细成绩用 JSON 存（表头每学期都可能变，不适合建列） */
    val detailsJson: String = "",
    /** 学生自己的标记 */
    val mark: String = ""
)

/** 教务信息页面的缓存（学业预警 / 旷课预警 / 公选课学分 / 个人信息 …） */
@Entity(tableName = "info_page", primaryKeys = ["accountId", "pageKey"])
data class InfoPageEntity(
    val accountId: Long,
    val pageKey: String,
    val title: String = "",
    val path: String = "",
    val headersJson: String = "[]",
    val rowsJson: String = "[]",
    val paragraphsJson: String = "[]",
    val fetchedAt: Long = 0L
)

/**
 * 抢课任务。状态机在 grab/GrabTask.kt 里，这里只存状态。
 *
 * @param status PENDING / RUNNING / PAUSED / SUCCESS / FAILED / CANCELLED
 */
@Entity(tableName = "grab_task", indices = [Index("accountId")])
data class GrabTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    /** 待选课程的 jxb_id（教学班 id） */
    val jxbId: String = "",
    /** 课程名，只用于界面显示 */
    val courseName: String = "",
    val teacher: String = "",
    val timeText: String = "",
    val status: String = "PENDING",
    /** 轮询间隔（毫秒） */
    val intervalMs: Long = 3000L,
    /** 最大尝试次数，0 = 不限 */
    val maxAttempts: Int = 100,
    val attempts: Int = 0,
    /** 最近一条结果文字，直接显示给用户 */
    val lastMessage: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/**
 * `grab_task_account` 的建表语句。
 *
 * ## 为什么把 SQL 原文放在实体旁边，而不是只写在 [AppDb] 的迁移里
 * 本工程 `exportSchema = false`（不带 `app/schemas`），手写迁移的建表语句必须与实体
 * **逐列对齐**：列名、类型、`NOT NULL`、主键顺序差一处，真机升级时 Room 就会抛
 * 「Migration didn't properly handle …」直接把用户挡在门外。
 * 把这一份原文放在实体跟前，单测就能拿它跟实体的字段列表对一遍（见
 * `app/src/test/java/com/haut/assistant/grab/GrabAccountTest.kt`），
 * 改实体忘了改迁移会当场红，而不是等到真机上。
 */
const val GRAB_TASK_ACCOUNT_SQL =
    "CREATE TABLE IF NOT EXISTS `grab_task_account` (" +
        "`taskId` INTEGER NOT NULL, " +
        "`accountId` INTEGER NOT NULL, " +
        "`enabled` INTEGER NOT NULL, " +
        "`status` TEXT NOT NULL, " +
        "`attempts` INTEGER NOT NULL, " +
        "`lastMessage` TEXT NOT NULL, " +
        "`nextAt` INTEGER NOT NULL, " +
        "PRIMARY KEY(`taskId`, `accountId`))"

/** 账号那一列上的索引。名字必须是 Room 自己会生成的那一个（`index_<表>_<列>`），否则升级时会说索引对不上。 */
const val GRAB_TASK_ACCOUNT_INDEX_SQL =
    "CREATE INDEX IF NOT EXISTS `index_grab_task_account_accountId` ON `grab_task_account` (`accountId`)"

/**
 * 迁移时把老库里的任务**回填**成关联行。
 *
 * 老库（`version = 2` 及更早）只有「一个任务一个账号」，没有任何关联表；
 * 升级时给每一个老任务补一条 `enabled = 1` 的关联行，进度字段（status / attempts /
 * lastMessage）**照搬**，`nextAt = 0`（下一次轮询立刻可以打）。
 * 不回填的话老任务在 `version = 3` 里一条关联行都没有 ⇒ 引擎一行都取不到 ⇒
 * 用户升级完之后「任务还在、就是不动了」，而且界面上看不出任何原因。
 */
const val GRAB_TASK_ACCOUNT_BACKFILL_SQL =
    "INSERT OR IGNORE INTO `grab_task_account` " +
        "(`taskId`, `accountId`, `enabled`, `status`, `attempts`, `lastMessage`, `nextAt`) " +
        "SELECT `id`, `accountId`, 1, `status`, `attempts`, `lastMessage`, 0 FROM `grab_task`"

/**
 * 「一个任务 × 一个账号」的关联行：**多账号抢同一门课**。
 *
 * ## 为什么另起一张表，而不是给 [GrabTaskEntity] 加几列
 * 进度本来就是**按账号**分开的：同一门课下，甲账号可能已经选上、乙账号还在试。
 * 把这些塞进 `grab_task` 只能存下其中一个账号，另一个账号的进度当场就丢了 ——
 * 而用户恰恰要靠这两行区分「谁抢到了、谁还在试」。
 *
 * ## 为什么不干脆建 N 条任务
 * 那样同一门课在任务列表里会出现 N 行，用户看不出它们是同一门课；而且一门课的参数
 * （教学班号 / 间隔 / 次数 / 自动接抢计划）会在 N 行里各存一份，改一处就漏一处。
 * 任务仍然是「一门课一条」，账号只是它下面可以被逐个开关的参与者。
 *
 * ## 老任务怎么办
 * `grab_task.accountId` **保留**，它现在是这个任务的**主账号**：任务列表按它归属、
 * 队列计划那行日志也挂在它名下（见 `grab/GrabEngine.kt` 的 `queueSnapshot`）。
 * 老库升级时由 [GRAB_TASK_ACCOUNT_BACKFILL_SQL] 回填，所以老库一行都不用改就能接着跑。
 *
 * @param enabled 用户在任务列表里按账号开关。**关掉的账号引擎一秒钟都不许碰**。
 *   它与「暂停」不是一回事：暂停（`GrabTaskEntity.status`）让整条任务停下来，
 *   关掉只让这一个账号退出，别的账号照抢。
 * @param status PENDING / RUNNING / PAUSED / SUCCESS / FAILED / CANCELLED，
 *   取值与 `data/repo/GrabRepo.kt` 的 `GrabStatus` 是同一套（那边是唯一真相源）。
 * @param nextAt 这个账号下一次允许开抢的时刻（毫秒）。引擎每一轮写完就落盘，
 *   所以进程重启之后不会把刚等了一半的间隔从头再来一遍、也不会立刻重打一次教务。
 */
@Entity(
    tableName = "grab_task_account",
    primaryKeys = ["taskId", "accountId"],
    indices = [Index("accountId")]
)
data class GrabTaskAccountEntity(
    val taskId: Long,
    val accountId: Long,
    val enabled: Boolean = true,
    val status: String = "PENDING",
    val attempts: Int = 0,
    val lastMessage: String = "",
    val nextAt: Long = 0L
)

/**
 * `grab_task ⋈ grab_task_account ⋈ account` 的一行：引擎每一轮真正要看的东西。
 *
 * ## 为什么查成一个平表，而不是 `@Embedded` 两个实体
 * 两个实体里有同名的列（`accountId` / `status` / `attempts` / `lastMessage`），
 * 靠前缀去映射当然能做，但映射错一格的表现是**把账号的进度写到任务上**，
 * 而且只有真机跑起来才看得出来。这里把每一列都显式取别名，谁对应谁一眼可见。
 *
 * 账号三列（学号 / 姓名 / 显示名）一起取回来是为了**日志与通知里的账号标识**：
 * 引擎每打一次教务都要写一句「账号「某某」：……」，为了拼这一句再去查一次账号表
 * 属于白跑一趟，而且那一趟还可能在账号被删掉的瞬间返回 null。
 * 所以查询用的是 `INNER JOIN account`：账号没了的关联行直接不返回 ——
 * 没有账号就没有会话，本来也抢不了。
 */
data class ActiveGrabRow(
    val taskId: Long,
    val accountId: Long,
    val jxbId: String,
    val courseName: String,
    val teacher: String,
    val timeText: String,
    val intervalMs: Long,
    val maxAttempts: Int,
    val taskStatus: String,
    val createdAt: Long,
    val taskUpdatedAt: Long,
    val linkEnabled: Boolean,
    val linkStatus: String,
    val linkAttempts: Int,
    val linkLastMessage: String,
    val linkNextAt: Long,
    val accStudentNo: String,
    val accRealName: String,
    val accDisplayName: String
) {
    /**
     * 还原成任务实体，供 `GrabApi` 那一段复用老代码（教学班号 / 课程名 / 教师 / 时间）。
     *
     * `attempts` 与 `lastMessage` 取的是**关联行**的值：引擎关心的就是「这个账号试了几次」，
     * 任务级那两个字段只是给界面看的汇总。
     */
    fun toTaskEntity(): GrabTaskEntity = GrabTaskEntity(
        id = taskId,
        accountId = accountId,
        jxbId = jxbId,
        courseName = courseName,
        teacher = teacher,
        timeText = timeText,
        status = taskStatus,
        intervalMs = intervalMs,
        maxAttempts = maxAttempts,
        attempts = linkAttempts,
        lastMessage = linkLastMessage,
        createdAt = createdAt,
        updatedAt = taskUpdatedAt
    )
}

/**
 * 抢课任务的过程记录。任务列表里展开即可看，也是排查「为什么一直失败」的唯一线索。
 */
@Entity(tableName = "grab_log", indices = [Index("taskId")])
data class GrabLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val at: Long,
    /** INFO / SUCCESS / CONFLICT / ERROR */
    val level: String = "INFO",
    val message: String = ""
)

/**
 * 校历事件。来源是教务首页区域五（备选区域六）那段 HTML 里隐藏字段 `rcStr` 的值，
 * 解析在 `net/api/CalendarText.kt`，这里只存结果。
 *
 * ## 为什么进 Room，而不是像会话那样塞偏好
 * 校历要**跟着课表一起看**：课表页要在对应那几天上标出「考试周」「运动会」这类事件名，
 * 两个页面读的是同一份数据、还要能按账号一次清干净。偏好里存一长串编码在这种用法下
 * 迟早会出现「校历页看得到、课表页看不到」。
 *
 * ## 复合主键为什么是 (账号, 事件 id)
 * 事件 id 是教务自己给的、在一份校历里唯一；加上账号之后，一台手机上两个同学
 * （帮同学代抢是常见用法）的校历不会互相顶掉。
 *
 * 列名用 `startDate` / `endDate` 而不是 `start` / `end`：`END` 是 SQL 关键字，
 * 让列名跟它撞上纯属自找麻烦（Room 生成的建表语句会给它加反引号，但手写 Migration 时容易忘）。
 */
@Entity(tableName = "calendar_event", primaryKeys = ["accountId", "id"])
data class CalendarEventEntity(
    val accountId: Long,
    val id: String,
    val name: String = "",
    /** 开始日期，`yyyy-MM-dd`（[com.haut.assistant.net.api.CalendarText] 已经规范化过） */
    val startDate: String = "",
    /** 结束日期，含当天 */
    val endDate: String = ""
)

/**
 * 校历的拉取时刻（每个账号一行）。
 *
 * ## 为什么要单独一张表
 * 「上次拉到了、但一条事件都没有」与「从来没拉过」在界面上是两句不同的话
 * （见 `ui/CalendarScreenText.kt` 的 `NO_EVENT_AT_ALL` 与 `NOT_LOADED_*`）。
 * 光看 [CalendarEventEntity] 有没有行区分不出这两种情况，所以另记一行时刻。
 */
@Entity(tableName = "calendar_fetch")
data class CalendarFetchEntity(
    @PrimaryKey val accountId: Long,
    val at: Long = 0L
)


/**
 * 用户自己加的日程（不是课程）。
 * 按账号保存，按周次重复；在课表里占住某一天的若干节。
 */
@Entity(tableName = "schedule_event")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long = 0,
    val title: String = "",
    /** 1 = 周一 … 7 = 周日 */
    val day: Int = 1,
    val startPeriod: Int = 1,
    val endPeriod: Int = 1,
    /** 周次写法与课程一致，例如 1-16、1-8,10-16、1-16周(单) */
    val weeks: String = "1-20",
    val place: String = "",
    val note: String = "",
    /** 自定义开始时间，HH:mm；为空时按节次规则显示。 */
    val startTime: String = "",
    /** 自定义结束时间，HH:mm；为空时按节次规则显示。 */
    val endTime: String = ""
)
