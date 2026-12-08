package com.haut.assistant.run

/**
 * 「结束未完成跑步失败」时给用户看的那段话（**纯逻辑**，可单测）。
 *
 * ## 为什么单独抽出来
 * 2026-10-28 的截图里这段提示是**两层文案叠在一起**：`abortUnfinished` 拼了一段 1112 的说明，
 * `abortUnfinishedAndVerify` 又在外面套了一句「服务端不肯结束 X：…。这条记录没有本地轨迹可以续跑…」，
 * 结果出现「。。」、同一件事说两遍，末尾还劝人去闪动 App 点「结束跑步」再试一次
 * —— 而那条我们刚实测过：**闪动 App 自己也失败**，这句会白让人跑一趟。
 *
 * 现在只有一个地方生成文案，结构固定三句 + 一行服务端原话：
 *   ① 结论（哪条记录、清没清掉）
 *   ② 原因（1112 / 1006 / 其它，各自说清，不猜）
 *   ③ 下一步（等过期 / 报客服；不推荐已经验证无效的操作）
 */
object RunAbortText {

    /** 服务端原话里最长保留多少字（太长会在界面上糊成一坨） */
    private const val QUOTE_MAX = 80

    private fun clip(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return "（没有原话）"
        return if (t.length <= QUOTE_MAX) t else t.substring(0, QUOTE_MAX) + "…"
    }

    /**
     * @param recordCode 未完成跑步的记录号
     * @param withFormCode 带表单头那次的服务端 code（0 表示没拿到数字）
     * @param withFormMsg 带表单头那次的 message
     * @param plainMsg 不带表单头那次的 message（可能为空）
     * @param stillThere 作废后复查是否仍然存在
     */
    fun describe(
        recordCode: String,
        withFormCode: Int,
        withFormMsg: String,
        plainMsg: String,
        stillThere: Boolean
    ): String {
        val head = "这条未完成跑步（" + recordCode + "）没能结束。"
        val reason = when (withFormCode) {
            1112 -> "服务端回 1112：它处理这条记录时自己出错了" +
                "（参数写错会回 1002，所以不是我们发错），换带不带表单头都一样。"
            1006 -> "服务端回 1006：请求太密被节流了，等二十秒再点一次通常就能过。"
            1002 -> "服务端回 1002：请求参数被拒，这多半是我们这边的问题，把下面原话发我。"
            0 -> "没能拿到服务端的返回码。"
            else -> "服务端回 " + withFormCode + "。"
        }
        val next = when (withFormCode) {
            1112 -> "它只能等自己过期（通常次日）。闪动 App 点「结束跑步」也是同一句失败，" +
                "所以不用再跑一趟 App 里试；要催的话把记录号与下面原话报给客服。"
            1006 -> "等二十秒左右再点一次「结束上次未完成跑步」。"
            else -> "先重试一次；一直不行就把记录号与下面原话发我。"
        }
        val tail = if (stillThere) "复查结果：它还在。" else "复查结果：已经清掉了。"
        val quote = "服务端原话：带表单头「" + clip(withFormMsg) + "」" +
            (if (plainMsg.isBlank()) "" else "；不带表单头「" + clip(plainMsg) + "」")
        return head + reason + next + tail + quote
    }

    /**
     * 作废成功时的文案（同样只有一处生成）。
     */
    fun describeOk(recordCode: String): String =
        "已结束未完成跑步 " + recordCode + "，复查已清空，可以开跑了。"
}
