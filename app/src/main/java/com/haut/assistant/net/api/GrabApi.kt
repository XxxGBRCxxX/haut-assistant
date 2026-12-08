package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.mapOk
import com.haut.assistant.net.netForm
import okhttp3.FormBody

/**
 * 自主抢课接口（需求文档第 4 节）。
 *
 * ## 这是一条流水线，不是一次请求
 * ```
 *   ① 查待选列表    POST /jwglxt/xsxk/zzxkyzb_cxZzxkYzbDisplay.html?gnmkdm=N253512
 *                   → 拿到每一行的 jxb_id（教学班 ID）
 *   ② 展开教学班     POST /jwglxt/xsxk/zzxkyzb_cxZzxkYzbPartDisplay.html?gnmkdm=N253512
 *                   → 拿到 do_jxb_id 与 xkkz_id
 *   ③ 前置探针       POST /jwglxt/xsxk/zzxkyzbjk_cxJxbWithKchZzxkYzb.html?gnmkdm=N253512
 *                   → 校验「这个教学班允许你选吗」（人数满没满、时间冲突没冲突、
 *                     是不是本专业、有没有先修要求）
 *   ④ 提交选课       POST /jwglxt/xsxk/zzxkyzbjk_xkBcZzxkYzb.html?gnmkdm=N253512
 *                   → 真正落库；失败时返回的是**服务端的中文原因**
 * ```
 *
 * ## 三条纪律（需求文档第 10 节的约束）
 * 1. **`do_jxb_id` 每次请求都要重新取，绝不缓存复用**。
 *    它是教务按「当前这次会话 + 这个教学班 + 当前时间」现算出来的加密串，
 *    拿旧的去提交，教务会回一个语焉不详的错误，你会以为是网络问题。
 *    所以本类的设计是：[fetchCourses] 拿到的 `GrabClass` **故意不带可提交的 id**，
 *    要提交必须再走一遍 [prepare] —— 从类型上堵死「拿缓存去提交」这条路。
 * 2. **冲突校验在服务端**。客户端不做「我觉得不会冲突」的预判，
 *    只把服务端返回的原文展示出来（[SubmitOutcome.Rejected] 的 reason 是原文）。
 * 3. **提交接口不带 X-Requested-With: XMLHttpRequest 之外的乱七八糟头** ——
 *    正方对 `Accept` 有要求，返回的不是 JSON 时说明接口变了，要如实说「认不出」。
 */
class GrabApi(private val session: SessionStore.Session) {

    companion object {
        const val PATH_LIST = "/jwglxt/xsxk/zzxkyzb_cxZzxkYzbDisplay.html?gnmkdm=N253512"
        const val PATH_PART = "/jwglxt/xsxk/zzxkyzb_cxZzxkYzbPartDisplay.html?gnmkdm=N253512"
        const val PATH_PROBE = "/jwglxt/xsxk/zzxkyzbjk_cxJxbWithKchZzxkYzb.html?gnmkdm=N253512"
        const val PATH_SUBMIT = "/jwglxt/xsxk/zzxkyzbjk_xkBcZzxkYzb.html?gnmkdm=N253512"
    }

    /** 发请求时才建；纯解析路径不碰它 */
    private val http: ZfHttp get() = ZfHttp(session)

    /**
     * 待选列表里的一行。**注意它没有可直接提交的 id** —— 这是故意的，
     * 见类注释第 1 条。要提交得先 [prepare]。
     */
    data class GrabClass(
        /** 教学班 ID，用于下一步展开详情 */
        val jxbId: String,
        /** 课程 ID */
        val kchId: String,
        val name: String,
        val teacher: String = "",
        val credit: String = "",
        /** 已选人数 / 容量，可能是空串（教务有时不给） */
        val selected: String = "",
        val capacity: String = "",
        /** 上课时间地点，原样展示 */
        val time: String = "",
        val place: String = "",
        /** 教务标记的「已选 / 已满 / 不可选」等状态原文 */
        val stateText: String = ""
    ) {
        val full: Boolean
            get() {
                val s = selected.toIntOrNull() ?: return false
                val c = capacity.toIntOrNull() ?: return false
                return c > 0 && s >= c
            }
    }

    /** 展开教学班后拿到的、**这一次会话专用的**提交参数 */
    data class Prepared(
        val jxbId: String,
        val doJxbId: String,
        val xkkzId: String,
        val kchId: String,
        /** 探针是否放行；false 时 [probeReason] 是教务的原话 */
        val allowed: Boolean,
        val probeReason: String = ""
    ) {
        val submittable: Boolean get() = doJxbId.isNotBlank() && allowed
    }

    sealed class SubmitOutcome {
        data class Ok(val message: String) : SubmitOutcome()
        /** 服务端拒绝（冲突 / 已满 / 不满足条件），[reason] 是原文 */
        data class Rejected(val reason: String) : SubmitOutcome()
        /** 连不上 / 被登出 */
        data class Failed(val message: String) : SubmitOutcome()
        /** 需要重新登录 */
        data object NeedLogin : SubmitOutcome()
    }

