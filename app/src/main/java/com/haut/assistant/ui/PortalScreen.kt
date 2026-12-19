package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.PortalApi
import com.haut.assistant.campus.PortalText
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 校园门户：公告轮播与公开应用目录走协议读取；个人数据留在官方网页登录后查看。 */
@Composable
fun PortalScreen(vm: RootViewModel) {
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var broadcasts by remember { mutableStateOf<List<PortalText.Broadcast>>(emptyList()) }
    var apps by remember { mutableStateOf<List<PortalText.PortalApp>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    val uri = LocalUriHandler.current
    val filtered = remember(apps, q) {
        val s = q.trim()
        apps.filter {
            s.isEmpty() || it.name.contains(s, true) || it.intro.contains(s, true) ||
                it.system.contains(s, true)
        }
    }
    LaunchedEffect(round) {
        busy = true; error = ""
        val (b, a) = withContext(Dispatchers.IO) { PortalApi.broadcasts() to PortalApi.apps() }
        broadcasts = when (b) { is NetResult.Ok -> b.data; else -> emptyList() }
        apps = when (a) { is NetResult.Ok -> a.data; else -> emptyList() }
        error = when {
            b is NetResult.Failed && a is NetResult.Failed -> b.message + "；" + a.message
            b is NetResult.Failed -> b.message
            a is NetResult.Failed -> a.message
            else -> ""
        }
        busy = false
    }
    GdPage(title = "校园门户", onBack = { vm.nav.back() }) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                busy -> GdLoading("正在读取校园门户的公告与应用目录…")
                else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("公告与热门应用走公开接口，个人数据请在官方门户登录后查看。",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { round++ }) { Text("刷新") }
                        }
                    }
                    if (error.isNotBlank()) item { Text(error, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                    if (broadcasts.isNotEmpty()) item {
                        Text("门户公告", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    items(broadcasts) { b ->
                        GdInfoCard(onClick = {
                            if (b.url.isNotBlank()) uri.openUri(b.url)
                        }) {
                            Text(b.title, style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold)
                            Text(b.image.takeIf { it.isNotBlank() } ?: "点开查看",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("搜索应用名称或说明") })
                    }
                    item { Text("应用目录：${filtered.size}/${apps.size}", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold) }
                    items(filtered) { a ->
                        Card(modifier = Modifier.fillMaxWidth().clickable { if (a.url.isNotBlank()) uri.openUri(a.url) }) {
                            Column(Modifier.padding(14.dp)) {
                                Text(a.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (a.system.isNotBlank() || a.login) Text(
                                    (if (a.system.isNotBlank()) a.system else "门户应用") + if (a.login) " · 需要登录" else " · 公开",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                if (a.intro.isNotBlank()) Text(a.intro, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { vm.nav.push(Route.WebEmbed("portal-home")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("打开官方校园门户网页（个人数据需登录）")
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }
    }
}

/** 信息公开：读取校长办公室的公开栏目页并列出条目，点开走学校原文。 */
@Composable
fun InfoDisclosureScreen(vm: RootViewModel) {
    var round by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<PortalText.DisclosureItem>>(emptyList()) }
    val uri = LocalUriHandler.current
    LaunchedEffect(round) {
        busy = true; error = ""
        val r = withContext(Dispatchers.IO) { PortalApi.disclosure() }
        when (r) {
            is NetResult.Ok -> items = r.data
            is NetResult.Failed -> error = r.message
            is NetResult.Rejected -> error = r.message
            is NetResult.NeedLogin -> error = r.hint
        }
        busy = false
    }
    GdPage(title = "信息公开", onBack = { vm.nav.back() }) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                busy -> GdLoading("正在读取信息公开栏目…")
                error.isNotBlank() -> GdError(error, retry = { round++ })
                items.isEmpty() -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center) {
                    Text("这个栏目没有解析出公开条目（可能学校网页改版了）。", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { vm.nav.push(Route.WebEmbed("xxgk")) }) { Text("打开官方公开页") }
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("共 ${items.size} 条公开信息 · 来源：校长办公室", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { round++ }) { Text("刷新") }
                        }
                    }
                    items(items, key = { it.url }) { it ->
                        Card(modifier = Modifier.fillMaxWidth().clickable { uri.openUri(it.url) }) {
                            Column(Modifier.padding(14.dp)) {
                                Text(it.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text(listOf(it.section, it.date).filter { s -> s.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }
}
