package com.haut.assistant.transfer

import java.io.InputStream
import java.util.Locale

/**
 * 名单里的一条：这次会话允许别人下载的那个文件**叫什么、多大**。
 *
 * [name] 是**已经清洗过**的名字（见 [ShareList.sanitize]），也是 HTTP 路由 `/f/<名字>`
 * 里那个名字 —— 别的名字一律不存在。[size] 是字节数，**-1 表示提供方没告诉我们多大**
 * （`Content-Length` 那一行就不写，让对端读到连接关闭为止）；这里**绝不拿 0 冒充不知道**，
 * 0 是一个合法的空文件。
 */
data class ShareEntry(val name: String, val size: Long)

/**
 * 一次会话能拿到的文件（纯逻辑只认名字与大小，真字节由平台层给）。
 *
 * 为什么要有这一层：HTTP 服务那一层不该认识 `Uri`、也不该认识 `ContentResolver`，
 * 它只要「有哪些名字」与「打开某个名字拿一串字节」。这样白名单判断与目录穿越那一类
 * 事情全部发生在名字这一层，服务那一层永远拿不到一个路径。
 */
interface ShareSource {

    /** 这次会话的全部文件，顺序就是界面上的顺序。 */
    val entries: List<ShareEntry>

    /** 某个名字的字节数；不知道就回 -1。名字不在名单里也回 -1。 */
    fun sizeOf(name: String): Long

    /** 打开某个名字读书节；名字不在名单里、或者这份文件这会儿打不开，回 null。 */
    fun open(name: String): InputStream?
}

/**
 * 可下载文件名单的构建与查找。**纯逻辑**：零 `android.*`，所以每一条判据都能用普通 JVM 单测钉住。
 *
 * ## 两条不能松的规矩
 *
 * 1. **名字是唯一的钥匙，永远不许拼路径**：`/f/<名字>` 里的名字解码之后与名单**整串相等**
 *    才算命中（[find]）。所以 `..%2F..%2Fdata%2Fdata` 这种请求解码出来是
 *    `../../data/data`，它不等于名单里任何一条，直接 404 —— 目录穿越**在结构上**
 *    就不可能发生，而不是靠过滤几个字符去挡。
 * 2. **清洗是防守，不是通行证**：文件名来自别的应用的提供方（相册、网盘、下载器……），
 *    里头可能有路径分隔符、控制字符、超长名字。清洗保证界面、HTML、下载头里写出去的
 *    是一个正常的名字；它**不**替我们决定能不能访问 —— 那是第 1 条的事。
 *
 * ## 为什么去重要按大小写不敏感
 * 手机上到处是 FAT / exFAT（外置存储卡、U 盘），它们**不区分大小写**：
 * 名单里同时有 `A.jpg` 与 `a.jpg` 时，对端存下来后一个会把前一个覆盖掉，
 * 而且**不可逆**。所以去重时按小写比对，第二个变成 `a (2).jpg`。
 */
object ShareList {

    /** 名字清洗之后什么都不剩时用的替身。它不是一个真文件名，是「我们认不出这个名字」的照实说法。 */
    const val FALLBACK_NAME = "未命名文件"

    /** 名字长度上限（含扩展名）。太长的一串会让下载头、列表行、卡上的字都难看，也不是真文件名。 */
    const val MAX_NAME_LENGTH = 80

    /** 文件系统里不能出现的字符。清洗时一律换成下划线，**不删** —— 删了会让两个不同的名字变同一个。 */
    private val ILLEGAL = setOf('/', '\\', ':', '*', '?', '<', '>', '|', '"')

    /** 短扩展名最多留这么长（`.docx` 是 5，给到 12 足够）。 */
    private const val EXT_MAX = 12

    /**
     * 把提供方给的原名洗成一个能安全写进界面与 HTTP 头的名字。
     *
     * 依次做四件事
     *   1. **只取最后一段**：按 `/` 与 `\` 切开取尾巴，`../a/b.txt` 只剩 `b.txt`；
     *   2. 删掉控制字符（`0x00`-`0x1F`、`0x7F`），把 [ILLEGAL] 里的字符换成下划线；
     *   3. 去掉首尾空白与结尾的点（Windows 上以点结尾的名字存不下去）；
     *   4. 剩下的为空、或者正好是 `.` 与 `..`，回 [FALLBACK_NAME]；太长按 [shorten] 截。
     *
     * 注意这里**故意不删开头的点**：`.gitignore` 是一个正常的文件名，把点删掉才是猜。
     */
    fun sanitize(raw: String?): String {
        val tail = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val b = StringBuilder(tail.length)
        for (ch in tail) {
            if (ch.code < 0x20 || ch.code == 0x7F) continue
            if (ch in ILLEGAL) {
                b.append('_')
                continue
            }
            b.append(ch)
        }
        val trimmed = b.toString().trim().trimEnd('.')
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return FALLBACK_NAME
        return if (trimmed.length <= MAX_NAME_LENGTH) trimmed else shorten(trimmed)
    }

    /**
     * 把界面上选中的那几个文件编成这次会话的名单。
     *
     * **条数与顺序与入参一一对应**：平台层就是靠这个把 [ShareEntry] 与它自己的 `Uri`
     * 按位对上的（见 `SharePick.sourceOf`），所以这里**不许丢条、不许换序**，
     * 重名靠 [unique] 改名而不是丢掉后面那条。
     */
    fun build(picked: List<ShareEntry>): List<ShareEntry> {
        val out = ArrayList<ShareEntry>(picked.size)
        val used = HashSet<String>()
        for (item in picked) {
            val name = unique(sanitize(item.name), used)
            used.add(keyOf(name))
            out.add(ShareEntry(name, item.size))
        }
        return out
    }

    /**
     * 按名字查一条。**整串相等**才算命中（大小写**敏感**：名单里那一个名字就是唯一正确的写法，
     * 对端拿到什么名字就照着请求什么名字），查不到回 null。
     *
     * 这里**不对请求做任何宽容**（不去首尾空白、不忽略大小写、不试各种变体）：
     * 名单里的名字本来就是清洗过的，一个带空白的请求只可能来自一个我们不认识的名字，
     * 那它就该是没找到。宽容的比对是白名单最容易被绕开的地方。
     *
     * 这里没有、也不该有任何「把路径拼起来再去问文件系统」的动作。
     */
    fun find(entries: List<ShareEntry>, requested: String?): ShareEntry? {
        if (requested.isNullOrEmpty()) return null
        for (e in entries) {
            if (e.name == requested) return e
        }
        return null
    }

    /** 重名时给后一条起的新名字：`a.txt` → `a (2).txt` → `a (3).txt`。 */
    private fun unique(base: String, used: Set<String>): String {
        if (keyOf(base) !in used) return base
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = stem + " (" + n + ")" + ext
            if (keyOf(candidate) !in used) return candidate
            n += 1
        }
    }

    /** FAT / exFAT 那一套的比对口径。 */
    private fun keyOf(name: String): String = name.lowercase(Locale.US)

    /** 太长的名字：留住扩展名，从**前面**砍 —— 同一个相册里导出的文件名，区别通常在尾巴上。 */
    private fun shorten(name: String): String {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= EXT_MAX) name.substring(dot) else ""
        val keep = (MAX_NAME_LENGTH - ext.length).coerceAtLeast(1)
        return name.take(keep) + ext
    }
}
