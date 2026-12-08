package com.haut.assistant.xueshi

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 导出压缩包（**纯逻辑**，可单测）：结构与用户给的 `材料2606钱姚敏29学时.zip` 完全一致。
 *
 * ```
 * 材料2606钱姚敏29学时/                     ← 专业班级 + 姓名 + 总学时 + 学时
 *   10-11月个人汇总表.xlsx                   ← 汇总表（月份取记录里跨的月份）
 *   思想政治与道德素养类/
 *     党员之家秋发展大会2学时/
 *       xxx.jpg                            ← 每个活动的截图
 *   文体艺术与身心发展类/
 *     运动会10学时/运动会骑行万里+砥砺前行.jpg
 * ```
 *
 * 三个约定：
 * 1. **空分类不建文件夹**（用户给的样本里六类都建了，但那是因为每类都有材料；空文件夹在 zip 里
 *    容易被解压工具丢掉，反而让人以为漏了材料）；
 * 2. **条目没图也建文件夹**并放一份 `说明.txt` 写明「这一条没有截图」—— 交材料时老师第一眼看的就是
 *    文件夹有没有内容；
 * 3. 图片按原名进包（重名时加 `-2` 后缀，**绝不静默覆盖**）。
 */
object XsZip {

    /** 压缩包里那份说明文件的名字。 */
    const val NO_IMAGE_NOTE = "说明.txt"

    /**
     * 打一个 zip。
     *
     * @param readImage 把本地路径读成字节；为 null 或读失败时按「没图」处理
     * @param monthText 汇总表文件名前缀（`10-11月`），空串用 `本月`
     */
    fun build(
        book: XsBook,
        readImage: ((String) -> ByteArray?)? = null,
        monthText: String = "",
        excel: ByteArray? = null
    ): ByteArray {
        val root = book.profile.folderName(book.totalHours).ifBlank { "个人学时材料" }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // 根目录条目（老解压工具没有它会把文件散到当前目录）
            zip.putNextEntry(ZipEntry(root + "/"))
            zip.closeEntry()

            // 汇总表
            val xlsx = excel ?: XsExcel.build(book)
            val month = monthText.ifBlank { "本月" }
            put(zip, root + "/" + month + "个人汇总表.xlsx", xlsx)

            // 六类
            for (cat in XsCategory.ALL) {
                val items = book.of(cat)
                if (items.isEmpty()) continue
                zip.putNextEntry(ZipEntry(root + "/" + cat + "/"))
                zip.closeEntry()
                for (e in items) {
                    val dir = root + "/" + cat + "/" + safeName(e.folderName) + "/"
                    zip.putNextEntry(ZipEntry(dir))
                    zip.closeEntry()
                    val used = HashSet<String>()
                    var wrote = false
                    for (path in e.images) {
                        val bytes = runCatching { readImage?.invoke(path) }.getOrNull() ?: continue
                        val name = uniqueName(safeName(File(path).name.ifBlank { "截图.jpg" }), used)
                        put(zip, dir + name, bytes)
                        wrote = true
                    }
                    if (!wrote) {
                        put(zip, dir + NO_IMAGE_NOTE, noImageNote(e).toByteArray(Charsets.UTF_8))
                    }
                }
            }

            // 无法确定的单独一栏（不混进六类）
            val unknown = book.entries.filter { XsCategory.normalize(it.category) == XsCategory.UNKNOWN }
            if (unknown.isNotEmpty()) {
                val dir = root + "/" + XsCategory.UNKNOWN + "/"
                zip.putNextEntry(ZipEntry(dir))
                zip.closeEntry()
                for (e in unknown) {
                    val sub = dir + safeName(e.folderName) + "/"
                    zip.putNextEntry(ZipEntry(sub))
                    zip.closeEntry()
                    put(zip, sub + NO_IMAGE_NOTE, noImageNote(e).toByteArray(Charsets.UTF_8))
                }
            }
        }
        return out.toByteArray()
    }

    /** 没图时那份说明写什么（人看得懂、也知道下一步该干什么）。 */
    fun noImageNote(e: XsEntry): String = buildString {
        appendLine("这一条没有上传截图。")
        appendLine()
        appendLine("活动：" + e.title)
        appendLine("分类：" + e.category)
        appendLine("学时：" + XsRule.hoursText(e.hours))
        if (e.witness.isNotBlank()) appendLine("证明人：" + e.witness)
        if (e.date.isNotBlank()) appendLine("日期：" + e.date)
        if (e.note.isNotBlank()) {
            appendLine()
            appendLine("备注：" + e.note)
        }
        appendLine()
        appendLine("补一张活动截图或证明放进这个文件夹，再重新导出即可。")
    }

    private fun put(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    /**
     * 文件名清洗：Windows / Android 都不接受的字符换成 `_`。
     *
     * **不能直接删掉** —— 「A/B」删成「AB」会和另一条「AB」撞名；换成下划线至少还能看出来。
     */
    fun safeName(raw: String): String {
        val s = raw.trim().map { ch ->
            if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch
        }.joinToString("")
        return s.trim().trimEnd('.').ifBlank { "未命名" }
    }

    /** 同一目录里重名就加 `-2`、`-3`…（不静默覆盖）。 */
    fun uniqueName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base-$i$ext"
            if (used.add(candidate)) return candidate
            i++
            if (i > 999) return candidate
        }
    }

    /**
     * 汇总表的文件名前缀：按记录日期取跨到的月份（`10-11月`）。
     *
     * 没有日期就回空串（调用方会退回「本月」）—— 不猜。
     */
    fun monthTextOf(entries: List<XsEntry>): String {
        val months = entries.mapNotNull { e ->
            val m = Regex("""(\d{4})-(\d{1,2})""").find(e.date) ?: return@mapNotNull null
            m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 }
        }.distinct().sorted()
        if (months.isEmpty()) return ""
        return if (months.size == 1) months.first().toString() + "月"
        else months.first().toString() + "-" + months.last() + "月"
    }
}
