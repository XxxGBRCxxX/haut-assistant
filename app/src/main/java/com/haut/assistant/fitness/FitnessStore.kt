package com.haut.assistant.fitness

import android.content.Context
import java.io.File

object FitnessStore {
    private const val FILE = "fitness.tsv"

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    /** 只保存最近一次手动录入；一行 7 项，空项记为 -1。 */
    fun load(ctx: Context): Fitness.Record? = runCatching {
        val f = file(ctx); if (!f.isFile) return null
        val p = f.readText().trim().split('\t')
        if (p.size < 8) return null
        fun n(i: Int): Int? = p[i].toIntOrNull()?.takeIf { it in 0..100 }
        Fitness.Record(p[0].toLongOrNull() ?: 0L, n(1), n(2), n(3), n(4), n(5), n(6), n(7))
    }.getOrNull()

    fun save(ctx: Context, r: Fitness.Record) {
        runCatching {
            file(ctx).writeText(listOf(r.at, r.bmi, r.lung, r.sprint, r.sitReach, r.jump, r.strength, r.endurance)
                .joinToString("\t") { it?.toString() ?: "-1" })
        }
    }
}
