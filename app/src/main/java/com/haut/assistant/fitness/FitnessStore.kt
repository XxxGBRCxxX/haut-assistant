package com.haut.assistant.fitness

import android.content.Context
import java.io.File

/** 体测手工录入历史：新文件 17 列，同时兼容旧版单条 fitness.tsv。 */
object FitnessStore {
    private const val FILE = "fitness_history.tsv"
    private const val LEGACY_FILE = "fitness.tsv"
    private const val COLUMNS = 17

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
    private fun legacyFile(ctx: Context) = File(ctx.filesDir, LEGACY_FILE)

    private fun cell(v: Any?): String = v?.toString() ?: ""

    private fun encode(r: Fitness.Record): String = listOf(
        r.at, r.totalScore, r.bmi, r.lung, r.sprint, r.sitReach, r.jump, r.strength, r.endurance,
        r.heightCm, r.weightKg, r.lungMl, r.sprintSec, r.sitReachCm, r.jumpCm, r.strengthCount,
        r.enduranceSec
    ).joinToString("\t") { cell(it) }

    private fun decodeNew(line: String): Fitness.Record? {
        val p = line.split('\t')
        if (p.size < COLUMNS) return null
        fun d(i: Int): Double? = p[i].trim().takeIf { it.isNotEmpty() && it != "-1" }?.toDoubleOrNull()
        fun score(i: Int): Int? = d(i)?.toInt()?.takeIf { it in 0..100 }
        fun rawInt(i: Int): Int? = d(i)?.toInt()?.takeIf { it >= 0 }
        val r = Fitness.Record(
            at = p[0].toLongOrNull() ?: 0L,
            bmi = score(2),
            lung = score(3),
            sprint = score(4),
            sitReach = score(5),
            jump = score(6),
            strength = score(7),
            endurance = score(8),
            totalScore = Fitness.validTotal(d(1)),
            heightCm = d(9),
            weightKg = d(10),
            lungMl = rawInt(11),
            sprintSec = d(12),
            sitReachCm = d(13),
            jumpCm = d(14),
            strengthCount = rawInt(15),
            enduranceSec = d(16)
        )
        val hasAny = listOf(
            r.totalScore, r.bmi, r.lung, r.sprint, r.sitReach, r.jump, r.strength, r.endurance,
            r.heightCm, r.weightKg, r.lungMl, r.sprintSec, r.sitReachCm, r.jumpCm,
            r.strengthCount, r.enduranceSec
        ).any { it != null }
        return r.takeIf { hasAny }
    }

    /** 旧版只有 8 列：at + 七项得分，空值为 -1。 */
    private fun decodeLegacy(line: String): Fitness.Record? {
        val p = line.split('\t')
        if (p.size < 8) return null
        fun score(i: Int): Int? = p[i].toIntOrNull()?.takeIf { it in 0..100 }
        return Fitness.Record(
            at = p[0].toLongOrNull() ?: 0L,
            bmi = score(1),
            lung = score(2),
            sprint = score(3),
            sitReach = score(4),
            jump = score(5),
            strength = score(6),
            endurance = score(7)
        )
    }

    private fun legacy(ctx: Context): List<Fitness.Record> = runCatching {
        val f = legacyFile(ctx)
        if (!f.isFile) return emptyList()
        f.readLines().mapNotNull { decodeLegacy(it) }.sortedBy { it.at }
    }.getOrDefault(emptyList())

    /** 全部历史，按时间升序。新历史为空时回退读取旧版单条记录。 */
    fun loadAll(ctx: Context): List<Fitness.Record> = runCatching {
        val f = file(ctx)
        val list = if (f.isFile) {
            f.readLines().mapNotNull { decodeNew(it) }.sortedBy { it.at }.distinctBy { it.at }
        } else {
            emptyList()
        }
        if (list.isNotEmpty()) list else legacy(ctx)
    }.getOrDefault(emptyList())

    fun load(ctx: Context): Fitness.Record? = loadAll(ctx).lastOrNull()

    fun save(ctx: Context, r: Fitness.Record) {
        runCatching {
            val merged = (loadAll(ctx).filter { it.at != r.at } + r).sortedBy { it.at }
            file(ctx).writeText(merged.joinToString("\n") { encode(it) })
        }
    }
}
