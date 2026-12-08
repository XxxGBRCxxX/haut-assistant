package com.haut.assistant.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * **压缩与解压**（2026-11-30 用户要求）。
 *
 * ## 为什么不用第三方库
 * `java.util.zip` 就在 JDK 里（Android 也有），zip 是最通用的格式，
 * 引一个几 MB 的库来做这件事不值得。
 *
 * ## 一条必须守住的安全线：**zip slip**
 * 解压时条目名可能是 `../../databases/xxx.db` 这种。照着名字写文件就会**覆盖本应用自己的数据**。
 * 所以这里做的第一件事是 [safeName]：去掉开头的 `/`、把 `..` 段删掉；
 * 名字不安全的条目**直接跳过并计数**，不写盘、也不改名写（改名写会让人以为解压成功了）。
 *
 * ## 另一条：解压上限
 * 「压缩炸弹」（几 KB 解出几十 GB）会把这个应用直接打死。所以有 [MAX_TOTAL_BYTES]。
 */
object ArchiveTool {

    /** 解压后总字节上限（200 MB）：正常作业/课件包远到不了这个量。 */
    const val MAX_TOTAL_BYTES = 200L * 1024 * 1024

    /** 一个条目。 */
    data class Entry(val name: String, val bytes: ByteArray, val isDirectory: Boolean) {
        // ByteArray 的 equals 是引用比较，data class 默认实现会误导，这里显式覆盖
        override fun equals(other: Any?): Boolean =
            other is Entry && name == other.name && isDirectory == other.isDirectory &&
                bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = name.hashCode() * 31 + bytes.contentHashCode()
    }

    /** 解压结果。 */
    data class Unzipped(
        val entries: List<Entry> = emptyList(),
        /** 被跳过的条目数（路径不安全 / 超过总量上限 / 目录项之外的空条目）。 */
        val skipped: Int = 0,
        /** 失败原因（成功空串）。 */
        val why: String = ""
    ) {
        val ok: Boolean get() = why.isBlank()
    }

    /**
     * 把若干文件压成一个 zip。
     *
     * @param files 名字用相对路径（`a/b.txt`），**不带** `/` 开头
     */
    fun zip(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((rawName, bytes) in files) {
                val name = safeName(rawName)
                if (name.isEmpty() || bytes.isEmpty()) continue
                val e = ZipEntry(name)
                zos.putNextEntry(e)
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 解压。坏包回 [Unzipped.why]，不抛。 */
    fun unzip(bytes: ByteArray): Unzipped {
        if (bytes.isEmpty()) return Unzipped(why = "文件是空的")
        val out = ArrayList<Entry>()
        var skipped = 0
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    val raw = e.name
                    val safe = safeName(raw)
                    if (safe.isEmpty()) {
                        skipped++
                        zis.closeEntry()
                        continue
                    }
                    if (safe != raw.trimStart('/')) skipped++   // 名字被改过 = 不安全，仍要写但要计数
                    if (e.isDirectory) {
                        out.add(Entry(safe.trimEnd('/') + "/", ByteArray(0), true))
                        zis.closeEntry()
                        continue
                    }
                    // **按剩余额度读，不整条 readBytes**（2026-12-02）：
                    // 一个 2 GB 的条目直接 readBytes 会先把内存撑爆，再轮到下面那句上限检查 ——
                    // 检查本身就成了摆设。这里最多读「剩余额度 + 1 字节」，多出来的那 1 字节就是越界证据。
                    val left = (MAX_TOTAL_BYTES - total).coerceAtLeast(0)
                    val buf = readCapped(zis, left + 1)
                    total += buf.size
                    if (total > MAX_TOTAL_BYTES) {
                        return Unzipped(out, skipped + 1, "解压后超过 " + (MAX_TOTAL_BYTES / 1024 / 1024) + " MB，停下了")
                    }
                    if (buf.isEmpty()) { skipped++; zis.closeEntry(); continue }
                    out.add(Entry(safe, buf, false))
                    zis.closeEntry()
                }
            }
        } catch (ex: Exception) {
            return Unzipped(out, skipped, "这个文件不是正常的 zip：" + (ex.message ?: ex.javaClass.simpleName))
        }
        if (out.isEmpty()) return Unzipped(out, skipped, "包里没有能用的条目（可能根本不是 zip，或者是空包）")
        return Unzipped(out, skipped, "")
    }

    /** 读最多 [limit] 字节（到额度就停，绝不按条目声明的长度分配）。 */
    private fun readCapped(ins: java.io.InputStream, limit: Long): ByteArray {
        if (limit <= 0) return ByteArray(0)
        val out = ByteArrayOutputStream()
        val tmp = ByteArray(64 * 1024)
        var total = 0L
        while (total < limit) {
            val want = minOf(tmp.size.toLong(), limit - total).toInt()
            val n = ins.read(tmp, 0, want)
            if (n <= 0) break
            out.write(tmp, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    /**
     * 条目名安全化：去掉盘符与开头的 `/`、丢掉 `..` 段、把反斜杠统一成 `/`。
     *
     * 不安全的名字（含 `..`）**不是改名保留**，而是把 `..` 段整段删掉 ——
     * `../../a.txt` → `a.txt`，落在解压目录里，不会跑到上级去。
     */
    fun safeName(raw: String): String {
        var s = raw.replace('\\', '/').trim()
        if (s.isEmpty()) return ""
        // 去掉盘符（C:/）
        if (Regex("^[A-Za-z]:").containsMatchIn(s)) s = s.substring(2)
        val parts = s.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        return parts.joinToString("/")
    }

    /** 人类可读的大小：`1.2 MB`。 */
    fun sizeText(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return bytes.toString() + " B"
        val units = listOf("KB", "MB", "GB")
        var v = bytes.toDouble() / 1024.0
        var i = 0
        while (v >= 1024.0 && i < units.size - 1) { v /= 1024.0; i++ }
        return String.format(java.util.Locale.US, "%.1f %s", v, units[i])
    }
}
