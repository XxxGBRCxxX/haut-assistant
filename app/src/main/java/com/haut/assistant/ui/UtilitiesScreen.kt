package com.haut.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.HourlyCache
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.WanxiaoApi
import com.haut.assistant.ui.common.GdLineChart
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.utilities.WanxiaoCache
import com.haut.assistant.utilities.WanxiaoH5
import com.haut.assistant.utilities.WanxiaoPay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip

/**
 * 宿舍水电：查完美校园里绑定的房间、余额、每天用了多少度。
 *
 * ## 数据从哪来
 * 走的是[完美校园的智能水电接口][WanxiaoApi]，**不需要教务登录态**：
 * 只要这个学号在完美校园 App 里绑过房间，这里就能查到。学校编码写死在 [WanxiaoApi.HAUT_CUSTOMER_CODE]。
 *
 * ## 为什么把学号做成可编辑
 * 水电与教务是两个账号体系：教务那份会话过期了照样该能查水电，
 * 帮室友查一次也不该逼人重新登录。所以这一页**自己记学号**（[Prefs.wanxiaoSid]），
 * 第一次进来会带出当前账号的学号，之后记住用户改过的那个。
 *
 * ## 失败怎么说话（本工程的硬约定）
 * - 连不上 → 说「连不上完美校园的服务器」，可以点重试
 * - 服务器拒绝 → **照抄它的原话**，一个字都不替它总结
 * - 余额认不出来 → 写「服务器没给这一项」，**绝不拿 0 冒充余额**
 *   （余额显示成 0.00 元，用户会真的以为停电了）
 *
 * @param initialSid 进来时预填的学号（由路由那一层从当前账号里取）。空串表示没有。
 * @param onBack 退回上一级。
 */
