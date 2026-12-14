package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.run.DeviceId
import com.haut.assistant.run.RankBoard
import com.haut.assistant.run.RankKind
import com.haut.assistant.run.SdApi
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 闪动校园的数据页：排行榜与跑步记录。
 *
 * ## 这一页只读
 *
 * 一个写接口都不碰 —— 查榜、看记录，不改任何东西。
 *
 * ## 性别为什么要用户自己选
 *
 * 闪动的榜单按 `sex` 分男/女，但**没有「查自己性别」的接口**。
 * 与其猜一个（猜错就显示别人的榜），不如让用户选一次、记住选择。
 *
 * ## 没登录时会说什么
 *
 * 直接说「先在自动校园跑那页登录」，不显示一个空榜单假装查到了。
 */
@Composable
fun RunDataScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    // 榜单类型与性别。性别默认女生榜（跟仓库里那份实现一致），但**会显著提示可切换**
    var kind by remember { mutableStateOf(RankKind.DISTANCE) }
    var sex by remember { mutableStateOf(2) }
    var board by remember { mutableStateOf<RankBoard?>(null) }

    // 记录：累计统计 + 分页列表的原始 JSON（字段名随版本变，先原样展示关键项）
    var summaryText by remember { mutableStateOf("") }
    var recordsText by remember { mutableStateOf("") }

    val token = remember { Prefs.shandongToken(ctx) }
    // 排行榜与记录也要 satoken：SdApi 连构造里都不给，服务端就回 1516「请登录后操作」
    // （2026-12-13 用户截图就是这个 —— 登录过、但这里只传了 token）。
    val satoken = remember { Prefs.shandongSatoken(ctx) }

    fun guard(): String? {
        if (token.isBlank()) {
            notice = "还没登录闪动校园。先去「自动校园跑」那页登录，再回来看数据。"
            return null
        }
        if (satoken.isBlank()) {
            notice = "这次会话没有 satoken（服务端会一直回「请登录后操作」）。" +
                "去「自动校园跑」那页退出再登录一次，登录回包/响应头里会带回来。"
            return null
        }
        return token
    }

    fun loadBoard() {
        val tk = guard() ?: return
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            val api = SdApi(token = tk, satoken = satoken, deviceId = DeviceId.current(ctx))
            val r = withContext(Dispatchers.IO) { api.rank(kind, sex) }
            busy = false
            when (r) {
                is NetResult.Ok -> {
                    board = r.data
                    if (r.data.rows.isEmpty()) {
                        notice = "服务器回了空榜（" + r.data.note + "）。可能这段时间学校没人跑，或者参数不对。"
                    }
                }
                is NetResult.NeedLogin -> notice = r.hint
                is NetResult.Rejected -> notice = "查榜被拒：" + r.message
                is NetResult.Failed -> notice = r.message
            }
        }
    }

    fun loadRecords() {
        val tk = guard() ?: return
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            val api = SdApi(token = tk, satoken = satoken, deviceId = DeviceId.current(ctx))
            val s = withContext(Dispatchers.IO) { api.summary() }
            val l = withContext(Dispatchers.IO) { api.sunRecords(1, 10) }
            busy = false
            summaryText = when (s) {
                is NetResult.Ok -> pretty(s.data)
                is NetResult.NeedLogin -> "登录态过期了：" + s.hint
                is NetResult.Rejected -> "统计被拒：" + s.message
                is NetResult.Failed -> s.message
            }
            recordsText = when (l) {
                is NetResult.Ok -> pretty(l.data)
                is NetResult.NeedLogin -> "登录态过期了：" + l.hint
                is NetResult.Rejected -> "记录被拒：" + l.message
                is NetResult.Failed -> l.message
            }
        }
    }

    // 首屏自动查（2026-12-14）：有会话就直接出数，不用先点按钮
    LaunchedEffect(Unit) {
        runCatching { loadBoard() }
        runCatching { loadRecords() }
    }

    GdPage(title = "跑步数据", onBack = onBack) { inner ->
        Column(
            modifier = Modifier
                .padding(inner)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(10.dp))

            // ── 排行榜 ──
            GdSection("排行榜")
            Text(
                text = "榜单按性别分。闪动没有「查自己性别」的接口，所以这里要你自己选 —— " +
                    "选错了会看到另一个榜，但那不是你的成绩。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in RankKind.values()) {
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k; board = null },
                        label = { Text(k.label) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = sex == 1, onClick = { sex = 1; board = null }, label = { Text("男生榜") })
                FilterChip(selected = sex == 2, onClick = { sex = 2; board = null }, label = { Text("女生榜") })
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { loadBoard() }, enabled = !busy) {
                    Text(if (busy) "正在查…" else "查这个榜")
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.height(18.dp).padding(top = 1.dp), strokeWidth = 2.dp)
                }
            }

            board?.let { b ->
                Spacer(Modifier.height(10.dp))
                Text(b.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                if (b.rows.isEmpty()) {
                    Text(
                        text = "没有榜上的人。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    b.rows.take(30).forEachIndexed { i, r ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "%2d".format(i + 1),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(34.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.name, style = MaterialTheme.typography.bodyMedium)
                                if (r.department.isNotBlank()) {
                                    Text(
                                        text = r.department,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(r.distanceText, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (i < b.rows.size - 1) HorizontalDivider()
                    }
                }
            }

            // ── 跑步记录 ──
            Spacer(Modifier.height(18.dp))
            GdSection("我的跑步记录")
            Text(
                text = "这一块拉两条接口：累计统计 + 最近 10 条阳光跑。" +
                    "字段名各版本不一样，所以下面把服务器回的原始内容列出来，没做美化。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { loadRecords() }, enabled = !busy) {
                Text(if (busy) "正在拉…" else "拉我的记录")
            }
            if (summaryText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("累计统计", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(summaryText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (recordsText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("最近 10 条阳光跑", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(recordsText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            notice?.let { n ->
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = n,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "这一页只读 —— 查榜、看记录，不改任何东西。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 把 JSON 摊成「key: value」几行，字段名原样保留（各版本不一样，不硬映射）。 */
private fun pretty(o: org.json.JSONObject, limit: Int = 24): String {
    val sb = StringBuilder()
    val keys = o.keys()
    var n = 0
    while (keys.hasNext() && n < limit) {
        val k = keys.next()
        val v = o.opt(k)
        val s = when (v) {
            null, org.json.JSONObject.NULL -> "null"
            is org.json.JSONObject, is org.json.JSONArray -> v.toString().take(60) + "…"
            else -> v.toString()
        }
        sb.append(k).append(": ").append(s).append('\n')
        n++
    }
    return sb.toString().trimEnd()
}
