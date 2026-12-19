package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusFeedText
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * **校园资讯**（2026-12-19）：校招宣讲会 / 双选会 + 全校通知聚合。
 *
 * 数据来自学校公开信息网、教务处、学工部、团委、校医院、后勤、图书馆、
 * 信息化办与校级通知，全部免登录、只读标题与链接；点击跳浏览器看原文。
 * 解析失败时显示真实原因，不把“抓不到”当成“没有通知”。
 */
@Composable
fun CampusInfoScreen(vm: RootViewModel) {
    val uri = LocalUriHandler.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var reload by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var notices by remember { mutableStateOf<List<CampusFeedText.Notice>>(emptyList()) }
    var jobs by remember { mutableStateOf<List<CampusFeedText.Job>>(emptyList()) }

    LaunchedEffect(tab, reload) {
        busy = true
        err = ""
        note = ""
        try {
            val r = withContext(Dispatchers.IO) {
                if (tab == 0) {
                    val all = ArrayList<CampusFeedText.Notice>()
                    val bad = ArrayList<String>()
                    for (s in CampusFeedText.NOTICE_SOURCES) {
                        val (items, why) = CampusApi.notices(s.url, s.name, 8)
                        if (why.isBlank()) all.addAll(items) else bad.add(s.name + "：" + why)
                    }
                    LoadResult(
                        all.sortedWith(
                            compareByDescending<CampusFeedText.Notice> { it.date.ifBlank { "0000-00-00" } }
                                .thenBy { it.source }
                        ),
                        emptyList(),
                        bad
                    )
                } else {
                    val src = CampusFeedText.JOB_SOURCES[tab - 1]
                    val (items, why) = CampusApi.jobs(src.url, 20)
                    LoadResult(emptyList(), items, if (why.isBlank()) emptyList() else listOf(why))
                }
            }
            notices = r.notices
            jobs = r.jobs
            err = r.bad.joinToString("；")
            note = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                .format(java.util.Date())
        } finally {
            busy = false
        }
    }

    GdBackPage(nav = vm.nav, title = "校园资讯") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("通知聚合", "宣讲会", "双选会").forEachIndexed { i, label ->
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { reload++ }, enabled = !busy) {
                    Text(if (busy) "正在取…" else "刷新")
                }
                if (busy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                if (note.isNotBlank()) {
                    Text("上次更新 " + note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (err.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        err,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            if (tab == 0) {
                GdSection("校园通知（每站最多 8 条）")
                if (!busy && notices.isEmpty()) {
                    Text("还没取到通知，点上面的「刷新」再试一次。", style = MaterialTheme.typography.bodySmall)
                }
                for (n in notices) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clickable { runCatching { uri.openUri(n.url) } },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(n.title, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                listOf(n.source, n.date).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                GdSection(CampusFeedText.JOB_SOURCES[tab - 1].name + "（最近 20 场）")
                if (!busy && jobs.isEmpty()) {
                    Text("还没取到校招信息，点上面的「刷新」再试一次。", style = MaterialTheme.typography.bodySmall)
                }
                for (j in jobs) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clickable { runCatching { uri.openUri(j.url) } },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(j.title, style = MaterialTheme.typography.bodyMedium)
                            if (j.time.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text("时间：" + j.time, style = MaterialTheme.typography.bodySmall)
                            }
                            if (j.place.isNotBlank()) {
                                Text(
                                    "地点：" + j.place,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (j.state.isNotBlank()) {
                                Text(
                                    "状态：" + j.state,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "来源为河南工业大学公开页面（就业信息网、教务处、学工部、团委、校医院、后勤、图书馆、信息化办、校级通知），" +
                    "免登录、只读标题与链接，点击后跳转浏览器看原文。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class LoadResult(
    val notices: List<CampusFeedText.Notice>,
    val jobs: List<CampusFeedText.Job>,
    val bad: List<String>
)
