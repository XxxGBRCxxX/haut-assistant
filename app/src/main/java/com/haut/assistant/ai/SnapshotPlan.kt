package com.haut.assistant.ai

/**
 * **检查点与回收站的账本**（2026-12-02，A4/B4/B5）。
 *
 * 两件相关但不同的事：
 * - **检查点**：动文件前把「原内容」存一份（`filesDir/checkpoints/<id>/`），失败可整批回滚；
 * - **回收站**：用户删文件时不直接抹掉，而是移进工作区 `.trash/<时间>/`，可以恢复。
 *
 * 这一层只管**命名与清单的编解码**（纯逻辑）；真正的复制/还原在 `CheckpointStore` 与工作区那层。
 */
object SnapshotPlan {

    /** 一条被存下来的文件。 */
    data class Entry(val path: String, val bytes: Int, val sha1: String = "")

    /** 一次检查点。 */
    data class Snapshot(val id: String, val at: Long, val reason: String, val entries: List<Entry>)

    /** 回收站里的一件。 */
    data class Trashed(val dir: String, val name: String, val size: Long, val at: Long)

    /** 检查点 id：`20261202-101010-123`（时间戳 + 三位序号，同秒不撞）。 */
    fun newId(stampMs: Long = System.currentTimeMillis(), seq: Int = 0): String {
        val s = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(stampMs))
        return s + "-" + (seq.coerceIn(0, 999).toString().padStart(3, '0'))
    }

    /** 回收站目录名：`.trash/20261202-101010`。 */
    fun trashDir(stampMs: Long = System.currentTimeMillis()): String {
        val s = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(stampMs))
        return ".trash/" + s
    }

    /** 清单编码：一行一件 `path\u0001bytes\u0001sha1`。 */
    fun encodeEntries(list: List<Entry>): String = list.joinToString("\n") { e ->
        e.path.replace("\u0001", " ") + "\u0001" + e.bytes + "\u0001" + e.sha1
    }

    fun decodeEntries(raw: String): List<Entry> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Entry>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\u0001")
            if (f.size < 2) continue
            val path = f[0].trim()
            val bytes = f[1].toIntOrNull() ?: continue
            if (path.isEmpty()) continue
            out.add(Entry(path, bytes, f.getOrElse(2) { "" }.trim()))
        }
        return out
    }

    /** 检查点整个文件：头三行（id / 时间 / 原因）+ 空行 + 条目。 */
    fun encodeSnapshot(s: Snapshot): String = buildString {
        appendLine("id=" + s.id)
        appendLine("at=" + s.at)
        appendLine("reason=" + s.reason.replace("\n", " "))
        appendLine()
        append(encodeEntries(s.entries))
    }

    fun decodeSnapshot(raw: String): Snapshot? {
        if (raw.isBlank()) return null
        val parts = raw.split("\n\n", limit = 2)
        val head = parts[0].lines()
        fun h(key: String): String =
            head.firstOrNull { it.startsWith(key + "=") }?.substringAfter('=')?.trim().orEmpty()
        val id = h("id")
        if (id.isEmpty()) return null
        return Snapshot(
            id = id,
            at = h("at").toLongOrNull() ?: 0L,
            reason = h("reason"),
            entries = decodeEntries(parts.getOrElse(1) { "" })
        )
    }

    /** 给人看的一行：`#12 2026-12-02 10:10 · 写文件前 · 3 个文件 / 12 KB`。 */
    fun line(s: Snapshot): String {
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(s.at))
        val kb = s.entries.sumOf { it.bytes } / 1024
        return "#" + s.id + "  " + fmt + " · " + s.reason + " · " + s.entries.size + " 个文件 / " + kb + " KB"
    }

    /** 回收站条目一行。 */
    fun trashLine(t: Trashed): String {
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(t.at))
        return t.dir + "/" + t.name + "  " + fmt + "  " + (t.size / 1024) + " KB"
    }
}