@Composable
fun UtilitiesScreen(onBack: () -> Unit, initialSid: String = "") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { WanxiaoApi() }

    // 学号的三个来源，按可靠程度排（2026-11-20）：
    //   ① 调用方明确传进来的；
    //   ② 这一页上次查成功记下的；
    //   ③ **学习通账号** —— 那个就是学号（学生一律用它登录），拿来填最省事。
    // 以前只有 ①②，头一次进来必须自己敲一串 12 位数字，敲错一位就「查不到房间」。
    var sid by remember {
        mutableStateOf(
            initialSid
                .ifBlank { Prefs.wanxiaoSid(ctx).takeIf { !Regex("^1\\d{10}$").matches(it) } ?: "" }
                .ifBlank { Prefs.xxtUname(ctx) }
        )
    }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var rooms by remember { mutableStateOf<List<WanxiaoApi.Room>>(emptyList()) }
    var water by remember { mutableStateOf<WanxiaoApi.Water?>(null) }
    var openVerify by remember { mutableStateOf("") }
    var roomsCacheAt by remember { mutableStateOf(0L) }
    var waterCacheAt by remember { mutableStateOf(0L) }
    var payRoom by remember { mutableStateOf<WanxiaoApi.Room?>(null) }

    fun trimSid(): String = sid.trim()

    fun pullRooms(force: Boolean = true) {
        if (busy) return
        val s = trimSid()
        if (s.isBlank()) {
            notice = "先填学号（就是完美校园里绑房间用的那个）。"
            return
        }
        Prefs.setWanxiaoSid(ctx, s)
        if (!force) {
            val cached = HourlyCache.read(ctx, WanxiaoCache.roomsKey(s))
            if (cached != null && cached.fresh) {
                val list = WanxiaoCache.decodeRooms(cached.text)
                if (list != null) {
                    rooms = list
                    roomsCacheAt = cached.at
                    notice = "已读取本地缓存（" + HourlyCache.timeText(cached.at) + "）；点「查房间」立即刷新。"
                    return
                }
            }
        }
        busy = true
        notice = null
        water = null
        openVerify = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.rooms(s) }
            when (r) {
                is NetResult.Ok -> {
                    rooms = r.data
                    roomsCacheAt = System.currentTimeMillis()
                    runCatching { HourlyCache.write(ctx, WanxiaoCache.roomsKey(s), WanxiaoCache.encodeRooms(r.data)) }
                    notice = if (r.data.size == 1) {
                        "查到 1 间房，点下面那张卡看余额。"
                    } else {
                        "查到 ${r.data.size} 间房，点某一张看详情。"
                    }
                }
                else -> {
                    val old = HourlyCache.read(ctx, WanxiaoCache.roomsKey(s), Long.MAX_VALUE)
                    val oldList = old?.let { WanxiaoCache.decodeRooms(it.text) }
                    if (!oldList.isNullOrEmpty() && old != null) {
                        rooms = oldList
                        roomsCacheAt = old.at
                        notice = "查房间没成功：" + r.message("未知原因") + "；先显示 " + HourlyCache.timeText(old.at) + " 的缓存。"
                    } else {
                        rooms = emptyList()
                        roomsCacheAt = 0L
                        notice = "查房间没成功：" + r.message("未知原因")
                    }
                }
            }
            busy = false
        }
    }

    // **进页面自动查一次**（2026-11-20）：学号已经知道的情况下，没有理由还让人先点一下。
    // 只跑一次 —— 用 remember 记住，避免每次重组都发请求（那是要真连完美校园的）。
    var autoPulled by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!autoPulled && sid.isNotBlank() && rooms.isEmpty()) {
            autoPulled = true
            pullRooms(force = false)
        }
    }

    fun pullWater(room: WanxiaoApi.Room, force: Boolean = true) {
        if (busy) return
        val s = trimSid()
        if (s.isBlank()) {
            notice = "先填学号。"
            return
        }
        if (!force) {
            val cached = HourlyCache.read(ctx, WanxiaoCache.waterKey(s, room.verify))
            if (cached != null && cached.fresh) {
                val w = WanxiaoCache.decodeWater(cached.text)
                if (w != null) {
                    water = w
                    openVerify = room.verify
                    waterCacheAt = cached.at
                    notice = "已读取本地缓存（" + HourlyCache.timeText(cached.at) + "）；点房间或「刷新」立即更新。"
                    return
                }
            }
        }
        busy = true
        notice = null
        openVerify = room.verify
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.water(s, room.verify) }
            when (r) {
                is NetResult.Ok -> {
                    water = r.data
                    waterCacheAt = System.currentTimeMillis()
                    runCatching { HourlyCache.write(ctx, WanxiaoCache.waterKey(s, room.verify), WanxiaoCache.encodeWater(r.data)) }
                    notice = null
                    // **低余额提醒**（2026-11-30）：查成功了就比一次阈值；
                    // 同房间同一天只响一次，反复刷新不会反复弹。
                    runCatching {
                        com.haut.assistant.utilities.UtilityAlert.checkAndNotify(ctx, r.data)
                    }
                    // 记住这间房，仪表盘一键查询时直接用它（不用再拉一遍房间列表）
                    runCatching { Prefs.setWanxiaoRoom(ctx, room.verify, r.data.room) }
                    // **用电趋势采样**（2026-11-30）：服务器没有历史曲线，
                    // 每查一次就记当天度数（同一天覆盖），攒起来看趋势。
                    r.data.todayKwh?.let { kwh ->
                        runCatching {
                            val old = com.haut.assistant.utilities.PowerTrend.decode(Prefs.powerSamples(ctx))
                            val now = com.haut.assistant.utilities.PowerTrend.add(
                                old,
                                com.haut.assistant.utilities.PowerTrend.Sample(System.currentTimeMillis(), kwh)
                            )
                            Prefs.setPowerSamples(ctx, com.haut.assistant.utilities.PowerTrend.encode(now))
                        }
                    }
                }
                else -> {
                    val old = HourlyCache.read(ctx, WanxiaoCache.waterKey(s, room.verify), Long.MAX_VALUE)
                    val oldWater = old?.let { WanxiaoCache.decodeWater(it.text) }
                    if (oldWater != null && old != null) {
                        water = oldWater
                        openVerify = room.verify
                        waterCacheAt = old.at
                        notice = "查这间房的详情没成功：" + r.message("未知原因") + "；先显示 " + HourlyCache.timeText(old.at) + " 的缓存。"
                    } else {
                        water = null
                        waterCacheAt = 0L
                        notice = "查这间房的详情没成功：" + r.message("未知原因")
                    }
                }
            }
            busy = false
        }
    }

    GdPage(title = "宿舍水电", onBack = onBack) { inner ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            GdSection("学号")
            OutlinedTextField(
                    value = sid,
                    onValueChange = { sid = it.filter { c -> c.isDigit() }.take(20) },
                    label = { Text("完美校园里绑房间用的学号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { pullRooms() }, enabled = !busy) {
                        Text(if (busy) "正在查…" else "查房间")
                    }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(20.dp).padding(top = 2.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "这一页走的是完美校园的智能水电接口，不需要登录教务。" +
                        "房间要先在完美校园 App 里绑过，这里才查得到。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

            // **低余额提醒阈值**（2026-11-30）：填 0 就是不提醒。
            // 摆在这一页而不是设置页：这里才是用户看到余额的地方，想到「太低了要不要提醒」也在这里。
            Spacer(Modifier.height(8.dp))
            var alertYuan by remember {
                mutableStateOf(com.haut.assistant.utilities.UtilityAlert.trimNum(
                    com.haut.assistant.utilities.UtilityAlert.threshold(ctx)
                ))
            }
            OutlinedTextField(
                value = alertYuan,
                onValueChange = { v ->
                    val t = v.filter { it.isDigit() || it == '.' }.take(5)
                    alertYuan = t
                    t.toDoubleOrNull()?.let {
                        com.haut.assistant.utilities.UtilityAlert.setThreshold(ctx, it)
                    }
                },
                label = { Text("余额低于多少元时提醒（填 0 关掉）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            // **用电趋势**（2026-11-30）：用攒下来的每日度数算日均/最高/月估算
            Spacer(Modifier.height(10.dp))
            val samples = remember(water) {
                com.haut.assistant.utilities.PowerTrend.decode(Prefs.powerSamples(ctx))
            }
            val trend = remember(samples) {
                com.haut.assistant.utilities.PowerTrend.report(samples)
            }
            Text("用电趋势", style = MaterialTheme.typography.labelMedium)
            Text(
                com.haut.assistant.utilities.PowerTrend.text(trend),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val ratios = remember(samples) { com.haut.assistant.utilities.PowerTrend.ratios(samples) }
            if (ratios.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().height(40.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    for (r in ratios) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height((8 + r * 30).dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }

            notice?.let { line ->
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (rooms.isNotEmpty()) {
                GdSection("绑定的房间")
                Text(
                    "数据缓存 1 小时；点房间或「查房间」会立即向完美校园重新查询。" +
                        (if (roomsCacheAt > 0) " 房间列表更新于 " + HourlyCache.timeText(roomsCacheAt) else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (r in rooms) {
                    RoomRow(
                        room = r,
                        expanded = openVerify == r.verify,
                        detail = if (openVerify == r.verify) water else null,
                        onClick = { pullWater(r) },
                        onPay = { payRoom = r }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            payRoom?.let { room ->
                RechargeDialog(
                    room = room,
                    detail = water.takeIf { openVerify == room.verify },
                    account = sid,
                    onDismiss = { payRoom = null }
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 交电费：本应用负责实时查房间与用电，缴费直达官方 H5/客户端。
 *
 * 2026-12-19 实测：完美校园水电 `placeorder` 只认官方 App 里 H5 登录态注入的
 * `smartWaterAndElectricityToken`；本应用用账号密码登录得到的完美校园 token 放到
 * `Authorization` 会被服务端拒绝（“用户信息失效…jwt token校验未通过”）。因此这里不再
 * 拿 App 登录票去请求账单，也不伪造支付结果；金额和房间仍可复制，官方 H5/客户端里
 * 核对后完成支付。
 */
@Composable
private fun RechargeDialog(
    room: WanxiaoApi.Room,
    detail: WanxiaoApi.Water?,
    account: String,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var amount by remember { mutableStateOf("50") }
    var channel by remember { mutableStateOf(WanxiaoPay.Channel.WECHAT) }
    val parsed = WanxiaoPay.parseAmount(amount)
    val roomName = detail?.room?.ifBlank { room.name } ?: room.name
    val wxPhone = Prefs.wanxiaoPhone(ctx)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("交电费") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(roomName, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    (if (wxPhone.isNotBlank()) "账号：$wxPhone\n" else "") +
                        "这里可以查实时余额和每日用电。缴费会打开完美校园官方 H5/客户端：\n" +
                        "官方下单接口只接受完美校园 App 注入的 H5 登录态；本应用的登录票不能用来下单" +
                        "（服务端会报“jwt token校验未通过”），所以不在本页直接请求账单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text("快捷金额", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (p in WanxiaoPay.PRESETS) {
                        TextButton(onClick = { amount = p.toInt().toString() }) {
                            Text("${p.toInt()} 元")
                        }
                    }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' }.take(7) },
                    label = { Text("自定义金额（1–1000 元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = parsed == null,
                    supportingText = {
                        if (parsed == null) Text("请输入 1–1000 元，最多两位小数")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text("支付方式", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in WanxiaoPay.Channel.entries) {
                        if (c == channel) {
                            Button(onClick = { channel = c }, modifier = Modifier.weight(1f)) {
                                Text(c.label)
                            }
                        } else {
                            OutlinedButton(onClick = { channel = c }, modifier = Modifier.weight(1f)) {
                                Text(c.label)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val summary = parsed?.let { WanxiaoPay.summary(roomName, it, channel) }.orEmpty()
                TextButton(
                    enabled = parsed != null,
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("完美校园缴费信息", summary))
                        Toast.makeText(ctx, "已复制房间、金额和支付方式", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("复制房间与金额") }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        val msg = WanxiaoPay.openOfficial(ctx)
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("打开完美校园客户端") }
            }
        },
        confirmButton = {
            Button(
                enabled = parsed != null,
                onClick = {
                    if (!WanxiaoPay.openInApp(ctx)) {
                        val msg = WanxiaoPay.openOfficial(ctx)
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            ) { Text("打开官方 H5 缴费") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/** 一行房间：名字 + 点开展示详情（余额/今日用电/电价/近 7 天/近 3 月）。 */
@Composable
private fun RoomRow(
    room: WanxiaoApi.Room,
    expanded: Boolean,
    detail: WanxiaoApi.Water?,
    onClick: () -> Unit,
    onPay: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(room.name, style = MaterialTheme.typography.titleSmall)
                    if (room.odd.isNotBlank()) {
                        Text(
                            text = "列表给的剩余电量 " + room.odd + " 度",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onClick) {
                    Text(if (expanded && detail != null) "刷新" else "看详情")
                }
            }

            if (expanded && detail != null) {
                Spacer(Modifier.height(4.dp))
                KeyLine("剩余电量", kwh(detail.remainKwh))
                KeyLine("折算电费", yuan(detail.remainYuan))
                KeyLine("今日用电", kwh(detail.todayKwh))
                KeyLine("电价", if (detail.price.isBlank()) "服务器没给这一项" else detail.price + " 元/度")
                KeyLine("累计购电", kwh(detail.boughtKwh))
                KeyLine("累计电费", yuan(detail.boughtYuan))
                KeyLine("设备", detail.device)
                // ── 用电折线图 ──
                // 原来这里是两行「7-08 1.23 度、7-09 0.98 度…」的文字，一串看下来
                // 看不出趋势。改成曲线之后，哪天突然飙高一眼就能看见。
                Spacer(Modifier.height(10.dp))
                if (detail.week.isNotEmpty()) {
                    GdLineChart(WaterChart.series(detail.week, WaterChart.weekName()))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "每天用了多少度",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = WaterChart.emptyHint(true),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (detail.month.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    GdLineChart(WaterChart.series(detail.month, WaterChart.monthName()))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "每个月用了多少度",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = WaterChart.emptyHint(false),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "数据由完美校园提供，本应用只做读取与显示。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Button(onClick = onPay, modifier = Modifier.fillMaxWidth()) {
                    Text("去交电费")
                }
            }
        }
    }
}

@Composable
private fun KeyLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** 金额：认不出就明说，**不拿 0 冒充余额**（那会让用户以为已经没电了）。 */
private fun yuan(v: Double?): String =
    if (v == null) "服务器没给这一项" else String.format(Locale.CHINA, "%.2f 元", v)

/** 用电量：同上。 */
private fun kwh(v: Double?): String =
    if (v == null) "服务器没给这一项" else String.format(Locale.CHINA, "%.2f 度", v)
