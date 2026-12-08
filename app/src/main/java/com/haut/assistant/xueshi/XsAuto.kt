package com.haut.assistant.xueshi

import java.util.UUID

/**
 * **学时自动化：粘贴文案 → 归好类的条目**（2026-11-30）。
 *
 * 用户给的是「活动文案 + 证明材料」，要的结果是「一条能进汇总表的记录」。
 * 这里把中间那一步做纯：每段文案 → 类别 / 名称 / 学时，再把材料文件名挂到对得上的条目上。
 *
 * ## 分段规则
 * 空行分段；一行一条也行。**认不出学时的段不丢**，标成「要人工填学时」——
 * 丢掉才是灾难，用户会以为这条已经录进去了。
 *
 * ## 材料怎么挂
 * 文件名里含活动名的前 4 个字就算这条的材料（中文文件名通常这么写：
 * `团日活动七一讲话1.jpg`）。挂不上的材料集中列出来，让用户自己看。
 *
 * ## 2026-11-30 第二批：三件事拆开给界面用
 * - [draftsOf] 只切条、不挂材料；[attach] 单独挂材料 —— 这样用户在预览里改完类别/学时，
 *   再补一批截图时**不会把已经改好的东西冲掉**；
 * - [recategory] / [rehours] 是「人自己改的」那两个动作，`why` 会跟着说实话；
 * - [entryOf] 收一个 draft 与它的图片路径（材料真的落盘之后的路径），
 *   界面上「写图 → 建条目」的顺序不能反。
 */
object XsAuto {

    /** 一条待入库的记录 + 它的材料。 */
    data class Draft(
        val category: String,
        val title: String,
        val hours: Double?,
        val materials: List<String> = emptyList(),
        /** 给人看的一句依据。 */
        val why: String = ""
    ) {
        val ready: Boolean get() = hours != null && hours!! > 0.0 && title.isNotBlank()

        /** 人把类别改了：依据跟着改成实话，别再说「按关键词打分」。 */
        fun recategory(c: String): Draft = copy(category = c, why = "类别是你自己改的")

        /** 人把学时填了/改了。 */
        fun rehours(h: Double?): Draft = copy(
            hours = h,
            why = if (h != null && h > 0.0) "学时是你自己填的" else why
        )

        /** 材料名换成这一批（界面上的「移除」也走它）。 */
        fun rematerials(names: List<String>): Draft = copy(materials = names)
    }

    /** 一次解析的结果。 */
    data class Outcome(
        val drafts: List<Draft> = emptyList(),
        /** 没挂上的材料名。 */
        val orphans: List<String> = emptyList()
    )

    /**
     * 解析。
     *
     * @param text 粘贴进来的活动文案（空行或换行分段都行）
     * @param materials 证明材料文件名
     */
    fun parse(text: String, materials: List<String> = emptyList()): Outcome {
        val drafts = draftsOf(text)
        if (drafts.isEmpty()) return Outcome()
        return attach(drafts, materials)
    }

    /**
     * 只切条：一段一行 → 「类别 / 名称 / 学时」，材料先空着。
     *
     * 与 [parse] 的区别只在于「挂不挂材料」——预览里改完东西之后要重挂材料，
     * 走这个再走 [attach]，不会把改过的类别与学时重算一遍。
     */
    fun draftsOf(text: String): List<Draft> {
        val blocks = text.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            // 去掉常见的列表前缀
            .map { it.trimStart('-', '*', '·', '1', '2', '3', '4', '5', '6', '7', '8', '9', '0', '.', '、', ' ') }
            .filter { it.isNotEmpty() }
        if (blocks.isEmpty()) return emptyList()
        return blocks.map { b ->
            val v = XsClassify.classify(b)
            Draft(
                category = v.category,
                title = XsClassify.titleOf(b),
                hours = XsClassify.hoursOf(b),
                why = XsClassify.explain(v)
            )
        }
    }

    /**
     * 把材料挂到条目上（**加到各条已有的材料后面**，不覆盖）。
     *
     * 一份材料只挂一条（按顺序先到先得）；挂不上的进 [Outcome.orphans]。
     */
    fun attach(drafts: List<Draft>, materials: List<String>): Outcome {
        if (drafts.isEmpty()) return Outcome(emptyList(), materials)
        val used = HashSet<String>()
        val out = drafts.map { d ->
            val key = d.title.take(4)
            val mats = if (key.isBlank()) emptyList() else materials.filter { m ->
                m.contains(key) && used.add(m)
            }
            if (mats.isEmpty()) d else d.copy(materials = (d.materials + mats).distinct())
        }
        return Outcome(out, materials.filterNot { used.contains(it) })
    }

    /** 把「能直接入库」的那些转成 [XsEntry]（日期留空，让用户自己补）。 */
    fun toEntries(outcome: Outcome): List<XsEntry> = toEntries(outcome.drafts)

    /**
     * 同上，但可以给每条挂上**已经落盘**的图片路径。
     *
     * @param imagesOf 给一个 draft 回它的本地图片路径（写盘失败的已经不在里面）
     */
    fun toEntries(
        drafts: List<Draft>,
        imagesOf: (Draft) -> List<String> = { emptyList() }
    ): List<XsEntry> = drafts.mapNotNull { entryOf(it, runCatching { imagesOf(it) }.getOrDefault(emptyList())) }

    /**
     * 这一条材料该放进的文件夹名：`团日活动七一讲话1学时`。
     *
     * 与 [XsEntry.folderName] 同一套写法（导出 zip 与手机上的私有目录长得一样）。
     * 学时还没填时按 0 算 —— 这种条目本来也进不了库，名字只是给人看的。
     */
    fun folderNameOf(d: Draft): String = d.title.trim() + XsRule.hoursText(d.hours ?: 0.0) + "学时"

    /** 一条能入库的 draft → [XsEntry]；学时没填/名称为空回 null（**不硬塞**）。 */    fun entryOf(d: Draft, images: List<String> = emptyList()): XsEntry? {
        if (!d.ready) return null
        return XsEntry(
            id = UUID.randomUUID().toString(),
            category = d.category,
            title = d.title,
            hours = d.hours!!,
            done = "已完成",
            note = when {
                images.isNotEmpty() -> "粘贴导入（" + images.size + " 份材料）"
                d.materials.isEmpty() -> "粘贴导入（没挂材料）"
                else -> "粘贴导入（" + d.materials.size + " 份材料没写进手机）"
            },
            images = images
        )
    }

    /** 一句总结：`认出 4 条（3 条可直接入库），2 份材料没挂上`。 */
    fun summary(outcome: Outcome): String = summary(outcome.drafts, outcome.orphans)

    /** 同 [summary]，只是数据来自界面上的可变列表。 */
    fun summary(drafts: List<Draft>, orphans: List<String>): String {
        if (drafts.isEmpty()) return "没有解析出任何活动"
        val ready = drafts.count { it.ready }
        val sb = StringBuilder("认出 ").append(drafts.size).append(" 条（")
            .append(ready).append(" 条可直接入库）")
        val noHours = drafts.count { it.hours == null || it.hours!! <= 0.0 }
        if (noHours > 0) sb.append("；").append(noHours).append(" 条没写学时，要人工填")
        if (orphans.isNotEmpty()) sb.append("；").append(orphans.size).append(" 份材料没挂上")
        return sb.toString()
    }
}
