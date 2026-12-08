package com.haut.assistant.venue

/**
 * 场馆预设与分享链接解析（2026-12-08）。
 *
 * 为什么要有这一层：`itemId` 是超星后台给每个场馆编的号，**用户手里的分享链接里就带着它**，
 * 但号会变（学校重开一个馆、后台重建一次，号就换了）。所以：
 *
 * - 两个常去的馆先写死成预设，点一下就切过去（乒乓球馆 / 羽毛球馆，与用户给的两个链接一致）；
 * - 号变了或还有第三个馆，把分享链接粘进来就能认出来，不用改代码、不用发新版。
 *
 * 认不出来一律回 null，**不猜**、不拿默认号顶替 —— 猜错号会照着别人的场地提交。
 */
object VenuePreset {

    data class Preset(
        /** 界面上显示的名字 */
        val name: String,
        val itemId: Long,
        /** 场馆应用 id（分享链接里 `reserveId` 那一段），没带就用默认 */
        val reserveId: Long = VenueApi.DEFAULT_RESERVE_ID,
        /** `reserveId` 的加密串，接口要它 */
        val reserveIdEnc: String = VenueApi.DEFAULT_RESERVE_ID_ENC,
        val fidEnc: String = VenueApi.DEFAULT_FID_ENC
    ) {
        val known: Boolean get() = itemId > 0
    }

    const val ITEM_PINGPONG = 17463L
    const val ITEM_BADMINTON = 17464L

    /** 顺序就是界面上的顺序：乒乓球馆在前，羽毛球馆在后。 */
    val LIST: List<Preset> = listOf(
        Preset("乒乓球馆", ITEM_PINGPONG),
        Preset("羽毛球馆", ITEM_BADMINTON)
    )

    fun of(itemId: Long): Preset? = LIST.firstOrNull { it.itemId == itemId }

    /** 界面标题：认识的馆报名字，不认识的如实说「自定义场地」。 */
    fun labelOf(itemId: Long): String = of(itemId)?.name ?: "自定义场地 " + itemId

    data class Link(
        val itemId: Long,
        val reserveId: Long,
        val reserveIdEnc: String,
        val fidEnc: String,
        /** 链接里带的日期（yyyy-MM-dd），没带就是空串 */
        val date: String
    )

    /**
     * 从分享链接里抠出 `itemId` / `reserveId` / `fidEnc` / 日期。
     *
     * 认得出的写法（实测见过的两种）：
     * - `.../front/third/apps/reserve/item/reserve?reserveId=11781&itemId=17464&...`
     * - `.../item/reserve?id=17464&reserveId=11781&date=2026-12-09`
     *
     * `id` 只有在没有 `itemId` 时才当 `itemId` 用 —— 有些链接的 `id` 是「预约记录 id」，
     * 撞上了就会约到别人的那一单。
     */
    fun parse(url: String): Link? {
        val raw = url.trim()
        if (raw.isEmpty()) return null
        val q = raw.substringAfter('?', "")
        if (q.isEmpty()) return null
        val map = HashMap<String, String>()
        q.split('&').forEach { kv ->
            if (kv.isEmpty()) return@forEach
            val k = kv.substringBefore('=').trim()
            val v = kv.substringAfter('=', "").trim()
            if (k.isNotEmpty()) map[k] = v
        }
        val item = (map["itemId"] ?: map["id"])?.toLongOrNull() ?: return null
        if (item <= 0) return null
        val reserve = map["reserveId"]?.toLongOrNull() ?: VenueApi.DEFAULT_RESERVE_ID
        val rEnc = map["reserveIdEnc"].orEmpty().ifBlank { VenueApi.DEFAULT_RESERVE_ID_ENC }
        val fEnc = map["fidEnc"].orEmpty().ifBlank { VenueApi.DEFAULT_FID_ENC }
        val date = (map["date"] ?: map["day"] ?: "").takeIf { it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }.orEmpty()
        return Link(item, reserve, rEnc, fEnc, date)
    }

    /** 粘错东西时给一句能动手的话。 */
    fun parseHint(url: String): String =
        if (url.isBlank()) "先把场馆页面右上角「分享」复制出来的链接粘进来"
        else "这个链接里没认出场地号，换一条从「预约页面」分享出来的链接"
}
