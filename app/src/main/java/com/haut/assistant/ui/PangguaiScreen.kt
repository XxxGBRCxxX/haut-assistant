package com.haut.assistant.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.PangguaiApi
import com.haut.assistant.pangguai.FreeWatch
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.util.Locate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 胖乖 token 在 [CredentialVault] 里的 key，与统一登录共用。 */
private const val KEY_PG_TOKEN = "pangguai_token"

/** 附近的一家店。 */
data class ShopItem(
    val id: String,
    val name: String,
    val distance: Double,
    val free: Int,
    val total: Int,
    val lat: Double,
    val lng: Double,
)

private val MACHINE_TYPE_NAMES = mapOf(
    "00" to "洗衣机",
    "01" to "洗鞋机",
    "02" to "烘干机",
    "03" to "吹风机",
    "04" to "热水/淋浴",
)

/**
 * 胖乖生活：先列附近店铺，点进某家店再看设备。
 *
 * 登录统一在「统一登录」页完成（验证码登录后写入 CredentialVault）；这里不再放
 * 登录表单、底部切换栏或顶部「空出来提醒我」条。设备行的「预约」会记录 FreeWatch
 * 并把用户带到官方客户端/H5，本应用只负责展示与记录。
 */
@Composable
fun PangguaiScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { PangguaiApi() }

    var token by remember { mutableStateOf(FreeWatch.token(ctx)) }
    var shops by remember { mutableStateOf<List<ShopItem>>(emptyList()) }
    var openShop by remember { mutableStateOf<ShopItem?>(null) }
    var devGroups by remember { mutableStateOf<Map<String, List<TabDevice>>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var devBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    var lat by remember { mutableStateOf(Locate.LIANHUAJIE.lat) }
    var lng by remember { mutableStateOf(Locate.LIANHUAJIE.lng) }
    var campusName by remember { mutableStateOf(Locate.LIANHUAJIE.name) }

    val askLocate = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            val p2 = Locate.lastKnown(ctx)
            if (p2 != null) {
                lat = Locate.fmt(p2.first)
                lng = Locate.fmt(p2.second)
                campusName = "当前位置"
            } else {
                notice = "有权限但读不到位置，先开定位或手填坐标。"
            }
        } else {
            notice = "没给定位权限，就用预设的校区坐标。"
        }
    }

    fun useCampus(c: Locate.Campus) {
        lat = c.lat
        lng = c.lng
        campusName = c.name
    }

    fun useMyLocation() {
        if (Locate.hasPermission(ctx)) {
            val p2 = Locate.lastKnown(ctx)
            if (p2 != null) {
                lat = Locate.fmt(p2.first)
                lng = Locate.fmt(p2.second)
                campusName = "当前位置"
            } else {
                notice = "有权限但系统里还没有已知位置，先到室外等一会儿或手填坐标。"
            }
        } else {
            askLocate.launch(
                arrayOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun doNearby() {
        token = FreeWatch.token(ctx)
        if (token.isBlank()) {
            notice = "请先在「统一登录」完成胖乖登录（验证码登录成功会自动保存）。"
            return
        }
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.nearbyShops(token, lat.trim(), lng.trim()) }
            busy = false
            when (r) {
                is NetResult.Ok -> {
                    val arr = r.data.optJSONObject("data")?.optJSONArray("items")
                        ?: r.data.optJSONArray("items")
                        ?: org.json.JSONArray()
                    val list = ArrayList<ShopItem>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val nm = o.optString("name").ifBlank { o.optString("shopName") }
                        val sid = o.optString("shopId").ifBlank { o.optString("id") }
                        if (nm.isBlank() || sid.isBlank()) continue
                        list.add(
                            ShopItem(
                                id = sid,
                                name = nm,
                                distance = o.optDouble("distance", 0.0),
                                free = o.optInt("freeMachine", -1),
                                total = o.optInt("machineCount", -1),
                                lat = o.optDouble("latitude", 0.0),
                                lng = o.optDouble("longitude", 0.0),
                            )
                        )
                    }
                    shops = list
                    notice = if (list.isEmpty()) "接口通了，但没解析出店铺。" else "查到 ${list.size} 家店，点一下看设备。"
                }
                is NetResult.NeedLogin -> notice = r.hint
                is NetResult.Rejected -> notice = r.message
                is NetResult.Failed -> notice = r.message
            }
        }
    }

    fun openShopAndLoad(s: ShopItem) {
        token = FreeWatch.token(ctx)
        if (token.isBlank()) {
            notice = "请先在「统一登录」完成胖乖登录。"
            return
        }
        if (devBusy) return
        openShop = s
        devGroups = emptyMap()
        devBusy = true
        scope.launch {
            val grouped = LinkedHashMap<String, MutableList<TabDevice>>()
            val parts = withContext(Dispatchers.IO) {
                coroutineScope {
                    (0..6).map { idx ->
                        async {
                            val mt = "%02d".format(idx)
                            val r = api.nearMachines(
                                token = token,
                                shopId = s.id,
                                machineTypeId = mt,
                                goodsPage = 1,
                                pageSize = 200,
                            )
                            Triple(mt, r, null as String?)
                        }
                    }.awaitAll()
                }
            }
            for ((mt, r, _) in parts) {
                if (r !is NetResult.Ok) continue
                val data = r.data.optJSONObject("data") ?: r.data
                val arr = data.optJSONArray("items") ?: continue
                if (arr.length() == 0) continue
                val tname = MACHINE_TYPE_NAMES[mt] ?: ("类型组 $mt")
                val bucket = grouped.getOrPut(tname) { ArrayList() }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val nm = o.optString("goodsName").trim()
                    if (nm.isBlank()) continue
                    val st = o.optInt("deviceWorkStatus", -1)
                    bucket.add(
                        TabDevice(
                            id = o.optString("goodsId").ifBlank { o.optString("machineId") },
                            name = nm,
                            state = deviceStateText(st, o.optString("endUseTimeValue")),
                            free = st == 10,
                            reservable = o.optInt("isReserve", 0) == 1,
                        )
                    )
                }
            }
            devGroups = grouped
            devBusy = false
            if (grouped.isEmpty()) notice = "这家店现在没有在线设备。"
        }
    }

    LaunchedEffect(Unit) {
        if (token.isNotBlank() && shops.isEmpty() && !busy) doNearby()
    }

    val opened = openShop
    if (opened != null) {
        val distTxt = if (opened.distance >= 1000)
            "距您 %.2fkm".format(opened.distance / 1000.0)
        else
            "距您 %.0fm".format(opened.distance)
        GdPage(title = opened.name.ifBlank { "店铺详情" }, onBack = { openShop = null }) { inner ->
            Column(Modifier.fillMaxWidth().padding(inner).padding(top = 8.dp)) {
                if (devBusy) {
                    Text("正在拉设备…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                } else if (devGroups.isEmpty()) {
                    Text(
                        "这家店现在没有在线设备。",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    ShopDevicesPane(
                        shopName = opened.name,
                        meta = distTxt,
                        groups = devGroups,
                        onBack = { openShop = null },
                    )
                }
            }
        }
        return
    }

    GdPage(title = "胖乖生活", onBack = onBack) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                "先选校区或当前位置，再查附近店铺；点进店铺查看设备。登录状态与统一登录共用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in Locate.ALL) {
                    AssistChip(onClick = { useCampus(c) }, label = { Text(c.name.replace("校区", "")) })
                }
                AssistChip(onClick = { useMyLocation() }, label = { Text("当前位置") })
            }
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = lat, onValueChange = { lat = it.trim().take(12) },
                    label = { Text("纬度") }, singleLine = true, modifier = Modifier.width(120.dp)
                )
                OutlinedTextField(
                    value = lng, onValueChange = { lng = it.trim().take(12) },
                    label = { Text("经度") }, singleLine = true, modifier = Modifier.width(120.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Button(onClick = { doNearby() }, enabled = !busy) {
                Text(if (busy) "正在查…" else "查附近店铺")
            }
            notice?.let { line ->
                Spacer(Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(line, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            Spacer(Modifier.height(10.dp))
            GdSection("店铺")
            if (shops.isEmpty()) {
                Text(
                    "还没查店铺。点「查附近店铺」或选一个校区。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            for (s in shops.take(30)) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .then(
                            Modifier.clickable { openShopAndLoad(s) }
                        )
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                buildString {
                                    if (s.distance >= 1000) append("距您 %.2fkm".format(s.distance / 1000.0))
                                    else append("距您 %.0fm".format(s.distance))
                                    if (s.free >= 0 && s.total > 0) append(" · 空闲 ${s.free}/${s.total}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("›", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 记录设备并打开官方客户端/H5 的预约入口；本应用不伪造预约成功。 */
internal fun openPangguaiReservation(ctx: android.content.Context, device: TabDevice): String {
    if (device.id.isBlank()) return "这台设备没有可用的设备编号，先在官方客户端里预约。"
    FreeWatch.start(ctx, device.id, device.name)
    com.haut.assistant.notify.MessageStore.post(
        ctx,
        com.haut.assistant.notify.MessageFeed.Kind.UTILITY,
        "已记录设备",
        device.name + " 已写入「我的」页设备卡片，正在打开胖乖预约。",
        "pangguai"
    )
    val launch = ctx.packageManager.getLaunchIntentForPackage("com.qiekj.user")
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(launch)
        return "已记录设备并打开胖乖生活，请在设备页完成预约。"
    }
    return runCatching {
        val uri = Uri.parse("https://h5.qiekj.com/")
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "已记录设备并打开胖乖网页，请在设备页完成预约。"
    }.getOrDefault("已记录设备，但官方客户端和网页都没能打开。")
}
