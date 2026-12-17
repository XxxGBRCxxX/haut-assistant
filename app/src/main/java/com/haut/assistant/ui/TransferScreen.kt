package com.haut.assistant.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.lib.QrImage
import com.haut.assistant.transfer.DownResult
import com.haut.assistant.transfer.HautPeer
import com.haut.assistant.transfer.LanAddress
import com.haut.assistant.transfer.LanDiscovery
import com.haut.assistant.transfer.PickedFile
import com.haut.assistant.transfer.SelfCheck
import com.haut.assistant.transfer.SharePick
import com.haut.assistant.transfer.TransferDown
import com.haut.assistant.transfer.TransferHttp
import com.haut.assistant.transfer.TransferServer
import com.haut.assistant.transfer.TransferText
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 顶栏标题，也是设置页那一行的名字。 */
private const val TITLE = "局域网传文件"

/** 二维码的边长（像素）。600 上下在手机上放大看也清楚，再大只是白占内存。 */
private const val QR_SIZE = 600

/** 「有没有人来取过」的刷新间隔。这个数只影响一行字，没必要更勤。 */
private const val VISIT_POLL_MS = 700L

/**
 * 「局域网传文件」：同一个 WiFi 下的两台设备互传文件。
 *
 * ## 这一页的两半
 *   - **发送**：挑一个（或者几个）文件 → 本机起一个临时的 HTTP 服务（随机端口）→
 *     屏幕上给出地址与二维码 → 另一台设备用**浏览器**就能下载。不用装这个应用、
 *     也不用两台手机都是同一个应用 —— 那是这条路上最可靠的一半。
 *   - **接收**：把另一台手机屏幕上的地址填进来 → 下载到本机的**应用下载目录**
 *     （`Android/data/com.haut.assistant/files/Download`，一个权限都不要）→ 显示进度与结果。
 *
 * ## 顺应设备隔离，不做任何穿透
 * 这个 WiFi 要是开了**设备隔离**（AP isolation），同一个 WiFi 下的两台设备就是互相连不上。
 * 这一页**不中继、不走服务器、不伪造、不绕**：连不上就连不上，页面照实说，并给一句
 * 能照做的办法（换没开隔离的 WiFi / 一台开热点另一台连它）—— 那几句在 [TransferText] 里，
 * 是这一页最要紧的部分，不是装饰。
 *
 * ## 临时服务，页面一走就关
 * 服务对象由 `remember` 建、由 `DisposableEffect` 的 `onDispose` 关（也就是离开这一页、
 * 或者整个 Activity 结束的时候）。所以**屏幕上那个地址只在人在这一页时有效** ——
 * 这一点在 [TransferText.TEMPORARY] 里写给用户看了。
 * 旋转屏幕会重建这一页，服务跟着停、端口会换一个：这是有意的，挑中的文件不跨重建活着，
 * 免得服务拿着一个已经不认我们的 `Uri` 去读。
 *
 * ## 自检说三件不同的事，不许混
 *   - `LanAddress.current()` 回答「本机有没有内网地址」；
 *   - `LanAddress.selfTest(...)` 回答「本机连得上自己刚开的端口吗」；
 *   - 接收那半边的 `LanAddress.reachable(...)` 回答「用户填的那个地址现在连得上吗」。
 * 三句原话都在 [TransferText] 里，一句都不许说成「连接失败」。
 *
 * ## 挑中的文件与名单
 * 界面这一层只知道 [PickedFile]（`Uri` + 清洗过的名字/大小）。HTTP 那一层要的
 * `ShareSource` 由 `SharePick.sourceOf` 现编 —— 它每次请求都重新读一遍当前的
 * `picked` 列表，所以「又挑了一个文件」不需要重启服务。
 *
 * @param vm 全应用唯一的 ViewModel，这里只用它的导航栈（顶栏返回箭头）。
 */
