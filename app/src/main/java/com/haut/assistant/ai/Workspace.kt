package com.haut.assistant.ai

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.haut.assistant.files.ArchiveTool

/**
 * **AI 的工作区**（2026-11-30）。
 *
 * 用 SAF（`ACTION_OPEN_DOCUMENT_TREE`）选一个目录并持久授权，AI 的文件工具只能在这个目录里动。
 * 这样「AI 能改文件」就不是「能改整台手机」，而是「能改你圈出来的那一块」——真出事也只损失那一块。
 *
 * ## 2026-11-30 第三批：从「只能平铺看一层」变成「能进目录」
 * 所有操作多了一个 `sub` 参数（相对工作区的子目录，`""` 就是工作区根）。
 * 这样 AI 与文件管理页都能**进到子目录里**读、写、改名、复制、删除，
 * 也就能真的「整理一下我的下载目录」——而不是把整个目录平铺成一行。
 *
 * ## 三条仍然保留的边界
 * 1. **删只删文件、不删目录**（免得一句「清一下」把整个工作区的文件夹连根拔了）；
 * 2. **不能写工作区以外**：没有 `sub` 以外的路径拼接，`..` 一律当非法；
 * 3. **SAF 的 `renameTo` 只在同一父目录下可靠**，所以「移动」实际是「同目录改名」，
 *    跨目录请用「复制 + 删除」两步（AI 的 `file.copy` 支持指定目标子目录，但目标必须在工作区里）。
 */
object Workspace {

    /** 列出工作区根目录（老接口，等价于 `listIn(ctx, treeUri, "")`）。 */
    fun list(ctx: Context, treeUri: String): List<String> = listIn(ctx, treeUri, "")

    /**
     * 列出某个子目录里的条目。
     *
     * @param sub 相对路径（`""` = 根；`"图片/2026"` 这样写会逐级往下找，找不到就回空表）
     */
    /**
     * **裸名字列表**（2026-12-01）：`listIn` 回的是给人看的一行行文字（带大小），
     * 批量改名 / 全文搜索要的是**纯文件名**（目录以 `/` 结尾），所以单开一个。
     */
    fun namesIn(ctx: Context, treeUri: String, sub: String): List<String> {
        val dir = dirOf(ctx, treeUri, sub) ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        val out = ArrayList<String>()
        for (f in dir.listFiles()) {
            val name = f.name ?: continue
            out.add(if (f.isDirectory) name + "/" else name)
        }
        return out
    }

    fun listIn(ctx: Context, treeUri: String, sub: String): List<String> {
        val dir = dirOf(ctx, treeUri, sub) ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        val out = ArrayList<String>()
        for (f in dir.listFiles()) {
            val name = f.name ?: continue
            out.add(if (f.isDirectory) name + "/" else name + "（" + sizeText(f.length()) + "）")
        }
        return out.sorted()
    }

    /**
     * **把「工作区里的名字」还原成真正的文件系统路径**（2026-12-01 用户反馈：
     * 文件卡片上只有「红旗颂.mp3」，既打不开也复制不到真实位置）。
     *
     * SAF 给的是 `content://` 授权，但树的 documentId 里**写着真实路径**：
     * `primary:Download/hautws` → `/storage/emulated/0/Download/hautws`。
     * 所以不需要「所有文件访问」也能拼出来；拼不出来（第三方 provider、`home:` 之类）就回空串。
     */
    fun realPathOf(ctx: Context, treeUri: String, name: String = "", sub: String = ""): String {
        if (treeUri.isBlank() || name.isBlank()) return ""
        val root = runCatching {
            android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
        }.getOrNull().orEmpty()
        if (root.isBlank()) return ""
        val base = when {
            root.startsWith("primary:") -> "/storage/emulated/0/" + root.removePrefix("primary:").trim('/')
            root.contains(":") -> {
                // 比如 1234-5678:Download/xxx → /storage/1234-5678/Download/xxx
                val vol = root.substringBefore(':')
                "/storage/" + vol + "/" + root.substringAfter(':').trim('/')
            }
            else -> return ""
        }
        val parts = listOf(base.trimEnd('/'), sub.trim('/'), name.trim('/')).filter { it.isNotEmpty() }
        return parts.joinToString("/").replace("//", "/")
    }

    /** 子目录是否存在。 */
    fun hasDir(ctx: Context, treeUri: String, sub: String): Boolean {
        val d = dirOf(ctx, treeUri, sub) ?: return false
        return d.isDirectory
    }

