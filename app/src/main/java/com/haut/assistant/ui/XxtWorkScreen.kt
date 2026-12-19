package com.haut.assistant.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.Kind
import com.haut.assistant.net.api.SignResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtNoticeApi
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.net.api.XxtSignApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.xxt.QrScanActivity
import com.haut.assistant.xxt.QrEnc
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtCacheCodec
import com.haut.assistant.xxt.XxtNoticeList
import com.haut.assistant.xxt.XxtWorkText
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CourseRow(
    val name: String,
    val works: Int,
    val doneWorks: Int,
    val exams: Int,
    val doneExams: Int,
    val points: Int,
    val passedPoints: Int,
    val knownPoints: Int,
    val chapters: Int,
    val failedChapters: Int,
    val opened: Boolean
)

private data class WorkLoad(
    val total: Int,
    val works: List<Triple<String, String, XxtWorkText.Task>>,
    val exams: List<Triple<String, String, XxtWorkText.Task>>,
    val points: List<Triple<String, String, XxtWorkText.Point>>,
    val rows: List<CourseRow>,
    val opened: Int,
    val notice: NetResult<XxtNoticeList.Page>,
    val failures: List<String>
)

private fun encodeWorkLoad(r: WorkLoad): String? {
    val page = (r.notice as? NetResult.Ok)?.data ?: return null
    val root = JSONObject()
    root.put("total", r.total)
    root.put("opened", r.opened)
    root.put("failures", JSONArray(r.failures))
    root.put("notice", XxtCacheCodec.encodeNoticePage(page))
    fun items(list: List<Triple<String, String, XxtWorkText.Task>>): JSONArray {
        val arr = JSONArray()
        for ((cn, cid, t) in list) {
            arr.put(JSONObject().put("cn", cn).put("cid", cid).put("name", t.name).put("status", t.status)
                .put("workId", t.workId).put("answerId", t.answerId).put("url", t.url))
        }
        return arr
    }
    root.put("works", items(r.works))
    root.put("exams", items(r.exams))
    val pts = JSONArray()
    for ((cn, cid, p) in r.points) {
        val o = JSONObject().put("cn", cn).put("cid", cid).put("chapter", p.chapter)
            .put("name", p.name).put("kind", p.kind)
        o.put("passed", p.passed ?: JSONObject.NULL)
        pts.put(o)
    }
    root.put("points", pts)
    val rows = JSONArray()
    for (c in r.rows) {
        rows.put(JSONObject().put("name", c.name).put("works", c.works).put("doneWorks", c.doneWorks)
            .put("exams", c.exams).put("doneExams", c.doneExams).put("points", c.points)
            .put("passedPoints", c.passedPoints).put("knownPoints", c.knownPoints).put("chapters", c.chapters)
            .put("failedChapters", c.failedChapters).put("opened", c.opened))
    }
    root.put("rows", rows)
    return root.toString()
}

private fun decodeWorkLoad(text: String): WorkLoad? = runCatching {
    val root = JSONObject(text)
    fun items(key: String): List<Triple<String, String, XxtWorkText.Task>> {
        val arr = root.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<Triple<String, String, XxtWorkText.Task>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Triple(o.optString("cn"), o.optString("cid"),
                XxtWorkText.Task(o.optString("name"), o.optString("status"), o.optString("workId"),
                    o.optString("answerId"), o.optString("url"))))
        }
        return out
    }
    val page = XxtCacheCodec.decodeNoticePage(root.optString("notice")) ?: return@runCatching null
    val pts = ArrayList<Triple<String, String, XxtWorkText.Point>>()
    val pa = root.optJSONArray("points")
    if (pa != null) for (i in 0 until pa.length()) {
        val o = pa.optJSONObject(i) ?: continue
        val passed = if (!o.has("passed") || o.isNull("passed")) null else o.optBoolean("passed")
        pts.add(Triple(o.optString("cn"), o.optString("cid"),
            XxtWorkText.Point(o.optString("chapter"), o.optString("name"), o.optString("kind"), passed)))
    }
    val rows = ArrayList<CourseRow>()
    val ra = root.optJSONArray("rows")
    if (ra != null) for (i in 0 until ra.length()) {
        val o = ra.optJSONObject(i) ?: continue
        rows.add(CourseRow(o.optString("name"), o.optInt("works"), o.optInt("doneWorks"), o.optInt("exams"),
            o.optInt("doneExams"), o.optInt("points"), o.optInt("passedPoints"), o.optInt("knownPoints"),
            o.optInt("chapters"), o.optInt("failedChapters"), o.optBoolean("opened")))
    }
    val fails = ArrayList<String>()
    val fa = root.optJSONArray("failures")
    if (fa != null) for (i in 0 until fa.length()) fails.add(fa.optString(i))
    WorkLoad(root.optInt("total"), items("works"), items("exams"), pts, rows, root.optInt("opened"),
        NetResult.ok(page), fails)
}.getOrNull()

