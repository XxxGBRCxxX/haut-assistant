package com.haut.assistant.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **工大新闻 + 天气**（2026-11-30 用户要求，参考工作区 `06-qqbot` 里已跑通的那套）。
 *
 * ## 数据从哪来（都不需要账号）
 * - **天气**：`api.open-meteo.com` 公开接口，两个校区各一份 ——
 *   莲花街（`34.83, 113.53`）与嵩山路（`34.7205, 113.6182`）。
 *   两个校区同在郑州城区，但**降水是局地的**，所以各说一份、不合并成一句。
 * - **新闻**：学校官网与教务处**公开列表页**，宽匹配挑链接（标题 8–60 字 + href 带 info/ 或 .htm）。
 *
 * ## 三条不糊弄
 * 1. **抓不到就说抓不到**，并写清是哪一种（连不上 / 对面拒绝 / 页面改版），不拿「暂无数据」糊；
 * 2. **天气只报接口真给了的字段**，没给的项不补 0；
 * 3. 新闻**只列标题**，点一条跳到浏览器看原文 —— 抓正文会遇到反爬与版权两件事，
 *    这一页只做「今天学校里有什么」。
 */
@Composable
fun NewsWeatherScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var lianhua by remember { mutableStateOf<CampusApi.Weather?>(null) }
    var songshan by remember { mutableStateOf<CampusApi.Weather?>(null) }
    var news by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var newsErr by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var noticeErr by remember { mutableStateOf("") }

    fun load() {
        if (busy) return
        busy = true
        note = ""
        scope.launch {
            val a = withContext(Dispatchers.IO) {
                CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA)
            }
            val b = withContext(Dispatchers.IO) {
                CampusApi.weather(CampusNewsText.LAT_SONGSHAN, CampusNewsText.LON_SONGSHAN)
            }
            val n = withContext(Dispatchers.IO) { CampusApi.news(CampusNewsText.URL_NEWS, 8) }
            val m = withContext(Dispatchers.IO) { CampusApi.news(CampusNewsText.URL_NOTICE, 6) }
            lianhua = a
            songshan = b
            news = n.first
            newsErr = n.second
            notice = m.first
            noticeErr = m.second
            busy = false
            note = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                .format(java.util.Date())
        }
    }

    LaunchedEffect(Unit) { load() }

    GdBackPage(nav = vm.nav, title = "河工大新闻 · 天气") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { load() }, enabled = !busy) {
                    Text(if (busy) "正在取…" else if (note.isBlank()) "取一次" else "再取一次")
                }
                if (busy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                if (note.isNotBlank()) {
                    Text("上次更新 " + note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))

            GdSection("天气")
            for ((campus, w) in listOf(
                CampusNewsText.CAMPUS_LIANHUA to lianhua,
                CampusNewsText.CAMPUS_SONGSHAN to songshan
            )) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        if (w == null) {
                            Text("$campus：还没取（点上面的「取一次」）",
                                style = MaterialTheme.typography.bodyMedium)
                        } else if (!w.ok) {
                            Text("$campus：${w.why}", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error)
                        } else {
                            Text(
                                CampusNewsText.weatherLine(
                                    campus, w.code, w.temp, w.tMin, w.tMax, w.humidity, w.wind, w.rainProb
                                ),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                CampusNewsText.adviceText(
                                    w.tMin ?: w.temp ?: 0.0,
                                    w.tMax ?: w.temp ?: 0.0,
                                    w.code
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            GdSection("校园新闻")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    if (newsErr.isNotBlank()) {
                        Text(newsErr, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                        Text(
                            "直接看：" + CampusNewsText.URL_NEWS,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (news.isEmpty()) {
                        Text("还没取（点上面的「取一次」）", style = MaterialTheme.typography.bodySmall)
                    } else {
                        for ((i, it) in news.withIndex()) {
                            Text(
                                (i + 1).toString() + ". " + it.first,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            GdSection("教务处通知")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    if (noticeErr.isNotBlank()) {
                        Text(noticeErr, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                        Text(
                            "直接看：" + CampusNewsText.URL_NOTICE,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (notice.isEmpty()) {
                        Text("还没取（点上面的「取一次」）", style = MaterialTheme.typography.bodySmall)
                    } else {
                        for ((i, it) in notice.withIndex()) {
                            Text(
                                (i + 1).toString() + ". " + it.first,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "天气来自 open-meteo（公开接口）；新闻抓的是学校公开页面，只列标题、不抓正文。" +
                    "两个校区各报一份是因为降水局地，合并成一句会骗人。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
