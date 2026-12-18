package com.haut.assistant.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 全应用唯一的数据库。
 *
 * ## 版本与迁移
 * `version = 3`（1 → 2 加了校历那两张表，2 → 3 加了多账号抢课的关联表
 * `grab_task_account`，两张都在下面手写）。
 * 这里**没有**用 `fallbackToDestructiveMigration()`，以后也一样不许用：
 * 用户的课表与成绩标记是手工改过的，掉一次找不回来。
 *
 * `exportSchema = false`（本工程不带 `app/schemas` 目录），所以手写 Migration 的建表语句
 * 必须与 Room 期望的 schema **逐列对上**（列名、类型、NOT NULL、主键顺序）。
 * Room 打开库之后会跑一次 `validateMigration`，任何一处对不上都会在真机上直接崩
 * （报 `Migration didn't properly handle …`），而不是悄悄放过 —— 这也是它值得信任的地方。
 */
@Database(
    entities = [
        AccountEntity::class,
        CourseEntity::class,
        SectionEntity::class,
        GradeEntity::class,
        InfoPageEntity::class,
        GrabTaskEntity::class,
        GrabTaskAccountEntity::class,
        GrabLogEntity::class,
        CalendarEventEntity::class,
        CalendarFetchEntity::class,
        ScheduleEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {

    abstract fun accountDao(): AccountDao
    abstract fun courseDao(): CourseDao
    abstract fun gradeDao(): GradeDao
    abstract fun infoPageDao(): InfoPageDao
    abstract fun grabDao(): GrabDao
    abstract fun calendarDao(): CalendarDao
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        private const val NAME = "gongda.db"

        /**
         * 1 → 2：加校历事件表与「这份校历是什么时候拉的」那张一行表。
         *
         * 两句 `CREATE TABLE` 里的列顺序、类型、`NOT NULL` 与主键顺序都是照
         * [CalendarEventEntity] / [CalendarFetchEntity] 手写的，改实体必须回来改这里
         * （或者干脆把两个版本都写进 `app/schemas` 让 Room 帮忙生成）。
         *
         * 老用户升级时这两张表是空的，界面会走「校历还没拉到」那一支，不会假装有数据。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `calendar_event` (" +
                        "`accountId` INTEGER NOT NULL, " +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`startDate` TEXT NOT NULL, " +
                        "`endDate` TEXT NOT NULL, " +
                        "PRIMARY KEY(`accountId`, `id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `calendar_fetch` (" +
                        "`accountId` INTEGER NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`accountId`))"
                )
            }
        }

        /**
         * 2 → 3：加多账号抢课的关联表 `grab_task_account`。
         *
         * 三句 SQL 的**原文都放在 [GrabTaskAccountEntity] 旁边**（[GRAB_TASK_ACCOUNT_SQL] /
         * [GRAB_TASK_ACCOUNT_INDEX_SQL] / [GRAB_TASK_ACCOUNT_BACKFILL_SQL]），
         * 为的是让单测能拿同一份原文去跟实体的字段列表对一遍 —— 手写迁移最怕的就是
         * 「改了实体忘了改迁移」，那种错只有真机升级时才炸。
         *
         * 第三句是**回填**：老库里一个任务只有 `grab_task.accountId` 一个账号、也还没有
         * 关联行，所以给每一个老任务补一条 `enabled = 1` 的记录，`status` / `attempts` /
         * `lastMessage` 照搬（老任务升级完接着跑，进度不丢），`nextAt = 0`（下一轮立刻可打）。
         * 回填漏了 / 只回填了一部分，用户看到的就是「任务还在、就是不动了」。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(GRAB_TASK_ACCOUNT_SQL)
                db.execSQL(GRAB_TASK_ACCOUNT_INDEX_SQL)
                db.execSQL(GRAB_TASK_ACCOUNT_BACKFILL_SQL)
            }
        }

        /** 3 → 4：加用户日程表 `schedule_event`。 */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schedule_event` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`accountId` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`day` INTEGER NOT NULL, " +
                        "`startPeriod` INTEGER NOT NULL, " +
                        "`endPeriod` INTEGER NOT NULL, " +
                        "`weeks` TEXT NOT NULL, " +
                        "`place` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL)"
                )
            }
        }

        /** 4 → 5：用户日程支持自定义起止时间。 */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `schedule_event` ADD COLUMN `startTime` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `schedule_event` ADD COLUMN `endTime` TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var instance: AppDb? = null

        fun get(ctx: Context): AppDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
                .also { instance = it }
        }
    }
}
