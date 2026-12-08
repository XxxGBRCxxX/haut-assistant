package com.haut.assistant.net

/**
 * 把 [ZfHttp] 的响应收成 `NetResult<String>` 的**唯一入口**。
 *
 * ## 为什么必须有这一层
 *
 * 正方的接口回的是**一坨 JSON 正文**，而上层真正想要的是解析之后的
 * `NetResult<List<Course>>`。直接写
 *
 * ```
 * return when (val r = http.postForm(url, form)) { is Ok -> parse(r.data) else -> r }
 * ```
 *
 * 会踩到 Kotlin 的**目标类型推断**：`when` 的结果要喂给 `NetResult<List<Course>>`，
 * 编译器就把 `postForm` 的 `T` 也推成 `List<Course>`，于是
 * `form = Map<String,String>` 这个实参反而被要求是 `String`，报
 *
 * ```
 * e: Argument type mismatch: actual type is 'Map<String, String>', but 'kotlin.String' was expected.
 * ```
 *
 * —— 报错行指向 `parse(r.data)`，看起来像是解析函数的错，其实是 `T` 被推歪了。
 * 换成 `as NetResult<List<Course>>` 也没用：强制转换同样会把目标类型喂回推断。
 *
 * 所以这一层的作用就是**把目标类型切断**：扩展函数自己声明死 `NetResult<String>`，
 * 函数体里没有任何 `T`，推断就没有被喂歪的机会。
 */
fun ZfHttp.netBody(
    url: String,
    referer: String? = null,
    followRedirects: Boolean = true,
    timeoutSeconds: Long = 20
): NetResult<String> = get(url, referer, followRedirects, timeoutSeconds)

/** 见 [netBody]。POST 表单版。 */
fun ZfHttp.netForm(
    url: String,
    form: Map<String, String>,
    referer: String? = null,
    followRedirects: Boolean = true,
    timeoutSeconds: Long = 25
): NetResult<String> = postForm(url, form, referer, followRedirects, timeoutSeconds)
