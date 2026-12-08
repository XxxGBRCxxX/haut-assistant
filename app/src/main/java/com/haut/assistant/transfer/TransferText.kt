package com.haut.assistant.transfer

import java.util.Locale

/**
 * 自检的结果。这一页最要紧的不是「传没传成」，而是**没传成的时候说的是不是实话**。
 *
 * 四种取值对应四句不同的话（见 [TransferText.selfCheckNote]），**没有一种是「连接失败」**：
 * 含糊的一句「失败」让人以为是软件坏了，而真正的原因往往是我们根本没法从这台手机上看出来的
 * 那一种（WiFi 开了设备隔离、或者压根没连 WiFi）。
 */
enum class SelfCheck {

    /** 服务开着，本机连得上自己刚开的端口，监听是正常的。 */
    OK,

    /** 服务开着，可本机连自己的端口都没连上 —— 先怀疑这个服务自己。 */
    FAILED,

    /** 连本机 IP 都没读到（没连 WiFi，或者连着但没拿到地址）。 */
    NO_IP,

    /** 还没做自检（服务没开）。 */
    UNKNOWN
}

/**
 * 这一摊要说给用户听的**全部**话。**纯逻辑**，零 `android.*`。
 *
 * ## 这一层为什么单独成文件
 * 局域网互传最容易变成一句「连接失败」就完了：用户看到那四个字，既不知道是软件坏了、
 * 还是网络的事，也不知道下一步该干什么。所以这里的每一句话都写死成常量或纯函数，
 * 单测逐字钉住 —— 谁想把 [ISOLATION] 改短一点、或者改成「请检查网络设置」，
 * 单测当场就红。
 *
 * ## 三句必须如实说的
 *   1. [ISOLATION] —— 一台设备连不上另一台、而且连不上的是**同一个 WiFi 里**的另一台，
 *      首先怀疑的是这个 WiFi 开了**设备隔离**（AP isolation），这是**网络**的事，
 *      不是应用坏了。这一句还顺手给了能照做的办法（换 WiFi / 用热点）。
 *   2. [SAME_LAN] + [ipLine] —— 屏幕上那个地址是**内网**地址，只有同一个局域网里的设备打得开；
 *      并把这台手机当前的内网 IP 明明白白写出来（读不到就照实说读不到）。
 *   3. [TEMPORARY] —— 这个服务是临时的，页面一走就关，它只在这台手机上开着、不往外转发。
 *
 * ## 写文案时的两条死规矩
 *   - **说明句里不写冒号**：一句人话里出现冒号，用户会以为后面还有一半没说完。
 *   - **正文里不出现任何以 https 开头的地址**：这个服务不提供加密那一层，
 *     写出来就是让人以为我们支持它。地址本身是**值**，只在拼地址的代码里出现。
 */
object TransferText {

    /**
     * 用户要求的**逐字**那句话。**一个字都不许改**。
     *
     * 它同时说清了三件事：原因（设备隔离）、这不是应用的问题（同一 WiFi 下的设备互相连不上）、
     * 以及**照做就能成**的办法（换没开隔离的 WiFi / 一台开热点另一台连它）。
     */
    const val ISOLATION =
        "这个 WiFi 可能开了设备隔离（同一 WiFi 下的设备互相连不上）。换成没开隔离的 WiFi，或者用一台手机开热点、另一台连它，就能互传。"

    /** 地址是内网地址这件事，逐字写清。 */
    const val SAME_LAN = "只有同一个局域网里的设备能打开这个地址。"

    /** 读不到本机 IP 时照实说的那一句（用户点名要的说法）。 */
    const val NO_IP = "没读到本机 IP，可能是没连 WiFi。"

    /** 服务是临时的这件事。 */
    const val TEMPORARY = "这个服务是临时的，离开这一页或者点「停止」就关掉；它只在这台手机上开着，不往别处转发。"

    /** 大小读不到时写的字。**不写 0** —— 0 是一个合法的空文件。 */
    const val SIZE_UNKNOWN = "大小不详"

    /** 起服务失败时的那一句（端口被占、系统不许绑这个地址）。 */
    const val START_FAILED = "临时服务没起起来，多半是端口被别的应用占住了，退出去再进来试一次。"

    /** 这次一个文件都没挑时页面上的提示。 */
    const val NOTHING_PICKED = "还没挑文件。挑好之后这台手机上才会开出那个临时服务。"

    /** 页面开头那段说明（这一页干什么、以及**它不做什么**）。 */
    const val INTRO =
        "这一页让同一个 WiFi 下的两台设备互传文件。这台手机把文件分享出来，另一台设备用浏览器就能下载；" +
            "反过来，也可以把另一台手机屏幕上的地址填在下面，下到这台手机上。它不做任何穿透 —— " +
            "那个 WiFi 要是开了设备隔离，两边就是连不上，页面会照实说，并告诉你能怎么办。"

    /** 发送那一半的开头提示。 */
    const val SEND_HINT =
        "先从这台手机挑一个文件。挑好之后，这台手机上会开一个临时的小服务，屏幕上给出地址和二维码。"

    /** 二维码旁边那句说明。 */
    const val QR_NOTE = "二维码里就是左边那个地址，另一台设备的相机一扫就能打开。"

    /** 文件列表上方那一句。 */
    const val LIST_HINT = "这次分享出去的是下面这几个文件，别的一个都取不到。"

    /** 再挑一个文件时的那句说明（名单是累加的，地址不会变）。 */
    const val MORE_PICK_HINT = "再挑一个就是把文件加进下面这份名单里，地址不会变。"

    /** 二维码画不出来时照实说（地址就在旁边，照样能用）。 */
    const val QR_FAILED = "二维码没画出来，照着上面的地址手输也一样。"

