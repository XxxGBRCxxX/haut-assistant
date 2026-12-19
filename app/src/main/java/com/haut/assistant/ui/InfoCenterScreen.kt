package com.haut.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusFeedText
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campus.SearchIndex
import com.haut.assistant.campus.StudyWeb
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class InfoEntry(val kind: String, val title: String, val sub: String, val body: String, val url: String)

private val INFO_KINDS = listOf("全部", "新闻", "通知", "宣讲会", "双选会", "消息", "站内索引")

/** 资讯 / 消息 / 双选会 / 站内检索合并成的一个信息中心；同一份数据缓存一小时。 */
@Composable
fun InfoCenterScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var all by remember { mutableStateOf<List<InfoEntry>>(emptyList()) }
    var at by remember { mutableStateOf(0L) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("全部") }
    var progress by remember { mutableStateOf("") }
    var step by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }

    fun decode(text: String): List<InfoEntry> = runCatching {
        val a = JSONArray(text)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            InfoEntry(o.optString("k"), o.optString("t"), o.optString("s"), o.optString("b"), o.optString("u"))
        }
    }.getOrDefault(emptyList())

    fun encode(list: List<InfoEntry>): String {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("k", e.kind).put("t", e.title).put("s", e.sub).put("b", e.body).put("u", e.url))
        return a.toString()
    }

    LaunchedEffect(round) {
        busy = true
        progress = "正在检查 1 小时缓存…"
        step = 0
        total = 0
        val cached = withContext(Dispatchers.IO) { HourlyCache.read(ctx, "info_center_v1") }
        if (round == 0 && cached != null && cached.fresh) {
            all = decode(cached.text)
            at = cached.at
            note = "缓存于 " + HourlyCache.timeText(cached.at) + "（每小时更新一次）"
            progress = ""
            busy = false
            return@LaunchedEffect
        }
        val got = withContext(Dispatchers.IO) {
            try {
                val list = ArrayList<InfoEntry>()
                val totalSteps = 6 + CampusFeedText.NOTICE_SOURCES.size
                suspend fun mark(text: String) {
                    withContext(Dispatchers.Main.immediate) {
                        progress = text
                        step += 1
                        total = totalSteps
                    }
                }
                mark("正在获取学校官网新闻…")
                val n = CampusApi.news(CampusNewsText.URL_NEWS, 16)
                for ((t, u) in n.first) list.add(InfoEntry("新闻", t, "学校官网", "", u))
                mark("正在获取教务处通知…")
                val m = CampusApi.news(CampusNewsText.URL_NOTICE, 12)
                for ((t, u) in m.first) list.add(InfoEntry("通知", t, "教务处", "", u))
                for (s in CampusFeedText.NOTICE_SOURCES) {
                    mark("正在获取通知源：${s.name}…")
                    val r = CampusApi.notices(s.url, s.name, 6)
                    for (x in r.first) list.add(InfoEntry("通知", x.title, listOf(x.source, x.date).filter { it.isNotBlank() }.joinToString(" · "), "", x.url))
                }
                mark("正在获取宣讲会…")
                val talk = CampusFeedText.JOB_SOURCES.getOrNull(0)
                if (talk != null) {
                    val r = CampusApi.jobs(talk.url, 15)
                    for (x in r.first) list.add(InfoEntry("宣讲会", x.title, listOf(x.time, x.place, x.state).filter { it.isNotBlank() }.joinToString(" · "), "", x.url))
                }
                mark("正在获取双选会…")
                val fair = CampusFeedText.JOB_SOURCES.getOrNull(1)
                if (fair != null) {
                    val r = CampusApi.jobs(fair.url, 15)
                    for (x in r.first) list.add(InfoEntry("双选会", x.title, listOf(x.time, x.place, x.state).filter { it.isNotBlank() }.joinToString(" · "), "", x.url))
                }
                mark("正在读取本机消息…")
                for (x in MessageStore.list(ctx)) {
                    list.add(InfoEntry("消息", x.title, x.kind.label + " · " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(x.at)), x.body, ""))
                }
                mark("正在加载站内索引…")
                val idx = StudyWeb.load(ctx, StudyWeb.DOCS)
                if (idx != null) {
                    for (d in SearchIndex.parse(idx.text)) list.add(InfoEntry("站内索引", d.t, SearchIndex.sourceLine(d), d.note, d.u))
                }
                list
            } catch (e: Exception) {
                emptyList()
            }
        }
        if (got.isNotEmpty()) {
            all = got
            at = System.currentTimeMillis()
            HourlyCache.write(ctx, "info_center_v1", encode(got))
            note = "已更新 " + HourlyCache.timeText(at)
        } else if (cached != null) {
            all = decode(cached.text)
            at = cached.at
            note = "这次没取到新数据，先用 " + HourlyCache.timeText(cached.at) + " 的缓存"
        } else {
            note = "没有取到信息，也没有可用的旧缓存；稍后点右上角重试。"
        }
        progress = ""
        busy = false
    }

    val kinds = remember(all) {
        val present = all.map { it.kind }.toSet()
        INFO_KINDS.filter { it == "全部" || it in present }
    }
    val rows = remember(all, q, kind) {
        val key = q.trim()
        all.asSequence()
            .filter { kind == "全部" || it.kind == kind }
            .filter { key.isEmpty() || it.title.contains(key, true) || it.sub.contains(key, true) || it.body.contains(key, true) }
            .take(400).toList()
    }

    GdPage(title = "信息中心", onBack = { vm.nav.back() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 14.dp)) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                singleLine = true,
                placeholder = { Text("搜新闻、通知、宣讲会、消息…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                kinds.forEach { k ->
                    FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k, style = MaterialTheme.typography.labelSmall) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    if (busy) (if (progress.isNotBlank()) progress else "正在刷新…")
                    else note + " · 共 " + all.size + " 条，当前命中 " + rows.size + " 条",
                    modifier = Modifier.weight(1f).padding(bottom = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { if (!busy) round++ }) { Text(if (busy) "刷新中…" else "刷新") }
            }
            if (busy && total > 0) {
                LinearProgressIndicator(
                    progress = { (step.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                )
                Text(
                    "进度 $step/$total",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (rows.isEmpty() && !busy) {
                Text("没有命中。换个词，或点类型「全部」。", modifier = Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodySmall)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rows) { e ->
                    GdInfoCard(onClick = {
                        if (e.url.isNotBlank()) runCatching { uri.openUri(e.url) }
                    }) {
                        Text(e.kind + " · " + e.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (e.sub.isNotBlank()) Text(e.sub, modifier = Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (e.body.isNotBlank()) Text(e.body, modifier = Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
