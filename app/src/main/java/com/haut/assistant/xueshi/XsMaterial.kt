package com.haut.assistant.xueshi

import java.io.File

/**
 * 学时材料按类落盘（**纯逻辑 + 普通文件 IO**，不 import android.*，可单测）。
 *
 * ## 目录长什么样（照用户给的 `材料2606钱姚敏29学时.zip` 抄）
 * ```
 * filesDir/xueshi/img/
 *   思想政治与道德素养类/
 *     团日活动七一讲话1学时/
 *       1.jpg
 *       2.jpg
 *   文体艺术与身心发展类/
 *     校庆音乐会2学时/
 *       1.jpg
 * ```
 * 也就是「六大类 / 活动名+学时+学时 / 序号.扩展名」—— 与导出 zip 里那份结构逐字一致，
 * 这样用户在手机上翻私有目录时看到的层级，和交上去的包是同一套。
 *
 * ## 为什么序号不保留原名
 * 相册给的 `content://` 只在这台机器上有效、原名还可能是 `IMG_20261130_1234.jpg`；
 * 序号命名（1、2、3）在老师的文件夹里最好认，也永远不会撞名。
 * 原名的用处只剩一个：**猜扩展名**（见 [extFor]）。
 *
 * ## 删记录之后
 * 删图会留下空文件夹，[pruneEmpty] 把空的收掉；**非空的一律不动**。
 */
object XsMaterial {

    /** 认不出类型时用的扩展名（写进文件名必须有一个，见 [extFor]）。 */
    const val DEFAULT_EXT = "jpg"

    /** 认得的图片扩展名。 */
    private val KNOWN = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp")

    /**
     * 按文件头认类型；认不出回空串（**不猜**）。
     *
     * 认这几种：JPEG、PNG、GIF、WEBP（RIFF....WEBP）、HEIC/HEIF（ftyp + 品牌）。
     * 相册里绝大多数就是 JPEG 或 HEIC，这两种认对了，剩下的交给文件名。
     */
    fun extOfBytes(bytes: ByteArray?): String {
        if (bytes == null) return ""
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        ) return "jpg"
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
        ) return "png"
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
        ) return "gif"
        if (bytes.size >= 12 && text(bytes, 0, 4) == "RIFF" && text(bytes, 8, 4) == "WEBP") return "webp"
        if (bytes.size >= 12 && text(bytes, 4, 4) == "ftyp") {
            val brand = text(bytes, 8, 4)
            if (brand in setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1")) return "heic"
        }
        return ""
    }

    /** 按文件名认扩展名；认不出回空串。 */
    fun extOfName(name: String): String {
        val n = name.trim()
        val dot = n.lastIndexOf('.')
        if (dot <= 0 || dot == n.length - 1) return ""
        val ext = n.substring(dot + 1).lowercase()
        return if (ext in KNOWN) (if (ext == "jpeg") "jpg" else if (ext == "heif") "heic" else ext) else ""
    }

    /**
     * 最后用什么扩展名：**先看字节**（最可信），再看文件名，都没有才用 [DEFAULT_EXT]。
     *
     * 存成 `.jpg` 但其实是一张 PNG 也能打开（多数看图软件按内容认），
     * 所以这里宁可给一个能打开的默认值，也不留一个没有扩展名的文件。
     */
    fun extFor(bytes: ByteArray?, name: String = ""): String {
        val byBytes = extOfBytes(bytes)
        if (byBytes.isNotEmpty()) return byBytes
        val byName = extOfName(name)
        return byName.ifEmpty { DEFAULT_EXT }
    }

    /** 文件夹里的文件名：序号从 1 开始（老师那份就是 1.jpg、2.jpg）。 */
    fun fileNameOf(index: Int, ext: String): String {
        val i = if (index < 1) 1 else index
        val e = ext.ifBlank { DEFAULT_EXT }
        return i.toString() + "." + e
    }

    /** 这一条材料应该落在哪个目录（**不创建**，看清楚路径用）。 */
    fun dirOf(root: File, category: String, folderName: String): File =
        File(File(root, XsZip.safeName(category)), XsZip.safeName(folderName))

    /**
     * 写一张图，回**绝对路径**；失败回 null。
     *
     * @param root 材料根目录（界面上是 `XsStore.imageDir(ctx)`）
     * @param index 这一条里的第几张（1 开始）
     * @param nameHint 原始文件名，只用来猜扩展名
     */
    fun save(
        root: File,
        category: String,
        folderName: String,
        index: Int,
        bytes: ByteArray,
        nameHint: String = ""
    ): String? = runCatching {
        if (bytes.isEmpty()) return null
        val dir = dirOf(root, category, folderName)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val f = File(dir, fileNameOf(index, extFor(bytes, nameHint)))
        f.writeBytes(bytes)
        if (f.isFile && f.length() == bytes.size.toLong()) f.absolutePath else null
    }.getOrNull()

    /**
     * 收掉空的子目录（删记录之后用），返回删掉的个数。
     *
     * 从最深一层往上删：只删**空**目录，`root` 自己不动。
     */
    fun pruneEmpty(root: File): Int {
        if (!root.isDirectory) return 0
        var removed = 0
        val children = root.listFiles() ?: return 0
        for (c in children) {
            if (c.isDirectory) {
                removed += pruneEmpty(c)
                val rest = c.listFiles()
                if (rest != null && rest.isEmpty() && c.delete()) removed++
            }
        }
        return removed
    }

    /** 读几个字节当 ASCII（越界回空串，不给越界异常）。 */
    private fun text(b: ByteArray, from: Int, len: Int): String {
        if (from < 0 || len <= 0 || from + len > b.size) return ""
        val sb = StringBuilder(len)
        for (i in from until from + len) sb.append(b[i].toInt().and(0xFF).toChar())
        return sb.toString()
    }
}
