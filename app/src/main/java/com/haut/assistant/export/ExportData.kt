package com.haut.assistant.export

/**
 * 导出用的**文档模型**：一份「标题 + 若干分块 + 页脚」的纯数据描述。
 *
 * ## 为什么先立一个模型，而不是直接往 Canvas 上画
 *
 * 需求文档第 5、6、9 条要的导出有三条路（成绩 PDF、成绩图片、课表图片、教务页面
 * PDF 与图片），它们要的是**同样的内容、不同的容器**。如果每个出口各拼一遍字符串，
 * 迟早出现「PDF 里有绩点、图片里没有」这种一份材料两个样子的情况。
 *
 * 所以这里的约定是：
 * 1. 页面只负责把**领域模型**（`Grade` / `InfoPage` / `Course`）交给 [DocBuild]；
 * 2. [DocBuild] 产出一份 [Doc]（纯数据，零 Android 依赖，能在 JVM 上单测）；
 * 3. 真正画字的活交给渲染层（PDF 与 Bitmap 各有一个出口，读的是同一份 [Doc]）。
 *
 * ## 不编造
 *
 * 这里**只负责排版**：表格里出现什么文字取决于调用方给的行。[DocBuild] 遇到
 * 读不出来的字段一律写 [DASH]（一个破折号），**绝不写 0** —— 导出物是要发给
 * 老师、家长或者存档的，一个假的 0 分比一个破折号严重得多。
 */
object ExportData {

    /** 读不出来的值统一写这个。不写 0、不写「无」、不写空串。 */
    const val DASH = "—"

    /**
     * 一张表。
     *
     * 约定：`headers` 与每一行的列数**允许不等**，渲染层按 [ExportLayout.columnWidths]
     * 补齐 —— 教务返回的表格本来就会缺列（有的学期没有「绩点」这一栏），
     * 让调用方每次自己补齐列数只会引入新的越界。
     */
    data class Table(val headers: List<String>, val rows: List<List<String>>)

    /** 一个分块：一段小标题 + 若干行说明文字 + 可选的一张表。 */
    data class Section(
        val heading: String = "",
        val lines: List<String> = emptyList(),
        val table: Table? = null
    )

    /**
     * 一份可导出的文档。
     *
     * [subtitle] 惯例放「账号 + 学年学期」这类限定条件，[footer] 放免责声明。
     * [footer] 由调用方给，不在这里硬编码 —— 成绩单和课表图片要说的话不一样。
     */
    data class Doc(
        val title: String,
        val subtitle: String = "",
        val sections: List<Section> = emptyList(),
        val footer: String = ""
    )
}
