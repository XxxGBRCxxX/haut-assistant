package com.haut.assistant.xueshi

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * **把老师/同学发来的材料读进来**（2026-11-30 用户要求「支持导入压缩包与 excel」）。
 *
 * ## 两种来源、同一份目标
 * | 来源 | 结构 | 读出来的东西 |
 * |---|---|---|
 * | 压缩包 | `<根>/<六大类之一>/<活动名><N>学时/<截图>` | 记录（含截图）+ 从根目录名猜表头 |
 * | 汇总表 xlsx | 官方那张表（前两行是表头信息，正表五列） | 记录 + 完整表头 |
 *
 * 两种情况都可能带着**已经录过的条目**，所以 [merge] 按「类别 + 名称 + 学时」去重，
 * 重复的不覆盖原记录（原记录可能有用户自己补的截图与备注）。
 *
 * ## 三条不糊弄
 * 1. **认不出类别就写 [XsCategory.UNKNOWN]**，不硬塞进某一类；
 * 2. **读不出的行跳过并计数**，末尾如实说「跳过 N 行」，不假装全导进来了；
 * 3. **压缩包里的图片真的存下来**（存进 [XsStore.imageDir]），不是只记个名字。
 */
object XsImport {

    /** 导入结果。 */
    data class Outcome(
        val entries: List<XsEntry> = emptyList(),
        val profile: XsProfile? = null,
        /** 认不出/不完整而跳过的行（或文件夹）数。 */
        val skipped: Int = 0,
        /** 给用户看的一句话（读到了什么、跳过了什么）。 */
        val note: String = ""
    ) {
        val empty: Boolean get() = entries.isEmpty() && profile == null
    }

    // ────────────────────────── 压缩包 ──────────────────────────

