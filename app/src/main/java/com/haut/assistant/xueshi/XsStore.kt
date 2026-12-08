package com.haut.assistant.xueshi

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 学时记录的存档（一个账号一份 JSON，图片拷进应用私有目录）。
 *
 * ## 为什么不用数据库
 * 一个学期几十条记录、结构还可能改（用户随时会加字段），JSON 文件最省事；
 * 而且备份就是把 `filesDir/xueshi/` 整个拷走，比导数据库简单。
 *
 * ## 图片
 * 一律**拷进** `filesDir/xueshi/img/`：微信/相册给的 `content://` 是临时授权，
 * 重启后就失效了；直接存 URI 会让「导出压缩包」在第二天变成一堆空文件夹。
 * 文件名用 `时间戳_序号.扩展名`，不保留原名（原名可能带路径分隔符或与他人重名）。
 */
object XsStore {

    private const val DIR = "xueshi"

    fun rootDir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }

    fun imageDir(ctx: Context): File = File(rootDir(ctx), "img").apply { mkdirs() }

    fun fileOf(ctx: Context, accountId: Long): File = File(rootDir(ctx), "acct_$accountId.json")

    // ────────────────────────── 读写 ──────────────────────────

    fun load(ctx: Context, accountId: Long): XsBook {
        val f = fileOf(ctx, accountId)
        if (!f.isFile) return XsBook()
        return runCatching { parse(f.readText(Charsets.UTF_8)) }.getOrElse { XsBook() }
    }

    fun save(ctx: Context, accountId: Long, book: XsBook) {
        val f = fileOf(ctx, accountId)
        // 先写临时文件再改名：中途没电也不会把旧存档写坏（与工程里别处的原子写一致）
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(toJson(book), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun toJson(book: XsBook): String {
        val o = JSONObject()
        val p = JSONObject()
        p.put("name", book.profile.name)
        p.put("studentId", book.profile.studentId)
        p.put("college", book.profile.college)
        p.put("major", book.profile.major)
        p.put("className", book.profile.className)
        p.put("leader", book.profile.leader)
        p.put("fillDate", book.profile.fillDate)
        o.put("profile", p)
        val arr = JSONArray()
        for (e in book.entries) {
            val j = JSONObject()
            j.put("id", e.id)
            j.put("category", e.category)
            j.put("title", e.title)
            j.put("hours", e.hours)
            j.put("done", e.done)
            j.put("witness", e.witness)
            j.put("note", e.note)
            j.put("date", e.date)
            val imgs = JSONArray()
            e.images.forEach { imgs.put(it) }
            j.put("images", imgs)
            arr.put(j)
        }
        o.put("entries", arr)
        return o.toString(2)
    }

    fun parse(text: String): XsBook {
        val o = JSONObject(text)
        val p = o.optJSONObject("profile") ?: JSONObject()
        val profile = XsProfile(
            name = p.optString("name"),
            studentId = p.optString("studentId"),
            college = p.optString("college").ifBlank { "材料科学与工程学院" },
            major = p.optString("major"),
            className = p.optString("className"),
            leader = p.optString("leader"),
            fillDate = p.optString("fillDate")
        )
        val arr = o.optJSONArray("entries") ?: JSONArray()
        val entries = ArrayList<XsEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val j = arr.optJSONObject(i) ?: continue
            val id = j.optString("id").ifBlank { "e" + i }
            val imgs = ArrayList<String>()
            j.optJSONArray("images")?.let { a -> for (k in 0 until a.length()) imgs.add(a.optString(k)) }
            entries.add(
                XsEntry(
                    id = id,
                    category = XsCategory.normalize(j.optString("category")),
                    title = j.optString("title"),
                    hours = j.optDouble("hours", 0.0),
                    done = j.optString("done"),
                    witness = j.optString("witness"),
                    note = j.optString("note"),
                    date = j.optString("date"),
                    images = imgs
                )
            )
        }
        return XsBook(profile = profile, entries = entries)
    }

    // ────────────────────────── 图片 ──────────────────────────

    /**
     * 把用户选的图片拷进私有目录，返回新的绝对路径；失败回 null。
     *
     * @param index 同一批里的序号（与时间戳一起保证不撞名）
     */
    fun importImage(ctx: Context, uri: Uri, index: Int = 0): String? = runCatching {
        val dir = imageDir(ctx)
        val ext = extOf(ctx, uri)
        val name = System.currentTimeMillis().toString() + "_" + index + "." + ext
        val dst = File(dir, name)
        ctx.contentResolver.openInputStream(uri).use { input ->
            if (input == null) return null
            dst.outputStream().use { out -> input.copyTo(out) }
        }
        dst.absolutePath
    }.getOrNull()

    /** 猜扩展名：优先用 ContentResolver 给的类型，认不出按 jpg。 */
    private fun extOf(ctx: Context, uri: Uri): String {
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull().orEmpty()
        return when {
            mime.contains("png", true) -> "png"
            mime.contains("webp", true) -> "webp"
            mime.contains("gif", true) -> "gif"
            mime.contains("heic", true) || mime.contains("heif", true) -> "heic"
            mime.contains("jpeg", true) || mime.contains("jpg", true) -> "jpg"
            else -> {
                val p = uri.lastPathSegment.orEmpty()
                val dot = p.lastIndexOf('.')
                val guess = if (dot > 0) p.substring(dot + 1).lowercase() else ""
                if (guess in listOf("jpg", "jpeg", "png", "webp", "gif", "heic")) guess else "jpg"
            }
        }
    }

    /** 读一张图（导出压缩包用）；文件不在了回 null，调用方按「没图」处理。 */
    fun readImage(path: String): ByteArray? = runCatching {
        val f = File(path)
        if (f.isFile) f.readBytes() else null
    }.getOrNull()

    /**
     * 删掉一条记录时顺手清掉它的图片（只删私有目录里的，别的不碰）。
     *
     * 2026-11-30：材料现在按「六大类/活动名N学时/」分目录存（见 [XsMaterial]），
     * 删完图会留下空文件夹，这里一并收掉 —— **只收空的**，别条的材料一张不动。
     */
    fun deleteImages(ctx: Context, entry: XsEntry) {
        val root = imageDir(ctx)
        val prefix = root.absolutePath
        for (p in entry.images) {
            if (!p.startsWith(prefix)) continue
            runCatching { File(p).delete() }
        }
        runCatching { XsMaterial.pruneEmpty(root) }
    }
}
