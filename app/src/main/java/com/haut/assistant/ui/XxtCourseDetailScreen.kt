package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.net.NetResult
import com.haut.assistant.xxt.XxtCacheCodec
import org.json.JSONObject
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtSignApi
import com.haut.assistant.net.api.ActiveInfo
import com.haut.assistant.net.api.Kind
import com.haut.assistant.xxt.XxtSignActivities
import org.json.JSONArray
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.xxt.XxtAccountStore
import com.haut.assistant.xxt.XxtWorkText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class XxtCourseLoaded(
    val works: NetResult<List<XxtWorkText.Task>>,
    val exams: NetResult<List<XxtWorkText.Task>>,
    val points: NetResult<XxtWorkText.PointScan>,
    val signs: NetResult<List<XxtSignActivities.Act>>
) {
    fun withSigns(v: NetResult<List<XxtSignActivities.Act>>) = copy(signs = v)
}

private fun encodeSigns(list: List<XxtSignActivities.Act>): JSONArray {
    val a = JSONArray()
    for (x in list) a.put(JSONObject().put("id", x.id).put("title", x.title)
        .put("status", x.status).put("startMs", x.startMs).put("type", x.type)
        .put("typeLabel", x.typeLabel))
    return a
}

private fun decodeSigns(arr: JSONArray?): List<XxtSignActivities.Act> {
    if (arr == null) return emptyList()
    val out = ArrayList<XxtSignActivities.Act>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id")
        if (id.isBlank()) continue
        out.add(XxtSignActivities.Act(id, o.optString("title"), o.optString("status"),
            o.optLong("startMs", 0L), o.optInt("type", 0), o.optString("typeLabel")))
    }
    return out
}

