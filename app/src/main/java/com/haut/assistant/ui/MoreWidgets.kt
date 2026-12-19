package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.campusnet.CampusNetApi
import com.haut.assistant.campusnet.CampusNetText
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.utilities.WanxiaoCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 更多页顶部的三枚实时数据小组件：天气、电费、校园网流量（只读，不写任何账号）。 */
@Composable
fun QuickDataWidgets(onOpenUtilities: () -> Unit = {}) {
    val ctx = LocalContext.current
    var weather by remember { mutableStateOf("正在读取") }
    var electric by remember { mutableStateOf("正在读取") }
    var traffic by remember { mutableStateOf("正在读取") }
    LaunchedEffect(Unit) {
        val w = runCatching { withContext(Dispatchers.IO) {
            CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA)
        } }.getOrNull()
        weather = if (w != null && w.why.isBlank() && w.temp != null) {
            w.temp.toString().take(4) + "°C"
        } else "暂时读不到"
        val info = runCatching { withContext(Dispatchers.IO) { CampusNetApi.info() } }.getOrNull()
        traffic = if (info != null && info.why.isBlank() && info.sumBytes != null) {
            CampusNetText.bytesText(info.sumBytes)
        } else "未连接校园网"
        val sid = Prefs.wanxiaoSid(ctx)
        val verify = Prefs.wanxiaoRoomVerify(ctx)
        electric = if (sid.isBlank() || verify.isBlank()) {
            "去水电页查一次"
        } else {
            val key = WanxiaoCache.waterKey(sid, verify)
            val cached = HourlyCache.read(ctx, key)
            val old = cached?.let { WanxiaoCache.decodeWater(it.text) }
            if (cached != null && cached.fresh && old != null) {
                old.remainYuan?.let { "余额 " + it + " 元" } ?: "暂时读不到"
            } else {
                when (val r = runCatching { withContext(Dispatchers.IO) { WanxiaoApi().water(sid, verify) } }.getOrNull()) {
                    is NetResult.Ok -> {
                        runCatching { HourlyCache.write(ctx, key, WanxiaoCache.encodeWater(r.data)) }
                        r.data.remainYuan?.let { "余额 " + it + " 元" } ?: "暂时读不到"
                    }
                    else -> old?.remainYuan?.let { "余额 " + it + " 元（缓存）" } ?: "暂时读不到"
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        WidgetTile("天气", weather, Modifier.weight(1f))
        WidgetTile("宿舍电费", electric, Modifier.weight(1f).clickable { onOpenUtilities() })
        WidgetTile("校园网流量", traffic, Modifier.weight(1f))
    }
}

@Composable
private fun WidgetTile(title: String, value: String, modifier: Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (title == "宿舍电费") {
                Text("点此去水电", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
