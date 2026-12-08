package com.haut.assistant.run

import android.content.Context
import java.io.File

/**
 * 「有一条没跑完的任务」的本地存档（2026-11-20）。
 *
 * ## 为什么需要它
 * 刷跑要点提交、按真实节奏等十来分钟，**这期间切走 App、锁屏、被系统回收都可能发生**。
 * 一旦被杀，用户回到这一页什么痕迹都没有 —— 不知道刚才那条还挂在服务端，
 * 也不知道自己白等了多久。
 *
 * 以前只有一个「自动作废上一次未完成记录」的兜底（起跑时查服务端），
 * 但那是**事后**的，用户当时看不到任何东西。
 *
 * ## 存什么、什么时候清
 * - **存**：`startSun` 拿到 `runRecordCode` 之后（那一刻服务端已经有这条记录了）；
 * - **清**：提交成功、或者用户点「作废」、或者确认已完成后。
 *
 * 存的是**服务端那条记录的编号**，不是本地进度 —— 进度在服务端那边，本地记了也没用。
 *
 * ## 为什么不用 SharedPreferences
 * 就一条记录、几个字段，用文件更直白（`cat` 一下就能看），也不会和别的偏好混在一起。
 */
object RunTaskStore {

    /** 一条未完成的任务。 */
    data class Task(
        /** 服务端给的记录编号（真正有用的那个）。 */
        val runRecordCode: String,
        /** 起跑时刻（毫秒）。 */
        val startedAtMs: Long,
        /** 目标距离（米）。 */
        val targetM: Double,
        /** 一句话备注（比如「自由跑 2005 米」）。 */
        val note: String = ""
    )

    private const val FILE_NAME = "run_task.json"

    /** 最多算「多久以前」：超过 6 小时的任务不再提示（服务端那边基本也判废了）。 */
    private const val STALE_MS = 6L * 60 * 60 * 1000

    private fun fileOf(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    /** 存一条。写失败不抛（这不该让跑步失败）。 */
    fun save(ctx: Context, task: Task) {
        runCatching {
            val o = org.json.JSONObject().apply {
                put("code", task.runRecordCode)
                put("at", task.startedAtMs)
                put("target", task.targetM)
                put("note", task.note)
            }
            fileOf(ctx).writeText(o.toString())
        }
    }

    /**
     * 读出来（新的在前，只有一条）。
     *
     * **过期的直接删掉**：6 小时以前的记录服务端多半已经判废，
     * 还挂着一条「继续」按钮只会让人点了更困惑。
     */
    fun load(ctx: Context, nowMs: Long = System.currentTimeMillis()): Task? {
        val f = fileOf(ctx)
        if (!f.isFile) return null
        val t = runCatching {
            val o = org.json.JSONObject(f.readText())
            val code = o.optString("code")
            val at = o.optLong("at", 0L)
            if (code.isBlank() || at <= 0L) null
            else Task(
                runRecordCode = code,
                startedAtMs = at,
                targetM = o.optDouble("target", 0.0),
                note = o.optString("note")
            )
        }.getOrNull()
        if (t == null) {
            clear(ctx)
            return null
        }
        if (nowMs - t.startedAtMs > STALE_MS) {
            clear(ctx)
            return null
        }
        return t
    }

    /** 清掉（提交成功 / 主动作废 / 过期）。 */
    fun clear(ctx: Context) {
        runCatching { fileOf(ctx).delete() }
    }

    /** 「5 分钟前」这种人话，给界面用。 */
    fun ageText(task: Task, nowMs: Long = System.currentTimeMillis()): String {
        val min = ((nowMs - task.startedAtMs) / 60000L).coerceAtLeast(0L)
        return when {
            min < 1 -> "刚刚起跑"
            min < 60 -> min.toString() + " 分钟前起跑"
            else -> (min / 60).toString() + " 小时 " + (min % 60).toString() + " 分钟前起跑"
        }
    }
}
