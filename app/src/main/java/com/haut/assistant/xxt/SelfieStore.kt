package com.haut.assistant.xxt

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 签到用的自拍（2026-12-08 用户要求：「允许上传自拍（可保存记录账号 可修改）」）。
 *
 * ## 存哪儿、按什么分
 * 一张一张落盘在 `filesDir/selfies/`，文件名由 [ComboSign.selfieName] 生成
 * （账号 + 时间戳），另有一份 `meta.tsv` 记「哪个账号当前用哪张」。
 * 按账号各留各的：多账号场景下，拿室友的号签到不能把自拍也换成你的。
 *
 * ## 「可修改」是什么意思
 * 重新拍/重选一张会把该账号的指向换成新的，旧文件保留一份（便于回看「上次交的是哪张」）；
 * 每个账号最多留 [MAX_KEEP] 张，再多的从最旧的删。
 *
 * ## 一句必须说清的话
 * 这里只负责**把照片存好、记清是谁的**。学习通的人脸签到要真正上传时，
 * 走的还是签到页那次请求 —— 本次没有替它编一个「上传接口」。
 */
object SelfieStore {

    private const val META = "meta.tsv"
    private const val MAX_KEEP = 3

    /** 一个账号当前用的那张自拍。 */
    data class Shot(val uname: String, val at: Long, val file: String)

    private fun dir(ctx: Context): File = File(ctx.filesDir, "selfies").also { it.mkdirs() }

    private fun metaFile(ctx: Context): File = File(dir(ctx), META)

    /** 当前这张；没拍过回 null。 */
    fun current(ctx: Context, uname: String): Shot? {
        if (uname.isBlank()) return null
        val list = list(ctx)
        val hit = list.lastOrNull { it.uname == uname } ?: return null
        return if (File(dir(ctx), hit.file).exists()) hit else null
    }

    /** 全部记录（新的在前）。 */
    fun list(ctx: Context): List<Shot> {
        val f = metaFile(ctx)
        if (!f.exists()) return emptyList()
        val text = runCatching { f.readText() }.getOrDefault("")
        return parseMeta(text).sortedByDescending { it.at }
    }

    /**
     * 存一张自拍，并把它设成该账号当前用的那张。
     *
     * @return 落盘后的记录；写不进去回 null（调用方要如实提示，不能假装存上了）
     */
    fun save(ctx: Context, uname: String, bytes: ByteArray, at: Long = System.currentTimeMillis()): Shot? {
        if (uname.isBlank() || bytes.isEmpty()) return null
        val name = ComboSign.selfieName(uname, at)
        val f = File(dir(ctx), name)
        val ok = runCatching { f.writeBytes(bytes) }.isSuccess
        if (!ok) return null
        val shot = Shot(uname, at, name)
        // 同一毫秒重复拍：文件名相同，直接覆盖即可（内容就是新的那张）
        val kept = (listOf(shot) + list(ctx)).distinctBy { it.uname to it.file }
        saveMeta(ctx, pruned(ctx, kept))
        return shot
    }

    /** 改这张自拍的时间（界面上「记下这张是哪天拍的」用得到）。 */
    fun touch(ctx: Context, uname: String, at: Long): Boolean {
        val list = list(ctx)
        val idx = list.indexOfFirst { it.uname == uname }
        if (idx < 0) return false
        val next = ArrayList(list)
        next[idx] = next[idx].copy(at = at)
        return runCatching { saveMeta(ctx, next) }.isSuccess
    }

    /** 删掉某账号的全部自拍（账号被删时一起清）。 */
    fun remove(ctx: Context, uname: String): Int {
        val list = list(ctx)
        val mine = list.filter { it.uname == uname }
        for (s in mine) runCatching { File(dir(ctx), s.file).delete() }
        saveMeta(ctx, list.filterNot { it.uname == uname })
        return mine.size
    }

    /** 界面上那一行：`自拍：10月08日 21:30` / `自拍：还没拍`。 */
    fun label(shot: Shot?): String {
        if (shot == null) return "自拍：还没拍"
        val t = SimpleDateFormat("MM月dd日 HH:mm", Locale.ROOT).format(Date(shot.at))
        return "自拍：" + t
    }

    // ── 元数据（纯文本，坏行只丢那一行） ──────────────────────────────

    /**
     * `uname \t at \t file`，一行一张。
     *
     * 用文本而不是 JSON：坏一条只丢一条，不会整份读不出来 ——
     * 与消息中心同一个理由。
     */
    fun parseMeta(text: String): List<Shot> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Shot>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 3) continue
            val uname = f[0].trim()
            val at = f[1].toLongOrNull() ?: continue
            val file = f[2].trim()
            if (uname.isEmpty() || file.isEmpty() || file.contains('/') || file.contains("..")) continue
            out.add(Shot(uname, at, file))
        }
        return out
    }

    fun encodeMeta(list: List<Shot>): String =
        list.joinToString("\n") { it.uname.replace("\t", " ") + "\t" + it.at + "\t" + it.file }

    private fun saveMeta(ctx: Context, list: List<Shot>) {
        runCatching { metaFile(ctx).writeText(encodeMeta(list)) }
    }

    /** 每个账号只留最近 [MAX_KEEP] 张，更旧的连文件一起删。 */
    private fun pruned(ctx: Context, list: List<Shot>): List<Shot> {
        val keep = ArrayList<Shot>()
        for ((uname, group) in list.groupBy { it.uname }) {
            val sorted = group.sortedByDescending { it.at }
            keep.addAll(sorted.take(MAX_KEEP))
            for (old in sorted.drop(MAX_KEEP)) {
                runCatching { File(dir(ctx), old.file).delete() }
            }
        }
        return keep
    }
}
