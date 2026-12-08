package com.haut.assistant.ai

/**
 * **glob 匹配**（2026-12-02，B3）：星级通配（跨目录与不跨目录两种）、问号单字符、花括号二选一。
 *
 * 工作区工具以前只能「名字里包含某段字」，要找「所有 kt 文件」得自己拼。
 * 这里给 `file.find` / `file.grep` 一个统一的 glob：`*` 不跨 `/`，`**` 跨任意层，
 * `?` 一个字符，`{a,b}` 二选一（够用，不做完整 POSIX 字符类）。
 *
 * 纯逻辑，零 android 依赖。
 */
object GlobPlan {

    /** 这个路径匹不匹配这个 glob（大小写默认不敏感，Windows 与手机上都少踩坑）。 */
    fun match(glob: String, path: String, ignoreCase: Boolean = true): Boolean {
        val g = glob.trim().replace('\\', '/')
        val p = path.trim().replace('\\', '/').trimStart('/')
        if (g.isEmpty()) return false
        val re = toRegex(g, ignoreCase) ?: return false
        return re.matches(p)
    }

    /** 把 glob 翻成正则（认不出回 null，不抛）。 */
    fun toRegex(glob: String, ignoreCase: Boolean = true): Regex? = runCatching {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            val c = glob[i]
            when {
                c == '*' && i + 1 < glob.length && glob[i + 1] == '*' -> {
                    // `**/` 允许零层
                    if (i + 2 < glob.length && glob[i + 2] == '/') {
                        sb.append("(?:.*/)?")
                        i += 3
                        continue
                    }
                    sb.append(".*")
                    i += 2
                    continue
                }
                c == '*' -> sb.append("[^/]*")
                c == '?' -> sb.append("[^/]")
                c == '{' -> {
                    val end = glob.indexOf('}', i + 1)
                    if (end > i) {
                        val alts = glob.substring(i + 1, end).split(',')
                            .joinToString("|") { Regex.escape(it.trim()) }
                        sb.append("(?:").append(alts).append(")")
                        i = end + 1
                        continue
                    }
                    sb.append(Regex.escape(c.toString()))
                }
                else -> sb.append(Regex.escape(c.toString()))
            }
            i++
        }
        sb.append("$")
        if (ignoreCase) Regex(sb.toString(), RegexOption.IGNORE_CASE) else Regex(sb.toString())
    }.getOrNull()

    /** 给人看的一句：`*.kt → 12 个文件`。 */
    fun summary(glob: String, hits: Int): String = glob + " → " + hits + " 个文件"
}
