package com.haut.assistant.transfer

import java.util.Locale

/**
 * 猜一个文件该回什么 `Content-Type`。**纯逻辑**，零 `android.*`。
 *
 * ## 只按扩展名认，认不出的老老实实回 `application/octet-stream`
 * 这一层**绝不猜内容**（不嗅探字节、不看开头几个字符）：猜错比不猜更糟 ——
 * 把一个二进制包当成图片回给浏览器，浏览器要么画出一片空白、要么按图片去解码而卡住；
 * 回 `application/octet-stream` 加一条 `Content-Disposition: attachment`，
 * 对端一定会得到一个「存下来」的动作，那是**永远正确**的行为。
 *
 * ## 也绝不声明字符编码
 * `text/plain` 后面**不带** `charset=utf-8`：中文文本在有些机器上是 GBK 存的，
 * 声明成 utf-8 会把好好的中文变成乱码 —— 那是我们猜出来的错。不带 charset 时
 * 由浏览器自己认，认不出顶多是显示得难看，不会替我们把文件改坏。
 * 唯一带 charset 的响应是本服务**自己写的那张 HTML 页**，它的编码只有我们自己知道
 * （见 `TransferServer` 里的 `PAGE_TYPE`），那不叫猜。
 *
 * ## 扩展名认不出来时的两种情形是同一件事
 * 没有扩展名（`README`）、扩展名不认识（`x.qqq`）、以及**只有开头的点**
 * （`.gitignore` —— 它是文件名，不是扩展名），一律回 `application/octet-stream`。
 */
object TransferMime {

    /** 认不出来的统一回答，也是唯一一个「不知道」的写法。 */
    const val OCTET_STREAM = "application/octet-stream"

    /**
     * 按扩展名给 `Content-Type`。
     *
     * 查表用的是**全小写**的扩展名，所以 `A.JPG` 与 `a.jpg` 得到同一个答案
     * （`Locale.US` 固定住语言环境：土耳其语环境下 `I` 的小写不是 `i`，
     * 不加这一句的话 `X.INI` 在那类机器上会查不到）。
     */
    fun of(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return OCTET_STREAM
        val ext = name.substring(dot + 1).lowercase(Locale.US)
        return TABLE[ext] ?: OCTET_STREAM
    }

    /**
     * 扩展名到类型的表。
     *
     * 收录口径：**这个格式有公认的注册类型**才写进来，有一点含糊的就不写
     * （宁可不认识，也不回一个像模像样的错答案）。同一个格式的多种常见扩展名都列上
     * （`jpg` 与 `jpeg`、`htm` 与 `html`、`mkv` 与 `webm`）。
     */
    private val TABLE: Map<String, String> = mapOf(
        // 纯文本（**不带 charset**，理由见文件头）
        "txt" to "text/plain",
        "log" to "text/plain",
        "md" to "text/plain",
        "csv" to "text/plain",
        "ini" to "text/plain",
        "conf" to "text/plain",
        "cfg" to "text/plain",
        "json" to "application/json",
        "xml" to "application/xml",
        "html" to "text/html",
        "htm" to "text/html",
        // 文档
        "pdf" to "application/pdf",
        "epub" to "application/epub+zip",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        // 图片
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "svg" to "image/svg+xml",
        // 声音
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        // 视频
        "mp4" to "video/mp4",
        "mkv" to "video/x-matroska",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "3gp" to "video/3gpp",
        // 包
        "zip" to "application/zip",
        "apk" to "application/vnd.android.package-archive"
    )
}
