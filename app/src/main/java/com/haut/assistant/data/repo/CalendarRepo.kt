package com.haut.assistant.data.repo

import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.db.CalendarEventEntity
import com.haut.assistant.data.db.CalendarFetchEntity
import com.haut.assistant.net.api.CalendarText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 校历的本机缓存（Room）。
 *
 * ## 为什么领域模型直接用 `CalendarText.Event`
 * 一般 repo 会把实体映射到 `data/model` 里的模型，这里没有另建一个：
 * [CalendarText] 是纯逻辑（只 import `java.time`，没有 Android、没有 OkHttp），
 * 它那个 `Event` 就是校历在这台机器上的唯一形态。再包一层只会多一处改名的地方，
 * 反而容易出现「解析出来的字段名与模型不一致」。
 *
 * ## 时间口径
 * 「有没有拉过」由 [fetchedAt] 为 null 表示，**不是**看事件列表是不是空：
 * 「上次拉到了、一条事件都没有」与「从来没拉过」在界面上是两句不同的话。
 */
class CalendarRepo(private val db: AppDb) {

    private val dao = db.calendarDao()

    /** 观察某个账号的校历（课表页要在网格上标事件，用 Flow 才能在自己刷新后立刻跟上） */
    fun observeEvents(accountId: Long): Flow<List<CalendarText.Event>> =
        dao.observeEvents(accountId).map { list -> list.map { toEvent(it) } }

    /** 一次性读某个账号缓存下来的校历 */
    suspend fun events(accountId: Long): List<CalendarText.Event> =
        if (accountId <= 0L) emptyList() else dao.events(accountId).map { toEvent(it) }

    /** @return null = 这个人从来没拉到过校历；返回的 Long 是拉取时刻 */
    suspend fun fetchedAt(accountId: Long): Long? =
        if (accountId <= 0L) null else dao.fetchAt(accountId)?.at

    /**
     * 整份替换：调用的前提是「这次刚从教务拉到了完整的一份校历」。
     * [events] 为空也要写下去，并且照样更新拉取时刻 —— 那次「拉过、只是没有事件」是真的。
     */
    suspend fun replace(accountId: Long, events: List<CalendarText.Event>, at: Long) {
        if (accountId <= 0L) return
        val rows = events.map { e ->
            CalendarEventEntity(
                accountId = accountId,
                id = e.id,
                name = e.name,
                startDate = e.start,
                endDate = e.end
            )
        }
        dao.replace(accountId, rows, at)
    }

    /**
     * 只更新「什么时候拉的」，不动事件。
     * 用在「这次拉到了，但解析出来是空的、而本机本来就有一份」这种收尾上 —— 目前没有调用点，
     * 留在这里是因为删掉它就得让调用方自己去拼 [CalendarFetchEntity]（那个类不该出现在 repo 之外）。
     */
    suspend fun touchFetchedAt(accountId: Long, at: Long) {
        if (accountId <= 0L) return
        dao.setFetchAt(CalendarFetchEntity(accountId = accountId, at = at))
    }

    /** 删账号时连校历一起清掉（与课表、成绩同一套规矩） */
    suspend fun purgeAccount(accountId: Long) = dao.purgeAccount(accountId)

    private fun toEvent(e: CalendarEventEntity) =
        CalendarText.Event(id = e.id, name = e.name, start = e.startDate, end = e.endDate)
}
