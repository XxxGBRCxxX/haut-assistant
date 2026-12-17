package com.haut.assistant.express

/**
 * 取件码 / 出库码的纯逻辑。
 *
 * 这类码只在手机本地保存，不上传服务端，也不参与快递轨迹查询。
 */
data class PickupCode(
    val id: Long,
    val provider: String,
    val code: String,
    val location: String,
    val note: String,
    val at: Long
)

object PickupCore {
    const val MAX = 40
    const val CODE_MAX = 40
    const val PLACE_MAX = 30

    /** 常见驿站、柜机与快递公司，仅作为输入时的快捷选择。 */
    val PROVIDERS = listOf(
        "菜鸟驿站", "妈妈驿站", "兔喜生活", "丰巢柜", "中通", "圆通", "申通", "韵达",
        "顺丰", "京东", "极兔", "邮政", "德邦", "其他"
    )

    fun providerOf(raw: String): String = raw.trim().take(PLACE_MAX).ifEmpty { "其他" }

    fun normalizeCode(raw: String): String = raw.trim().replace(" ", "").replace("－", "-").uppercase()

    fun validCode(raw: String): Boolean {
        val c = normalizeCode(raw)
        return c.length in 1..CODE_MAX && c.none { it == '\n' || it == '\r' || it == '\t' }
    }

    fun problem(provider: String, code: String): String = when {
        provider.isBlank() -> "先选一个驿站、柜机或快递公司"
        !validCode(code) -> "取件码 / 出库码填 1 到 $CODE_MAX 位，不能换行"
        else -> ""
    }

    fun create(provider: String, code: String, location: String, note: String, now: Long, id: Long = now): PickupCode =
        PickupCode(
            id = id,
            provider = providerOf(provider),
            code = normalizeCode(code),
            location = location.trim().take(PLACE_MAX),
            note = note.trim().take(80),
            at = now
        )

    fun nextId(list: List<PickupCode>, now: Long): Long {
        val max = list.maxOfOrNull { it.id } ?: 0L
        return if (now > max) now else max + 1L
    }

    fun add(list: List<PickupCode>, item: PickupCode): List<PickupCode> =
        (listOf(item) + list.filterNot {
            it.id == item.id || (it.provider == item.provider && it.code == item.code)
        }).take(MAX)

    fun remove(list: List<PickupCode>, id: Long): List<PickupCode> = list.filterNot { it.id == id }

    fun firstOpen(list: List<PickupCode>): PickupCode? = list.firstOrNull()
}
