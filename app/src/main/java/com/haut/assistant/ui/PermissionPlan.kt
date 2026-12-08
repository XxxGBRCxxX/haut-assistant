package com.haut.assistant.ui

/**
 * 「第一次使用时先说清要哪些权限」这一页**全部的判断与文案**（纯逻辑，能在 JVM 单测里直接跑）。
 *
 * ## 为什么要有这一页
 * 装好第一次打开时直接弹系统权限框，用户不知道这个软件要权限干什么、给了以后会怎样，
 * 十有八九点「拒绝」—— 然后「课前提醒不响」「抢到课没提示」被当成 bug 回来问。
 * 这一页把**要什么、为什么、不给会怎样**逐条说清，权限框由用户点那一行的按钮再弹。
 *
 * ## 只列真的会要的
 * 工程里只有两样是**用户要点头**的：
 * - `POST_NOTIFICATIONS`（Android 13 起是运行时权限）：课前提醒与抢课结果靠通知兑现；
 * - `SCHEDULE_EXACT_ALARM`（Android 12 起要用户去系统设置里放行）：课前提醒要准点。
 *
 * 相册那一条**不是权限**：换头像走的是系统选择器（`ActivityResultContracts.GetContent`），
 * 只把用户亲手选中的那一个文件交给应用，工程里从头到尾没申请过任何存储/相册权限。
 * 它列在这里是因为「你没读我相册吧」是这个软件最容易被怀疑的一件事，不如自己先说清。
 */
object PermissionPlan {

    /** 页面标题。 */
    const val TITLE = "先说一下权限"

    /** 页首一段：说清这个软件与权限的关系（只两句，别啰嗦）。 */
    const val INTRO = "这个软件只在你自己的手机和学校教务系统之间打交道，不经过任何第三方服务器。" +
        "下面两次授权都要你点头才生效，别的权限一概不要。"

    /** 页尾一段：说清「不授权也能用」—— 这一句能让人放心点。 */
    const val NOTE = "不给也能用：只是「课前提醒」和「抢到课的通知」「新考试的通知」不会响。" +
        "什么时候都能在系统设置里改。"

    /** 完成按钮。 */
    const val DONE = "知道了"

    /** 通知那一项。 */
    const val KEY_NOTIFICATION = "notification"

    /** 准点闹钟那一项。 */
    const val KEY_EXACT_ALARM = "exact_alarm"

    /** 相册（不需要授权，只是说明）。 */
    const val KEY_PHOTO = "photo"

    /**
     * 一条权限说明。
     *
     * @param key 判据用的稳定标识（界面与单测都按它比对，不要拿标题当键）
     * @param title 这一条的名字（用户扫一眼就知道是哪件事）
     * @param why 为什么要它 + 不给会怎样（必须同时说清「后果」，否则等于没解释）
     * @param ask 按钮文字；**空串表示这一条不需要授权**（只是说明）
     * @param granted 已经允许时的状态文字
     * @param denied 还没允许时的状态文字
     */
    data class Item(
        val key: String,
        val title: String,
        val why: String,
        val ask: String,
        val granted: String,
        val denied: String
    )

    val NOTIFICATION = Item(
        key = KEY_NOTIFICATION,
        title = "通知",
        why = "抢到课了、课前提醒到点了、教务那边新出了考试安排，都靠通知告诉你。" +
            "不给的话系统会把通知静默丢掉 —— 不报错、也不提示，你会以为提醒没生效。",
        ask = "允许通知",
        granted = "已经允许",
        denied = "还没允许"
    )

    val EXACT_ALARM = Item(
        key = KEY_EXACT_ALARM,
        title = "准点闹钟",
        why = "课前提醒要按你设的分钟数准点响。不允许的话系统可能晚几分钟才提醒（其余照常）。",
        ask = "去允许",
        granted = "已经允许",
        denied = "还没允许"
    )

    val PHOTO = Item(
        key = KEY_PHOTO,
        title = "相册（不用授权）",
        why = "换头像时走系统自带的照片选择器：只把你亲手选中的那一张交给应用，" +
            "不需要相册权限，我们也读不到别的照片。",
        ask = "",
        granted = "不需要授权",
        denied = "不需要授权"
    )

    /** 页面上从上到下的顺序：先通知，再准点闹钟，最后那条说明。 */
    val all: List<Item> = listOf(NOTIFICATION, EXACT_ALARM, PHOTO)

    /** 需要用户点头的那几条（[Item.ask] 非空）。 */
    val askable: List<Item> = all.filter { it.ask.isNotEmpty() }

    /** 装完第一次启动要摆一次（[seen] 为 false），看过就不再自动出现。 */
    fun shouldShow(seen: Boolean): Boolean = !seen

    /** 某一项现在的状态文字。 */
    fun statusOf(granted: Boolean, item: Item): String =
        if (granted) item.granted else item.denied

    /**
     * 页尾那一行汇总。
     *
     * 三种情况分开说，**不许把「没允许」说成「失败」** —— 不授权是用户的权利，
     * 而且这个软件不授权也能用（[NOTE] 已经说过了）。
     */
    fun summary(granted: Int, total: Int = askable.size): String {
        val safeTotal = if (total < 0) 0 else total
        val safeGranted = granted.coerceIn(0, safeTotal)
        return when {
            safeTotal == 0 -> "没有需要授权的项目"
            safeGranted == 0 -> "$safeTotal 项都还没允许"
            safeGranted >= safeTotal -> "$safeTotal 项都允许了"
            else -> "$safeGranted / $safeTotal 项已允许，其余没允许也能用"
        }
    }
}
