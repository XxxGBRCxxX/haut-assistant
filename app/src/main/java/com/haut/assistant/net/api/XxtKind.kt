package com.haut.assistant.net.api

/**
 * 从 `getPPTActiveInfo` 的字段推断「这是哪种签到」——**纯逻辑**（2026-11-11，真账号实测）。
 *
 * ## 为什么需要它
 * `activeType` 只告诉你是「签到」（=2），真正区分靠 **`otherId`**：
 *
 * | otherId | 是什么 | 实测证据（2026-11-11，真账号 28 条活动） |
 * |---|---|---|
 * | 2 | 扫码签到（二维码） | 「56班签到11.11」试签回「**签到失败，请重新扫描**」 |
 * | 4 | 位置签到 | 三条「位置签到」，详情里有 locationText / 经纬度 |
 * | 5 | 签到码签到 | 两条「签到码签到」，showVCode=1 / ifNeedVCode=1 |
 *
 * 这条映射的价值：**「取签到要求」时能自动选中正确的签到方式**，用户不用猜；
 * 而且能在二维码签到上提前说明「这条要扫码，enc 拿不到」，
 * 而不是让他点了签到、收到一句「请重新扫描」才知道。
 *
 * ## 认不出就回 null
 * 「普通签到」的 otherId 在实测样本里没出现，所以这里**不猜**：
 * 回 null 表示「按用户选的来」，而不是硬塞一个可能错的。
 */
object XxtKind {

    /** 扫码 / 二维码签到。 */
    /** 普通签到（`ifPhoto != 0` 时是拍照签到）。 */
    const val OTHER_NORMAL = "0"

    /** 手势签到。 */
    const val OTHER_GESTURE = "3"

    const val OTHER_QRCODE = "2"

    /** 位置签到。 */
    const val OTHER_LOCATION = "4"

    /** 签到码签到。 */
    const val OTHER_CODE = "5"

    /**
     * 推断签到方式；认不出回 null。
     *
     * @param otherId 详情里的 `otherId`
     * @param signCode 详情里的 `signCode`（有码时优先当「签到码签到」，即使 otherId 认不出）
     */
    fun of(
        otherId: String,
        signCode: String = "",
        ifPhoto: Boolean = false,
        /** 新版详情里的 `activeSort`（2026-12-11 补）：5 人脸 / 6~8 二维码 / 9 签到码。 */
        activeSort: String = ""
    ): Kind? {
        // 先按 otherId 判（0 时要看 ifPhoto）；认不出再退回 activeSort。
        val byOther = when (otherId.trim()) {
            // 0 = 普通签到，但开了「要拍照」就是拍照签到（GoodSign 用 ifPhoto 区分）
            OTHER_NORMAL -> if (ifPhoto) Kind.PHOTO_UPLOAD else Kind.NORMAL
            OTHER_QRCODE -> Kind.QRCODE
            OTHER_GESTURE -> Kind.GESTURE
            OTHER_LOCATION -> Kind.LOCATION_SUBMIT
            OTHER_CODE -> Kind.CODE
            else -> null
        }
        if (byOther != null) return byOther
        val bySort = ActiveInfo.detectKind(otherId, if (ifPhoto) "1" else "0", activeSort)
        if (bySort != null) return bySort
        // 最后还是认不出、但服务端直接给了码 → 那就是签到码签到（码是实打实的证据）
        return if (signCode.isNotBlank()) Kind.CODE else null
    }

    /**
     * 这个二维码是不是**十秒刷新**那种。
     *
     * README 里那句「十秒一变」指的就是这一种：`ifRefreshEwm != 0`。
     * 不刷新的那种（`ifRefreshEwm == 0`）只要活动没结束就能用 —— 这是**按字段判的**，不是猜的。
     */
    fun refreshesQuickly(ifRefreshEwm: String): Boolean {
        val v = ifRefreshEwm.trim()
        return v.isNotEmpty() && v != "0" && v != "false"
    }

    /** 这种签到能不能**不靠人肉扫码**完成。 */
    fun needsScan(kind: Kind?): Boolean = kind == Kind.QRCODE

    /** 给界面的一句话（尤其是二维码那种要提前说清）。 */
    fun note(kind: Kind?): String = when (kind) {
        Kind.QRCODE -> "这条是扫码签到：服务端不下发 enc，必须扫老师屏幕上的二维码，把内容粘进来再签"
        Kind.LOCATION_SUBMIT -> "这条要报位置：可以用下面的快捷点，或手填经纬度"
        Kind.CODE -> "这条要签到码：点「取签到要求」能读出来就直接填"
        Kind.FACE -> "这条是人脸签到：要先在学习通里采集人脸并刷脸，本机代签不了"
        else -> ""
    }
}
