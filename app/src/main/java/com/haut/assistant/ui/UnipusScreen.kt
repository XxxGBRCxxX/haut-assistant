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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.UnipusCourse
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.platform.UnipusApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.PageScrollHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** U校园只读课程列表与追踪课程选择。只读取课程元数据，不进入课程、不提交学习进度。 */
@Composable
fun UnipusScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val nav = vm.nav
    val api = remember { UnipusApi(ctx) }
    val scope = rememberCoroutineScope()
    var entryIds by remember { mutableStateOf(api.recentResourceIds()) }
    var pickedId by remember { mutableStateOf(api.savedResourceId()) }
    var courses by remember { mutableStateOf<List<UnipusCourse>?>(null) }
    var selected by remember { mutableStateOf(Prefs.unipusTracked(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    fun keyOf(c: UnipusCourse): String =
        if (c.courseId > 0) "id:${c.courseId}" else "inst:${c.instance}"

    fun refreshEntries(): String {
        entryIds = api.recentResourceIds()
        val saved = api.savedResourceId()
        if (saved.isNotBlank()) pickedId = saved
        else if (pickedId.isBlank() || pickedId !in entryIds) pickedId = entryIds.firstOrNull().orEmpty()
        return pickedId
    }

    fun load() {
        if (busy) return
        val id = refreshEntries()
        if (!UnipusApi.looksResourceId(id)) {
            message = "还没有网页里进入过的课程。先点「去登录网页」，进入任意一门课一次再回来，点「刷新课程入口并读取」。"
            return
        }
        busy = true
        message = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.courses(id) }
            when (r) {
                is NetResult.Ok -> {
                    courses = r.data
                    if (r.data.isEmpty()) message = "平台返回了空课程列表；当前入口下没有可显示的课程。"
                }
                else -> message = r.message("U校园课程没拉到")
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        if (refreshEntries().isNotBlank() && api.savedCookie().isNotBlank()) load()
    }

    GdBackPage(nav, "U校园课程追踪") { padding: PaddingValues ->
        PageScrollHost("U校园课程追踪") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GdInfoCard {
                    Text("只读课程元数据", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "在内嵌网页登录 U校园后，进入任意一门课一次，App 会自动记住课程入口，不需要手抄 ID；再回到这里用下方列表勾选要追踪的课程。这里不进入课程、不提交作业或学习进度。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { nav.push(Route.WebEmbed("platform-unipus")) }) {
                            Text("去登录网页")
                        }
                    }
                }

                GdSection("课程来源（自动读取网页入口）")
                if (entryIds.isEmpty()) {
                    Text(
                        "还没有课程入口。先去上面的网页登录，并进入任意一门课一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        entryIds.forEachIndexed { index, id ->
                            FilterChip(
                                selected = pickedId == id,
                                onClick = { pickedId = id; api.rememberResourceId(id) },
                                label = { Text(if (index == 0) "最近入口" else "入口 ${index + 1}") }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        api.rememberResourceId(pickedId)
                        load()
                    }, enabled = !busy && entryIds.isNotEmpty()) {
                        Text(if (busy) "读取中…" else "刷新课程入口并读取")
                    }
                    OutlinedButton(onClick = {
                        entryIds = api.recentResourceIds()
                        pickedId = api.savedResourceId().ifBlank { entryIds.firstOrNull().orEmpty() }
                    }, enabled = !busy) { Text("刷新入口") }
                }
                if (message.isNotBlank()) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                val list = courses
                if (list != null && list.isNotEmpty()) {
                    GdSection("选择要追踪的课程（已选 ${selected.size} 门）")
                    for (c in list) {
                        val k = keyOf(c)
                        val on = selected.contains(k)
                        GdInfoCard(onClick = {
                            val next = if (on) selected - k else selected + k
                            selected = next
                            Prefs.setUnipusTracked(ctx, next)
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = on, onCheckedChange = {
                                    val next = if (on) selected - k else selected + k
                                    selected = next
                                    Prefs.setUnipusTracked(ctx, next)
                                })
                                Column(Modifier.weight(1f)) {
                                    Text(c.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text(c.line.substringAfter(" · ", "").ifBlank { "状态未说明" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else if (courses != null && list.isNullOrEmpty()) {
                    Text("还没有课程列表：先登录并保存一个课程 Resource ID。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 更多页里的紧凑入口：显示已追踪的课程数量，点击进入选择页。 */
@Composable
fun UnipusMoreStrip(onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val tracked = Prefs.unipusTracked(ctx)
    GdInfoCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("U校园追踪课程", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (tracked.isEmpty()) "还没有选择追踪课程 · 点这里选择"
                    else "已选择 ${tracked.size} 门 · 在个人主页信息面板只读显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("选择", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}
