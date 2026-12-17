package com.haut.assistant.planner

import android.content.Context
import java.io.File

/** DDL 本地存储：一行一条，写坏单行只丢那一行。 */
object DdlStore {
    private const val FILE = "ddl.tsv"

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun list(ctx: Context): List<Deadlines.Item> = runCatching {
        val f = file(ctx)
        if (f.isFile) Deadlines.decode(f.readText()) else emptyList()
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(ctx: Context, list: List<Deadlines.Item>): List<Deadlines.Item> {
        val next = Deadlines.sort(list)
        runCatching { file(ctx).writeText(Deadlines.encode(next)) }
        return next
    }

    fun toggle(ctx: Context, id: String): List<Deadlines.Item> = save(ctx, Deadlines.toggle(list(ctx), id))

    fun remove(ctx: Context, id: String): List<Deadlines.Item> = save(ctx, Deadlines.remove(list(ctx), id))

    fun add(ctx: Context, item: Deadlines.Item): List<Deadlines.Item> = save(ctx, Deadlines.merge(list(ctx), listOf(item)))

    fun merge(ctx: Context, incoming: List<Deadlines.Item>): List<Deadlines.Item> = save(ctx, Deadlines.merge(list(ctx), incoming))
}
