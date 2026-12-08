package com.haut.assistant.export

import android.content.Context
import com.haut.assistant.data.model.Grade

/**
 * 把一次新的图片导出变成**一句给用户看的话**。
 *
 * ## 为什么单独一层
 *
 * `InfoDetailScreen` 里已经有这套写法（导出 → 拼文件名 → 试分享），三条新出路
 * 如果各抄一遍，最容易抄错的是最后那半句：**文件到底在哪**。这里把它固定下来：
 *
 * - 成功但分享面板没叫起来 ⇒ 必须写出 `file.absolutePath`，一个字都不能省；
 * - 成功且分享面板叫起来了 ⇒ 说「分享面板里可以存到「文件」或直接发给别人」，
 *   同时仍然把文件名写出来（用户可能就想知道文件叫什么）；
 * - 失败 ⇒ 说失败的原话，**绝不混进「已导出」**。
 *
 * `Outcome.Ok` 的 [ExtraWriter.Outcome.Ok.what] 就是人话名字（「成绩单图片」），
 * 所以这里不自己再编一个。
 */
object ExportUi {

    /** 导出成功但分享面板没起来时统一这句（拼上真实路径）。 */
    fun savedOnly(file: java.io.File): String =
        "文件已经存到本机：${ExtraWriter.where(file)}。分享面板这次没打开，可以去那里找它。"

    /**
     * 成功那一句。
     *
     * @param shared 分享面板是否真的叫起来了（[ExtraWriter.share] 回 null 才算叫起来）
     */
    fun ok(outcome: ExtraWriter.Outcome.Ok, shared: Boolean): String {
        val f = outcome.file
        val size = ExportWriter.sizeText(f.length())
        val head = "已经生成${outcome.what}（$size）：${f.name}。"
        return if (shared) {
            head + "分享面板里可以存到「文件」或直接发给别人。"
        } else {
            head + savedOnly(f)
        }
    }

    /** 失败那一句。 */
    fun fail(outcome: ExtraWriter.Outcome.Fail): String = "没有生成图片：${outcome.message}"

    /**
     * 账号标签：名字 + 学号，去重后用全角空格连起来 —— 与成绩页导出那份标签同一套写法。
     *
     * 两样都没有时回空串，调用方会退回「本机账号」，**不编一个学号出来**。
     */
    fun accountLabel(name: String, studentNo: String): String =
        listOf(name.trim(), studentNo.trim())
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("　")

    /**
     * 导出前的空数据判据：**「一门课都没有」与「还没拉过」是两件事**。
     *
     * 返回 null 表示可以导出；非 null 是给用户的那句话。
     */
    fun gradesBlocker(grades: List<Grade>): String? {
        if (grades.isEmpty()) {
            return "本机还没有成绩，先到「成绩查询」里刷新一次再从这儿导出。"
        }
        return null
    }

    /** 导出前的空数据判据：一张教务页连段落都没有时不出图。 */
    fun infoBlocker(paragraphs: List<String>, fields: List<ExtraImages.Field>, rows: List<List<String>>): String? {
        if (paragraphs.isEmpty() && fields.isEmpty() && rows.isEmpty()) {
            return "这一页教务上还没有内容，先到页面里刷新一次再导出。"
        }
        return null
    }

    /** 导出前的空数据判据：菜单没拿到时不出图（出一张「没拿到」的图没有意义）。 */
    fun menuBlocker(groups: List<ExtraImages.MenuGroup>): String? {
        val count = groups.sumOf { it.rows.size }
        if (count == 0) {
            return "这次没拿到教务菜单，所以没有可列的页面，也就没有图可导出。"
        }
        return null
    }
}
