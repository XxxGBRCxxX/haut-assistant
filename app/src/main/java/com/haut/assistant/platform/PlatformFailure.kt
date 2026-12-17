package com.haut.assistant.platform

/**
 * 协议层的「失败分类」（2026-12-14，Alpha 9.78.14，纯逻辑）。
 *
 * ## 为什么把它抽出来
 *
 * 一个平台的失败话术本来散在 `UnipusApi` 的 when 分支里；再接第二个平台就会复制一遍，
 * 两边迟早说岔（一边写「重新登一次」，另一边写「网络不行」——后者是**假话**，重试一万次也没用）。
 *
 * 这里只做一件事：**给定 HTTP 状态 / 回包形状 / 异常名，判它是哪一类失败，并给一句人话**。
 * 不发请求、不碰 Android、不认具体平台 —— 平台名与「期望的东西叫什么」当参数传进来。
 *
 * ## 分类与「能不能重试」
 *
 * | [Kind] | 典型 | 该怎么说 |
 * | --- | --- | --- |
 * | [Kind.NEED_LOGIN] | 401/403、回登录页 HTML | 登录态没了，**重登**，别叫用户重试 |
 * | [Kind.DENIED] | 其它 4xx/5xx | 对面拒了这次请求，带上状态码 |
 * | [Kind.SERVER] | 空包、对面 5xx 但没内容 | 对面这次没回东西，可以重试 |
 * | [Kind.SHAPE] | 不是 JSON、字段变了 | 协议变了，**不许说成「你没有数据」** |
 * | [Kind.NETWORK] | 超时、DNS、证书 | 本机网络问题，可以重试 |
 *
 * 最后一条最容易写错：字段变了（[Kind.SHAPE]）与「真的没有数据」在页面上长得一样，
 * 所以这里给的是「我们一条也认不出来」这种话，而不是「0 条」。
 */
object PlatformFailure {

    enum class Kind { NEED_LOGIN, DENIED, SERVER, SHAPE, NETWORK }

    /** 判出来的结果：类别 + 一句给人看的话。 */
    data class Verdict(val kind: Kind, val text: String)

    /**
     * HTTP 状态码。
     *
     * @param name 平台名（写进话术，例如「U校园」）
     * @param code 状态码
     * @param hint 4xx/5xx 时补的一句（指向协议文档的实测口径）
     */
    fun ofHttp(name: String, code: Int, hint: String): Verdict = when {
        code == 401 || code == 403 -> Verdict(
            Kind.NEED_LOGIN,
            name + "说这个登录态不能用了（HTTP " + code + "），重新登一次"
        )
        code !in 200..299 -> Verdict(
            Kind.DENIED,
            name + "回了 HTTP " + code + "，" + hint
        )
        else -> Verdict(Kind.SERVER, name + "回了 HTTP " + code + "，这不是成功也不像失败，先当作没读到")
    }

    /** 回了个空包（状态 200 但没有正文）。 */
    fun blank(name: String): Verdict =
        Verdict(Kind.SERVER, name + "回了个空包，没内容可解析")

    /** 正文不是 JSON —— 常见于「被踢回登录页」或对面给了张报错 HTML。 */
    fun notJson(name: String, what: String): Verdict =
        Verdict(Kind.NEED_LOGIN, name + "回的不是" + what + "（可能是登录页或报错页），重新登一次再试")

    /**
     * 是 JSON 但认不出我们要的结构。
     *
     * **绝不许改写成「0 条」**：字段改名与「真的没有数据」在界面上长得一样，
     * 说成 0 条就是替对面撒谎。
     */
    fun shapeChanged(name: String, what: String): Verdict =
        Verdict(Kind.SHAPE, name + "的" + what + "字段变了，我们一条也认不出来（没改成 0 条糊弄你）")

    /**
     * 请求过程里抛出来的异常（只认名字与消息，不认具体类型 —— 单测里不用造 OkHttp 异常）。
     *
     * @param host 主机名，写进 DNS 那句里
     */
    fun ofThrow(name: String, host: String, cls: String, msg: String): Verdict {
        val m = msg
        return when {
            cls.contains("SocketTimeout") || m.contains("timeout", true) -> Verdict(
                Kind.NETWORK,
                "等" + name + "回话超时了，网络慢或者对面正忙"
            )
            cls.contains("UnknownHost") || m.contains("Unable to resolve host", true) -> Verdict(
                Kind.NETWORK,
                "解析不到 " + host + "，先检查这台手机能不能上网"
            )
            cls.contains("SSL") || m.contains("certificate", true) -> Verdict(
                Kind.NETWORK,
                "和" + name + "的 HTTPS 握手没过（证书问题），换网络再试"
            )
            else -> Verdict(
                Kind.SERVER,
                "请求" + name + "失败：" + (if (m.isBlank()) cls else m)
            )
        }
    }

    /** 这类失败重试有没有意义（界面据此决定要不要给「重试」按钮）。 */
    fun retryable(k: Kind): Boolean = when (k) {
        Kind.NETWORK, Kind.SERVER -> true
        Kind.NEED_LOGIN, Kind.DENIED, Kind.SHAPE -> false
    }
}
