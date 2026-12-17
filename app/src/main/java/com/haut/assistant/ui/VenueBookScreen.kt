package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.haut.assistant.ui.common.GdBackPage
import androidx.compose.runtime.Composable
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
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.venue.VenueApi
import com.haut.assistant.venue.VenueBook
import com.haut.assistant.venue.VenuePreset
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.launch

/**
 * 「抢场地」页（2026-12-08）。
 *
 * 只做两件事：**看清余量**、**点一下约**。它不替你猜时段 —— 余量读不出来时那一行直接写
 * 「余量不知道」，按钮不亮；服务器拒绝时把它的原话和一句能动手的建议一起摊出来。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VenueBookScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts = remember { XxtAccountStore.list(ctx) }
    var uname by remember { mutableStateOf(accounts.firstOrNull()?.uname ?: "") }
    var itemId by remember { mutableStateOf(VenueApi.ITEM_PINGPONG) }
    var dayOffset by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<VenueBook.Row>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var linkOpen by remember { mutableStateOf(false) }
    var linkText by remember { mutableStateOf("") }
    var realGrab by remember { mutableStateOf(Prefs.venueRealGrab(ctx)) }

    val dateMs = remember(dayOffset) { System.currentTimeMillis() + dayOffset * 86_400_000L }
    val api = remember(uname, itemId) { VenueApi(ctx, uname, itemId) }

    fun load() {
        if (uname.isBlank()) {
            note = "先在「账号」页登录一次学习通，再回来"
            return
        }
        scope.launch {
            busy = true
            note = ""
            val d = api.detail()
            if (d is VenueApi.Result.Fail) {
                busy = false
                note = d.why
                rows = emptyList()
                return@launch
            }
            name = (d as VenueApi.Result.Ok).value.name
            val sl = api.intervalsOf(dateMs)
            if (sl is VenueApi.Result.Fail) {
                busy = false
                note = sl.why
                rows = emptyList()
                return@launch
            }
            val bk = api.bookedOf(dateMs)
            if (bk is VenueApi.Result.Fail) {
                busy = false
                note = bk.why
                rows = emptyList()
                return@launch
            }
            rows = VenueBook.rows(
                (sl as VenueApi.Result.Ok).value,
                (bk as VenueApi.Result.Ok).value
            )
            busy = false
        }
    }

    fun grab(r: VenueBook.Row) {
        if (!realGrab) {
            note = "现在只查余量，不发提交请求。真要约，把下面「允许真提交」打开"
            return
        }
        scope.launch {
            busy = true
            val res = api.submit(VenueApi.Slot(r.intervalId, r.start, r.end, r.capacity, r.alias), dateMs)
            busy = false
            note = when (res) {
                is VenueApi.Result.Ok -> VenueBook.verdict(true, res.value)
                is VenueApi.Result.Fail -> VenueBook.verdict(false, res.why) + "。" + VenueBook.advice(res.why)
            }
            load()
        }
    }

    Box(Modifier.fillMaxSize()) {
    GdBackPage(
        nav = vm.nav,
        title = if (name.isBlank()) VenuePreset.labelOf(itemId) else name
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp)
        ) {
            if (accounts.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { a ->
                        AssistChip(
                            onClick = { uname = a.uname },
                            label = { Text(a.uname) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (a.uname == uname) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VenuePreset.LIST.forEach { p ->
                    AssistChip(
                        onClick = { itemId = p.itemId },
                        label = { Text(p.name) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (itemId == p.itemId) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
                TextButton(onClick = { linkOpen = true }) { Text("粘链接") }
                TextButton(onClick = {
                    vm.nav.push(Route.WebEmbed(com.haut.assistant.campus.XgxtPages.SPORTS.key))
                }) { Text("查场地") }
            }
            Text(
                "「查场地」打开超星预约页看全部场地与放号时段；回来点「查余量」可一键约这里列出的时段。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 1, 2).forEach { off ->
                    AssistChip(
                        onClick = { dayOffset = off },
                        label = { Text(if (off == 0) "今天" else if (off == 1) "明天" else "后天") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (dayOffset == off) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("允许真提交", style = MaterialTheme.typography.bodySmall)
                GdSwitch(
                    checked = realGrab,
                    onCheckedChange = {
                        realGrab = it
                        Prefs.setVenueRealGrab(ctx, it)
                        note = if (it) "打开后点「约」会真的占一个位子" else "已改回只查余量"
                    }
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { load() }, enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                    else Text("查余量")
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    VenueBook.summary(
                        rows,
                        when (dayOffset) {
                            0 -> "今天"
                            1 -> "明天"
                            else -> "后天"
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(note, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.intervalId }) { r ->
                    Card(colors = CardDefaults.cardColors()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    r.start + "-" + r.end + (if (r.alias.isBlank()) "" else " " + r.alias),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    when {
                                        r.unknown -> "余量不知道"
                                        r.full -> "已约满"
                                        else -> "剩 " + r.remaining + "/" + r.capacity
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(onClick = { grab(r) }, enabled = !busy && r.remaining > 0) {
                                Text(if (r.remaining > 0) "约" else "满")
                            }
                        }
                    }
                }
            }
        }
    }

    if (linkOpen) {
        AlertDialog(
            onDismissRequest = { linkOpen = false },
            title = { Text("从链接认场地") },
            text = {
                Column {
                    Text(
                        "把场馆页面「分享」出来的链接粘进来，我按里面的 itemId 认场地。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = linkText,
                        onValueChange = { linkText = it },
                        label = { Text("分享链接") },
                        singleLine = true
                    )
                    if (linkText.isNotBlank()) {
                        val l = VenuePreset.parse(linkText)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (l == null) VenuePreset.parseHint(linkText)
                            else "认出来了：" + VenuePreset.labelOf(l.itemId) +
                                if (l.date.isBlank()) "" else "（" + l.date + "）",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (l == null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = VenuePreset.parse(linkText) != null,
                    onClick = {
                        val l = VenuePreset.parse(linkText)
                        if (l != null) {
                            itemId = l.itemId
                            linkOpen = false
                            linkText = ""
                            note = "已切到 " + VenuePreset.labelOf(l.itemId) + "（没查余量，点「查余量」）"
                        }
                    }
                ) { Text("用这个场地") }
            },
            dismissButton = { TextButton(onClick = { linkOpen = false }) { Text("取消") } }
        )
    }
    }
}
