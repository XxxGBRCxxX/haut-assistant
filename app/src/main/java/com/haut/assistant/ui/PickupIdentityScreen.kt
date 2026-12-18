package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.express.TaobaoPickupApi
import com.haut.assistant.lib.QrImage
import com.haut.assistant.ui.common.GdBackPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 合并各淘宝域名下 WebView 的 Cookie；只用于本次请求，不落盘。 */
private fun taobaoCookie(): String {
    val cm = CookieManager.getInstance()
    val map = LinkedHashMap<String, String>()
    listOf(
        "https://www.taobao.com", "https://h5api.m.taobao.com",
        "https://market.m.taobao.com", "https://m.taobao.com",
        "https://login.taobao.com"
    ).forEach { url ->
        cm.getCookie(url).orEmpty().split(';').forEach { part ->
            val i = part.indexOf('=')
            if (i > 0) map[part.substring(0, i).trim()] = part.substring(i + 1).trim()
        }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

/**
 * 菜鸟身份码 + 驿站取件码：先在内嵌网页登录淘宝，再由用户点按钮只读拉取。
 * 不采集淘宝账号密码，Cookie 只在内存中用于本次请求。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PickupIdentityScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 已有淘宝登录 Cookie 时直接收起登录页，避免每次进来都先看到网页。
    var showWeb by remember { mutableStateOf(!taobaoCookie().contains("cookie2=")) }
    var busy by remember { mutableStateOf(false) }
    var identity by remember { mutableStateOf<TaobaoPickupApi.Identity?>(null) }
    var parcels by remember { mutableStateOf<List<TaobaoPickupApi.Parcel>?>(null) }
    var note by remember { mutableStateOf("") }
    var bigImage by remember { mutableStateOf<Bitmap?>(null) }
    var bigText by remember { mutableStateOf("") }
    var bigCaption by remember { mutableStateOf("") }

    GdBackPage(nav = vm.nav, title = "菜鸟身份码 / 取件码") { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("在下面登录淘宝后，点「读取身份码和取件码」。身份码用于驿站扫码出库，取件码显示在下方。", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { showWeb = !showWeb }) { Text(if (showWeb) "收起登录页" else "显示登录页") }
                    Button(onClick = {
                        if (busy) return@Button
                        val cookie = taobaoCookie()
                        if (cookie.isBlank() || !cookie.contains("cookie2=")) {
                            note = "还没读到淘宝登录状态，请先在上方网页里完成登录。"
                            return@Button
                        }
                        busy = true; note = ""; showWeb = false
                        scope.launch {
                            val id = withContext(Dispatchers.IO) { TaobaoPickupApi.fetchIdentity(cookie) }
                            if (id.isSuccess) identity = id.getOrNull()
                            val list = withContext(Dispatchers.IO) { TaobaoPickupApi.fetchParcels(cookie) }
                            if (list.isSuccess) parcels = list.getOrNull()
                            val bad = id.exceptionOrNull()?.message ?: list.exceptionOrNull()?.message
                            note = bad ?: if (identity == null) "没有拿到身份码" else ""
                            busy = false
                        }
                    }) { Text(if (busy) "读取中…" else "读取身份码和取件码") }
                }
            }
            if (note.isNotBlank()) item { Text(note, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            if (busy) item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            if (showWeb) item {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(430.dp).clip(RoundedCornerShape(16.dp)),
                    factory = { c ->
                        val web = WebView(c)
                        web.settings.apply {
                            javaScriptEnabled = true; domStorageEnabled = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true); setAcceptThirdPartyCookies(web, true)
                        }
                        web.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                super.onPageFinished(view, url)
                                // 淘宝登录成功后 Cookie 才出现 cookie2；网页停留或跳转都能触发这里。
                                if (taobaoCookie().contains("cookie2=")) {
                                    view.post {
                                        if (showWeb) {
                                            showWeb = false
                                            note = "检测到淘宝登录，已自动收起登录页。现在可以读取身份码和取件码。"
                                        }
                                    }
                                }
                            }
                        }
                        web.webChromeClient = WebChromeClient()
                        web.loadUrl("https://login.taobao.com/member/login.jhtml?redirectURL=https%3A%2F%2Fwww.taobao.com%2F")
                        web
                    }
                )
            }
            identity?.let { id ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("菜鸟驿站身份码", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val bmp: Bitmap? = remember(id.code) { QrImage.bitmap(id.code, 720) }
                            if (bmp != null) Image(
                                bmp.asImageBitmap(),
                                contentDescription = "身份码二维码，点击查看大图",
                                modifier = Modifier.size(220.dp).clickable {
                                    bigImage = bmp; bigText = ""; bigCaption = "菜鸟驿站身份码"
                                }
                            )
                            Text(
                                id.code,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    bigImage = null; bigText = id.code; bigCaption = "菜鸟驿站身份码"
                                }
                            )
                            if (id.name.isNotBlank()) Text("${id.name}  ${id.phone}")
                            Text("二维码会变化；到驿站后重新读取一次，点开大图给工作人员扫。", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            val list = parcels
            if (list != null) {
                if (list.isEmpty()) item { Text("没有查到待取件记录。若刚下单或刚到站，稍后再试。") }
                items(list.size) { i ->
                    val p = list[i]
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.station, style = MaterialTheme.typography.titleSmall)
                            Text("运单 ${p.waybill}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (p.code.isBlank()) "暂无取件码" else "取件码 ${p.code}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable(enabled = p.code.isNotBlank()) {
                                    bigImage = null; bigText = p.code; bigCaption = p.station.ifBlank { "取件码" }
                                }
                            )
                            if (p.picked) Text("已出库", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (parcels == null && identity != null) item { Text("列表这次没读到，可能是接口变了。", style = MaterialTheme.typography.bodySmall) }
            item { Text("数据来自淘宝/菜鸟公开的只读查询接口，仅显示在你本机。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 16.dp)) }
        }
        if (bigImage != null || bigText.isNotBlank()) {
            Dialog(onDismissRequest = { bigImage = null; bigText = ""; bigCaption = "" }) {
                Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 8.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (bigCaption.isNotBlank()) Text(bigCaption, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        bigImage?.let { bmp ->
                            Image(
                                bmp.asImageBitmap(),
                                contentDescription = "身份码大图",
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                            )
                        }
                        if (bigText.isNotBlank()) Text(
                            bigText,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                        )
                        TextButton(onClick = { bigImage = null; bigText = ""; bigCaption = "" }) { Text("关闭") }
                    }
                }
            }
        }
    }
}