    /**
     * 从材料压缩包里读。
     *
     * 目录深度不固定（用户给的两份里，有一份多套了一层同名根目录），
     * 所以**不按固定层级切**，而是「找到第一个能归一成六大类的段」，
     * 它的下一段就是活动文件夹，再下面全是截图。
     *
     * @param saveImage 存图：`(字节, 活动文件夹名, 第几张) -> 存好的路径`。
     *   传 null 表示**不存图**（单元测试用；界面上传 [saveImageTo] 包出来的那个）。
     */
    fun fromZip(
        bytes: ByteArray,
        saveImage: ((ByteArray, String, Int) -> String?)? = null
    ): Outcome {
        data class Acc(
            val category: String,
            val folder: String,
            val files: MutableList<ByteArray> = ArrayList()
        )

        val acc = LinkedHashMap<String, Acc>()
        var rootName = ""
        var bad = 0
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    if (e.isDirectory) {
                        val segs = name.trim('/').split('/')
                        if (rootName.isBlank() && segs.size == 1) rootName = segs[0]
                        zip.closeEntry()
                        continue
                    }
                    val segs = name.trim('/').split('/')
                    if (segs.size < 3) { bad++; zip.closeEntry(); continue }
                    // 找类别段
                    var catIdx = -1
                    for (i in 0 until segs.size - 1) {
                        if (XsCategory.isKnown(XsCategory.normalize(segs[i]))) { catIdx = i; break }
                    }
                    if (catIdx < 0 || catIdx + 2 > segs.size - 1) {
                        bad++
                        zip.closeEntry()
                        continue
                    }
                    val cat = XsCategory.normalize(segs[catIdx])
                    val folder = segs[catIdx + 1]
                    val key = cat + "|" + folder
                    val a = acc.getOrPut(key) { Acc(cat, folder) }
                    val fileBytes = runCatching { zip.readBytes() }.getOrNull()
                    if (fileBytes != null && fileBytes.isNotEmpty() && isImageName(segs.last())) {
                        a.files.add(fileBytes)
                    }
                    zip.closeEntry()
                }
            }
        }

        if (acc.isEmpty()) {
            return Outcome(skipped = bad, note = "这个压缩包里没找到「六大类/活动名学时」这样的文件夹")
        }

        val entries = ArrayList<XsEntry>(acc.size)
        var saved = 0
        for (a in acc.values) {
            val (title, hours) = parseActivity(a.folder)
            if (title.isBlank() || hours <= 0.0) { bad++; continue }
            val imgs = ArrayList<String>()
            for ((i, bin) in a.files.withIndex()) {
                val p = runCatching { saveImage?.invoke(bin, a.folder, i) }.getOrNull()
                if (p != null) { imgs.add(p); saved++ }
            }
            entries.add(
                XsEntry(
                    id = UUID.randomUUID().toString(),
                    category = a.category,
                    title = title,
                    hours = hours,
                    done = "已完成",
                    witness = "",
                    note = "从压缩包导入",
                    images = imgs
                )
            )
        }
        val guess = profileFromFolder(rootName)
        return Outcome(
            entries = entries,
            profile = guess,
            skipped = bad,
            note = "从压缩包读到 " + entries.size + " 条、" + saved + " 张图" +
                (if (bad > 0) "，跳过 " + bad + " 项" else "")
        )
    }

    /**
     * 活动文件夹名 → (名称, 学时)。
     *
     * 例：`团日活动七一讲话1学时` → (团日活动七一讲话, 1.0)；
     * `校庆音乐会2学时` → (校庆音乐会, 2.0)；`健步走3学时` 同理。
     * 学时可能是小数（`1.5学时`）。
     */
    fun parseActivity(folder: String): Pair<String, Double> {
        val name = folder.trim()
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*学时\\s*$").find(name)
        if (m != null) {
            val hours = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val title = name.substring(0, m.range.first).trim().trimEnd('-', '_', ' ')
            return title to hours
        }
        // 没有「N学时」后缀：整串当名字，学时未知 → 0（调用方会把这种跳过）
        return name to 0.0
    }

    /** 根目录名 `材料2606钱姚敏29学时` → 表头（专业班级 + 姓名）。 */
    fun profileFromFolder(root: String): XsProfile? {
        val s = root.trim()
        if (s.isEmpty()) return null
        val m = Regex("^(.*?)([\\u4e00-\\u9fa5]{2,4})(\\d+(?:\\.\\d+)?)\\s*学时$").find(s) ?: return null
        val majorClass = m.groupValues[1].trim()
        val name = m.groupValues[2].trim()
        if (name.isEmpty()) return null
        // `材料2606` → 专业=材料、班级=2606（认不出就整串塞进班级，导出时拼回去一样）
        val dm = Regex("^([\\u4e00-\\u9fa5]+?)(\\d{4})$").find(majorClass)
        return if (dm != null) {
            XsProfile(name = name, major = dm.groupValues[1], className = dm.groupValues[2])
        } else {
            XsProfile(name = name, major = majorClass)
        }
    }

    // ────────────────────────── 汇总表 xlsx ──────────────────────────

    /** 官方汇总表的列语义（按表头文字找列，不写死列号 —— 各院模板列位会挪）。 */
    fun fromXlsx(bytes: ByteArray): Outcome {
        val grid = XsXlsxReader.read(bytes)
        if (grid.size == 0) return Outcome(note = "这个文件读不出表格（不是 xlsx，或者结构不对）")

        // ① 找表头行：含「类别」与「项目内容」的那一行
        var headRow = -1
        var catCol = -1
        var titleCol = -1
        var hoursCol = -1
        var doneCol = -1
        var witnessCol = -1
        for (r in 0 until grid.size) {
            val cells = grid.rows[r]
            var c0 = -1; var c1 = -1; var c2 = -1; var c3 = -1; var c4 = -1
            for ((c, v) in cells) {
                val t = v.trim()
                if (t == "类别") c0 = c
                if (t.contains("项目内容")) c1 = c
                if (t.contains("完成情况")) c3 = c
                if (t.contains("课时数") || t.contains("学时数")) c2 = c
                if (t.contains("证明人")) c4 = c
            }
            if (c0 >= 0 && c1 >= 0 && c2 >= 0) {
                headRow = r; catCol = c0; titleCol = c1; hoursCol = c2
                doneCol = c3; witnessCol = c4
                break
            }
        }
        if (headRow < 0) return Outcome(note = "这张表里没找到「类别 / 项目内容 / 课时数」那行表头")

        val entries = ArrayList<XsEntry>()
        var cur = XsCategory.UNKNOWN
        var skipped = 0
        for (r in (headRow + 1) until grid.size) {
            val cat = grid.text(r, catCol).trim()
            val total = grid.lineText(r)
            // 合计行与意见行不是记录
            if (total.contains("合计") || total.contains("辅导员意见") || total.contains("考核小组")) continue
            if (cat.isNotEmpty()) cur = XsCategory.normalize(cat)
            val title = grid.text(r, titleCol).trim()
            if (title.isEmpty()) continue
            val hours = grid.text(r, hoursCol).trim().toDoubleOrNull()
            if (hours == null || hours <= 0.0) { skipped++; continue }
            entries.add(
                XsEntry(
                    id = UUID.randomUUID().toString(),
                    category = if (cat.isNotEmpty()) XsCategory.normalize(cat) else cur,
                    title = title,
                    hours = hours,
                    done = if (doneCol >= 0) grid.text(r, doneCol).trim() else "已完成",
                    witness = if (witnessCol >= 0) grid.text(r, witnessCol).trim() else "",
                    note = "从汇总表导入"
                )
            )
        }

        // ② 表头那两行：形如「姓名：钱姚敏」的整串，逐个认
        val profile = profileFromGrid(grid, headRow)
        if (entries.isEmpty() && profile == null) {
            return Outcome(skipped = skipped, note = "表头与记录都没读出来")
        }
        return Outcome(
            entries = entries,
            profile = profile,
            skipped = skipped,
            note = "从汇总表读到 " + entries.size + " 条" + (if (skipped > 0) "，跳过 " + skipped + " 行" else "")
        )
    }

    /** 表头里「学院：X / 姓名：Y / 学号：Z」这种整串，按前缀认。 */
    private fun profileFromGrid(grid: XsXlsxReader.Grid, headRow: Int): XsProfile? {
        var name = ""; var sid = ""; var college = ""; var major = ""; var cls = ""; var leader = ""; var date = ""
        var majorClassRaw = ""
        val end = if (headRow > 0) headRow else minOf(3, grid.size)
        for (r in 0 until end) {
            for (v in grid.rows[r].values) {
                val t = v.trim()
                fun after(key: String): String {
                    val i = t.indexOf(key)
                    if (i < 0) return ""
                    return t.substring(i + key.length).trim().trim('：', ':', ' ', '\u3000')
                }
                // **顺序要紧**：「专业班：」必须以「专业班」开头先判，否则会被「专业」截胡，
                // 然后「专业：材料科学与工程」+「班级：材料2606」一拼就成
                // 「材料科学与工程材料2606」—— 单测 `真汇总表认出表头` 抓到的就是这个。
                when {
                    t.startsWith("姓名") -> name = after("姓名")
                    t.startsWith("学号") -> sid = after("学号")
                    t.startsWith("学院") -> college = after("学院")
                    t.startsWith("专业班") -> majorClassRaw = after("专业班")
                    t.startsWith("专业") -> major = after("专业")
                    t.startsWith("班级") -> cls = after("班级")
                    t.startsWith("班长") -> leader = after("班长").trim('（', '）', '(', ')')
                    t.startsWith("填表日期") -> date = after("填表日期")
                }
            }
        }
        // 「专业班：材料2606」是导出文件夹名真正要用的那一段，**优先于**「专业 / 班级」两个分列。
        if (majorClassRaw.isNotBlank()) {
            val dm = Regex("^([\\u4e00-\\u9fa5]+?)(\\d{4})$").find(majorClassRaw)
            if (dm != null) {
                major = dm.groupValues[1]
                cls = dm.groupValues[2]
            } else if (major.isBlank() && cls.isBlank()) {
                cls = majorClassRaw
            }
        }
        if (name.isBlank() && sid.isBlank() && major.isBlank() && cls.isBlank()) return null
        return XsProfile(
            name = name, studentId = sid,
            college = college.ifBlank { "材料科学与工程学院" },
            major = major, className = cls, leader = leader, fillDate = date
        )
    }

    // ────────────────────────── 合并 ──────────────────────────

    /**
     * 把 [incoming] 并进 [existing]，按「类别 + 名称 + 学时」去重。
     *
     * **已存在的那条不覆盖** —— 用户可能给它补过截图与备注，导入不该把它们冲掉。
     * @return 合并后的书 + 真正新增的条数
     */
    fun merge(existing: XsBook, incoming: List<XsEntry>): Pair<XsBook, Int> {
        val seen = HashSet<String>()
        for (e in existing.entries) seen.add(keyOf(e))
        val add = ArrayList<XsEntry>()
        for (e in incoming) {
            val k = keyOf(e)
            if (seen.contains(k)) continue
            seen.add(k)
            add.add(e)
        }
        return (existing.copy(entries = existing.entries + add)) to add.size
    }

    private fun keyOf(e: XsEntry): String =
        XsCategory.normalize(e.category) + "|" + e.title.trim() + "|" + XsRule.hoursText(e.hours)

    // ────────────────────────── 示例材料 ──────────────────────────

    /**
     * **一键生成示例压缩包**用的那几条记录（2026-11-30 用户要求）。
     *
     * 取的是用户给的两份真实材料里出现过的活动（名称与学时都对得上），
     * 六类各来一条 —— 这样打出来的包在结构、文件夹命名、汇总表行数上都与
     * 老师收到的那种一致，可以直接拿去对格式。
     *
     * **进了「示例」就不写截图**（我们没有那些照片），包里会放说明.txt。
     */
    fun sampleEntries(): List<XsEntry> = listOf(
        Triple(XsCategory.IDEOLOGY, "团日活动七一讲话", 1.0),
        Triple(XsCategory.TECH, "材料创新大赛", 3.0),
        Triple(XsCategory.PRACTICE, "心理委员点赞", 2.0),
        Triple(XsCategory.ART, "校庆音乐会", 2.0),
        Triple(XsCategory.CLUB, "社团纳新志愿服务", 2.0),
        Triple(XsCategory.SKILL, "办公软件培训", 3.0)
    ).map { (cat, title, h) ->
        XsEntry(
            id = UUID.randomUUID().toString(),
            category = cat,
            title = title,
            hours = h,
            done = "已完成",
            witness = "示例",
            note = "示例数据（可删）",
            date = ""
        )
    }

    // ────────────────────────── 小工具 ──────────────────────────

    private fun isImageName(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
            n.endsWith(".webp") || n.endsWith(".bmp")
    }

    /** 存一张图进应用私有目录，回路径；失败回 null。 */
    fun saveImageTo(ctx: Context, bytes: ByteArray, folder: String, index: Int): String? = runCatching {
        val dir = XsStore.imageDir(ctx)
        val safe = XsZip.safeName(folder).ifBlank { "img" }
        val f = File(dir, safe + "_" + index + "_" + System.currentTimeMillis() + ".jpg")
        f.writeBytes(bytes)
        f.absolutePath
    }.getOrNull()
}
