package com.haut.assistant.platform

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.run.DeviceId
import com.haut.assistant.run.SdApi
import com.haut.assistant.xxt.XxtAccountStore

/**
 * 仪表盘上的学习平台只读一屏。
 *
 * 四个平台各自独立：一个没登录不拖累另外三个；拿不到就照实写原因，
 * 没接入的 iTEST 直说「暂未接入」，绝不拿演示数据充数。
 * 这些方法会发网，调用方放到 IO 线程。
 */
data class StudyCard(
    val platform: String,
    val headline: String,
    val lines: List<String>,
    val ok: Boolean,
    val needsLogin: Boolean = false
)

object StudyReadOnly {

    fun load(ctx: Context): List<StudyCard> = listOf(xxt(ctx), shandong(ctx), unipus(ctx), itest(ctx))

    private fun xxt(ctx: Context): StudyCard {
        val acc = XxtAccountStore.list(ctx).firstOrNull { XxtAccountStore.session(ctx, it.uname) != null }
            ?: return StudyCard("学习通", "还没登录", listOf("去「学习通」页登录后，这里显示课程与未交作业。"), false, true)
        val saved = XxtAccountStore.session(ctx, acc.uname) ?: return StudyCard("学习通", "登录已过期", listOf("重新登录学习通即可恢复。"), false, true)
        val api = XxtApi()
        if (api.restore(saved.header) <= 0) return StudyCard("学习通", "登录信息不完整", listOf("请重新登录学习通。"), false, true)
        return when (val r = api.courses()) {
            is NetResult.Ok -> {
                val courses = r.data
                if (courses.isEmpty()) return StudyCard("学习通", "没有课程", listOf("平台返回了空课程列表。"), true)
                var todoWork = 0
                var todoExam = 0
                var taskOk = false
                courses.take(2).forEach { c ->
                    when (val w = api.workTasks(c.courseId, c.classId)) {
                        is NetResult.Ok -> { todoWork += w.data.count { it.todo }; taskOk = true }
                        else -> Unit
                    }
                    when (val e = api.examTasks(c.courseId, c.classId)) {
                        is NetResult.Ok -> { todoExam += e.data.count { it.todo }; taskOk = true }
                        else -> Unit
                    }
                }
                val lines = ArrayList<String>()
                lines.add("${courses.size} 门课程")
                if (taskOk) lines.add("前两门课有 $todoWork 项作业、$todoExam 项考试待处理")
                else lines.add("作业与考试这次没拉到")
                lines.addAll(courses.take(3).map { it.name })
                StudyCard("学习通", acc.name.ifBlank { "已登录" }, lines, true)
            }
            else -> StudyCard("学习通", "这次没拉到", listOf(r.message("课程列表没拉到")), false, r is NetResult.NeedLogin)
        }
    }

    private fun shandong(ctx: Context): StudyCard {
        val token = Prefs.shandongToken(ctx)
        val sa = Prefs.shandongSatoken(ctx)
        if (token.isBlank() || sa.isBlank()) {
            return StudyCard("闪动校园", "还没登录", listOf("去「闪动校园」登录后，这里显示今天是否跑完。"), false, true)
        }
        val api = SdApi(token, sa, DeviceId.current(ctx))
        return when (val r = api.todayDone()) {
            is NetResult.Ok -> StudyCard(
                "闪动校园",
                if (r.data.first) "今天已跑完" else "今天还没跑完",
                listOf(r.data.second.ifBlank { if (r.data.first) "平台已记录今天的跑步" else "平台还没有今天的完成记录" }),
                true
            )
            else -> StudyCard("闪动校园", "这次没拉到", listOf(r.message("跑步状态没拉到")), false, r is NetResult.NeedLogin)
        }
    }

    private fun unipus(ctx: Context): StudyCard {
        val api = UnipusApi(ctx)
        val id = api.savedResourceId()
        if (id.isBlank()) {
            return StudyCard("U校园", "还没选课程", listOf("先在「U校园课程」里打开一门课，这里才有只读数据。"), false, true)
        }
        return when (val r = api.courses(id)) {
            is NetResult.Ok -> {
                if (r.data.isEmpty()) StudyCard("U校园", "没有课程", listOf("平台对这门课返回了空列表。"), true)
                else StudyCard("U校园", "${r.data.size} 门课程",
                    r.data.take(3).map { it.line } + "只读：平台给什么就显示什么", true)
            }
            else -> StudyCard("U校园", "这次没拉到", listOf(r.message("课程列表没拉到")), false, r is NetResult.NeedLogin)
        }
    }

    private fun itest(ctx: Context): StudyCard {
        val api = ItestApi(ctx)
        if (!api.hasSession()) {
            return StudyCard("iTEST", "还没登录", listOf("在「iTEST 学习」里登录后，这里显示考试与训练待办。"), false, true)
        }
        return when (val r = api.summary()) {
            is NetResult.Ok -> StudyCard("iTEST", r.data.headline(), r.data.lines(), true)
            else -> StudyCard("iTEST", if (r is NetResult.NeedLogin) "登录已失效" else "这次没拉到",
                listOf(r.message("iTEST 汇总没拉到")), false, r is NetResult.NeedLogin)
        }
    }
}
