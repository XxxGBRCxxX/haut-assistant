package com.haut.assistant.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.venue.VenueClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「抢场地（实验）」那一块（2026-12-08）。
 *
 * ## 为什么把「探测」摆在界面上
 *
 * 学校的场馆预约页要先登录才看得到（未登录直接 302 到 `passport2.chaoxing.com/login`），
 * 表单字段名只有在用户的账号里才看得见。所以这一块先给一颗「探一下」按钮：
 * 用本机已有的学习通 Cookie 请求一次，把**服务器怎么回**原样摊给用户看
 * （状态码、落到哪个地址、页面标题、认出来的字段名），用户把这段发回来，才能把提交那一步写准。
 *
 * **这里不假装能抢**：按钮上写的是「探一下」，正文写清「提交这一步还没接」。
 * 谁要是把它当成「点一下就抢到」，那是文案没尽到责任。
 */
@Composable
fun VenueGrabCard(ctx: Context) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(VenueClient.DEFAULT_URL) }
    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("抢场地（实验）", style = MaterialTheme.typography.titleSmall)
            Text(
                "用本机学习通的登录态去问一次预约页，先看看学校那条路通不通。" +
                    "提交预约这一步还没接 —— 页面结构要按你这边返回的东西写。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("预约页地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        log = ""
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { VenueClient().probe(ctx, "", url) }
                            log = buildString {
                                // 状态码 0 = 请求根本没发出去（没会话 / 地址不合法），这时不写「状态码 0」，
                                // 免得让人以为服务器回了 0。
                                if (r.status > 0) append("状态码 ").append(r.status).append('\n')
                                append("落到 ").append(r.finalUrl).append('\n')
                                if (r.title.isNotBlank()) append("标题 ").append(r.title).append('\n')
                                if (r.problem.isNotBlank()) append("问题：").append(r.problem).append('\n')
                                if (r.hints.isNotEmpty()) {
                                    append("认出来的：\n")
                                    r.hints.forEach { append("· ").append(it).append('\n') }
                                }
                            }.trim()
                            busy = false
                        }
                    }
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("探一下")
                }
                OutlinedButton(onClick = { log = "" }) { Text("清空") }
            }
            if (log.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    log,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    "提示：先到「更多 → 学习通」登录一次，Cookie 才会带上。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.OpenInNew, null, Modifier.size(14.dp))
            }
        }
    }
}
