package com.haut.assistant.ui

import androidx.compose.material.icons.filled.LocalLaundryService
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import com.haut.assistant.ui.common.GdSubBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.PangguaiApi
import com.haut.assistant.util.Locate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AssistChip
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 胖乖生活：查设备状态（洗衣 / 烘干 / 淋浴 / 吹风 / 充电 / 饮水 / 洗鞋）。
 *
 * ## 协议是哪来的（2026-10-22）
 *
 * 模拟器只有 x86_64 镜像，而胖乖和 Reqable 都只带 arm64 的 so，装不上，
 * 所以改从**官方 H5** 挖：`h5.qiekj.com/js/app.c87425ed.js` 里写着完整的接口调用。
 *
 * ```
 * $post("common/sms/sendCode", { phone, template: "reg" })         发验证码
 * $post("user/reg", { channel, phone, verify, code })  → { token } 登录
 * $post("machine/detail", { machineId })                           设备详情
 * $get ("machine/function/list", { machineId })                     功能与价格
 * $post("goods/normal/details", { goodsId })                        商品详情（带 shopId）
 * ```
 *
 * ## 只查不操作
 *
 * 只调上面这几条**读**接口。`machine/water/unlock`、`goods/shower/unlock` 这些
 * 开锁接口在本页一个调用点都没有 —— 用户要的是查状态，不是遥控。
 *
 * ## 两个已知限制，界面上照实说
 *
 * 1. **登录只能验证码**：官方 H5 没有密码登录入口，只有 `user/reg`（手机号 + 短信码）。
 * 2. **查设备要有设备编号**：`machine/detail` 收的是 `machineId`（扫机器上的码得到）。
 *    截图里那种「按店铺列出全部设备」在 App 里叫店铺详情页，用的接口不在这份 JS 里，
 *    所以这一页现在只能查单台。
 */
/**
 * 胖乖 token 在 [com.haut.assistant.data.crypto.CredentialVault] 里的 key。
 *
 * **不是 Prefs 的 key** —— 凭据不进 `gongda_prefs`，那条线在 `Prefs.kt` 头注里写死了。
 */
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

/**
 * `machineTypeId` → 中文名。**实测出来的直接映射**：
 *
 *     mt=00 → B01公寓N号机    → 洗衣机
 *     mt=01 → B01洗鞋机       → 洗鞋机
 *     mt=02 → B03烘干机       → 烘干机
 *     mt=03 → B01栋1楼南      → 吹风机
 *     mt=04 → 博士公寓21楼热水 → 热水/淋浴
 */
private val MACHINE_TYPE_NAMES = mapOf(
    "00" to "洗衣机",
    "01" to "洗鞋机",
    "02" to "烘干机",
    "03" to "吹风机",
    "04" to "热水/淋浴",
)


/** 胖乖页三格的下标。顺序必须与 [PG_SUB_TITLES] 一一对应。 */
private const val PG_SUB_LOGIN = 0
private const val PG_SUB_SHOPS = 1
private const val PG_SUB_DEVICES = 2

/** 三格的标题。 */
private val PG_SUB_TITLES = listOf("登录", "店铺", "设备")

/** 与 [PG_SUB_TITLES] 同序的图标。 */
private val PG_SUB_ICONS = listOf(
    Icons.Filled.Lock,
    Icons.Filled.Place,
    Icons.Filled.LocalLaundryService,
)