/** 单门课程详情：只读该课程的作业、考试与任务点，不扫描其他课程。 */
@Composable
fun XxtCourseDetailScreen(course: XxtApi.Course, onBack: () -> Unit, onLogin: () -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf<XxtCourseLoaded?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var cacheAt by remember { mutableStateOf(0L) }

    LaunchedEffect(round) {
        busy = true
        error = ""
        needLogin = false
        val force = round > 0
        val out: Pair<NetResult<XxtCourseLoaded>, Long> = withContext(Dispatchers.IO) {
            val uname = runCatching { XxtAccountStore.list(ctx).firstOrNull()?.uname.orEmpty() }.getOrDefault("")
            if (uname.isBlank()) return@withContext NetResult.NeedLogin("还没有保存过学习通账号，先去「更多 → 学习通」登录一次") to 0L
            val key = XxtCacheCodec.detailKey(uname, course.courseId, course.classId)
            if (!force) {
                val cached = HourlyCache.read(ctx, key)
                if (cached != null && cached.fresh) {
                    val root = runCatching { JSONObject(cached.text) }.getOrNull()
                    val w = XxtCacheCodec.decodeTasks(root?.optJSONArray("works"))
                    val e = XxtCacheCodec.decodeTasks(root?.optJSONArray("exams"))
                    val t = XxtCacheCodec.decodePointScan(root?.optJSONObject("points"))
                    if (w != null && e != null && t != null) {
                        val sg = root?.optJSONArray("signs")?.let { decodeSigns(it) }
                            ?: return@withContext NetResult.ok(XxtCourseLoaded(NetResult.ok(w), NetResult.ok(e), NetResult.ok(t), NetResult.ok(emptyList()))) to cached.at
                        return@withContext NetResult.ok(XxtCourseLoaded(NetResult.ok(w), NetResult.ok(e), NetResult.ok(t), NetResult.ok(sg))) to cached.at
                    }
                }
            }
            val session = runCatching { XxtAccountStore.session(ctx, uname) }.getOrNull()
                ?: return@withContext NetResult.NeedLogin("这台设备上没有 $uname 的会话，重新登录一次") to 0L
            val api = XxtApi()
            api.restore(session.header)
            val p = api.courseParams(course.courseId, course.classId, course.cpi)
                ?: return@withContext NetResult.Failed("课程主页没打开，拿不到这门课的作业/考试参数") to 0L
            val w = api.workTasks(course.courseId, course.classId, p)
            val e = api.examTasks(course.courseId, course.classId, p)
            val t = api.taskPoints(course.courseId, course.classId, p)
            val pf = api.profile()
            val sg: NetResult<List<XxtSignActivities.Act>> = if (pf.uid.isBlank()) {
                NetResult.NeedLogin("会话里没有 uid，无法拉签到任务，请重新登录")
            } else {
                val sid = XxtSignApi(cookie = api.cookieHeader(), uid = pf.uid, fid = pf.fid.ifBlank { "0" })
                when (val sr = sid.activeList(course.courseId, course.classId)) {
                    is NetResult.Ok -> NetResult.ok(XxtSignActivities.parse(sr.data))
                    is NetResult.NeedLogin -> NetResult.NeedLogin(sr.hint)
                    is NetResult.Rejected -> NetResult.Rejected(sr.code, sr.message)
                    is NetResult.Failed -> NetResult.Failed(sr.message, sr.cause)
                }
            }
            if (w is NetResult.Ok && e is NetResult.Ok && t is NetResult.Ok) {
                runCatching {
                    val root = JSONObject()
                        .put("works", XxtCacheCodec.encodeTasks(w.data))
                        .put("exams", XxtCacheCodec.encodeTasks(e.data))
                        .put("points", XxtCacheCodec.encodePointScan(t.data))
                        .put("signs", if (sg is NetResult.Ok) encodeSigns(sg.data) else JSONArray())
                    HourlyCache.write(ctx, key, root.toString())
                }
            }
            NetResult.ok(XxtCourseLoaded(w, e, t, sg)) to System.currentTimeMillis()
        }
        val result = out.first
        cacheAt = out.second
        when (result) {
            is NetResult.Ok -> {
                val d = result.data
                loaded = d
                needLogin = d.works is NetResult.NeedLogin || d.exams is NetResult.NeedLogin ||
                    d.points is NetResult.NeedLogin || d.signs is NetResult.NeedLogin
            }
            is NetResult.NeedLogin -> { needLogin = true; error = result.hint }
            is NetResult.Rejected -> error = result.message
            is NetResult.Failed -> error = result.message
        }
        busy = false
    }

    GdPage(title = "课程详情", onBack = onBack) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                busy -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在单独读取这门课的作业、考试、任务点与签到…", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("只请求这一门课，不会扫描其他课程。", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error.isNotBlank() -> GdError(
                    message = error,
                    retry = if (!needLogin) { { round++ } } else null,
                    actionLabel = if (needLogin) "去登录" else null,
                    onAction = if (needLogin) onLogin else null
                )
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    Text(course.name.ifBlank { "未命名课程" }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    if (course.teacher.isNotBlank()) Text(course.teacher, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (cacheAt > 0) "1 小时缓存 · 更新于 " + HourlyCache.timeText(cacheAt) else "尚未更新",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { round++ }) { Text("刷新本课程") }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        uri.openUri("https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse" +
                            "?courseid=${course.courseId}&clazzid=${course.classId}" +
                            (if (course.cpi.isNotBlank()) "&cpi=${course.cpi}" else ""))
                    }, modifier = Modifier.fillMaxWidth()) { Text("打开官方章节页（进度以学校为准）") }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("作业") })
                        FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("考试") })
                        FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("任务点") })
                        FilterChip(selected = tab == 3, onClick = { tab = 3 }, label = { Text("签到") })
                    }
                    Spacer(Modifier.height(8.dp))
                    when (tab) {
                        0 -> XxtTaskBlock("作业", loaded?.works)
                        1 -> XxtTaskBlock("考试", loaded?.exams)
                        2 -> XxtPointBlock(loaded?.points)
                        else -> XxtSignBlock(course, loaded?.signs, onLogin)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun XxtTaskBlock(label: String, res: NetResult<List<XxtWorkText.Task>>?) {
    when (res) {
        null -> Text("还没读取到$label。", style = MaterialTheme.typography.bodySmall)
        is NetResult.Ok -> {
            val list = res.data
            Text(if (list.isEmpty()) "这门课没有$label。" else "共 ${list.size} 项$label：" +
                XxtWorkText.summary(list), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (x in list) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(x.name.ifBlank { "（没给标题）" }, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("状态：${x.status.ifBlank { "未知" }}", style = MaterialTheme.typography.bodySmall,
                            color = if (x.todo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        is NetResult.NeedLogin -> Text(res.hint, color = MaterialTheme.colorScheme.error)
        is NetResult.Rejected -> Text(res.message, color = MaterialTheme.colorScheme.error)
        is NetResult.Failed -> Text(res.message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun XxtPointBlock(res: NetResult<XxtWorkText.PointScan>?) {
    when (res) {
        null -> Text("还没读取到任务点。", style = MaterialTheme.typography.bodySmall)
        is NetResult.Ok -> {
            val scan = res.data
            Text("章节 ${scan.chapters} 个，任务点 ${scan.points.size} 个" +
                (if (scan.failedChapters > 0) "，有 ${scan.failedChapters} 章没拉到" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (scan.points.isEmpty()) Text("这门课没读到任务点（可能是没有，或页面结构没认出来）。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in scan.points) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.name.ifBlank { "（没给名称）" }, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("${p.chapter} · ${p.kind} · " + when (p.passed) {
                            true -> "已完成"; false -> "未完成"; null -> "状态未知"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        is NetResult.NeedLogin -> Text(res.hint, color = MaterialTheme.colorScheme.error)
        is NetResult.Rejected -> Text(res.message, color = MaterialTheme.colorScheme.error)
        is NetResult.Failed -> Text(res.message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun XxtSignBlock(course: XxtApi.Course, res: NetResult<List<XxtSignActivities.Act>>?, onLogin: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busyId by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun startSign(x: XxtSignActivities.Act) {
        if (busyId.isNotBlank()) return
        busyId = x.id
        notes = notes + (x.id to "正在读取签到要求…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val uname = XxtAccountStore.list(ctx).firstOrNull()?.uname.orEmpty()
                    if (uname.isBlank()) return@runCatching "没有保存学习通账号，先去登录"
                    val session = XxtAccountStore.session(ctx, uname)
                        ?: return@runCatching "这台设备没有 $uname 的学习通会话，重新登录一次"
                    val api = XxtApi()
                    api.restore(session.header)
                    val pf = api.profile()
                    if (pf.uid.isBlank()) return@runCatching "会话里没有 uid，无法签到"
                    val sid = XxtSignApi(cookie = api.cookieHeader(), uid = pf.uid, fid = pf.fid.ifBlank { "0" })
                    val infoRes = sid.activeInfo(x.id)
                    if (infoRes !is NetResult.Ok) return@runCatching "读取要求失败：" + infoRes.message("未知错误")
                    val info = infoRes.data
                    val kind = ActiveInfo.detectKind(info.otherId, info.ifPhoto, info.activeSort)
                        ?: return@runCatching "服务端要求已读取，但认不出这是哪种签到（otherId=${info.otherId} activeSort=${info.activeSort}）"
                    val pre = sid.preSign(course.courseId, course.classId, x.id)
                    if (pre !is NetResult.Ok) return@runCatching "预签到没通过：" + pre.message("未知错误")
                    val reply: NetResult<*> = when (kind) {
                        Kind.FACE -> return@runCatching "这是人脸签到，需要在学习通客户端里刷脸，本机不代签"
                        Kind.PHOTO_UPLOAD -> return@runCatching "这是要上传照片的拍照签到，需要先拍照并上传图片"
                        Kind.QRCODE -> {
                            if (info.signCode.isBlank()) return@runCatching "这是二维码签到，当前要求里没有 enc；请用学习通扫码或粘贴二维码内容"
                            sid.sign(kind = kind, activeId = x.id, enc = info.signCode, uid = pf.uid,
                                courseId = course.courseId, classId = course.classId, name = pf.name)
                        }
                        Kind.CODE, Kind.GESTURE -> sid.sign(kind = kind, activeId = x.id, codeOrGesture = info.signCode,
                            uid = pf.uid, courseId = course.courseId, classId = course.classId, name = pf.name)
                        Kind.LOCATION_SUBMIT -> sid.sign(kind = kind, activeId = x.id,
                            address = info.locationText, latitude = info.latitude, longitude = info.longitude,
                            uid = pf.uid, courseId = course.courseId, classId = course.classId, name = pf.name)
                        else -> sid.sign(kind = kind, activeId = x.id, uid = pf.uid,
                            courseId = course.courseId, classId = course.classId, name = pf.name)
                    }
                    val requirement = kind.label + if (info.signCode.isNotBlank()) "（要求码已下发）" else ""
                    when (reply) {
                        is NetResult.Ok -> "要求：$requirement\n" + (reply.data as? com.haut.assistant.net.api.SignResult)?.human.orEmpty().ifBlank { reply.data.toString() }
                        is NetResult.NeedLogin -> "要求：$requirement\n签到需要重新登录：" + reply.hint
                        is NetResult.Rejected -> "要求：$requirement\n" + reply.message
                        is NetResult.Failed -> "要求：$requirement\n签到失败：" + reply.message
                        else -> "要求：$requirement\n" + reply.toString()
                    }
                }.getOrElse { "签到过程出错：" + (it.message ?: it.javaClass.simpleName) }
            }
            notes = notes + (x.id to result)
            busyId = ""
        }
    }

    when (res) {
        null -> Text("还没读取签到任务。", style = MaterialTheme.typography.bodySmall)
        is NetResult.Ok -> {
            val list = res.data
            Text(XxtSignActivities.summary(list), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (x in list) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(x.title, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text((if (x.startMs > 0L) com.haut.assistant.xxt.XxtSignList.timeText(x.startMs) + " · " else "") +
                            x.typeLabel + (if (x.status.isNotBlank()) " · 状态 ${x.status}" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("活动 ID：${x.id}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { startSign(x) },
                            enabled = busyId.isBlank(),
                        ) { Text(if (busyId == x.id) "读取要求并签到中…" else "取签到要求并签到") }
                        notes[x.id]?.let { line ->
                            Spacer(Modifier.height(4.dp))
                            Text(line, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        is NetResult.NeedLogin -> Column {
            Text(res.hint, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = onLogin) { Text("去登录") }
        }
        is NetResult.Rejected -> Text(res.message, color = MaterialTheme.colorScheme.error)
        is NetResult.Failed -> Text(res.message, color = MaterialTheme.colorScheme.error)
    }
}
