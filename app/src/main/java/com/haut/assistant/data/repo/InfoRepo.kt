package com.haut.assistant.data.repo

import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.db.InfoPageEntity
import com.haut.assistant.data.model.InfoPage
import kotlinx.coroutines.flow.Flow

/**
 * 教务信息页面的缓存：学业预警、旷课预警、公选课学分、个人信息…都是它。
 *
 * 定位与成绩一样：**这是缓存，不是真相**。页面的表头每学期都可能变
 * （所以行数据用 JSON 存），我们能保证的只是「上次打开时教务是这么写的」。
 */
class InfoRepo(private val db: AppDb) {

    private val dao = db.infoPageDao()

    fun observeAll(accountId: Long): Flow<List<InfoPageEntity>> = dao.observeAll(accountId)

    /** 一次性读全部（领域模型）。新增的 DAO suspend 查询，见 Daos.kt 的 InfoPageDao。 */
    suspend fun all(accountId: Long): List<InfoPage> = dao.all(accountId).map { Mappers.infoPage(it) }

    suspend fun allEntities(accountId: Long): List<InfoPageEntity> = dao.all(accountId)

    /** @return 没缓存过回 null；调用方据此决定要不要去教务拉 */
    suspend fun byKey(accountId: Long, key: String): InfoPage? =
        dao.byKey(accountId, key)?.let { Mappers.infoPage(it) }

    suspend fun byKeyEntity(accountId: Long, key: String): InfoPageEntity? = dao.byKey(accountId, key)

    /** 覆盖写一条。`pageKey` 是主键的一部分，认不出的页面应当由抓取层拒绝，不在这里兜。 */
    suspend fun save(page: InfoPage, accountId: Long) {
        dao.upsert(Mappers.infoPageEntity(page, accountId))
    }

    /** 整批覆盖写（一次抓取通常拿到好几页）。空列表直接返回，不发无谓的写事务。 */
    suspend fun saveAll(pages: List<InfoPage>, accountId: Long) {
        if (pages.isEmpty()) return
        for (p in pages) dao.upsert(Mappers.infoPageEntity(p, accountId))
    }

    suspend fun clearAccount(accountId: Long) = dao.clearAccount(accountId)
}
