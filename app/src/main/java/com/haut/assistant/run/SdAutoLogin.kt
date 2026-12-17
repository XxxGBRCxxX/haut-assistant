package com.haut.assistant.run

import com.haut.assistant.net.NetResult
import kotlinx.coroutines.delay

/**
 * 闪动校园自动登录：取图 → 本地解滑块 → 校验 → 账密登录。
 * 统一登录与「自动校园跑」共用这一份算法，避免两边行为跑偏。
 */
object SdAutoLogin {

    /** 自动完成一次滑块登录。返回 Rejected(1600) 表示需要用户手工拖滑块。 */
    suspend fun run(api: SdApi, phone: String, password: String): NetResult<SdApi.Login> {
        var result: NetResult<SdApi.Login> = NetResult.Rejected(1600, "自动过滑块失败")
        for (attempt in 1..2) {
            val c = api.captchaGet()
            val view = c.valueOrNull() ?: return api.loginAuto(phone, password)
            val hit = if (view.bgUrl.isNotBlank()) {
                val bg = SdSlider.download(view.bgUrl)
                val pc = SdSlider.download(view.pieceUrl)
                if (bg == null || pc == null) null else SdSlider.solveCenterX(bg, pc)
            } else {
                SdSlider.solveCenterX(view.bgBase64, view.pieceBase64)
            }
            if (hit == null) return NetResult.Rejected(1600, "需要人工拖滑块")
            // 与页面手动登录同一条等待：太快会被服务端判 1006。
            delay(1200)
            val chk = api.captchaCheck(view.token, hit)
            val point = chk.valueOrNull()
            if (point != null) return api.loginPassword(phone, password, point)
            result = NetResult.Rejected(1600, chk.message("滑块位置对不上"))
            if (attempt < 2) delay(300)
        }
        return result
    }
}
