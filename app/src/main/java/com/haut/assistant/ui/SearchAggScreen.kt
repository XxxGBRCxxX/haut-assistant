package com.haut.assistant.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.SearchIndex
import com.haut.assistant.campus.StudyWeb
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 河工大校内检索（2026-12-13，用户要求从「跳浏览器」改成应用内的页）。
 *
 * 数据是站点那份 5000 多条索引，**在本机搜索**（[SearchIndex]），
 * 输入即出结果，不按每个字发一次请求；索引落盘缓存 12 小时（[StudyWeb]）。
 *
 * 点一条结果给「打开 / 复制链接」：真正的内容还在学校各站，这一页负责的是
 * **找到它、看清它是哪个系统的、要不要登录**，不假装把学校的页面搬进应用。
 */
@Composable
fun SearchAggScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var docs by remember { mutableStateOf<List<SearchIndex.Doc>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var onlyFree by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<SearchIndex.Doc?>(null) }
    var round by remember { mutableIntStateOf(0) }

    LaunchedEffect(round) {
        loading = true
        err = null
        val got = withContext(Dispatchers.IO) { StudyWeb.load(ctx, StudyWeb.DOCS) }
        if (got == null) {
            err = "索引没取到：这台设备现在连不上，也还没有旧的那一份。"
            loading = false
            return@LaunchedEffect
        }
        val list = SearchIndex.parse(got.text)
        if (list.isEmpty()) {
            err = "索引文件读不出条目（站点可能换了格式）。"
        } else {
            docs = list
            offline = got.offline
        }
        loading = false
    }

    val filtered = remember(docs, q, onlyFree, channel) {
        SearchIndex.search(docs, q, onlyFree, channel)
    }
    val channels = remember(docs) { SearchIndex.channels(docs, 10) }

    GdPage(title = "校内检索", onBack = { vm.nav.back() }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 14.dp)) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                singleLine = true,
                placeholder = { Text("搜通知、办事、图书馆、学院…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (q.isNotEmpty()) {
                        IconButton(onClick = { q = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "清空")
                        }
                    }
                }
            )

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = onlyFree,
                    onClick = { onlyFree = !onlyFree },
                    label = { Text("只看免登录", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = channel.isEmpty(),
                    onClick = { channel = "" },
                    label = { Text("全部", style = MaterialTheme.typography.labelSmall) }
                )
                for ((name, n) in channels) {
                    FilterChip(
                        selected = channel == name,
                        onClick = { channel = if (channel == name) "" else name },
                        label = { Text("$name $n", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            val countLine = when {
                loading -> "正在读索引…"
                err != null -> ""
                else -> buildString {
                    append("索引 ")
                    append(docs.size)
                    append(" 条 · 命中 ")
                    append(filtered.size)
                    if (offline) append(" · 这是上次的索引")
                }
            }
            if (countLine.isNotEmpty()) {
                Text(
                    countLine,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when {
                loading -> GdLoading("正在读索引")
                err != null -> GdError(err!!) { round++ }
                filtered.isEmpty() -> GdEmpty(
                    title = if (q.isBlank()) "索引是空的" else "没搜到「$q」",
                    hint = if (q.isBlank()) "换一台网络再试，或点右上角重试。" else "换个词试试：学院名、系统名、办事名都行。"
                )
                else -> LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(filtered, key = { it.u }) { d ->
                        GdInfoCard(onClick = { picked = d }) {
                            Text(
                                d.t,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val src = SearchIndex.sourceLine(d)
                            if (src.isNotBlank()) {
                                Text(
                                    src,
                                    modifier = Modifier.padding(top = 2.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (d.note.isNotBlank()) {
                                Text(
                                    d.note,
                                    modifier = Modifier.padding(top = 4.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (d.needLogin) {
                                Text(
                                    "要登录校内账号",
                                    modifier = Modifier.padding(top = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    picked?.let { d ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(d.t) },
            text = {
                Column {
                    val src = SearchIndex.sourceLine(d)
                    if (src.isNotBlank()) Text(src, style = MaterialTheme.typography.bodySmall)
                    if (d.note.isNotBlank()) {
                        Text(d.note, modifier = Modifier.padding(top = 6.dp))
                    }
                    Text(
                        d.u,
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(d.u))) }
                    picked = null
                }) { Text("打开") }
            },
            dismissButton = {
                TextButton(onClick = {
                    clip.setText(AnnotatedString(d.u))
                    picked = null
                }) { Text("复制链接") }
            }
        )
    }
}
