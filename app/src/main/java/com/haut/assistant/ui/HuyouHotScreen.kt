package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.huyou.HuyouClient
import com.haut.assistant.huyou.HuyouHot
import com.haut.assistant.ui.common.GdBackPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 狐友今日热门：免登录读热门圈子与圈内动态，只展示文字，不代发、不点赞。 */
@Composable
fun HuyouHotScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    val client = remember { HuyouClient() }
    var circles by remember { mutableStateOf<List<HuyouHot.Circle>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var feeds by remember { mutableStateOf<List<HuyouHot.Feed>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("正在读取热门圈子…") }

    fun loadFeeds(id: String) {
        selected = id
        loading = true
        note = "正在读取这个圈子的热门…"
        scope.launch {
            val list = client.hotFeeds(id)
            feeds = list
            loading = false
            note = if (list.isEmpty()) "这个圈子暂时没读到热门动态，稍后再试。" else "共 ${list.size} 条，按狐友返回顺序展示。"
        }
    }

    fun loadAll() {
        loading = true
        note = "正在读取热门圈子…"
        scope.launch {
            val cs = client.hotCircles()
            circles = cs
            if (cs.isEmpty()) {
                loading = false
                note = "没读到热门圈子，检查网络后再试。"
                return@launch
            }
            val id = selected.ifEmpty { cs.first().id }
            val list = client.hotFeeds(id)
            selected = id
            feeds = list
            loading = false
            note = if (list.isEmpty()) "这个圈子暂时没读到热门动态，稍后再试。" else "共 ${list.size} 条，按狐友返回顺序展示。"
        }
    }

    LaunchedEffect(Unit) { loadAll() }

    GdBackPage(nav = vm.nav, title = "狐友今日热门") { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { if (!loading) loadAll() }, enabled = !loading) {
                        Text(if (loading) "读取中" else "刷新")
                    }
                }
            }
            if (circles.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(circles, key = { it.id }) { c ->
                            FilterChip(
                                selected = selected == c.id,
                                onClick = { if (!loading && selected != c.id) loadFeeds(c.id) },
                                label = { Text(c.name) }
                            )
                        }
                    }
                }
            }
            if (feeds.isEmpty() && !loading) {
                item {
                    Text("暂无内容。狐友热门来自公开圈子列表，不需要账号；接口变动时会如实显示为空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            itemsIndexed(feeds, key = { _, f -> f.id }) { index, f ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("#${index + 1}  ${f.circle}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            Text(f.author, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(f.content, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(10.dp))
                        Text("浏览 ${f.exposure} · 评论 ${f.comments} · ${timeText(f.timeMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun timeText(ms: Long): String {
    if (ms <= 0L) return "时间未知"
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ms))
}
