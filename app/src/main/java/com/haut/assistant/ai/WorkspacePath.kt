package com.haut.assistant.ai

/**
 * **工作区里的路径归一化**（2026-12-02 修「AI 写文件写出一堆 `(invalid)`」）。
 *
 * ## 事故现场
 * 用户让 AI「把脚本写进 `cx-listening-helper/`」，模型按直觉给了
 * `{"name":"cx-listening-helper/helper.js"}` —— 名字里带斜杠。老的 `fileNameOf`
 * 看到 `/` 就回空串（它只接受单层文件名），于是走到
 *
 * ```kotlin
 * dir.createFile(mime, "")      // displayName 是空串
 * ```
 *
 * Android 的 `ExternalStorageProvider` 对空 displayName 的处理是**造一个叫 `(invalid)` 的文件**，
 * 而且**返回成功** —— 于是内容写进去了，用户在文件管理器里看到的是 `(invalid)` 与
 * `(invalid) (1)`，完全不知道那是什么。这不是「写失败」，是「写成功但名字没了」，
 * 比失败更难查。
 *
 * ## 现在的规矩
 * 1. 名字里带 `/` **不再当成非法**：拆成「目录 + 文件名」再写（模型脑子里就是这样）；
 * 2. 拆完还是空（例如全是 `///`）→ 直接判非法，**不去 createFile**；
 * 3. createFile 之后**回读真实名字**：`null` / 空 / 以 `(invalid)` 开头 → 删掉并报失败；
 *    只是被系统改了名（比如加了后缀）→ `renameTo` 改回来，改不回来也算失败。
 *
 * 纯逻辑，零 android 依赖，单测钉着。
 */
object WorkspacePath {

    /** 归一化结果。 */
    data class Target(val dir: String, val name: String) {
        /** 能不能拿去写（false = 调用方必须直接失败，别碰 createFile）。 */
        val ok: Boolean get() = name.isNotBlank()
    }

    /**
     * 把「用户/模型给的名字」拆成 (子目录, 文件名)。
     *
     * - `a/b/c.txt` + 空目录 → (`a/b`, `c.txt`)
     * - `a/b/c.txt` + 已有目录 `x` → (`x/a/b`, `c.txt`)
     * - 开头 `/` 视为「从工作区根算起」，不保留前导斜杠
     * - `\\` 当 `/` 处理（模型有时给 Windows 路径）
     */
    fun normalize(dir: String, name: String): Target {
        val raw = name.trim().replace('\\', '/')
        val segs = raw.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." }
        if (segs.isEmpty()) return Target(dir.trim().trim('/'), "")
        val file = safeName(segs.last())
        val extra = segs.dropLast(1).map { safeName(it) }.filter { it.isNotEmpty() }
        val base = dir.trim().replace('\\', '/').trim('/')
            .split('/').map { it.trim() }.filter { it.isNotEmpty() }
        val merged = (base + extra).joinToString("/")
        return Target(merged, file)
    }

    /** 名字清洗：`\/:*?"<>|` 与控制字符换成 `_`，结尾的点去掉（Windows 与 SAF 都不接受）。 */
    fun safeName(raw: String): String = raw.trim().map { ch ->
        if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch
    }.joinToString("").trim().trimEnd('.')

    /**
     * 这个「真实名字」是不是系统给兜底的名字。
     *
     * `(invalid)` 是 `ExternalStorageProvider` 在 displayName 为空时的兜底名；
     * 后面还可能被加 ` (1)`、`(2)` 这种去重后缀，所以用前缀判断。
     */
    fun isInvalidName(actual: String?): Boolean {
        val n = actual?.trim().orEmpty()
        return n.isEmpty() || n.startsWith("(invalid)")
    }

    /**
     * 系统给的另一个名字与想要的不同（只差个后缀不算问题 —— 那种情况下调用方应改名回来）。
     *
     * 这里只回答「要不要尝试 renameTo」：不同就试，改不回来再由调用方判失败。
     */
    fun needsRename(want: String, actual: String?): Boolean {
        val a = actual?.trim().orEmpty()
        return a.isNotEmpty() && !isInvalidName(a) && a != want
    }
}
