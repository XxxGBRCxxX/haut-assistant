package com.haut.assistant.ai

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * **检查点 / 回收站的真实落地**（2026-12-02，A4/B4）。
 *
 * 检查点把「动手前的原内容」存进应用私有目录（`filesDir/checkpoints/<id>/`），
 * 回收站把删掉的文件挪进工作区的 `.trash/<时间>/`。两者都不依赖 root，也不动系统目录。
 *
 * 上限：一个检查点最多 [MAX_FILES] 个文件、共 [MAX_BYTES]；回收站只保留最近 [KEEP_TRASH] 批
 * （超了从最旧的开始删，避免把用户存储吃满）。
 */
object CheckpointStore {

    const val MAX_FILES = 40
    const val MAX_BYTES = 32L * 1024 * 1024
    const val KEEP_TRASH = 10

    // ────────────────────────── 检查点 ──────────────────────────

    fun root(ctx: Context): File = File(ctx.filesDir, "checkpoints").apply { mkdirs() }

    /**
     * 存一份检查点。
     *
     * @param names 工作区文件名（可带子目录）
     * @return 快照；没有可存的文件回 null
     */
    fun save(ctx: Context, names: List<String>, reason: String, tree: String): SnapshotPlan.Snapshot? {
        if (tree.isBlank() || names.isEmpty()) return null
        val id = SnapshotPlan.newId()
        val dir = File(root(ctx), id).apply { mkdirs() }
        val entries = ArrayList<SnapshotPlan.Entry>()
        var total = 0L
        for ((i, n) in names.distinct().take(MAX_FILES).withIndex()) {
            val t = WorkspacePath.normalize("", n)
            if (!t.ok) continue
            val bytes = Workspace.readBytesIn(ctx, tree, t.dir, t.name, (MAX_BYTES - total).toInt().coerceAtLeast(1))
                ?: continue
            if (total + bytes.size > MAX_BYTES) break
            runCatching { File(dir, "f$i.bin").writeBytes(bytes) }.getOrNull() ?: continue
            entries.add(SnapshotPlan.Entry(t.dir + (if (t.dir.isEmpty()) "" else "/") + t.name, bytes.size, sha1(bytes)))
            total += bytes.size
        }
        if (entries.isEmpty()) {
            dir.deleteRecursively()
            return null
        }
        val snap = SnapshotPlan.Snapshot(id, System.currentTimeMillis(), reason, entries)
        runCatching { File(dir, "manifest.txt").writeText(SnapshotPlan.encodeSnapshot(snap), Charsets.UTF_8) }
        return snap
    }

    /** 最近多少份（新的在前）。 */
    fun list(ctx: Context, limit: Int = 20): List<SnapshotPlan.Snapshot> {
        val dirs = root(ctx).listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name } ?: return emptyList()
        val out = ArrayList<SnapshotPlan.Snapshot>()
        for (d in dirs) {
            val f = File(d, "manifest.txt")
            if (!f.isFile) continue
            SnapshotPlan.decodeSnapshot(runCatching { f.readText() }.getOrDefault(""))?.let { out.add(it) }
            if (out.size >= limit) break
        }
        return out
    }

    /**
     * 还原一份检查点里的文件（默认全部）。
     *
     * @return 还原了几个
     */
    fun restore(ctx: Context, tree: String, id: String, only: List<String> = emptyList()): Int {
        if (tree.isBlank()) return 0
        val dir = File(root(ctx), File(id).name)
        val snap = SnapshotPlan.decodeSnapshot(
            runCatching { File(dir, "manifest.txt").readText() }.getOrDefault("")
        ) ?: return 0
        var n = 0
        for ((i, e) in snap.entries.withIndex()) {
            if (only.isNotEmpty() && e.path !in only) continue
            val bytes = runCatching { File(dir, "f$i.bin").readBytes() }.getOrNull() ?: continue
            val t = WorkspacePath.normalize("", e.path)
            if (!t.ok) continue
            if (Workspace.writeBytesIn(ctx, tree, t.dir, t.name, bytes)) n++
        }
        return n
    }

    // ────────────────────────── 回收站 ──────────────────────────

    /** 删除前先挪进回收站。成功回回收站里的相对路径。 */
    fun trash(ctx: Context, tree: String, name: String): String? {
        val t = WorkspacePath.normalize("", name)
        if (!t.ok) return null
        val bytes = Workspace.readBytesIn(ctx, tree, t.dir, t.name, 64 * 1024 * 1024) ?: return null
        val dir = SnapshotPlan.trashDir()
        if (!Workspace.writeBytesIn(ctx, tree, dir, t.name, bytes)) return null
        if (!Workspace.deleteIn(ctx, tree, t.dir, t.name)) {
            // 删不掉就把回收站里那份也撤掉，别留个「看起来删了其实没删」的状态
            Workspace.deleteIn(ctx, tree, dir, t.name)
            return null
        }
        pruneTrash(ctx, tree)
        return dir + "/" + t.name
    }

    /** 回收站里有什么（按目录新的在前）。 */
    fun trashList(ctx: Context, tree: String): List<SnapshotPlan.Trashed> {
        val rootName = ".trash"
        if (!Workspace.hasDir(ctx, tree, rootName)) return emptyList()
        val dirs = Workspace.listIn(ctx, tree, rootName).filter { it.endsWith("/") }.sortedDescending()
        val out = ArrayList<SnapshotPlan.Trashed>()
        for (d in dirs.take(KEEP_TRASH)) {
            val dir = rootName + "/" + d.trimEnd('/')
            for (n in Workspace.listIn(ctx, tree, dir)) {
                if (n.endsWith("/")) continue
                val size = Workspace.sizeIn(ctx, tree, dir, n).coerceAtLeast(0L)
                out.add(SnapshotPlan.Trashed(dir, n, size, 0L))
            }
        }
        return out
    }

    /** 从回收站还原一个文件回工作区根目录。 */
    fun trashRestore(ctx: Context, tree: String, dir: String, name: String): Boolean {
        val bytes = Workspace.readBytesIn(ctx, tree, dir, name, 64 * 1024 * 1024) ?: return false
        if (!Workspace.writeBytesIn(ctx, tree, "", name, bytes)) return false
        Workspace.deleteIn(ctx, tree, dir, name)
        return true
    }

    /** 只留最近 [KEEP_TRASH] 批。 */
    private fun pruneTrash(ctx: Context, tree: String) {
        val dirs = Workspace.listIn(ctx, tree, ".trash").filter { it.endsWith("/") }.sortedDescending()
        for (old in dirs.drop(KEEP_TRASH)) {
            // 工作区没有「递归删目录」的接口，逐个文件删；删不动的留着
            val d = ".trash/" + old.trimEnd('/')
            for (n in Workspace.listIn(ctx, tree, d)) {
                if (!n.endsWith("/")) Workspace.deleteIn(ctx, tree, d, n)
            }
        }
    }

    // ────────────────────────── 小工具 ──────────────────────────

    fun sha1(bytes: ByteArray): String = runCatching {
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}
