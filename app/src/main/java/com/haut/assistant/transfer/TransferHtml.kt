package com.haut.assistant.transfer

/**
 * 那台设备用浏览器打开 `/` 时看到的那一张极简 HTML 页。**纯逻辑**，零 `android.*`。
 *
 * ## 为什么页面这么素
 * 它只有一个任务：让对方**一眼看到能下哪几个文件、点一下就开始下**。没有脚本、
 * 没有外链（页面里一个外部地址都没有，所以断网也画得出来）、没有图片、没有表单 ——
 * 对方可能是一台老手机上的老浏览器，能少一样就少一样。
 *
 * ## 转义不是可选项
 * 文件名是**别的应用**给我们的（相册、网盘、聊天软件……），里头完全可能有 `<` `>` `&` `'`
 * 这类字符。不转义的话，一个文件名里带上标签起始符号，就能把一段脚本塞进别人的浏览器里
 * —— 那是别人拿我们这台手机当跳板。所以 [escape] 对五个字符逐一处理，
 * 页面里**每一个**来自文件名的地方都过它（列表文字、链接文字）。
 *
 * ## 链接那一处为什么不用引号
 * 本工程的 Kotlin 里不写半角双引号，所以属性用 `&quot;`（它在 HTML 里就等于那个字符）
 * 拼出来 —— 浏览器读到的仍然是一个规规矩矩带引号的属性，文件名里的空格与中文都不会把
 * 属性截断。地址本身由 [TransferHttp.encodePath] 编过码，文件名的字符不会跑到 URL 结构里去。
 */
object TransferHtml {

    /** 页面标题，也是浏览器标签上那一行。 */
    const val TITLE = "HAUT · 局域网文件"

    /** 这次会话一个文件都没有时页面上写的那句。 */
    const val EMPTY = "这台手机上现在没有可下载的文件。"

    /** HTML 里那个半角双引号实体的写法。本工程的 Kotlin 字符串里不出现那个字符本身。 */
    private const val QUOTE = "&quot;"

    /** 页面的行内样式。里面没有会开启嵌套注释的两字符序列，也没有外部字体。 */
    private const val STYLE = "font-family:sans-serif;margin:16px;line-height:1.7;color:#111"

    /**
     * 转义一段要写进 HTML 的文本。
     *
     * 处理五个字符：`&` 必须**第一个**被处理（先换掉它，后面换出来的实体才不会被再换一遍），
     * 其余 `<` `>` 双引号 单引号 各自有对应实体。别的字符（含中文）原样留着。
     */
    fun escape(text: String): String {
        val b = StringBuilder(text.length + 16)
        for (ch in text) {
            when (ch) {
                '&' -> b.append("&amp;")
                '<' -> b.append("&lt;")
                '>' -> b.append("&gt;")
                '"' -> b.append("&quot;")
                '\'' -> b.append("&#39;")
                else -> b.append(ch)
            }
        }
        return b.toString()
    }

    /**
     * 生成首页。
     *
     * 三块内容：标题、一句「只有同一个局域网里的设备打得开」、文件清单，末尾一句
     * 「服务是临时的」（这两句都是 [TransferText] 里那个唯一版本，不在这里重写一遍）。
     * 清单为空时画 [EMPTY]，**不画一个空列表** —— 空列表看着像坏了。
     */
    fun page(entries: List<ShareEntry>): String {
        val b = StringBuilder(1024)
        b.append("<!DOCTYPE html>").append('\n')
        b.append("<html lang=").append(QUOTE).append("zh").append(QUOTE).append('>').append('\n')
        b.append("<head>").append('\n')
        b.append("<meta charset=").append(QUOTE).append("utf-8").append(QUOTE).append('>').append('\n')
        b.append("<meta name=").append(QUOTE).append("viewport").append(QUOTE)
        b.append(" content=").append(QUOTE).append("width=device-width,initial-scale=1").append(QUOTE).append('>').append('\n')
        b.append("<title>").append(escape(TITLE)).append("</title>").append('\n')
        b.append("</head>").append('\n')
        b.append("<body style=").append(QUOTE).append(STYLE).append(QUOTE).append('>').append('\n')
        b.append("<h1>").append(escape(TITLE)).append("</h1>").append('\n')
        b.append("<p>").append(escape(TransferText.SAME_LAN)).append("</p>").append('\n')
        if (entries.isEmpty()) {
            b.append("<p>").append(escape(EMPTY)).append("</p>").append('\n')
        } else {
            b.append("<p>").append(entries.size.toString()).append(" 个文件</p>").append('\n')
            b.append("<ul>").append('\n')
            for (item in entries) {
                b.append("<li><a href=").append(QUOTE).append("/f/")
                b.append(TransferHttp.encodePath(item.name))
                b.append(QUOTE).append('>').append(escape(item.name)).append("</a> ")
                b.append("<span>").append(escape(TransferText.sizeText(item.size))).append("</span></li>").append('\n')
            }
            b.append("</ul>").append('\n')
        }
        b.append("<p>").append(escape(TransferText.TEMPORARY)).append("</p>").append('\n')
        b.append("</body>").append('\n')
        b.append("</html>").append('\n')
        return b.toString()
    }
}