/**
 * **学习通：课程 / 作业 / 考试 / 任务点 / 收件箱**。
 *
 * 课程扫描会逐门显示进度和失败原因，不再把错误吞成空列表；
 * 收件箱单独一页并支持「加载下一页」；顶部支持直接扫码签到。
 */
@Composable
fun XxtWorkScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var works by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var exams by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Task>>>(emptyList()) }
    var points by remember { mutableStateOf<List<Triple<String, String, XxtWorkText.Point>>>(emptyList()) }
    var rows by remember { mutableStateOf<List<CourseRow>>(emptyList()) }
    var tab by remember { mutableStateOf(0) }
    var checkedCourses by remember { mutableStateOf(0) }
    var totalCourses by remember { mutableStateOf(0) }

    var progressText by remember { mutableStateOf("") }
    var progressDone by remember { mutableStateOf(0) }
    var progressTotal by remember { mutableStateOf(0) }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }
    var showFailures by remember { mutableStateOf(false) }

    var cacheAt by remember { mutableStateOf(0L) }
    var notices by remember { mutableStateOf<List<XxtNoticeList.Notice>>(emptyList()) }
    var noticeWhy by remember { mutableStateOf("") }
    var noticeLastId by remember { mutableStateOf("") }
    var noticeLastPage by remember { mutableStateOf(true) }
    var noticeLoaded by remember { mutableStateOf(false) }
    var noticeLoading by remember { mutableStateOf(false) }
    var openNotice by remember { mutableStateOf("") }

    var scanSignBusy by remember { mutableStateOf(false) }
    var scanSignStatus by remember { mutableStateOf("") }

    val uname = Prefs.xxtUname(ctx)
    val noticeHasMore = noticeLoaded && !noticeLastPage && noticeLastId.isNotBlank()

    fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    fun loadNoticePage(reset: Boolean, force: Boolean = true) {
        if (noticeLoading) return
        val saved = XxtAccountStore.session(ctx, uname)
        if (saved == null || saved.header.isBlank()) {
            noticeWhy = "学习通还没登录（或会话过期）：先去「学习通」页登录一次。"
            return
        }
        if (!reset && (noticeLastPage || noticeLastId.isBlank())) return
        val inboxKey = XxtCacheCodec.inboxKey(uname)
        if (reset && !force) {
            val cached = HourlyCache.read(ctx, inboxKey)
            val page = cached?.takeIf { it.fresh }?.let { XxtCacheCodec.decodeNoticePage(it.text) }
            if (cached != null && page != null) {
                notices = page.notices
                noticeLastId = page.lastId
                noticeLastPage = page.lastPage
                noticeLoaded = true
                noticeWhy = "已读取 1 小时缓存（" + HourlyCache.timeText(cached.at) + "）；点刷新收件箱立即更新。"
                return
            }
        }
        val cursor = if (reset) "" else noticeLastId
        noticeLoading = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { XxtNoticeApi.fetch(saved.header, cursor) }
            when (res) {
                is NetResult.Ok -> {
                    val page = res.data
                    if (reset) {
                        notices = page.notices
                        noticeLastId = page.lastId
                        noticeLastPage = page.lastPage
                        noticeLoaded = true
                        noticeWhy = ""
                        runCatching { HourlyCache.write(ctx, inboxKey, XxtCacheCodec.encodeNoticePage(page)) }
                    } else {
                        val before = notices.size
                        val merged = (notices + page.notices).distinctBy {
                            it.id.ifBlank { it.title + "|" + it.time }
                        }
                        notices = merged
                        val sameCursor = page.lastId == noticeLastId
                        noticeLastPage = page.lastPage || page.lastId.isBlank() ||
                            (page.notices.isEmpty() && sameCursor)
                        noticeLastId = page.lastId.ifBlank { noticeLastId }
                        noticeWhy = when {
                            page.notices.isNotEmpty() && merged.size == before -> "没有更多新通知了。"
                            page.notices.isEmpty() && !noticeLastPage -> "这一页没有解析出通知，先停在这里。"
                            else -> ""
                        }
                    }
                }
                is NetResult.NeedLogin -> {
                    noticeWhy = res.hint.ifBlank { "学习通会话过期了，重新登录一次。" }
                    noticeLastPage = true
                }
                is NetResult.Rejected -> {
                    noticeWhy = res.message.ifBlank { "收件箱读取被拒绝。" }
                }
                is NetResult.Failed -> {
                    noticeWhy = res.message.ifBlank { "收件箱读取失败。" }
                }
            }
            noticeLoading = false
        }
    }

    fun doScanSign(text: String) {
        if (scanSignBusy) return
        val enc = QrEnc.extract(text)
        val activeId = QrEnc.activeIdOf(text)
        if (activeId.isBlank() || enc.isBlank()) {
            val missing = listOfNotNull(
                "活动号".takeIf { activeId.isBlank() },
                "enc".takeIf { enc.isBlank() }
            ).joinToString("、")
            scanSignStatus = "没认出完整的二维码签到信息（缺 $missing）：请扫学习通签到二维码，并确认里面带 id 和 enc。"
            return
        }
        val saved = XxtAccountStore.session(ctx, uname)
        if (saved == null || saved.header.isBlank()) {
            scanSignStatus = "学习通还没登录（或会话过期）：先去「学习通」页登录一次。"
            return
        }
        scanSignBusy = true
        scanSignStatus = "扫描签到：活动 $activeId · 正在预签到…"
        scope.launch {
            val out: NetResult<SignResult> = withContext(Dispatchers.IO) {
                try {
                    val api = XxtSignApi(saved.header, saved.uid, saved.fid)

                    // 先查签到活动详情，尽量把课程号/班级号一起带上。
                    // 参考实现里 preSign 和二维码提交都会带 courseId/classId，部分活动缺它们会回参数错误；
                    // 查不到也不拦住扫码，保持原有只带 activeId + enc 的提交路径。
                    var courseId = ""
                    var classId = ""
                    val info = api.activeInfo(activeId)
                    if (info is NetResult.Ok) {
                        val raw = runCatching { JSONObject(info.data.raw) }.getOrNull()
                        fun field(vararg keys: String): String {
                            for (k in keys) {
                                val v = raw?.optString(k).orEmpty()
                                if (v.isNotBlank()) return v
                            }
                            return ""
                        }
                        courseId = field("courseId", "courseid")
                        classId = field("classId", "clazzid")
                    }

                    val pre = api.preSign(courseId, classId, activeId)
                    if (pre is NetResult.NeedLogin) {
                        return@withContext NetResult.NeedLogin(pre.hint)
                    }
                    val preNote = if (pre is NetResult.Ok) {
                        "预签到通过"
                    } else {
                        "预签到提示：" + pre.message("失败") + "，仍尝试提交"
                    }
                    withContext(Dispatchers.Main) {
                        scanSignStatus = "扫描签到：活动 $activeId · $preNote · 正在提交二维码签到…"
                    }
                    val profileName = XxtApi().also { it.restore(saved.header) }.profileName()
                    val sign = api.sign(
                        kind = Kind.QRCODE,
                        activeId = activeId,
                        enc = enc,
                        uid = saved.uid,
                        courseId = courseId,
                        classId = classId,
                        name = profileName
                    )
                    if (sign is NetResult.Ok) {
                        val r = sign.data
                        val extra = if (r.note.isNotBlank() && r.note != r.human) "（${r.note}）" else ""
                        withContext(Dispatchers.Main) {
                            scanSignStatus = "扫描签到：活动 $activeId · $preNote · ${r.human}$extra"
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            scanSignStatus = "扫描签到未完成：活动 $activeId · $preNote · " +
                                sign.message("提交失败")
                        }
                    }
                    sign
                } catch (e: Exception) {
                    val err = NetResult.Failed(
                        "扫描签到出错：" + (e.message ?: e.javaClass.simpleName),
                        e
                    )
                    withContext(Dispatchers.Main) { scanSignStatus = err.message }
                    err
                }
            }
            scanSignBusy = false
        }
    }

    val signLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val text = result.data?.getStringExtra(QrScanActivity.EXTRA_TEXT).orEmpty()
        if (text.isNotBlank()) doScanSign(text)
    }

    fun load(force: Boolean = false) {
        if (busy) return
        val saved = XxtAccountStore.session(ctx, uname)
        if (saved == null || saved.header.isBlank()) {
            note = "学习通还没登录（或会话过期）：先到「更多 → 学习 → 学习通」登录一次。"
            return
        }
        if (!force) {
            val cached = HourlyCache.read(ctx, XxtCacheCodec.workKey(uname))
            if (cached != null && cached.fresh) {
                val old = decodeWorkLoad(cached.text)
                if (old != null) {
                    totalCourses = old.total
                    works = old.works
                    exams = old.exams
                    points = old.points
                    rows = old.rows
                    failures = old.failures
                    checkedCourses = old.opened
                    val page = (old.notice as? NetResult.Ok)?.data
                    notices = page?.notices.orEmpty()
                    noticeLastId = page?.lastId.orEmpty()
                    noticeLastPage = page?.lastPage ?: true
                    noticeLoaded = true
                    noticeWhy = ""
                    cacheAt = cached.at
                    note = "已读取 1 小时缓存：课程 " + old.total + " 门，作业 " + old.works.size +
                        " 项，考试 " + old.exams.size + " 项，任务点 " + old.points.size +
                        " 项；点「刷新全部」立即更新。"
                    return
                }
            }
        }
        busy = true
        note = "正在先扫描课程，再逐门课检查作业、考试与任务点…"
        progressDone = 0
        progressTotal = 0
        progressText = "正在读取课程列表…"
        failures = emptyList()
        showFailures = false
        notices = emptyList()
        noticeLastId = ""
        noticeLastPage = true
        noticeLoaded = false
        noticeWhy = ""
        noticeLoading = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val api = XxtApi().also { it.restore(saved.header) }
                    val courses = when (val cr = api.courses()) {
                        is NetResult.Ok -> cr.data
                        is NetResult.Failed -> error(cr.message)
                        is NetResult.Rejected -> error(cr.message)
                        else -> error("学习通会话需要重新登录一次")
                    }
                    val w = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val e = ArrayList<Triple<String, String, XxtWorkText.Task>>()
                    val pts = ArrayList<Triple<String, String, XxtWorkText.Point>>()
                    val rs = ArrayList<CourseRow>()
                    val fail = ArrayList<String>()
                    var opened = 0
                    withContext(Dispatchers.Main) {
                        progressTotal = courses.size
                        progressText = if (courses.isEmpty()) "没有课程，正在读取收件箱…" else "共 ${courses.size} 门课程，准备扫描"
                    }
                    for ((index, c) in courses.withIndex()) {
                        val label = "第 ${index + 1}/${courses.size} 门：${c.name}"
                        withContext(Dispatchers.Main) {
                            progressDone = index
                            progressText = "$label · 正在打开课程主页"
                        }
                        // 每门课只取一次课程主页参数，复用到作业、考试和任务点。
                        val p = api.courseParams(c.courseId, c.classId, c.cpi)
                        if (p == null) {
                            fail.add("${c.name}：课程主页没打开（可能没权限、会话过期或页面改版）")
                            rs.add(
                                CourseRow(
                                    name = c.name, works = 0, doneWorks = 0, exams = 0, doneExams = 0,
                                    points = 0, passedPoints = 0, knownPoints = 0, chapters = 0,
                                    failedChapters = 0, opened = false
                                )
                            )
                            withContext(Dispatchers.Main) { progressDone = index + 1 }
                            continue
                        }
                        opened++
                        withContext(Dispatchers.Main) { progressText = "$label · 扫描作业" }
                        val ws = when (val r = api.workTasks(c.courseId, c.classId, p)) {
                            is NetResult.Ok -> r.data
                            else -> {
                                fail.add("${c.name} · 作业：" + r.message("读取失败"))
                                emptyList()
                            }
                        }
                        withContext(Dispatchers.Main) { progressText = "$label · 扫描考试" }
                        val es = when (val r = api.examTasks(c.courseId, c.classId, p)) {
                            is NetResult.Ok -> r.data
                            else -> {
                                fail.add("${c.name} · 考试：" + r.message("读取失败"))
                                emptyList()
                            }
                        }
                        withContext(Dispatchers.Main) { progressText = "$label · 扫描任务点" }
                        val scan = when (val r = api.taskPoints(c.courseId, c.classId, p)) {
                            is NetResult.Ok -> r.data
                            else -> {
                                fail.add("${c.name} · 任务点：" + r.message("读取失败"))
                                null
                            }
                        }
                        val cps = scan?.points.orEmpty()
                        if (scan != null && scan.failedChapters > 0) {
                            fail.add("${c.name} · 任务点：有 ${scan.failedChapters} 章没拉到（共 ${scan.chapters} 章）")
                        }
                        for (t in ws) w.add(Triple(c.name, c.courseId, t))
                        for (t in es) e.add(Triple(c.name, c.courseId, t))
                        for (pt in cps) pts.add(Triple(c.name, c.courseId, pt))
                        rs.add(
                            CourseRow(
                                name = c.name,
                                works = ws.size,
                                doneWorks = ws.count { it.status == "已完成" },
                                exams = es.size,
                                doneExams = es.count { it.status == "已完成" },
                                points = cps.size,
                                passedPoints = cps.count { it.passed == true },
                                knownPoints = cps.count { it.passed != null },
                                chapters = scan?.chapters ?: 0,
                                failedChapters = scan?.failedChapters ?: 0,
                                opened = true
                            )
                        )
                        withContext(Dispatchers.Main) { progressDone = index + 1 }
                    }
                    withContext(Dispatchers.Main) { progressText = "正在读取收件箱第一页…" }
                    val nres = XxtNoticeApi.fetch(saved.header)
                    WorkLoad(courses.size, w, e, pts, rs, opened, nres, fail)
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                note = "扫描中断：" + (outcome.exceptionOrNull()?.message ?: "未知原因")
                noticeLoading = false
            } else {
                totalCourses = r.total
                works = r.works
                exams = r.exams
                points = r.points
                rows = r.rows
                failures = r.failures
                when (val nr = r.notice) {
                    is NetResult.Ok -> {
                        notices = nr.data.notices
                        noticeLastId = nr.data.lastId
                        noticeLastPage = nr.data.lastPage
                        noticeLoaded = true
                        noticeWhy = ""
                        runCatching { HourlyCache.write(ctx, XxtCacheCodec.inboxKey(uname), XxtCacheCodec.encodeNoticePage(nr.data)) }
                    }
                    is NetResult.NeedLogin -> {
                        notices = emptyList()
                        noticeLastId = ""
                        noticeLastPage = true
                        noticeWhy = nr.hint.ifBlank { "学习通会话需要重新登录一次" }
                    }
                    is NetResult.Rejected -> {
                        notices = emptyList()
                        noticeLastId = ""
                        noticeLastPage = true
                        noticeWhy = nr.message
                    }
                    is NetResult.Failed -> {
                        notices = emptyList()
                        noticeLastId = ""
                        noticeLastPage = true
                        noticeWhy = nr.message
                    }
                }
                runCatching {
                    val wl = WorkLoad(r.total, r.works, r.exams, r.points, r.rows, r.opened, r.notice, r.failures)
                    encodeWorkLoad(wl)?.let { HourlyCache.write(ctx, XxtCacheCodec.workKey(uname), it) }
                }
                cacheAt = System.currentTimeMillis()
                noticeLoading = false
                checkedCourses = r.opened
                val missNote = if (r.failures.isNotEmpty()) "；有 ${r.failures.size} 项没取到" else ""
                val tipNote = if (r.opened == 0 && r.total > 0) "（多半是会话过期或页面改版）" else ""
                note = "课程 " + r.total + " 门，成功打开课程主页 " + r.opened + " 门" +
                    "；作业 " + r.works.size + " 项，考试 " + r.exams.size + " 项，任务点 " + r.points.size + " 项" +
                    missNote + tipNote
            }
            progressText = ""
            progressDone = 0
            progressTotal = 0
            busy = false
        }
    }

    // 首屏自动查一次（2026-12-14 用户要求：进页面就有，不用先点一下）
    LaunchedEffect(Unit) { runCatching { load(false) } }

    GdBackPage(nav = vm.nav, title = "学习通课程与待办") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { load(true) }, enabled = !busy) {
                    Text(if (busy) "正在取…" else "刷新全部")
                }
                OutlinedButton(
                    onClick = { signLauncher.launch(Intent(ctx, QrScanActivity::class.java)) },
                    enabled = !scanSignBusy
                ) {
                    Text(if (scanSignBusy) "签到中…" else "扫描签到")
                }
                if (busy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
            }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (cacheAt > 0) {
                Spacer(Modifier.height(3.dp))
                Text("1 小时缓存 · 更新于 " + HourlyCache.timeText(cacheAt) + "；点「刷新全部」立即更新。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (busy) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (progressText.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        progressText + if (progressTotal > 0) "（$progressDone/$progressTotal）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (failures.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "扫描问题（${failures.size}）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { showFailures = !showFailures }) {
                                Text(if (showFailures) "收起" else "展开")
                            }
                        }
                        if (showFailures) {
                            for (msg in failures.take(30)) {
                                Text(
                                    "· $msg",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            if (failures.size > 30) {
                                Text(
                                    "还有 ${failures.size - 30} 项未显示",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
            if (scanSignStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    scanSignStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((i, label) in listOf(
                    "课程 " + rows.size,
                    "作业 " + works.size,
                    "考试 " + exams.size,
                    "任务点 " + points.size,
                    "收件箱 " + notices.size
                ).withIndex()) {
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) })
                }
            }

            Spacer(Modifier.height(10.dp))
            when (tab) {
                0 -> if (rows.isEmpty()) {
                    Text(
                        "还没有课程数据。点「刷新全部」重新扫描；会话过期时会在这里说明原因。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    for (c in rows) {
                        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Text(c.name.ifBlank { "未命名课程" }, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(4.dp))
                                if (!c.opened) {
                                    Text("课程主页没打开：可能没有权限、会话过期或页面改版。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("作业 " + c.doneWorks + "/" + c.works + " 已完成 · 考试 " +
                                        c.doneExams + "/" + c.exams + " 已完成",
                                        style = MaterialTheme.typography.bodySmall)
                                    val pointLine = when {
                                        c.chapters == 0 -> "任务点：课程里没找到章节 id"
                                        c.points == 0 && c.failedChapters == 0 -> "任务点：已扫描 " + c.chapters + " 章，回包里没有任务点"
                                        else -> "任务点：已过 " + c.passedPoints + "/" + c.points + "（状态可识别 " +
                                            c.knownPoints + " 项，扫描 " + c.chapters + " 章" +
                                            (if (c.failedChapters > 0) "，失败 " + c.failedChapters + " 章" else "") + "）"
                                    }
                                    Text(pointLine, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                1 -> TaskListBlock(works, "作业", "这门课没有作业")
                2 -> TaskListBlock(exams, "考试", "这门课没有考试")
                3 -> {
                    GdSection("按课程看任务点")
                    if (points.isEmpty()) {
                        Text(
                            "还没有任务点数据。任务点需要按课程逐章查询；如果所有课程都为空，多半是课程页没有给出章节 id 或会话过期。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for ((course, list) in points.groupBy { it.first }) {
                            val cps = list.map { it.third }
                            Spacer(Modifier.height(6.dp))
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(course, style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.height(4.dp))
                                    Text("已过 " + cps.count { it.passed == true } + "/" + cps.size +
                                        " · 状态可识别 " + cps.count { it.passed != null } + " 项",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    for (pt in cps) {
                                        val mark = when (pt.passed) {
                                            true -> "已通过"
                                            false -> "未通过"
                                            null -> "状态未知"
                                        }
                                        Text("· " + pt.chapter + "｜" + pt.kind + "｜" + pt.name + "（" + mark + "）",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(start = 4.dp, top = 3.dp))
                                    }
                                }
                            }
                        }
                        Text("任务点只做读取扫描，不会提交或修改学习进度；状态未识别的条目照实标注，不推算为已完成。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                else -> {
                    GdSection("收件箱")
                    Text(
                        if (notices.isEmpty()) "已加载 ${notices.size} 条" else XxtNoticeList.summary(notices),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { loadNoticePage(true) },
                            enabled = !noticeLoading
                        ) {
                            Text(
                                if (noticeLoading) "读取中…"
                                else if (!noticeLoaded) "读取收件箱" else "刷新收件箱"
                            )
                        }
                    }
                    if (noticeWhy.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(noticeWhy, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    if (notices.isEmpty() && !noticeLoading) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (noticeLoaded && noticeWhy.isBlank()) "收件箱目前是空的。" else "还没有收件箱数据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    for (n in notices) {
                        val open = openNotice == n.id
                        NoticeCard(
                            n = n,
                            open = open,
                            onToggle = {
                                openNotice = if (open) "" else n.id
                                if (open && n.url.isNotBlank()) openUrl(n.url)
                            }
                        )
                    }
                    if (noticeLoading) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    if (noticeHasMore) {
                        OutlinedButton(
                            onClick = { loadNoticePage(false) },
                            enabled = !noticeLoading
                        ) {
                            Text(if (noticeLoading) "加载中…" else "加载下一页（已有 ${notices.size} 条）")
                        }
                    } else if (notices.isNotEmpty() && noticeLoaded) {
                        Text(
                            "已经到底了，共 ${notices.size} 条",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "收件箱按服务器给的页码游标翻页；加载下一页只追加新通知，不重复显示。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ── 考勤（本机签到日志）2026-11-30 ──
            Spacer(Modifier.height(12.dp))
            GdSection("考勤（本机签到日志）")
            val logEntries = remember { com.haut.assistant.xxt.XxtLog.all(ctx) }
            val att = remember(logEntries) { com.haut.assistant.xxt.XxtAlign.attendance(logEntries) }
            if (!att.hasData) {
                Text("还没有签到记录。自动签到跑过之后这里会有统计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("签过 " + att.sessions + " 场 · 成功 " + att.okCount + " 人次 · 失败 " + att.failCount,
                    style = MaterialTheme.typography.bodyMedium)
                for ((course, n) in att.byCourse.take(5)) {
                    Text("· " + course + "  " + n + " 场",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                com.haut.assistant.xxt.XxtAlign.ATTENDANCE_WHY,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ── 作业提醒开关（2026-11-30）──
            Spacer(Modifier.height(10.dp))
            var notifyOn by remember { mutableStateOf(Prefs.homeworkNotify(ctx)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("每天提醒未交作业", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "查一次作业列表，有没交的就发一条通知；每天只发一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = notifyOn,
                    onCheckedChange = { v ->
                        notifyOn = v
                        Prefs.setHomeworkNotify(ctx, v)
                        if (v) com.haut.assistant.xxt.HomeworkCheck.schedule(ctx)
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "作业与考试列表按学习通给的顺序列出，状态原样照抄（未交 / 未完成 / 待批阅 / 已完成）。" +
                    "课程扫描会逐门显示当前步骤和失败原因；任务点只读扫描，不提交、不修改学习进度。" +
                    "收件箱支持分页加载；扫描签到只提交你刚扫到的二维码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 收件箱通知卡片。 */
@Composable
private fun NoticeCard(
    n: XxtNoticeList.Notice,
    open: Boolean,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        onClick = onToggle
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badgeColor = when (n.kind) {
                    "考试" -> MaterialTheme.colorScheme.error
                    "作业" -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(n.kind, style = MaterialTheme.typography.labelSmall, color = badgeColor)
                if (!n.read) {
                    Spacer(Modifier.width(6.dp))
                    Text("未读", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                Text(n.time, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Text(n.title, style = MaterialTheme.typography.bodyMedium)
            if (n.deadline.isNotBlank()) {
                Text("截止 " + n.deadline, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error)
            }
            if (open) {
                Spacer(Modifier.height(6.dp))
                if (n.content.isNotBlank()) {
                    Text(n.content, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (n.url.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("点这一行走浏览器打开", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** 按课程分组、组内按状态分档显示（用户要的「分类按模块显示」）。 */
@Composable
private fun TaskListBlock(
    items: List<Triple<String, String, XxtWorkText.Task>>,
    label: String,
    emptyText: String
) {
    if (items.isEmpty()) {
        Text(
            if (emptyText.isNotBlank()) "$emptyText（也可能扫描时没取到，见上方「扫描问题」）" else "还没有数据，点上面的按钮取一次。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val byCourse = items.groupBy { it.first }
    for ((course, list) in byCourse) {
        Spacer(Modifier.height(6.dp))
        GdSection(course)
        val tasks = list.map { it.third }
        Text(XxtWorkText.summary(tasks), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((status, group) in XxtWorkText.groupByStatus(tasks)) {
            Spacer(Modifier.height(4.dp))
            Text(
                status + "（" + group.size + "）",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (status == "未交" || status == "未完成") MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            for (t in group) {
                Text("· " + t.name, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp))
            }
        }
    }
}