@Composable
fun PangguaiScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { PangguaiApi() }

    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var machineId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(0) }

    /**
     * 倒计时。
     *
     * 以前只有 `countdown = 60` 这一处赋值，**没有任何地方减** ——
     * 发过一次码之后按钮就永远停在「60s 后重发」且点不动。
     *
     * 写法用 `LaunchedEffect(countdown)`：每次 value 变就重启这个协程，
     * 等一秒减一，减到 0 自然停下。页面离开时协程跟着取消，不留后台定时器。
     */
    androidx.compose.runtime.LaunchedEffect(countdown) {
        if (countdown > 0) {
            kotlinx.coroutines.delay(1000)
            countdown -= 1
        }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    var account by remember { mutableStateOf<PangguaiApi.Account?>(null) }

    // ── 用 token 登录 ──
    //
    // token 等同密码，**走 CredentialVault（AndroidKeyStore 加密）**，
    // 不进 Prefs —— 那条线在 Prefs.kt 的头注里写死了。
    var tokenInput by remember { mutableStateOf("") }

    // ── 页内三格 ──
    // 这一页原来是一整条长页（登录 → 查单台 → 附近店铺 → 设备信息），
    // 现在分成三格，每格只做一件事：
    //   0 登录：token / 验证码 / 当前状态
    //   1 店铺：选校区 + 附近店铺列表（点进店）
    //   2 设备：点进某家店之后的设备列表（分类 / 区域 / 翻页）
    var subTab by rememberSaveable { mutableIntStateOf(PG_SUB_LOGIN) }


    // ── 店铺 → 设备浏览 ──
    // shops 是附近店铺列表（点得进去）；openShop 非空时整页换成设备页
    var shops by remember { mutableStateOf<List<ShopItem>>(emptyList()) }
    var openShop by remember { mutableStateOf<ShopItem?>(null) }
    var devGroups by remember { mutableStateOf<Map<String, List<TabDevice>>>(emptyMap()) }
    var devBusy by remember { mutableStateOf(false) }

    // 进页面先看 Vault 里有没有：有就直接当已登录
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (account == null) {
            val saved = runCatching {
                com.haut.assistant.data.crypto.CredentialVault.load(ctx, KEY_PG_TOKEN)
            }.getOrNull().orEmpty()
            if (saved.length == 32) {
                account = PangguaiApi.Account(token = saved, account = "")
                notice = "已用上次保存的 token 登录（不用再收短信）。"
            }
        }
    }
    var detail by remember { mutableStateOf("") }
    // 附近店铺要经纬度。默认是莲花街校区，可以切成嵩山路或直接读本机位置
    var lat by remember { mutableStateOf(Locate.LIANHUAJIE.lat) }
    var lng by remember { mutableStateOf(Locate.LIANHUAJIE.lng) }
    var campusName by remember { mutableStateOf(Locate.LIANHUAJIE.name) }

    // 定位权限请求：批下来就地读一次
    val askLocate = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            val p2 = Locate.lastKnown(ctx)
            if (p2 != null) {
                lat = Locate.fmt(p2.first)
                lng = Locate.fmt(p2.second)
                campusName = "当前位置"
                notice = "已读到本机位置：" + lat + ", " + lng
            } else {
                notice = "有权限但读不到位置（模拟器常见）。先开一下系统的定位开关，或者用手填坐标。"
            }
        } else {
            notice = "没给定位权限，就用预设的校区坐标。"
        }
    }

    /** 切到某个预设校区。 */
    fun useCampus(c: Locate.Campus) {
        lat = c.lat
        lng = c.lng
        campusName = c.name
    }

    /** 读本机真实位置。没权限就先申请。 */
    fun useMyLocation() {
        if (Locate.hasPermission(ctx)) {
            val p2 = Locate.lastKnown(ctx)
            if (p2 != null) {
                lat = Locate.fmt(p2.first)
                lng = Locate.fmt(p2.second)
                campusName = "当前位置"
                notice = "已读到本机位置：" + lat + ", " + lng
            } else {
                notice = "有权限但系统里还没有已知位置。到室外等一会儿，或者手填坐标。"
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

    /** 发验证码。成功后本地点个 60 秒倒计时，免得连点。 */
    fun doSendCode() {
        if (busy) return
        val p = phone.trim()
        if (p.length != 11) {
            notice = "手机号要 11 位。"
            return
        }
        busy = true
        notice = "正在发送验证码…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.sendCode(p) }
            busy = false
            when (r) {
                is NetResult.Ok -> {
                    countdown = 60
                    // 把打码后的号码念回去，让用户确认发到哪个号上了
                    val masked = if (p.length == 11) p.take(3) + "****" + p.takeLast(4) else p
                    notice = "验证码已发到 " + masked + "，60 秒内可以再要一次。"
                }
                is NetResult.NeedLogin -> notice = r.hint
                is NetResult.Rejected -> {
                    notice = com.haut.assistant.net.api.PangguaiApi.explainCode(r.code, r.message, forLogin = false)
                    // 2002 = 今日发码次数用完。2026-10-28 的网络日志里，用户在 2002 之后又点了两次
                    // （#14 → #15 还去注册 → #16 又发码），每次都白打一趟服务器。
                    // 这里把按钮按住一小时（本地冷却），免得更频繁地去撞上限。
                    if (r.code == 2002) countdown = 3600
                }
                is NetResult.Failed -> notice = r.message
            }
        }
    }

    /** 验证码登录。 */
    fun doLogin() {
        if (busy) return
        val p = phone.trim()
        val c = code.trim()
        if (p.length != 11 || c.isBlank()) {
            notice = "手机号和验证码都要填。"
            return
        }
        busy = true
        notice = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.loginByCode(p, c) }
            busy = false
            when (r) {
                is NetResult.Ok -> {
                    account = r.data
                    code = ""
                    notice = "登录成功。填设备编号就能查状态了。"
                }
                is NetResult.NeedLogin -> notice = r.hint
                is NetResult.Rejected -> notice = r.message
                is NetResult.Failed -> notice = r.message
            }
        }
    }

    /**
     * 查附近店铺。**真流量确认的接口**（`shop/nearbyList`）。
     *
     * 设备地图页就是靠它列出「99公寓 1.5km 4台可用」那些。
     * 参数是经纬度（推断），所以界面上让用户能改。
     */
    fun doNearby() {
        val acc = account ?: run { notice = "先登录。" ; return }
        if (busy) return
        busy = true
        notice = null
        detail = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { api.nearbyShops(acc.token, lat.trim(), lng.trim()) }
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
                        val sid = o.optString("id")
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
                    notice = if (list.isEmpty()) {
                        "接口通了，但没解析出店铺。"
                    } else {
                        "查到 ${list.size} 家店，点一下看设备。"
                    }
                }
                is NetResult.NeedLogin -> { account = null; notice = r.hint }
                is NetResult.Rejected -> notice = r.message
                is NetResult.Failed -> notice = r.message
            }
        }
    }

    // 切到「店铺」格时**自动查一次**（前提：已登录 + 还没查过）
    //
    // 不这么做的话，用户切过来看到的是一片空白 —— 只有一个「点一家店」的标签，
    // 下面什么都没有。他得自己意识到「要先点上面那个查附近店铺」才行，
    // 而那个按钮原来在「登录」格里（现在挪过来了，但自动查还是更省事）。
    androidx.compose.runtime.LaunchedEffect(subTab, account) {
        if (subTab == PG_SUB_SHOPS && shops.isEmpty() && account != null && !busy) {
            doNearby()
        }
    }

    /** 点进一家店：把 00–06 全试一遍，汇总成「分类 → 设备」。 */
    fun openShopAndLoad(s: ShopItem) {
        val acc = account ?: run { notice = "先登录。"; subTab = PG_SUB_LOGIN; return }
        if (devBusy) return
        // 点了店就切到「设备」格，省得用户再点一次
        subTab = PG_SUB_DEVICES
        openShop = s
        devGroups = emptyMap()
        devBusy = true
        scope.launch {
            val grouped = LinkedHashMap<String, MutableList<TabDevice>>()
            withContext(Dispatchers.IO) {
                for (idx in 0..6) {
                    val mt = "%02d".format(idx)
                    val r = api.nearMachines(
                        token = acc.token,
                        shopId = s.id,
                        machineTypeId = mt,
                        goodsPage = 1,
                        pageSize = 200,
                    )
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
                                name = nm,
                                state = deviceStateText(st, o.optString("endUseTimeValue")),
                                free = st == 10,
                            )
                        )
                    }
                }
            }
            devGroups = grouped
            devBusy = false
            if (grouped.isEmpty()) {
                notice = "这家店现在没有在线设备。"
            }
        }
    }

    /** 查设备：先拿详情，再拿功能列表（价格与模式）。 */
    fun doQuery() {
        val acc = account ?: run {
            notice = "先登录。"
            return
        }
        val id = machineId.trim()
        if (id.isBlank()) {
            notice = "先填设备编号（扫机器上的码得到）。"
            return
        }
        if (busy) return
        busy = true
        notice = null
        detail = ""
        scope.launch {
            val r1 = withContext(Dispatchers.IO) { api.machineDetail(acc.token, id) }
            when (r1) {
                is NetResult.Ok -> {
                    val sb = StringBuilder()
                    sb.append("设备详情：\n").append(r1.data.toString(2).take(800))
                    val r2 = withContext(Dispatchers.IO) { api.machineFunctions(acc.token, id) }
                    if (r2 is NetResult.Ok) {
                        sb.append("\n\n功能与价格：\n").append(r2.data.toString(2).take(1200))
                    } else {
                        sb.append("\n\n功能列表没取到：").append(r2.message())
                    }
                    detail = sb.toString()
                    busy = false
                }
                is NetResult.NeedLogin -> {
                    busy = false
                    account = null
                    notice = r1.hint
                }
                is NetResult.Rejected -> {
                    busy = false
                    notice = r1.message
                }
                is NetResult.Failed -> {
                    busy = false
                    notice = r1.message
                }
            }
        }
    }

    // ── 设备页（点进某家店之后）──
    val opened = openShop
    if (opened != null) {
        GdPage(title = opened.name.ifBlank { "店铺详情" },
               onBack = { openShop = null; subTab = PG_SUB_SHOPS }) { inner ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(inner)
                    .padding(top = 8.dp)
            ) {
                if (devBusy) {
                    Text(
                        "正在拉设备…",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                } else if (devGroups.isEmpty()) {
                    Text(
                        "这家店现在没有在线设备。",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    val distTxt = if (opened.distance >= 1000)
                        "距您 %.2fkm".format(opened.distance / 1000.0)
                    else "距您 %.0fm".format(opened.distance)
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

    GdPage(title = "胖乖生活 · " + PG_SUB_TITLES.getOrElse(subTab) { "登录" }, onBack = onBack) { inner ->
        Column(modifier = Modifier.fillMaxWidth().padding(inner)) {
            // 空出来提醒我（2026-12-08）：只盯一台设备，空出来提醒一次。
            // 放在滚动区外面，滚到哪儿都看得见开关。
            PangguaiFreeBar(
                machineIdFromPage = machineId,
                nameFromPage = "",
                hasToken = account != null || com.haut.assistant.pangguai.FreeWatch.token(ctx).isNotBlank()
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                when (subTab) {
                    PG_SUB_LOGIN -> {
                GdSection("登录（只能验证码）")
                val acc = account
                if (acc == null) {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it.filter { c -> c.isDigit() }.take(11) },
                        label = { Text("手机号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { doSendCode() }, enabled = !busy && countdown == 0) {
                            Text(
                                when {
                                    busy -> "正在发送…"
                                    countdown > 0 -> countdown.toString() + "s 后可重发"
                                    else -> "发验证码"
                                }
                            )
                        }
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.height(20.dp).padding(top = 2.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c.isDigit() }.take(8) },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    // ── 用 token 登录（跳过短信）──
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "或者直接贴 token（32 位，抓包得到的那个）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it.trim().take(64) },
                    label = { Text("胖乖 token") },
                    placeholder = { Text("32 位十六进制") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        val tk = tokenInput.trim().lowercase()
                        if (!tk.matches(Regex("[0-9a-f]{32}"))) {
                            notice = "token 是 32 位十六进制（0-9 a-f），现在这个是 ${tk.length} 位。"
                        } else {
                            runCatching {
                                com.haut.assistant.data.crypto.CredentialVault.save(ctx, KEY_PG_TOKEN, tk)
                            }
                            account = PangguaiApi.Account(token = tk, account = "")
                            tokenInput = ""
                            notice = "用 token 登上了。token 已加密存在本机，下次进这一页不用再填。"
                            subTab = PG_SUB_SHOPS
                        }
                    },
                    enabled = !busy
                ) { Text("用这个 token") }

                Spacer(Modifier.height(12.dp))
                Button(onClick = { doLogin() }, enabled = !busy) {
                        Text(if (busy) "正在登录…" else "登录")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "官方 H5 没有密码登录入口，只有手机号 + 短信验证码这条（接口 user/reg）。" +
                            "token 只存本机。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "已登录：" + maskPhone(acc.account),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                    account = null; detail = ""; notice = null
                    // 退出就把 Vault 里那条删掉 —— 不然下次进来又自动登上了
                    runCatching {
                        com.haut.assistant.data.crypto.CredentialVault.delete(ctx, KEY_PG_TOKEN)
                    }
                    notice = "已退出，token 也从本机删掉了。"
                }) {
                        Text("退出")
                    }
                }

                Spacer(Modifier.height(8.dp))
                GdSection("查设备（只查，不开锁）")
                OutlinedTextField(
                    value = machineId,
                    onValueChange = { machineId = it.trim().take(48) },
                    label = { Text("设备编号（扫机器上的码得到）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { doQuery() }, enabled = !busy && account != null) {
                        Text(if (busy) "正在查…" else "查状态")
                    }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(20.dp).padding(top = 2.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                    }

                    PG_SUB_SHOPS -> {
                        GdSection("附近店铺")

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "位置：" + campusName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in Locate.ALL) {
                        AssistChip(
                            onClick = { useCampus(c) },
                            label = { Text(c.name.replace("校区", "")) }
                        )
                    }
                    AssistChip(
                        onClick = { useMyLocation() },
                        label = { Text("当前位置") }
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = lat,
                        onValueChange = { lat = it.trim().take(12) },
                        label = { Text("纬度") },
                        singleLine = true,
                        modifier = Modifier.width(120.dp)
                    )
                    OutlinedTextField(
                        value = lng,
                        onValueChange = { lng = it.trim().take(12) },
                        label = { Text("经度") },
                        singleLine = true,
                        modifier = Modifier.width(120.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = { doNearby() }, enabled = !busy && account != null) {
                    Text(if (busy) "正在查…" else "查附近店铺")
                }
                Spacer(Modifier.height(8.dp))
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


                    Spacer(Modifier.height(10.dp))
                    GdSection("点一家店")
                        if (shops.isEmpty()) {
                            Text(
                                "还没查店铺。上面点「查附近店铺」，或者先选个校区。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    for (s in shops.take(20)) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clickable { openShopAndLoad(s) }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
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
                }

                    else -> {
                        // 「设备」格：点进店之后整页会被 ShopDevicesPane 替换，
                        // 所以这里只在「还没选店」时出现
                        Spacer(Modifier.height(24.dp))
                        Text(
                            "还没选店。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "去「店铺」那一格点一家店，这里就会显示它的设备。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { subTab = PG_SUB_SHOPS }) {
                            Text("去选店")
                        }
                    }
                }
            }

            androidx.compose.material3.HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant
            )
            GdSubBar(
                titles = PG_SUB_TITLES,
                icons = PG_SUB_ICONS,
                selected = subTab,
                onPick = { subTab = it },
            )
        }
    }
}

/** 手机号打码：只留前 3 后 2。 */
private fun maskPhone(p: String): String {
    val t = p.trim()
    if (t.length <= 5) return t
    return t.take(3) + "*".repeat(t.length - 5) + t.takeLast(2)


}