    /** 接收那一半的开头提示。 */
    const val RECEIVE_HINT =
        "把另一台手机上显示的地址填进来，点「下载」就存到这台手机的应用下载目录里。"

    /** 接收那一半的范围说明（扫码不在这一页做）。 */
    const val RECEIVE_SCOPE =
        "这一半只认手填的地址。另一台设备上那张二维码用它的系统相机扫，扫开就是浏览器下载页。"

    /** 下载落盘位置的说明。 */
    const val SAVE_DIR_NOTE =
        "下载的文件进这台手机的应用下载目录（跟着应用一起删），下面会把完整路径写出来。"

    /**
     * 「还没人来取」那一行。
     *
     * **不写成「等待连接中」**：那听着像我们还在做什么；这里是**什么都没有发生**这件事本身。
     */
    fun visitorNote(hits: Int): String =
        if (hits <= 0) "到现在还没有设备来取过文件。" else "已经有设备来取过 " + hits + " 次。"

    /**
     * 本机 IP 那一行。读到了就报出来（连地址一起给），读不到就回 [NO_IP]。
     *
     * 这里**不写「未知」**：用户要的是能照做的一句话，[NO_IP] 已经告诉他去连 WiFi。
     */
    fun ipLine(ip: String?): String {
        val host = ip?.trim().orEmpty()
        return if (host.isEmpty()) NO_IP else "本机在这个局域网里的地址是 " + host
    }

    /**
     * 本机当前地址拼出来的那个可打开地址（`http://内网IP:端口/`）。
     *
     * 没有 IP、或者端口不成样子时回 null，**绝不拼一个残缺的地址**给用户去念去抄。
     * 这里只处理 IPv4（`192.168.x.x` 这种）—— 本机地址那一层只取 IPv4，
     * 所以不需要 IPv6 那种方括号写法。
     */
    fun addressUrl(ip: String?, port: Int): String? {
        val host = ip?.trim().orEmpty()
        if (host.isEmpty() || port !in 1..65535) return null
        return "http://" + host + ":" + port + "/"
    }

    /**
     * 放进二维码去的那段文字。
     *
     * 就是那个地址本身，**不掺任何前缀或说明**（二维码里塞句子的话，别人用相机扫出来的
     * 是一串打不开的文本）。地址不成样子时回 null，界面这时不画码 —— 画一张扫了没用的码
     * 比不画更糟。
     */
    fun qrPayload(url: String?): String? {
        val text = url?.trim().orEmpty()
        if (!text.startsWith("http://")) return null
        return text
    }

    /**
     * 自检结果那句话。
     *
     * [SelfCheck.OK] 说的是「**本机连自己**没问题」—— 它**不能**证明别的设备连得上
     * （设备隔离恰恰发生在两台设备之间），所以这里一个字都不许说「别人能连上」。
     */
    fun selfCheckNote(check: SelfCheck): String = when (check) {
        SelfCheck.OK -> "自检通过。本机连得上自己刚开的这个端口，服务在正常监听。"
        SelfCheck.NO_IP -> "自检做不了。" + NO_IP
        SelfCheck.FAILED -> "自检没过。本机连自己开的端口都没连上，别的设备现在多半也打不开，先点「停止」再重来一次。"
        SelfCheck.UNKNOWN -> "服务没开着，还没做自检。"
    }

    /**
     * 「对面连不上」时给的那句话：**先怀疑设备隔离**，并把 [ISOLATION] 那三件事照给。
     *
     * 这是「探不到就说是隔离」这条要求的另一半 —— 发送那一半靠「没人来取」判断，
     * 接收这一半是**真的试过**那台设备、连不上，所以更该说得清楚。
     */
    fun unreachableNote(host: String): String =
        "这台手机连不上 " + host + "。如果两台设备连的是同一个 WiFi，多半就是这个缘故 —— " + ISOLATION

    /** 地址那一格填的压根不是地址。 */
    fun badAddress(): String =
        "这个地址认不出来。要填的是另一台手机屏幕上显示的那一个，它是 192.168 这类数字开头、后面还跟着端口号。"

    /** 填的是加密那一套的地址。 */
    fun encryptedAddress(): String =
        "这个地址带着加密那一层，这台临时服务不提供加密，要填另一台手机显示的那个地址。"

    /** 地址里没有端口号。 */
    fun noPortAddress(): String =
        "这个地址没写端口号，另一台手机显示的地址是带着端口号的，照那个填。"

    /** 下载进度那一行。[total] 小于 0 表示对端没说文件多大。 */
    fun progress(done: Long, total: Long): String =
        if (total > 0L) {
            "已经下了 " + sizeText(done) + " / " + sizeText(total)
        } else {
            "已经下了 " + sizeText(done) + "，对面没说文件多大"
        }

    /**
     * 刚开始连时那一行。**只报「在连谁」**，不报百分比 ——
     * 那会儿我们还不知道对面给不给、文件多大，写一个 0% 是在编。
     */
    fun connecting(host: String): String = "正在连 " + host

    /** 存好之后那一行：多大、落在哪。 */
    fun saved(path: String, size: Long): String =
        "存好了，一共 " + sizeText(size) + "。文件在 " + path + "，用文件管理器进这个目录就能打开。"

    /** 下载失败那一行。**必须把原因接上**，不许只说「下载失败」。 */
    fun downloadFailed(reason: String): String = "没下成。原因是 " + reason

    /** 字节数的人话写法。[bytes] 为负表示不知道多大。 */
    fun sizeText(bytes: Long): String {
        if (bytes < 0L) return SIZE_UNKNOWN
        if (bytes < 1024L) return bytes.toString() + " 字节"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
