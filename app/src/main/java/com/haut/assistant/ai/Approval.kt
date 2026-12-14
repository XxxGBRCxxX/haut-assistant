package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.CompletableDeferred

/**
 * **写入类工具的审批门**（2026-12-14）。
 *
 * 这一层解决的事：`file.write`、`run.*`、`phone.tap` 这类会改东西的调用，
 * 以前模型一调就直接执行，误操作不可逆。现在统一走这里问一句。
 *
 * ## 三档记忆，语义不能混
 * - **允许一次**：只放行这一次，下次还问（默认）。
 * - **本会话允许**：本次 App 运行期间不再问这个工具（进程结束就忘）。
 * - **永久允许**：写进偏好，以后都不问（设置里能清掉）。
 * - **拒绝**：这次不执行，把「用户拒绝了」原话回给模型，让它换办法。
 *
 * ## 没人可问的时候（后台定时任务）
 * [asker] 为 null（没有界面）时**放行**：定时任务是用户自己建的，不能因为没人点按钮就永远跑不动。
 * 这条写在这里，是因为它是个刻意的例外，不是漏判。
 */
object Approval {

    /** 用户在弹窗里点的哪一个。 */
    enum class Choice { ONCE, SESSION, ALWAYS, DENY }

    /**
     * 一次询问。
     *
     * @param tool 工具名（`file.write` 这种）
     * @param title 中文名，弹窗标题用
     * @param preview 参数预览（截前 120 字），让人看清要写什么
     * @param resume 界面点完按钮回调（必须且只调一次）
     */
    data class Ask(
        val tool: String,
        val title: String,
        val preview: String,
        val resume: (Choice) -> Unit
    )

    /** 界面挂上来的询问器；没界面时为 null。 */
    @Volatile
    var asker: ((Ask) -> Unit)? = null

    /** 本次运行期间的放行名单（进程内，重启即忘）。 */
    private val session = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** 「写入前先问一句」总开关，默认开。 */
    const val KEY_ASK_WRITE = "ai_ask_write"

    private fun allowKey(tool: String) = "ai_allow_$tool"

    /** 总开关关着时，一切写入都不问。 */
    fun askEnabled(ctx: Context): Boolean = Prefs.raw(ctx).getBoolean(KEY_ASK_WRITE, true)

    fun setAskEnabled(ctx: Context, on: Boolean) {
        Prefs.raw(ctx).edit().putBoolean(KEY_ASK_WRITE, on).apply()
    }

    fun alwaysAllowed(ctx: Context, tool: String): Boolean =
        Prefs.raw(ctx).getBoolean(allowKey(tool), false)

    fun allowedNow(ctx: Context, tool: String): Boolean =
        !askEnabled(ctx) || session.contains(tool) || alwaysAllowed(ctx, tool)

    fun markSession(tool: String) {
        session.add(tool)
    }

    fun rememberAlways(ctx: Context, tool: String) {
        Prefs.raw(ctx).edit().putBoolean(allowKey(tool), true).apply()
    }

    /** 设置里「清掉永久允许」用。 */
    fun forgetAlways(ctx: Context, tool: String) {
        Prefs.raw(ctx).edit().remove(allowKey(tool)).apply()
    }

    /** 参数预览：去掉换行、截前 120 字。 */
    fun previewOf(argsJson: String): String {
        // 换行、制表、连续空格一律压成一个空格：预览行不该因为参数里排了版就稀稀拉拉
        val one = argsJson.replace(Regex("\\s+"), " ").trim()
        return if (one.length <= 120) one else one.take(117) + "…"
    }

    /**
     * 问一次，等用户点。
     *
     * @return true = 可以执行；false = 用户拒绝
     */
    suspend fun request(ctx: Context, tool: String, title: String, argsJson: String): Boolean {
        if (allowedNow(ctx, tool)) return true
        val a = asker ?: return true   // 后台没人可问：放行（见类注释）
        val done = CompletableDeferred<Choice>()
        a(Ask(tool, title, previewOf(argsJson)) { c -> if (!done.isCompleted) done.complete(c) })
        return when (done.await()) {
            Choice.DENY -> false
            Choice.ONCE -> true
            Choice.SESSION -> { markSession(tool); true }
            Choice.ALWAYS -> { rememberAlways(ctx, tool); true }
        }
    }
}
