package com.haut.assistant.net

/**
 * 网络层统一的返回类型。
 *
 * 为什么不用 Kotlin 的 `Result<T>`：`Result` 的失败通道只有一个 `Throwable`，
 * 而这一层要区分的是「对面拒绝了（重试一万次也没用）」和「网络不通（该重试）」，
 * 这两类在界面上是**两句完全不同的话**。用 sealed class 把分类做进类型里，
 * 就不会有人顺手一句「网络错误」把服务端的拒绝说成断网。
 */
sealed class NetResult<out T> {

    data class Ok<T>(val data: T) : NetResult<T>()

    /** 需要重新登录（Cookie 过期、跳回登录页） */
    data class NeedLogin(val hint: String) : NetResult<Nothing>()

    /** 对面明确拒绝：密码错、参数错、服务端报错。message 是可以直接给用户看的中文。 */
    data class Rejected(val code: Int, val message: String) : NetResult<Nothing>()

    /** 连不上/超时/解析不了。可以重试。 */
    data class Failed(val message: String, val cause: Throwable? = null) : NetResult<Nothing>()

    val isOk: Boolean get() = this is Ok

    fun valueOrNull(): T? = (this as? Ok)?.data

    /** 给界面用的一句话。**失败路径必须说失败**，不许在这里悄悄返回空数据冒充成功。 */
    fun message(fallback: String = "请求失败"): String = when (this) {
        is Ok -> ""
        is NeedLogin -> hint.ifBlank { "登录已过期，请重新登录" }
        is Rejected -> message.ifBlank { fallback }
        is Failed -> message.ifBlank { fallback }
    }

    /**
     * 把**这一次失败**原样搬到另一种成功类型上。
     *
     * 用在「先取 A、再取 B，A 失败就直接把失败还回去」的组合里：
     * [NetResult] 虽然协变，但 `NetResult<List<建筑>>` 并不是 `NetResult<座位方案>`，
     * 直接 `return b` 编译不过；而重新构造一遍（`when` 三个分支各写一次）容易漏掉
     * 某一支的 hint/cause。成功的结果走到这里说明调用方用错了，如实报成拒绝，不假装成功。
     */
    fun <R> castFailure(): NetResult<R> = when (this) {
        is Ok -> Rejected(-1, "内部用错了，成功的结果不能当失败搬")
        is NeedLogin -> NeedLogin(hint)
        is Rejected -> Rejected(code, message)
        is Failed -> Failed(message, cause)
    }

    companion object {
        fun <T> ok(data: T): NetResult<T> = Ok(data)

        fun <T> reject(code: Int, msg: String): NetResult<T> = Rejected(code, msg)

        fun <T> needLogin(hint: String = ""): NetResult<T> = NeedLogin(hint)

        /**
         * ⚠️ **不要在这里放一个叫 `failed` 的工厂函数**。
         *
         * `NetResult` 是 `sealed class`，Kotlin 会给它自动生成
         * `Result.failed` 这个伴生扩展（`kotlin.Result` 那一套），
         * 我们自己再定义一个同名成员就会**互相遮蔽**，
         * 结果是全工程所有 `NetResult.Failed(...)` 都报
         * `Unresolved reference 'failed'`。
         * 直接用 `NetResult.Failed(msg, cause)` 构造就好，一共就多打几个字。
         */
    }
}