    /** ① 查待选课程列表 */
    fun fetchCourses(semester: String = ""): NetResult<List<GrabClass>> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH_LIST)
        val form = linkedMapOf(
            "xnm" to "",
            "xqm" to semester,
            "kzlx" to "ck",
            "queryModel.showCount" to "100",
            "queryModel.currentPage" to "1",
            "queryModel.sortName" to "",
            "queryModel.sortOrder" to "asc"
        )
        // 见 net/NetMap.kt：netForm + mapOk 是唯一稳的写法
        return http.netForm(
            url = url,
            form = form,
            referer = "${session.baseUrl}/jwglxt/xsxk/zzxkyzb_cxZzxkYzbDisplay.html?gnmkdm=N253512"
        ).mapOk { parseList(it) }
    }

    fun parseList(body: String): NetResult<List<GrabClass>> {
        val root = ZfJson.parse(body)
            ?: return NetResult.Failed("选课列表接口回的不是 JSON（可能需要在教务网页上先点一次「进入选课」）")
        val items = ZfJson.arr(root, "items", "list", "rows")
        val out = ArrayList<GrabClass>(items.length())
        for (o in ZfJson.rows(items)) {
            val jxb = ZfJson.str(o, "jxb_id", "jxbId", "jxbxh")
            val kch = ZfJson.str(o, "kch_id", "kch", "kchId")
            val name = ZfJson.str(o, "kcmc", "kcbmc", "courseName")
            if (jxb.isBlank() || name.isBlank()) continue
            out.add(
                GrabClass(
                    jxbId = jxb,
                    kchId = kch,
                    name = name,
                    teacher = ZfJson.str(o, "jsxx", "xm", "jsxm"),
                    credit = ZfJson.str(o, "xf", "xfinfo"),
                    selected = ZfJson.str(o, "yxrs", "jxbrs", "yxzrs"),
                    capacity = ZfJson.str(o, "jxbrl", "zrs", "capacity"),
                    time = ZfJson.str(o, "sksj", "ypsj", "sksjms"),
                    place = ZfJson.str(o, "cdmc", "jsmc", "jxdd"),
                    stateText = ZfJson.str(o, "xkzt", "zt", "bksd")
                )
            )
        }
        if (out.isEmpty()) {
            val msg = ZfJson.message(root)
            if (msg.isNotBlank() && !ZfJson.success(root)) return NetResult.reject(200, msg)
        }
        return NetResult.ok(out)
    }

    /**
     * ② 展开教学班详情 + ③ 前置探针。
     * 两步合成一次调用：因为 `do_jxb_id` 拿到之后**立刻**就得用它去探针，
     * 中间隔久了教务那边的会话参数可能已经变了。
     */
    fun prepare(item: GrabClass): NetResult<Prepared> {
        val part = fetchPart(item)
        if (part is NetResult.NeedLogin || part is NetResult.Failed || part is NetResult.Rejected) return part
        val p = (part as NetResult.Ok<Prepared>).data
        if (p.doJxbId.isBlank()) {
            // **教务自己那句原因优先**（`parsePart` 把它抄在 `probeReason` 里）。
            //
            // 以前这里一律用我们自己那句「可能是选课时间还没开始」顶上，而
            // `GrabDecision.CLOSED_WORDS` 认不出自己这句话 ⇒ 非选课期的自动抢课会
            // **一直重试到次数上限**，拿账号白挨教务的风控（2026-10-15 由子代理读代码发现，
            // 现在两处一起修：这里把原话带出去，词表里也补上我们那句兜底文案）。
            val said = p.probeReason.trim()
            return NetResult.reject(
                200,
                if (said.isBlank()) "教务没给这个教学班的选课凭证，可能是选课时间还没开始" else said
            )
        }
        val probe = probe(p)
        if (probe !is NetResult.Ok) return probe as NetResult<Prepared>
        // ⚠️ `probe.data` 在 `is NetResult.Ok` 分支里是 Any（is 检查不细化类型实参），
        // 所以要把整个外壳转成 Ok<Pair<Boolean, String>> 之后才读得到 .first / .second。
        val flag = (probe as NetResult.Ok<Pair<Boolean, String>>).data
        return NetResult.ok(p.copy(allowed = flag.first, probeReason = flag.second))
    }

    private fun fetchPart(item: GrabClass): NetResult<Prepared> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH_PART)
        val form = linkedMapOf(
            "jxb_id" to item.jxbId,
            "kch_id" to item.kchId,
            "xkkz_id" to "",
            "xnm" to "",
            "xqm" to "",
            "queryModel.showCount" to "20",
            "queryModel.currentPage" to "1"
        )
        return http.netForm(url, form, referer = "${session.baseUrl}$PATH_LIST")
            .mapOk { parsePart(it, item) }
    }

    fun parsePart(body: String, item: GrabClass): NetResult<Prepared> {
        val root = ZfJson.parse(body)
            ?: return NetResult.Failed("教学班详情不是 JSON，选课接口可能改版了")
        val row = ZfJson.rows(ZfJson.arr(root, "items", "list", "rows")).firstOrNull()
        // do_jxb_id 可能在行里，也可能在根的 jx0404id / jxb_id 上
        val doJxb = ZfJson.str(row, "do_jxb_id", "doJxbId")
            .ifBlank { ZfJson.str(root, "do_jxb_id", "doJxbId", "jx0404id") }
        val xkkz = ZfJson.str(row, "xkkz_id", "xkkzId")
            .ifBlank { ZfJson.str(root, "xkkz_id", "xkkzId", "cxxkkzid") }
        return NetResult.ok(
            Prepared(
                jxbId = item.jxbId,
                doJxbId = doJxb,
                xkkzId = xkkz,
                kchId = item.kchId.ifBlank { ZfJson.str(row, "kch_id", "kch") },
                allowed = true,
                // 拿不到选课凭证时，教务**自己那句原因**要带出去（它往往就是「不在选课时间」那种话）。
                // 以前这一格是空的，于是 [prepare] 只能拿我们自己那句顶上，
                // 而那句话在 `GrabDecision.CLOSED_WORDS` 里匹配不上 ⇒ 自动抢课会一直重试。
                probeReason = if (doJxb.isBlank()) ZfJson.message(root) else ""
            )
        )
    }

    /** ③ 前置探针：返回 (是否放行, 原因原文) */
    private fun probe(p: Prepared): NetResult<Pair<Boolean, String>> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH_PROBE)
        val form = linkedMapOf(
            "jxb_id" to p.jxbId,
            "do_jxb_id" to p.doJxbId,
            "kch_id" to p.kchId
        )
        return http.netForm(url, form, referer = "${session.baseUrl}$PATH_LIST")
            .mapOk { body ->
                val root = ZfJson.parse(body)
                if (root == null) {
                    NetResult.Failed("前置校验回的不是 JSON（这一步失败不等于选课失败，可以再试）")
                } else {
                    val flag = ZfJson.str(root, "flag", "success", "result")
                    val msg = ZfJson.message(root)
                    val ok = flag == "1" || flag.equals("true", true)
                    NetResult.ok(ok to msg)
                }
            }
    }

    /**
     * ④ 提交选课。[p] 必须是刚从 [prepare] 拿到的，**不要复用上一轮的**。
     */
    fun submit(p: Prepared): SubmitOutcome {
        if (p.doJxbId.isBlank()) return SubmitOutcome.Failed("没有拿到可提交的教学班凭证，请重新点一次")
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH_SUBMIT)
        val form = FormBody.Builder()
            .add("jxb_ids", p.doJxbId)
            .add("kch_id", p.kchId)
            .add("kch_id2", p.kchId)
            .add("xkkz_id", p.xkkzId)
            .add("txbsfrl", "1")
            .add("rxkzlx", "1")
            .add("qz", "0")
            .apply { if (p.jxbId.isNotBlank()) add("jxb_id", p.jxbId) }
            .build()
        return when (val r = http.postBody(url, form, referer = "${session.baseUrl}$PATH_LIST")) {
            is NetResult.Ok -> interpretSubmit(r.data)
            is NetResult.NeedLogin -> SubmitOutcome.NeedLogin
            is NetResult.Rejected -> SubmitOutcome.Rejected(r.message)
            is NetResult.Failed -> SubmitOutcome.Failed(r.message)
        }
    }

    /**
     * 提交结果的判读。
     *
     * 正方的坑：**HTTP 200 + `{"success":true,"message":"选课成功"}` 才算成功**，
     * 而「人数已满」「与已选课程冲突」这类也回 200，只是 `success` 为 false。
     * 所以这里**先看 success，再看有没有「成功」字样**；两者都没有就按失败处理，
     * 并把对面原文原样交给用户 —— 需求文档第 10 条第 2 款：客户端不做冲突预判，
     * 只展示后端返回的错误。
     */
    fun interpretSubmit(body: String): SubmitOutcome {
        val root = ZfJson.parse(body)
            ?: return SubmitOutcome.Failed("选课接口回的不是 JSON，结果**未知**，请去教务网页确认")
        val msg = ZfJson.message(root)
        val flag = ZfJson.success(root)
        if (flag) return SubmitOutcome.Ok(msg.ifBlank { "选课成功" })
        // success 字段缺失但文案里有「成功」也算成功（不同小版本行为不一致）
        if (msg.contains("成功")) return SubmitOutcome.Ok(msg)
        if (msg.isBlank()) return SubmitOutcome.Failed("教务没给原因，结果未知，请去教务网页确认")
        return SubmitOutcome.Rejected(msg)
    }
}