    /** 在工作区里按名字找文件并读成文本；不是文本 / 超过 1 MB 回 null。 */
    fun readText(ctx: Context, treeUri: String, name: String): String? = readTextIn(ctx, treeUri, "", name)

    /** 写**原始字节**（file.sync 用；同名的覆盖）。 */
    fun writeBytesIn(ctx: Context, treeUri: String, sub: String, name: String, bytes: ByteArray): Boolean =
        runCatching {
            val t = WorkspacePath.normalize(sub, name)
            if (!t.ok) return@runCatching false
            val dir = dirOfOrCreate(ctx, treeUri, t.dir) ?: return@runCatching false
            val exist = dir.listFiles().firstOrNull { it.isFile && it.name == t.name }
            val target = exist ?: createChecked(dir, t.name, "application/octet-stream")
                ?: return@runCatching false
            ctx.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) }
            true
        }.getOrDefault(false)

    /**
     * 读一个文件的**原始字节**（2026-12-01：算哈希、查重、列压缩包内容要用）。
     *
     * @param maxBytes 上限；到上限就停（调用方按返回长度自己判断有没有被截断）
     */
    fun readBytesIn(
        ctx: Context,
        treeUri: String,
        sub: String,
        name: String,
        maxBytes: Int = 8 * 1024 * 1024
    ): ByteArray? = runCatching {
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return@runCatching null
        val dir = dirOf(ctx, treeUri, t.dir) ?: return@runCatching null
        val f = dir.listFiles().firstOrNull { it.isFile && it.name == t.name } ?: return@runCatching null
        ctx.contentResolver.openInputStream(f.uri)?.use { ins ->
            val buf = java.io.ByteArrayOutputStream()
            val tmp = ByteArray(64 * 1024)
            var total = 0
            while (total < maxBytes) {
                val n = ins.read(tmp)
                if (n <= 0) break
                buf.write(tmp, 0, n)
                total += n
            }
            buf.toByteArray()
        }
    }.getOrNull()


    /** 同上，可指定子目录。 */
    fun readTextIn(ctx: Context, treeUri: String, sub: String, name: String): String? {
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return null
        val dir = dirOf(ctx, treeUri, t.dir) ?: return null
        val target = dir.listFiles().firstOrNull { it.isFile && it.name == t.name } ?: return null
        if (target.length() > 1_048_576L) return null
        return runCatching {
            ctx.contentResolver.openInputStream(target.uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
    }

    /** 打开一个文件的输入流（2026-12-02：图片查看器用；打不开回 null）。 */
    fun openStream(ctx: Context, treeUri: String, sub: String, name: String): java.io.InputStream? = runCatching {
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return null
        val dir = dirOf(ctx, treeUri, t.dir) ?: return null
        val f = dir.findFile(t.name) ?: return null
        if (!f.isFile) return null
        ctx.contentResolver.openInputStream(f.uri)
    }.getOrNull()

    /** 一个文件的字节数（拿不到回 -1；2026-12-02 回收站列表用）。 */
    fun sizeIn(ctx: Context, treeUri: String, sub: String, name: String): Long = runCatching {
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return -1L
        val dir = dirOf(ctx, treeUri, t.dir) ?: return -1L
        val f = dir.findFile(t.name) ?: return -1L
        if (!f.isFile) return -1L
        f.length()
    }.getOrDefault(-1L)

    /** 在工作区里写（覆盖同名）一个文本文件。 */
    fun writeText(ctx: Context, treeUri: String, name: String, text: String): Boolean =
        writeTextIn(ctx, treeUri, "", name, text)

    /** 同上，可指定子目录（目录不存在就建）。 */
    /**
     * 往文件里写文本。
     *
     * @param append 真 = **追加**到末尾（2026-12-01 用户要求「帮我把 xx 追加写入 xx」）；
     *               假 = 覆盖整份。追加时走 `openOutputStream(uri, "wa")` —— 直接 `"w"` 会截断，
     *               那就变成「追加好几次只剩最后一条」，这种 bug 从界面上看不出来。
     */
    fun writeTextIn(
        ctx: Context,
        treeUri: String,
        sub: String,
        name: String,
        text: String,
        append: Boolean = false
    ): Boolean = runCatching {
        // **名字里带 '/' 就拆成目录 + 文件名**（2026-12-02 修 `(invalid)`）：
        // 模型常写 {"name":"cx-listening-helper/a.js"}，以前 fileNameOf 回空串 →
        // createFile(mime, "") → Android 造一个叫 `(invalid)` 的文件并返回成功。
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return false
        val dir = dirOfOrCreate(ctx, treeUri, t.dir) ?: return false
        val exist = dir.findFile(t.name)
        val target = if (exist != null && exist.isFile) exist
        else createChecked(dir, t.name, mimeOf(t.name)) ?: return false
        val mode = if (append) "wa" else "w"
        ctx.contentResolver.openOutputStream(target.uri, mode)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        true
    }.getOrDefault(false)

    /** 删一个文件。**只删文件，不递归删目录**（免得一句「删掉」把整个工作区清了）。 */
    fun delete(ctx: Context, treeUri: String, name: String): Boolean = deleteIn(ctx, treeUri, "", name)

    fun deleteIn(ctx: Context, treeUri: String, sub: String, name: String): Boolean = runCatching {
        val t = WorkspacePath.normalize(sub, name)
        if (!t.ok) return false
        val dir = dirOf(ctx, treeUri, t.dir) ?: return false
        val f = dir.findFile(t.name) ?: return false
        if (f.isDirectory) return false
        f.delete()
    }.getOrDefault(false)

    /**
     * 新建一个文件夹。
     *
     * 名字会清洗（`/`、`\`、`:` 这些换成 `_`），**已存在就回 false**，
     * 免得 SAF 在部分厂商 ROM 上悄悄建一个「新文件夹 (1)」。
     */
    fun createDir(ctx: Context, treeUri: String, sub: String, name: String): Boolean = runCatching {
        val t = WorkspacePath.normalize(sub, name)
        val clean = t.name
        if (clean.isBlank()) return false
        val parent = dirOfOrCreate(ctx, treeUri, t.dir) ?: return false
        if (!parent.isDirectory) return false
        if (parent.findFile(clean) != null) return false
        parent.createDirectory(clean) != null
    }.getOrDefault(false)

    /**
     * 复制一个文件（同一目录内换名，或者复制进子目录）。
     *
     * SAF 没有「复制」这个动作，只能「读出来 → 在新位置建文件 → 写回去」；
     * 超过 8 MB 的文件不复制（本应用是学习工具，不搬大文件，也不该悄悄占内存）。
     */
    fun copy(ctx: Context, treeUri: String, sub: String, from: String, toSub: String, to: String): Boolean =
        runCatching {
            val srcT = WorkspacePath.normalize(sub, from)
            if (!srcT.ok) return false
            val srcDir = dirOf(ctx, treeUri, srcT.dir) ?: return false
            val src = srcDir.findFile(srcT.name) ?: return false
            if (!src.isFile || src.length() > MAX_COPY) return false
            val bytes = ctx.contentResolver.openInputStream(src.uri)?.use { it.readBytes() } ?: return false
            val dstT = WorkspacePath.normalize(toSub, to)
            if (!dstT.ok) return false
            val dstDir = dirOfOrCreate(ctx, treeUri, dstT.dir) ?: return false
            val exist = dstDir.findFile(dstT.name)
            val target = if (exist != null && exist.isFile) exist
            else createChecked(dstDir, dstT.name, mimeOf(dstT.name)) ?: return false
            ctx.contentResolver.openOutputStream(target.uri)?.use { it.write(bytes) }
            true
        }.getOrDefault(false)

    /** 把工作区里的几个文件压成一个 zip 放回工作区。 */
    fun zip(ctx: Context, treeUri: String, names: List<String>, zipName: String): Boolean = runCatching {
        val dir = DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri)) ?: return false
        val files = ArrayList<Pair<String, ByteArray>>()
        for (n in names) {
            val t = WorkspacePath.normalize("", n)
            if (!t.ok || t.dir.isNotBlank()) continue   // zip 只收工作区根目录下的文件
            val f = dir.findFile(t.name) ?: continue
            if (!f.isFile) continue
            val b = ctx.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } ?: continue
            files.add(n to b)
        }
        if (files.isEmpty()) return false
        val bytes = ArchiveTool.zip(files)
        val zipT = WorkspacePath.normalize("", zipName)
        if (!zipT.ok || zipT.dir.isNotBlank()) return false
        val exist = dir.findFile(zipT.name)
        val target = if (exist != null && exist.isFile) exist
        else createChecked(dir, zipT.name, "application/zip") ?: return false
        ctx.contentResolver.openOutputStream(target.uri)?.use { it.write(bytes) }
        true
    }.getOrDefault(false)

    /** 解压工作区里的一个 zip，条目写回工作区（名字已安全化，不会往外跑）。 */
    /**
     * **解压到以压缩包命名的文件夹里**（2026-12-01 用户报的 bug：以前把 `a/b.png` 压成 `a_b.png`
     * 平铺到同级目录，于是 `素材.zip` 解出来是 `素材_1.jpg`、`素材_2.jpg`，看着像"解到外面去了"）。
     *
     * 现在的行为：
     * - 先在当前目录建（或复用）一个以压缩包命名的文件夹 `素材/`；
     * - 压缩包里的层级**原样保留**（`a/b/c.png` → `素材/a/b/c.png`）；
     * - `../`、绝对路径这类条目一律丢弃（见 [ZipPlan]，防 zip slip）。
     *
     * @param into 指定解到哪个已有子目录（留空 = 用压缩包名建一个）
     * @return 解出来的文件数（0 = 失败或空包）
     */
    fun unzip(ctx: Context, treeUri: String, zipName: String, into: String = ""): Int = runCatching {
        val root = DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri)) ?: return 0
        val zipT = WorkspacePath.normalize("", zipName)
        if (!zipT.ok || zipT.dir.isNotBlank()) return 0
        val f = root.findFile(zipT.name) ?: return 0
        val bytes = ctx.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } ?: return 0
        val r = ArchiveTool.unzip(bytes)
        if (!r.ok) return 0
        val folder = if (into.isBlank()) ZipPlan.folderNameOf(zipName) else into.trim().trim('/')
        // **压缩包里自带一层同名根目录就剥掉**（2026-12-02 用户报的「解压嵌套两层」）：
        // `素材.zip` 里本来就是 `素材/…`，再解进 `素材/` 就成了 `素材/素材/…`。
        // 只在「根目录名 == 目标文件夹名」时才剥 —— 名字对不上（比如 `2026/a.png` 解到 `解压/`）
        // 就保留那一层，不能替用户把年份目录删掉。
        val zipRoot = ZipPlan.stripCommonRoot(r.entries.map { it.name })
        val strip = if (zipRoot.isNotBlank() && zipRoot.equals(folder, true)) zipRoot else ""
        val base = dirOfOrCreate(ctx, treeUri, folder) ?: return 0
        var n = 0
        for (e in r.entries) {
            if (ZipPlan.isDirEntry(e.name)) continue
            val segs = ZipPlan.entryPathOf(ZipPlan.stripRoot(e.name, strip))
            if (segs.size < 2) {
                // 顶层文件也要写进文件夹里
                if (segs.isEmpty()) continue
                val name = segs.last()
                val exist = base.findFile(name)
                val target = if (exist != null && exist.isFile) exist else base.createFile("application/octet-stream", name) ?: continue
                ctx.contentResolver.openOutputStream(target.uri)?.use { it.write(e.bytes) }
                n++
                continue
            }
            // 逐级建目录（保留层级）
            var cur = base
            var bad = false
            for (i in 0 until segs.size - 1) {
                val sub = cur.findFile(segs[i])
                cur = if (sub != null && sub.isDirectory) sub else (cur.createDirectory(segs[i]) ?: run { bad = true; cur })
                if (bad) break
            }
            if (bad) continue
            val name = segs.last()
            val exist = cur.findFile(name)
            val target = if (exist != null && exist.isFile) exist else cur.createFile("application/octet-stream", name) ?: continue
            ctx.contentResolver.openOutputStream(target.uri)?.use { it.write(e.bytes) }
            n++
        }
        n
    }.getOrDefault(0)

    /**
     * 在工作区里改名/移动（同一目录内）：`from` → `to`。
     *
     * SAF 的 `renameTo` 只在同一父目录下可靠，所以 `to` 里有 `/` 就只取最后一段当新名。
     */
    fun move(ctx: Context, treeUri: String, from: String, to: String): Boolean = moveIn(ctx, treeUri, "", from, to)

    fun moveIn(ctx: Context, treeUri: String, sub: String, from: String, to: String): Boolean = runCatching {
        val fromT = WorkspacePath.normalize(sub, from)
        val toT = WorkspacePath.normalize(sub, to)
        if (!fromT.ok || !toT.ok) return false
        // 目标换了目录：SAF 的 renameTo 跨目录不可靠，走「复制 + 删原」
        if (toT.dir != fromT.dir) {
            val copied = copy(ctx, treeUri, fromT.dir, fromT.name, toT.dir, toT.name)
            if (!copied) return false
            return deleteIn(ctx, treeUri, fromT.dir, fromT.name)
        }
        val dir = dirOf(ctx, treeUri, fromT.dir) ?: return false
        val src = dir.findFile(fromT.name) ?: return false
        src.renameTo(toT.name)
    }.getOrDefault(false)

    // ────────────────────────── 内部 ──────────────────────────

    /** 单次复制的上限（字节）。 */
    const val MAX_COPY = 8L * 1024 * 1024

    /**
     * 建文件并**核对系统给的真实名字**（2026-12-02）。
     *
     * `DocumentsContract` 在 displayName 为空时会造一个 `(invalid)` 的文件**并返回成功** ——
     * 用户看到的就是一堆 `(invalid)`。这里发现就删掉、回 null；系统只是改了名（加后缀）
     * 就 `renameTo` 改回来，改不回来同样删掉并失败。
     */
    private fun createChecked(dir: DocumentFile, want: String, mime: String): DocumentFile? {
        if (want.isBlank()) return null
        val created = runCatching { dir.createFile(mime, want) }.getOrNull() ?: return null
        val actual = runCatching { created.name }.getOrNull()
        if (WorkspacePath.isInvalidName(actual)) {
            runCatching { created.delete() }
            return null
        }
        if (WorkspacePath.needsRename(want, actual)) {
            val renamed = runCatching { created.renameTo(want) }.getOrDefault(false)
            if (!renamed) {
                runCatching { created.delete() }
                return null
            }
        }
        return created
    }

    /** 只接受单层文件名：带 `/` 或 `..` 的一律当非法（防走出工作区）。 */
    fun fileNameOf(name: String): String {
        val n = name.trim()
        if (n.isEmpty()) return ""
        if (n.contains('/') || n.contains('\\') || n.contains("..")) return ""
        return n
    }

    /** 名字清洗：Android 与 Windows 都不接受的字符换成 `_`。 */
    fun safeName(raw: String): String {
        val s = raw.trim().map { ch ->
            if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch
        }.joinToString("")
        return s.trim().trimEnd('.').ifBlank { "" }
    }

    /** 解析 `sub`（逐级往下）；任何一级不是目录就回 null。 */
    private fun dirOf(ctx: Context, treeUri: String, sub: String): DocumentFile? {
        if (treeUri.isBlank()) return null
        val root = runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri)) }.getOrNull() ?: return null
        if (sub.isBlank()) return root
        if (sub.contains("..")) return null
        var cur = root
        for (seg in sub.split('/').map { it.trim() }.filter { it.isNotEmpty() }) {
            cur = cur.findFile(seg) ?: return null
            if (!cur.isDirectory) return null
        }
        return cur
    }

    /** 同上，但缺的目录会一级级建出来（写文件/复制时用）。 */
    private fun dirOfOrCreate(ctx: Context, treeUri: String, sub: String): DocumentFile? {
        if (treeUri.isBlank()) return null
        val root = runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri)) }.getOrNull() ?: return null
        if (sub.isBlank()) return root
        if (sub.contains("..")) return null
        var cur = root
        for (seg in sub.split('/').map { it.trim() }.filter { it.isNotEmpty() }) {
            val safe = safeName(seg).ifBlank { return null }
            val found = cur.findFile(safe)
            cur = if (found != null && found.isDirectory) found
            else cur.createDirectory(safe) ?: return null
        }
        return cur
    }

    /** 按扩展名猜 MIME（只影响系统给这个文件配什么图标）。 */
    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "md", "log", "csv" -> "text/plain"
        "json" -> "application/json"
        "sh" -> "text/x-shellscript"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    private fun sizeText(bytes: Long): String = when {
        bytes < 1024 -> bytes.toString() + " B"
        bytes < 1024 * 1024 -> (bytes / 1024).toString() + " KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    /** 说明（设置页显示）。 */
    const val NOTE =
        "AI 只能在你选的这个目录里动文件：能进子目录、能读能写能改名能复制能删文件，" +
            "但删不了文件夹，也出不了这个目录。"
}
