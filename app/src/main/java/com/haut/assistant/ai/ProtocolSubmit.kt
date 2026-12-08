package com.haut.assistant.ai

/**
 * **协议提交类工具**（2026-12-02 用户要求「把各平台协议文档里提交类做成工具，可直接提交数据」）。
 *
 * ## 为什么要有这一层
 * 协议文档（`assets/protocol/` 里 11 份）里躺着「签到 / 完赛 / 报修 / 预约」这些**写接口**，
 * 模型只会读文档、然后干看着 —— 它不能真的把数据交出去。这一层把能交的那些**登记成工具**，
 * 让模型能直接 `protocol.submit {action, …}`。
 *
 * ## 登记表里两种状态，必须分清
 * - `wired = true`：本机真有实现（学习通签到、闪动自由跑），参数齐了**真的提交**；
 * - `wired = false`：文档里有、本机还没接通（缺凭据 / 缺签名 / 平台已改版）。
 *   这种情况**如实说没接通**，绝不回一句「已提交」骗人 —— 这是这个工程一以贯之的规矩。
 *
 * ## 一条铁律
 * 所有提交都是**写操作**：走 [AgentSpec.needsConfirm]，完全信任模式下不问，
 * 其它模式每一条都要用户点允许。参数里不许带密码，凭据一律从本机偏好取。
 *
 * 纯逻辑、零 android 依赖（真发请求在 `ExtraTools3`）。
 */
object ProtocolSubmit {

    /** 一个提交动作。 */
    data class Action(
        /** 工具里用的 id，如 `xxt.sign`。 */
        val id: String,
        /** 平台（给人看）。 */
        val platform: String,
        /** 一句话说明。 */
        val title: String,
        /** 必填参数名（缺一个就不提交）。 */
        val required: List<String>,
        /** 可选参数（带默认值说明）。 */
        val optional: List<String> = emptyList(),
        /** 本机有没有真实现。 */
        val wired: Boolean = false,
        /** 没接通 / 限制的说明（wired=false 时必填）。 */
        val why: String = ""
    )

    /**
     * 登记表。
     *
     * 只登记**文档里明确有的提交接口**；这里没写的名字一律当不存在（不猜）。
     */
    val ACTIONS: List<Action> = listOf(
        Action(
            "xxt.sign", "学习通", "签到（签到码 / 位置 / 二维码用本机存的位置）",
            required = emptyList(), optional = listOf("activeId", "lat", "lon", "address"),
            wired = true
        ),
        Action(
            "xxt.signOne", "学习通", "给指定的活动 id 签到",
            required = listOf("activeId"), optional = listOf("lat", "lon", "address"),
            wired = true
        ),
        Action(
            "run.free", "闪动校园", "自由跑：生成一条轨迹并提交（要登录）",
            required = emptyList(), optional = listOf("distance", "lat", "lng", "pace", "steps"),
            wired = true
        ),
        Action(
            "run.sun", "闪动校园", "阳光跑：要围栏与打卡点，本机只做「自由跑」",
            required = emptyList(), optional = listOf("distance"),
            wired = false, why = "阳光跑要围栏、打卡点与分段上传，协议文档里只跑到「起跑成功」，没验完；先走 run.free。"
        ),
        Action(
            "wanxiao.repair", "完美校园", "报修提交",
            required = listOf("content"), optional = listOf("place", "phone"),
            wired = false, why = "完美校园的写接口要它自己的登录态（本机只在网页登录页存 Cookie），提交还没接通。"
        ),
        Action(
            "pangle.order", "胖乖生活", "下单 / 充值",
            required = listOf("item"),
            wired = false, why = "涉及付钱，本机只读（余额/订单），不下单。"
        ),
        Action(
            "huyou.post", "狐友", "发动态 / 评论",
            required = listOf("text"),
            wired = false, why = "狐友的写接口要手机号验证过的会话，本机只有浏览侧；发帖这条路没接通。"
        ),
        Action(
            "lib.seat", "图书馆", "座位签到 / 暂离 / 退座",
            required = listOf("op"), optional = listOf("seatId"),
            wired = false, why = "座位写接口在图书馆页里（要馆内网），协议层只做到只读；要做得先有馆内会话。"
        ),
        Action(
            "jw.eval", "教务", "教学评价提交",
            required = listOf("course"),
            wired = false, why = "教务评价接口没有抓过包，文档里也没有，不猜。"
        )
    )

    fun byId(id: String): Action? = ACTIONS.firstOrNull { it.id.equals(id.trim(), true) }

    /**
     * 按「平台 + 动作」模糊找一个动作。
     *
     * 例如 `platform=学习通, action=签到` → `xxt.sign`；认不出回 null（**不猜**）。
     */
    fun resolve(platform: String, action: String): Action? {
        val p = platform.trim().lowercase()
        val a = action.trim().lowercase()
        if (p.isEmpty() && a.isEmpty()) return null
        ACTIONS.firstOrNull { it.id.lowercase() == a || it.id.lowercase() == p }?.let { return it }
        val pool = ACTIONS.filter { p.isEmpty() || it.platform.lowercase().contains(p) || p.contains(it.platform.lowercase()) }
        if (pool.size == 1) return pool.first()
        return pool.firstOrNull { a.isNotEmpty() && (it.title.lowercase().contains(a) || it.id.lowercase().contains(a)) }
            ?: pool.firstOrNull { a.isNotEmpty() && a.contains(it.title.lowercase().take(2)) }
    }

    /** 校验结果。 */
    data class Check(val action: Action?, val missing: List<String>, val why: String = "") {
        val ok: Boolean get() = action != null && missing.isEmpty() && why.isBlank()
    }

    /**
     * 校验参数（纯判定）。
     *
     * @param args 模型给的参数（键名不区分大小写）
     */
    fun check(actionId: String, args: Map<String, String>): Check {
        val a = byId(actionId) ?: return Check(null, emptyList(), "没有叫「" + actionId + "」的提交动作。可用的：" + catalog())
        if (!a.wired) return Check(a, emptyList(), a.why.ifBlank { "这一条本机还没接通。" })
        val lower = args.mapKeys { it.key.trim().lowercase() }
        val missing = a.required.filter { lower[it.lowercase()].orEmpty().isBlank() }
        return Check(a, missing)
    }

    /** 缺参数时说的话（把「还要给什么」说清）。 */
    fun missingText(a: Action, missing: List<String>): String =
        "「" + a.platform + " · " + a.title + "」还差参数：" + missing.joinToString("、") +
            "。可选：" + if (a.optional.isEmpty()) "无" else a.optional.joinToString("、")

    /** 全部动作的清单（`protocol.list` 与提示词共用）。 */
    fun catalog(): String = ACTIONS.joinToString("\n") { a ->
        "· " + a.id + "（" + a.platform + "）：" + a.title +
            (if (a.wired) "" else "【未接通】" + a.why)
    }

    /** 只列**真能提交**的那几条。 */
    fun wiredIds(): List<String> = ACTIONS.filter { it.wired }.map { it.id }

    /**
     * 提交成功后的统一回话。
     *
     * @param detail 平台自己回的那句（原样带回，别翻译成「成功」以外的意思）
     */
    fun doneText(actionId: String, detail: String): String {
        val a = byId(actionId)
        val head = if (a == null) actionId else a.platform + " · " + a.title
        return head + "：已提交。\n" + detail.trim()
    }
}
