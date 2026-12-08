package com.haut.assistant.ai

/**
 * **文件域的纯逻辑**（2026-12-01 用户要求：批量重命名规则 / 全文搜索 / 内建预览判定）。
 *
 * 这三件事的共同点：**判断"该不该这样改、该不该显示"** 是纯逻辑，落盘才是 IO。
 * 所以先把规则、匹配、可预览判定抽出来，单测能覆盖，界面只负责画。
 */
object FileOpsEx {

    // ───────────────── 批量重命名 ─────────────────

    /** 重命名规则。 */
    data class Rule(
        /** 模板：支持 `{n}`（序号）、`{name}`（原名去扩展名）、`{ext}`（扩展名）、`{date}`（yyyyMMdd）。 */
        val pattern: String = "{name}_{n}",
        /** 起始序号。 */
        val start: Int = 1,
        /** 序号位数（不足补 0）。 */
        val pad: Int = 2,
        /** 保留原扩展名（关掉就按模板里的 `{ext}` 来，没有就丢）。 */
        val keepExt: Boolean = true,
        /** 是否把空格换成下划线。 */
        val snake: Boolean = false
    )

    /**
     * 按规则算出新名字。**不碰磁盘**，纯字符串。
     *
     * 安全：结果里 `/` `\` `:` 等非法字符会被替换成 `_`，空结果回退成 `file`。
     */
    fun renameOf(name: String, index: Int, rule: Rule, date: String = ""): String {
        val dot = name.lastIndexOf('.')
        val base0 = if (dot > 0) name.substring(0, dot) else name
        val ext0 = if (dot > 0) name.substring(dot + 1) else ""
        val n = (rule.start + index).toString().padStart(rule.pad.coerceIn(1, 6), '0')
        var out = rule.pattern
            .replace("{n}", n)
            .replace("{name}", base0)
            .replace("{ext}", ext0)
            .replace("{date}", date)
        if (rule.keepExt && ext0.isNotBlank() && !out.endsWith("." + ext0)) out = "$out.$ext0"
        if (rule.snake) out = out.replace(Regex("\\s+"), "_")
        out = out.map { ch -> if (ch in "/\\:*?\"<>|" || ch.isISOControl()) '_' else ch }.joinToString("")
            .trim().trimEnd('.').trimStart('.')
        if (out.isBlank()) out = "file" + (if (ext0.isBlank()) "" else "." + ext0)
        return out.take(120)
    }

    /** 批量：返回 `序号 → 新名`，并标出重名冲突（同一批里撞名字的第二个开始标冲突）。 */
    fun planRename(names: List<String>, rule: Rule, date: String = ""): List<Pair<String, String>> {
        val used = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        names.forEachIndexed { i, n ->
            var target = renameOf(n, i, rule, date)
            var k = 2
            while (!used.add(target.lowercase())) {          // 忽略大小写防 FAT 覆盖
                val dot = target.lastIndexOf('.')
                target = if (dot > 0) target.substring(0, dot) + "_" + k + target.substring(dot)
                else target + "_" + k
                k++
            }
            out.add(n to target)
        }
        return out
    }

    // ───────────────── 全文搜索 ─────────────────

    /** 一条命中。 */
    data class Hit(val path: String, val line: Int, val text: String)

    /**
     * 在一个文本里找关键词（**忽略大小写**），返回前 [max] 条命中（带行号、行内容截断 120 字）。
     * 二进制（含 NUL）一律不搜 —— 搜出来也是乱码。
     */
    fun searchIn(path: String, content: String, keyword: String, max: Int = 20): List<Hit> {
        val k = keyword.trim()
        if (k.length < 2 || content.isEmpty()) return emptyList()
        if (content.contains('\u0000')) return emptyList()
        val out = ArrayList<Hit>()
        content.lineSequence().forEachIndexed { i, line ->
            if (out.size < max && line.contains(k, ignoreCase = true)) {
                out.add(Hit(path, i + 1, line.trim().take(120)))
            }
        }
        return out
    }

    /** 这个扩展名能不能当文本搜。 */
    fun isTextExt(ext: String): Boolean = ext.lowercase() in setOf(
        "txt", "md", "json", "xml", "csv", "log", "ini", "kt", "java", "py", "js", "ts", "html", "css",
        "yml", "yaml", "properties", "gradle", "sh", "bat", "ps1"
    )

    // ───────────────── 内建预览 ─────────────────

    /** 预览种类。 */
    enum class Preview(val label: String) {
        IMAGE("图片"), PDF("PDF"), TEXT("文本"), OFFICE("Office 文字"), VIDEO("视频"), AUDIO("音频"), NONE("不支持")
    }

    /** 按扩展名判可预览种类（Office 只预览文字，见 `office.read`）。 */
    fun previewOf(ext: String): Preview = when (ext.lowercase()) {
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic" -> Preview.IMAGE
        "pdf" -> Preview.PDF
        "mp4", "mkv", "webm", "3gp" -> Preview.VIDEO
        "mp3", "wav", "m4a", "flac", "ogg" -> Preview.AUDIO
        "docx", "xlsx", "pptx" -> Preview.OFFICE
        else -> if (isTextExt(ext)) Preview.TEXT else Preview.NONE
    }

    /** 预览上限（超过就提示"太大"，避免一次把内存吃光）。 */
    fun previewLimitBytes(p: Preview): Long = when (p) {
        Preview.IMAGE -> 12L * 1024 * 1024
        Preview.PDF -> 24L * 1024 * 1024
        Preview.VIDEO, Preview.AUDIO -> 200L * 1024 * 1024
        else -> 2L * 1024 * 1024
    }
}
