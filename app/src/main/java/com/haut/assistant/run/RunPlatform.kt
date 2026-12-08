package com.haut.assistant.run

/**
 * 这台手机上想刷哪一个校园跑平台。
 *
 * 为什么做成「一个可切换的枚举，而不是三套并列的界面」：
 * 三个平台的**共同部分**（配距离与配速、生成自洽轨迹、提交前自检）是同一套代码，
 * 只有「怎么把这份数据发出去」不一样。做成枚举之后，界面上一排 chip 就能切，
 * 轨迹引擎与自检只写一遍。
 *
 * ## 三个平台的真实情况（不许含糊）
 *
 * | 平台 | 协议来源 | 可信度 |
 * | --- | --- | --- |
 * | 闪动校园 | 8.7.7 逆向（签名/字段加密/七个接口） | 结构完整，未在真账号上跑通过 |
 * *
 *  */
enum class RunPlatform(
    /** 界面上的短名。 */
    val title: String,
    /** chip 下面那一行说明，写清楚「这一格现在能做到哪一步」。 */
    val subtitle: String,
    /** 能不能真的提交。false 表示这一格只是登记了平台名，没有实现。 */
    val canSubmit: Boolean
) {
    SHANDONG(
        title = "闪动校园",
        subtitle = "签名 + 七个接口，App 内可登录（含滑块）",
        canSubmit = true
    ),

    ;

    companion object {
        /** 界面上按这个顺序摆。 */
        val ALL: List<RunPlatform> get() = listOf(SHANDONG)

        fun of(name: String?): RunPlatform =
            ALL.firstOrNull { it.name == name } ?: SHANDONG
    }
}