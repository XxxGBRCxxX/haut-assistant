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
    var feeds by remember { mutableStateOf<List<HuyouHot.Feed>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("正在读河南工业大学圈子") }

    fun loadAll() {
        loading = true
        note = "正在读河南工业大学圈子"
        scope.launch {
            val list = client.hotFeeds(HuyouHot.HAUT_CIRCLE_ID, 20)
            feeds = list
            loading = false
            note = if (list.isEmpty()) "没读到河南工业大学的热门动态，稍后点刷新再看看。" else "河南工业大学 · ${list.size} 条热门"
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
            if (feeds.isEmpty() && !loading) {
                item {
                    Text("这里只显示河南工业大学圈子的公开动态。",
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
