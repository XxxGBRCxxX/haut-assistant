package com.haut.assistant.ai

/**
 * **解压时把东西放进哪儿**（2026-12-01 修：`xx.zip` 解出来散成一堆 `xx_A.png`，而不是放进 `xx/`）。
 *
 * 纯逻辑，零 android 依赖，单测能钉住：
 * - 目标文件夹名：`2026/素材.zip` → `素材`（去掉 `.zip`、去掉目录、去掉危险字符）；
 * - 压缩包里的条目路径：`a/b/c.png` → 目录 `["a","b"]` + 文件名 `c.png`（**保留层级**，不再压成下划线）；
 * - 不安全的条目（`../x`、绝对路径、空名）一律丢弃 —— 解压不允许跑出目标文件夹（zip slip）。
 */
object ZipPlan {

    /** 解压目标文件夹名（不带路径）。`xx.zip` → `xx`；认不出就用 `解压`。 */
    fun folderNameOf(zipName: String): String {
        val base = zipName.trim().substringAfterLast('/').substringAfterLast('\\')
        val noExt = base.removeSuffix(".ZIP").removeSuffix(".zip")
        val safe = noExt.filter { it.isLetterOrDigit() || it in " _-—（）()【】[]【】·." }
            .trim().trimEnd('.')
        return if (safe.isBlank()) "解压" else safe
    }

    /** 一个压缩包条目要落到哪儿：返回从目标文件夹往下的路径段（最后一段是文件名）。 */
    fun entryPathOf(entryName: String): List<String> {
        val raw = entryName.trim().replace('\\', '/')
        if (raw.isBlank()) return emptyList()
        if (raw.startsWith("/") || raw.contains("..")) return emptyList()   // zip slip
        val parts = raw.split("/").map { it.trim() }.filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return emptyList()
        // 每一段都过一遍安全字符（SAF 的 display name 不接受 / 与 NUL）
        val safe = parts.map { seg ->
            seg.map { ch -> if (ch.isISOControl() || ch == '/' || ch == '\\') '_' else ch }.joinToString("")
                .trim().trimEnd('.')
        }.filter { it.isNotEmpty() }
        return safe
    }

    fun isDirEntry(entryName: String): Boolean = entryName.trim().endsWith("/")

    /**
     * **压缩包里自带一层同名根目录时，剥掉它**（2026-12-02 用户报的 bug：解压会嵌套两层）。
     *
     * 现象：`素材.zip` 里本来就是 `素材/a.png`、`素材/b.png`，我们再解到 `素材/`，
     * 结果成了 `素材/素材/a.png` —— 看着像「套了两层」，用户得点两层才见到文件。
     *
     * 判据（保守，宁可多一层也不剥错）：
     * - 参与判断的条目至少有 1 个；
     * - **每一条**的第一段都相同；
     * - 每一条都至少有 2 段（`素材/a.png`），或者它就是那一层目录本身（`素材/`）；
     * - 那个名字不是 `.`、不是空。
     *
     * @param entryNames 压缩包里的原始条目名（目录条目带结尾 `/`）
     * @return 要剥掉的第一段（没有就回空串）
     */
    fun stripCommonRoot(entryNames: List<String>): String {
        val paths = entryNames.map { it.trim().replace('\\', '/') }
            .filter { it.isNotEmpty() && !it.startsWith("/") && !it.contains("..") }
        if (paths.isEmpty()) return ""
        val firsts = paths.map { it.trim('/').substringBefore('/') }
        val head = firsts.firstOrNull()?.trim().orEmpty()
        if (head.isEmpty() || head == ".") return ""
        if (firsts.any { it != head }) return ""
        // 允许「目录本身」这一条：`素材/` 去掉结尾斜杠后就只有一段
        val ok = paths.all { p ->
            val segs = p.trim('/').split("/").filter { it.isNotEmpty() }
            segs.size >= 2 || (segs.size == 1 && p.endsWith("/"))
        }
        return if (ok) head else ""
    }

    /** 剥掉 [stripCommonRoot] 给出的那一段（不匹配的原样返回）。 */
    fun stripRoot(entryName: String, root: String): String {
        if (root.isBlank()) return entryName
        val raw = entryName.trim().replace('\\', '/')
        val trimmed = raw.trimStart('/')
        if (!trimmed.startsWith(root + "/") && trimmed != root && trimmed != root + "/") return raw
        return trimmed.removePrefix(root).trimStart('/')
    }

    /** 给人看的一句话：`xx.zip → 解到 xx/（12 个文件，3 层目录）`。 */
    fun summary(zipName: String, files: Int, dirs: Int): String {
        val folder = folderNameOf(zipName)
        return zipName.substringAfterLast('/') + " → 解到「" + folder + "/」（" + files + " 个文件" +
            (if (dirs > 0) "，" + dirs + " 层目录" else "") + "）"
    }
}
