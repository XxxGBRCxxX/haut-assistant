package com.haut.assistant.net

/**
 * 把正方的「String 正文」接上调用方的解析函数。
 *
 * ## 这一层到底在躲什么（踩了两个坑才定下来）
 *
 * 上层要的是 `NetResult<List<Course>>`，而 [ZfHttp] 回的是 `NetResult<String>`
 * （正方的接口全是一坨 JSON 正文）。看着最自然的写法有两种，**两种都不行**：
 *
 * 1. `return when (val r = http.postForm(url, form)) { is Ok -> parse(r.data) else -> r }`
 *    —— `when` 的结果要喂给 `NetResult<List<Course>>`，Kotlin 的**目标类型推断**就把
 *    `postForm` 的 `T` 也推成 `List<Course>`，于是 `form = Map<String, String>` 这个
 *    实参反而被要求是 `String`，报
 *    `Argument type mismatch: actual type is 'Map<String, String>', but 'String' was expected`
 *    ——报错行指向 `parse(r.data)`，**像是解析函数的错，其实是 `T` 被推歪了**。
 *
 * 2. `val raw: NetResult<String> = http.postForm(...)` 先把类型钉住，再
 *    `val r = raw as NetResult<List<Course>>` 强转外壳 —— 这样第一个坑绕开了，
 *    但 `when (r) { is NetResult.Ok -> r.data }` 里的 `r.data` 类型是 `Any`：
 *    **`is NetResult.Ok` 只判断「是不是 Ok」，不会把类型实参从 `String` 细化成
 *    `List<Course>`**（Kotlin 不做这种泛型细化），而 `is` 检查用的是声明类型
 *    `NetResult<out T>`，`T` 的投影上界是 `Any`。
 *    于是 `parse(r.data)` 报
 *    `Argument type mismatch: actual type is 'Any', but 'String' was expected`，
 *    或者在给 `InfoApi` 那种直接用 `r.data` 的地方报
 *    `Unresolved reference 'trimStart'`（因为拿到的是 `Any`）。
 *
 * ## 正解
 *
 * 判类型之后**把整个 Ok 外壳转成 `Ok<T>`**，`data` 才真的是 `T`：
 *
 * ```
 * return body.mapOk { parse(it, semester) }
 * ```
 *
 * 这里 `if (this is Ok)` 这一句同时完成了两件事：判是不是 Ok，以及**把 `this`
 * 智能转成 `Ok<*>`**，所以紧跟着 `this as Ok<T>` 是安全的（`is Ok` 保证它不是别的东西，
 * 而未检查的类型实参本来就是我们自己的约定）。非 Ok 的三支（NeedLogin / Rejected /
 * Failed）原样透传，它们本来就不带 `T`。
 */
@Suppress("UNCHECKED_CAST")
inline fun <T, R> NetResult<T>.mapOk(transform: (T) -> NetResult<R>): NetResult<R> {
    if (this is NetResult.Ok) return transform((this as NetResult.Ok<T>).data)
    return this as NetResult<R>
}

/**
 * 与 [mapOk] 同一套道理，只是不需要解析、只要把 `data` 换个外壳类型。
 *
 * 例如 `InfoApi.fetchRaw` 拿到字符串后先判成别的类型再包回去。
 */
@Suppress("UNCHECKED_CAST")
fun <T, R> NetResult<T>.remap(transform: (T) -> R): NetResult<R> {
    if (this is NetResult.Ok) return NetResult.ok(transform((this as NetResult.Ok<T>).data))
    return this as NetResult<R>
}