@Composable
fun TransferScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    /** 这次会话挑中的文件。只有这一处真源，服务那一层每次请求现读。 */
    var picked by remember { mutableStateOf<List<PickedFile>>(emptyList()) }

    /** 本机内网地址。进页面先读一次，每次起服务再读一次（用户可能刚连上 WiFi）。 */
    var ip by remember { mutableStateOf(LanAddress.current()) }

    // 服务对象活到这一页离开为止；两个 provider 都是「现读」——挑文件或换 IP 都不用重启它
    val server = remember {
        TransferServer(
            sourceProvider = { SharePick.sourceOf(ctx, picked) },
            bindAddressProvider = { ip }
        )
    }

    /** 服务是不是开着。它是 Compose 状态（`server.running` 不是），界面只认它。 */
    var serverOn by remember { mutableStateOf(false) }

    /** 当前端口。同样是状态：`server.port` 变了不会让界面重组。 */
    var port by remember { mutableStateOf(0) }

    /** 有没有人来取过（由下面那个循环从服务里搬过来）。 */
    var visits by remember { mutableStateOf(0) }

    /** 起服务失败时那一句；空串表示没出错。 */
    var startNote by remember { mutableStateOf("") }

    var selfCheck by remember { mutableStateOf(SelfCheck.UNKNOWN) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var qrDone by remember { mutableStateOf(false) }

    var addrInput by remember { mutableStateOf("") }
    var peers by remember { mutableStateOf<List<HautPeer>>(emptyList()) }
    var downLoading by remember { mutableStateOf(false) }
    var downKnown by remember { mutableStateOf(false) }
    var downPercent by remember { mutableStateOf(0f) }
    var downState by remember { mutableStateOf("") }
    var downBad by remember { mutableStateOf(false) }

    /** 关掉服务，并把界面上那几个跟服务走的状态一起清掉。 */
    val stopServer: () -> Unit = {
        server.stop()
        serverOn = false
        port = 0
        visits = 0
        selfCheck = SelfCheck.UNKNOWN
    }

    /**
     * 起服务：先现读一次本机地址，再绑端口，最后**在 IO 上**做一次自检
     * （自检是一次真的 TCP 连接，不能摆主线程上）。
     */
    val startServer: () -> Unit = {
        val host = LanAddress.current()
        ip = host
        val bound = server.start()
        if (bound == null) {
            serverOn = false
            port = 0
            startNote = TransferText.START_FAILED
            selfCheck = if (host == null) SelfCheck.NO_IP else SelfCheck.FAILED
        } else {
            serverOn = true
            port = bound
            startNote = ""
            selfCheck = SelfCheck.UNKNOWN
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    if (host == null) false else LanAddress.selfTest(host, bound)
                }
                selfCheck = when {
                    host == null -> SelfCheck.NO_IP
                    ok -> SelfCheck.OK
                    else -> SelfCheck.FAILED
                }
            }
        }
    }

    /**
     * 挑文件。**多挑几个是加进名单**，不是替换 —— 一次会话分享几个文件是常见的事，
     * 而每一次都要重新起服务的话，地址会变、对方刚抄下的地址就作废了。
     * 让系统选择器只给一次读授权（**不调 takePersistableUriPermission**）：这一页是临时的。
     */
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        picked = picked + PickedFile(uri, SharePick.describe(ctx, uri))
        if (!serverOn) startServer()
    }

    /** 把一个文件移出名单；移空了就把服务关掉（没有文件可分享，开着只是白占端口）。 */
    val removeAt: (Int) -> Unit = { index ->
        val list = picked.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            picked = list
        }
        if (picked.isEmpty()) stopServer()
    }

    // 页面离开（或者 Activity 结束）就把服务关掉 —— 「临时」这两个字就落在这一处
    DisposableEffect(Unit) {
        LanDiscovery.start(ctx) { server.port }
        onDispose {
            LanDiscovery.stop()
            server.stop()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            peers = LanDiscovery.currentPeers()
            delay(1000L)
        }
    }

    // 「有没有人来取过」这事只有服务知道，界面按秒去搬一次。
    // 搬而不是让服务线程直接改 Compose 状态：跨线程写状态虽然被允许，但这一行的实时性
    // 一点都不值当，读一次最省心。
    LaunchedEffect(serverOn) {
        if (!serverOn) {
            visits = 0
            return@LaunchedEffect
        }
        while (true) {
            visits = server.visits
            delay(VISIT_POLL_MS)
        }
    }

    val url = TransferText.addressUrl(ip, port)

    // 画二维码。zxing 那一步是纯 CPU，挪到 Default 上去，别卡住这一帧。
    LaunchedEffect(url) {
        qrDone = false
        val payload = TransferText.qrPayload(url)
        qr = if (payload == null) null else withContext(Dispatchers.Default) { QrImage.bitmap(payload, QR_SIZE) }
        qrDone = true
    }

    GdBackPage(nav = vm.nav, title = TITLE) { inner ->
        com.haut.assistant.ui.common.PageScrollHost("局域网传文件") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = TransferText.INTRO,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )

                // ------------------------------------------------------------ 发送
                GdSection("发送")
                Text(
                    text = TransferText.SEND_HINT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { pickFile.launch(arrayOf("*/*")) }) { Text("挑一个文件") }
                    // 「停止」原来藏在列表下面，要滚到才有；跟主按钮并排，随时能停
                    if (serverOn) {
                        OutlinedButton(onClick = { stopServer() }) { Text("停止") }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = TransferText.MORE_PICK_HINT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(4.dp))
                if (picked.isEmpty()) {
                    GdInfoCard {
                        Text(
                            text = TransferText.NOTHING_PICKED,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    GdInfoCard {
                        Text(
                            text = TransferText.LIST_HINT,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        for ((index, item) in picked.withIndex()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = item.entry.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = TransferText.sizeText(item.entry.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { removeAt(index) }) { Text("移出") }
                            }
                        }
                    }
                }

                if (startNote.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = startNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (serverOn) {
                    // -------------------------------------------------------- 地址与二维码
                    GdSection("另一台设备怎么打开")
                    GdInfoCard {
                        if (url == null) {
                            Text(TransferText.NO_IP, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text(
                                text = TransferText.SAME_LAN,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            // 地址是给人抄、给人念的，所以让它能选、能复制
                            SelectionContainer {
                                Text(
                                    text = url,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            val bmp = qr
                            if (bmp != null) {
                                // 二维码永远是黑码白底：直接贴在主题色卡上，深色模式下会糊成一片。
                                // 所以固定套一层白底圆角，外面再居中。
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "二维码，另一台设备的相机扫它可以打开这个地址",
                                        modifier = Modifier
                                            .size(200.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color.White)
                                            .padding(10.dp)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = TransferText.QR_NOTE,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (qrDone) {
                                // 画不出来就照实说，并把「照样能用」那句话接上（地址就在上面）
                                Text(
                                    text = TransferText.QR_FAILED,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = TransferText.ipLine(ip),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // -------------------------------------------------------- 三句实话
                    GdSection("一直没人来取的时候看这里")
                    GdInfoCard {
                        Text(text = TransferText.visitorNote(visits), style = MaterialTheme.typography.bodyMedium)
                        if (visits == 0) {
                            // 一台设备都没来过 —— 先把最可能的那件事说清楚，并给出能照做的办法
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = TransferText.ISOLATION,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = TransferText.selfCheckNote(selfCheck),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = TransferText.TEMPORARY,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // ------------------------------------------------------------ 接收
                GdSection("附近的 HAUT 用户")
                GdInfoCard {
                    if (peers.isEmpty()) {
                        Text(
                            text = "正在扫描同一局域网里的 HAUT 用户…请两台设备连着同一个 Wi-Fi。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        peers.forEach { peer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = peer.port > 0) {
                                        addrInput = "http://${peer.host}:${peer.port}"
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "学号尾号 ${peer.tail}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (peer.port > 0) "点击填入地址" else "暂未共享文件",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "只会显示同一 Wi-Fi 下已打开 HAUT 的设备，不显示完整学号与姓名。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                GdSection("接收")
                Text(
                    text = TransferText.RECEIVE_HINT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = addrInput,
                    onValueChange = { addrInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("另一台设备上的地址") },
                    singleLine = true
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = TransferText.RECEIVE_SCOPE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = addrInput.isNotBlank() && !downLoading,
                    onClick = {
                        val raw = addrInput.trim()
                        downLoading = true
                        downBad = false
                        downKnown = false
                        downPercent = 0f
                        downState = TransferText.connecting(raw)
                        scope.launch {
                            // 先探一次对端：探不通时把「多半是设备隔离」那句话记下来，
                            // 真下不成时拿它当解释。探得到就什么都不说 —— 一句话都不许提前冤枉这个 WiFi。
                            val parsed = TransferHttp.parseUrl(raw)
                            val remote = (parsed as? TransferHttp.UrlCheck.Ok)?.remote
                            val probeNote = if (remote == null) {
                                ""
                            } else {
                                val ok = withContext(Dispatchers.IO) {
                                    LanAddress.reachable(remote.host, remote.port)
                                }
                                if (ok) "" else TransferText.unreachableNote(remote.host)
                            }
                            val result = TransferDown.download(ctx, raw) { done, total ->
                                // 这个回调在 IO 线程上，且已经被节流到大约每 200 毫秒一次；
                                // 挪回主线程再改状态，省得在两套线程规则之间打算盘。
                                scope.launch {
                                    downKnown = total > 0L
                                    if (total > 0L) downPercent = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    downState = TransferText.progress(done, total)
                                }
                            }
                            downLoading = false
                            when (result) {
                                is DownResult.Ok -> {
                                    downBad = false
                                    downState = TransferText.saved(result.file.absolutePath, result.size)
                                }
                                is DownResult.Bad -> {
                                    downBad = true
                                    downState = if (probeNote.isEmpty()) result.note else probeNote
                                }
                            }
                        }
                    }
                ) {
                    Text("下载")
                }
                if (downLoading) {
                    Spacer(Modifier.height(10.dp))
                    if (downKnown) {
                        LinearProgressIndicator(progress = { downPercent }, modifier = Modifier.fillMaxWidth())
                    } else {
                        // 对面没说文件多大：走不确定进度条，**不假装知道百分比**
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                if (downState.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = downState,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (downBad) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = TransferText.SAVE_DIR_NOTE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(32.dp))
        }
        }
    }
}
