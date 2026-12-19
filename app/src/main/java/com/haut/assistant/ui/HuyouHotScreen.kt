package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.haut.assistant.huyou.HuyouClient
import com.haut.assistant.huyou.HuyouHot
import com.haut.assistant.ui.common.GdBackPage
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 狐友今日热门：免登录读公开动态，可看头像、图片和帖子详情；不代发、不点赞。 */
@Composable
fun HuyouHotScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val client = remember { HuyouClient() }
    var feeds by remember { mutableStateOf<List<HuyouHot.Feed>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("正在读河南工业大学圈子") }
    var selected by remember { mutableStateOf<HuyouHot.Feed?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailNote by remember { mutableStateOf("") }
    var previewImage by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var byHeat by remember { mutableStateOf(true) }
    var visibleCount by remember { mutableStateOf(10) }

    fun loadAll() {
        loading = true
        note = "正在读河南工业大学圈子"
        scope.launch {
            val list = client.hotFeeds(HuyouHot.HAUT_CIRCLE_ID, 20)
            feeds = list
            visibleCount = 10
            loading = false
            note = if (list.isEmpty()) "没读到河南工业大学的热门动态，稍后点刷新再看看。" else "河南工业大学 · ${list.size} 条热门"
        }
    }

    fun loadMoreFromApi() {
        if (loading) return
        loading = true
        scope.launch {
            val list = client.hotFeeds(HuyouHot.HAUT_CIRCLE_ID, 60)
            val merged = (feeds + list).distinctBy { it.id }
            val added = merged.size - feeds.size
            feeds = merged
            visibleCount = minOf(merged.size, visibleCount + 10)
            loading = false
            note = if (added > 0) "已取到 ${merged.size} 条，继续看下一页" else "接口这次没有返回更多动态，已显示 ${merged.size} 条"
        }
    }

    fun openDetail(f: HuyouHot.Feed) {
        selected = f
        detailNote = ""
        detailLoading = true
        scope.launch {
            val d = client.feedDetail(f.id)
            if (selected?.id == f.id) {
                if (d != null) selected = d else detailNote = "详情接口没读到，先显示列表里的内容。"
                detailLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadAll() }

    val ordered = remember(feeds, query, byHeat) {
        val q = query.trim()
        feeds.filter { q.isEmpty() || it.content.contains(q, true) || it.author.contains(q, true) }
            .sortedWith(if (byHeat) compareByDescending<HuyouHot.Feed> { it.exposure + it.comments * 3L + it.reposts * 2L }
                .thenByDescending { it.timeMs } else compareByDescending { it.timeMs })
    }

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
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("搜索正文或作者") }, placeholder = { Text("例如：食堂、选课、军训") }
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = byHeat, onClick = { byHeat = true; visibleCount = 10 }, label = { Text("按热度") })
                    FilterChip(selected = !byHeat, onClick = { byHeat = false; visibleCount = 10 }, label = { Text("按时间") })
                    Text("已加载 ${feeds.size} 条", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
            if (feeds.isEmpty() && !loading) {
                item {
                    Text("这里只显示河南工业大学圈子的公开动态。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (feeds.isNotEmpty() && ordered.isEmpty()) {
                item { Text("没有匹配“${query.trim()}”的动态，换个词试试。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            itemsIndexed(ordered.take(visibleCount), key = { _, f -> f.id }) { index, f ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { openDetail(f) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FeedAvatar(f.avatar, f.author, 36.dp)
                            Spacer(Modifier.size(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.author, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("#${index + 1} · ${f.circle}", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (f.content.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(f.content, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                        if (f.images.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            FeedPreviewImages(f.images) { previewImage = it }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("浏览 ${f.exposure} · 评论 ${f.comments} · 转发 ${f.reposts} · ${timeText(f.timeMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (ordered.size > visibleCount) {
                item {
                    OutlinedButton(onClick = { visibleCount += 10 }, modifier = Modifier.fillMaxWidth()) {
                        Text("下一页（还有 ${ordered.size - visibleCount} 条）")
                    }
                }
            } else if (feeds.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { loadMoreFromApi() }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                        Text(if (loading) "读取中…" else "再读一批（接口可能没有更多）")
                    }
                }
            }
        }
    }

    selected?.let { f ->
        Dialog(
            onDismissRequest = { selected = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { selected = null }) { Text("关闭") }
                        Text("帖子详情", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { OfficialWebActivity.open(ctx, "狐友帖子", HuyouHot.feedUrl(f.id)) }) {
                            Text("狐友查看")
                        }
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FeedAvatar(f.avatar, f.author, 46.dp)
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.author, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(f.circle + " · " + timeText(f.timeMs), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (f.content.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(f.content, style = MaterialTheme.typography.bodyLarge)
                        }
                        if (f.images.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            f.images.forEach { url ->
                                AsyncImage(
                                    model = url,
                                    contentDescription = "帖子图片",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().height(240.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable { previewImage = url }
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "浏览 ${f.exposure} · 评论 ${f.comments} · 转发 ${f.reposts} · ${timeText(f.timeMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (detailLoading) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(8.dp))
                                Text("正在刷新详情…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (detailNote.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(detailNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = {
                            OfficialWebActivity.open(ctx, "狐友帖子", HuyouHot.feedUrl(f.id))
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("在狐友查看全文、评论与图片")
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "公开接口只返回评论数量，不提供评论正文和点赞数；点赞、评论、转发等写操作需要登录，本页只读。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    previewImage?.let { url ->
        Dialog(
            onDismissRequest = { previewImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black).clickable { previewImage = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = "查看大图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().padding(8.dp)
                )
            }
        }
    }
}

@Composable
private fun FeedAvatar(url: String, author: String, size: Dp) {
    val shape = CircleShape
    if (url.isNotBlank()) {
        AsyncImage(
            model = url,
            contentDescription = author + " 的头像",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
        )
    } else {
        Box(
            Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(author.take(1).ifEmpty { "狐" }, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FeedPreviewImages(images: List<String>, onImageClick: (String) -> Unit) {
    if (images.isEmpty()) return
    val shown = images.take(3)
    val h = if (shown.size == 1) 190.dp else 108.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEachIndexed { idx, url ->
            Box(
                Modifier.weight(1f).height(h).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onImageClick(url) }
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = "帖子图片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (idx == shown.lastIndex && images.size > shown.size) {
                    Box(
                        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+${images.size - shown.size}", color = Color.White, fontWeight = FontWeight.Bold)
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
