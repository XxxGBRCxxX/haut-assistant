package com.haut.assistant.run

import android.content.Context
import com.haut.assistant.ai.AiChat
import com.haut.assistant.ai.AiText
import com.haut.assistant.data.prefs.Prefs

/**
 * 用**工大自己的 AI**（chat.haut.edu.cn，就是要教务账号登录的那个）润色待提交的跑步数据。
 *
 * ## 为什么不是「AI 改成绩」
 *
 * 提交给学校的字段（距离、用时、配速、起终点）一个都不许 AI 碰 —— 那是伪造。
 * AI 只做一件事：把这段轨迹变成一句**人话说明**（「傍晚在操场跑了 2.01 公里，
 * 配速 6 分 10 秒，大概 1234 步」），写进消息中心与提交结果的备注里。
 * 轨迹本身的平滑在 [RunPolish.polish]，那一步只动经纬度、不改里程与用时。
 *
 * ## 失败怎么说
 *
 * 没登录、票过期、超时，都原样回来给界面 —— **不许拿本地模板冒充 AI 的结果**
 * （模板在 [RunPolish.brief]，界面会明确写「这是本地生成的说明」）。
 */
object RunAiPolish {

    /** 一次润色的结果：要么有句子，要么有原因，不会两样都空。 */
    data class Out(
        val text: String = "",
        /** 失败原因（成功空串）。 */
        val why: String = ""
    ) {
        val ok: Boolean get() = why.isBlank() && text.isNotBlank()
    }

    /** 一次最多等多久（毫秒）。工大 AI 首字通常 2–6 秒，慢的时候十来秒。 */
    const val TIMEOUT_MS = 25_000

    /**
     * 把 [base] 润成一句自然的话。
     *
     * 调用方必须在 IO 线程上跑（内部是阻塞的 OkHttp）。
     *
     * @param base [RunPolish.brief] 生成的那句底稿；AI 只许改措辞，不许改数字。
     */
    fun polish(ctx: Context, base: String): Out {
        if (base.isBlank()) return Out(why = "没有可润色的内容")
        val token = Prefs.aiWebToken(ctx)
        if (token.isBlank()) {
            return Out(why = "还没登录工大 AI：先去 AI 页用教务账号登录一次，这里才有票可用。")
        }
        val r = runCatching {
            AiChat.send(
                token = token,
                cookieHeader = "",
                query = RunPolish.aiPrompt(base),
                appCode = Prefs.aiAppCode(ctx).ifBlank { AiText.APP_CODE }
            )
        }.getOrElse { return Out(why = "调用工大 AI 出错：" + (it.message ?: it.javaClass.simpleName)) }

        if (r.needLogin) return Out(why = "工大 AI 说票过期了：去 AI 页点「重登」再回来。")
        if (r.waf) return Out(why = "被学校网关拦了（换校园网或走 WebVPN 再试）。")
        if (!r.ok) return Out(why = r.why.ifBlank { "工大 AI 没有返回内容" })

        val text = RunPolish.acceptAi(r.answer, base)
        if (text.isBlank()) return Out(why = "工大 AI 回的内容里没有可用的一句。")
        return Out(text = text)
    }
}
