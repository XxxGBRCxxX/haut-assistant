package com.haut.assistant.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.LocalLaundryService
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdBackPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 顶栏标题，也是这一页在别人嘴里叫什么。 */
private const val TITLE = "学校常用软件"

/** 一行两张卡。清单里的软件都是两三个字的短名字，两张一行最稳。 */
private const val COLUMNS = 2

/** 格子之间的间距：横竖都是它。 */
private val GAP = 10.dp

/**
 * 「学校常用软件」：学校那几个要用的软件，一行两张摆开，点一下就打开。
 *
 * ## 这是二级页
 * 骨架用 [GdBackPage]（不是一级 Tab 那种 `GdPage`）：顶栏是品牌渐变加一个返回箭头。
 *
 * ## 每行两张、正方形
 * `LazyVerticalGrid(GridCells.Fixed(2))`，每格 `Modifier.aspectRatio(1f)` —— 两列等宽，
 * 格子高等于宽，所以是正方形。圆角交给 Material3 的 `Card`（默认 `Shapes.medium` 就是 12dp，
 * 主题没有覆盖过 shapes），与本工程其它卡片一致；卡里竖排：图标、软件名、一行说明。
 *
 * ## 点一下发生什么（三步退让）
 * ① 本机装了 → `getLaunchIntentForPackage` 拿到启动意图就 `startActivity`；
 * ② 没装 → 应用商店深链 `market://details?id=<包名>`；
 * ③ 连商店都没有 → 网页兜底（[SchoolAppsText.webUri]）。
 *
 * 三步都用 `runCatching` 兜住 —— 不只是 `ActivityNotFoundException`：商店与浏览器这类
 * 外部应用抛的不止一种（`SecurityException` 也见过），任何一种都不该把这一页崩掉。
 * 三条路全失败时在页面上写一句人话（[SchoolAppsText.openFailed]），**不假装打开了**。
 * 本工程从头到尾没有用过 `Toast` 与 `Snackbar`，所以这里照既有做法用页面内的状态文字
 * （`ui/AboutScreen.kt` 里那个 `shareError` 是同一套）。
 *
 * ## 「充话费」那一张：打开哪一家要看运营商
 * 它是整页唯一没有固定包名的卡。打开哪一家的手机营业厅，得先知道本机是哪一家：
 * [readCarrier] 读 SIM 卡与当前网络报出来的名字，交给纯逻辑 [SchoolAppsText.carrierOf] 认。
 * 认出来了，卡上的名字就写成「充话费（联通）」这类，点下去走与其它卡一样的三步退让；
 * **认不出来就绝不挑一家冒充** —— 名字还只是「充话费」，说明那行如实写认不出、
 * 点下去是去商店里**搜**「手机营业厅」（[openPhoneBill] 那一段，连本机已经装着的
 * 营业厅也不会去打开：那时我们不知道它是哪一家的）。
 *
 * ## 本机装没装是怎么知道的
 * 判定走 [installedPackage]：逐个候选包名问 `getLaunchIntentForPackage` 与 `getPackageInfo`。
 * 查完之前状态是 `null`，卡片这时只说这个软件是干什么用的，**不对本机下结论**
 * （见 [SchoolAppsText.subtitle] 的 `null` 那一条）；充话费那张连运营商都还没读出来时也一样。
 *
 * 包可见性这一关已经处理过了：`AndroidManifest.xml` 里有一段 `<queries>`，
 * 把 [SchoolAppsText.apps] 里每个候选包名都列了一行 `<package android:name=…/>`，
 * 另外声明了 `VIEW` 加 `market` 这一条意图（去应用商店那一步也要能看见商店）。
 * **以后往清单里加软件，两处要一起加**（[SchoolAppsText.apps] 里加一条、`<queries>` 里加一行），
 * 少加后者的话 Android 11（API 30）起会看不见那个包，界面就会把一个装了的软件画成没装。
 *
 * @param vm 全应用唯一的 ViewModel，这里只用它的导航栈。
 */
@Composable
fun SchoolAppsScreen(vm: RootViewModel) {
    val ctx = LocalContext.current

    // 本机查到的那些软件标识（不含充话费那张，它单独看运营商）。null＝还没查完。
    var installedKeys by remember { mutableStateOf<Set<String>?>(null) }

    // 认出来的运营商。null＝还没读出来（不是「认不出」—— 认不出是 Carrier.UNKNOWN）。
    var carrier by remember { mutableStateOf<Carrier?>(null) }

    // 上面认出来的那一家的手机营业厅，本机装了没。只有认出来了才有意义。
    var phoneBillInstalled by remember { mutableStateOf(false) }

    // 上一步失败要说给用户听的那句话；空串＝没出过错。
    var message by remember { mutableStateOf("") }

    // 查包要过 PackageManager（十几个软件二十几个包名），读运营商也是问系统，都挪到 IO 上。
    LaunchedEffect(Unit) {
        val pm = ctx.packageManager
        val scanned = withContext(Dispatchers.IO) {
            val found = readCarrier(ctx)
            val keys = SchoolAppsText.apps
                .filter { it.key != SchoolAppsText.KEY_PHONE_BILL }
                .filter { installedPackage(pm, it.packages) != null }
                .map { it.key }
                .toSet()
            val bill = found != Carrier.UNKNOWN &&
                installedPackage(pm, SchoolAppsText.phoneBillApp(found).packages) != null
            Triple(found, keys, bill)
        }
        carrier = scanned.first
        installedKeys = scanned.second
        phoneBillInstalled = scanned.third
    }

    GdBackPage(nav = vm.nav, title = TITLE) { padding ->
        com.haut.assistant.ui.common.PageScrollHost("校内应用") {
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Text(
                text = SchoolAppsText.INTRO,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp)
            )

            val known = installedKeys
            val found = carrier
            if (known != null && found != null) {
                val billCount = if (found != Carrier.UNKNOWN && phoneBillInstalled) 1 else 0
                Text(
                    text = SchoolAppsText.summary(known.size + billCount, SchoolAppsText.totalFor(found)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp)
                )
            }

            if (message.isNotBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp)
                )
            }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(COLUMNS),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                    verticalArrangement = Arrangement.spacedBy(GAP)
                ) {
                    items(SchoolAppsText.apps, key = { it.key }) { base ->
                        if (base.key == SchoolAppsText.KEY_PHONE_BILL) {
                            if (found == null) {
                                // 运营商还没读出来：只说它是干什么用的，不对这台手机下任何结论。
                                AppCard(
                                    app = base,
                                    subtitle = base.note,
                                    highlight = false,
                                    onClick = { message = openPhoneBill(ctx, Carrier.UNKNOWN) }
                                )
                            } else {
                                val installed = found != Carrier.UNKNOWN && phoneBillInstalled
                                AppCard(
                                    app = SchoolAppsText.phoneBillApp(found),
                                    subtitle = SchoolAppsText.phoneBillSubtitle(found, installed),
                                    highlight = found == Carrier.UNKNOWN || !installed,
                                    onClick = { message = openPhoneBill(ctx, found) }
                                )
                            }
                        } else {
                            val installed = known?.contains(base.key)
                            AppCard(
                                app = base,
                                subtitle = SchoolAppsText.subtitle(base, installed),
                                highlight = installed == false,
                                onClick = { message = openApp(ctx, base) }
                            )
                        }
                    }
            }
        }
        }
    }
}

/**
 * 一张正方形的软件卡：图标、软件名、一句话说明。
 *
 * 说明那行由调用方给：普通卡走 [SchoolAppsText.subtitle]，充话费那张走
 * [SchoolAppsText.phoneBillSubtitle]（它要按运营商说不同的话，判据不在这张卡里）。
 * 名字与说明都是 `maxLines` 加 `TextOverflow.Ellipsis`：名字长了截断、说明最多两行截断，
 * **不许把格子撑破**。
 *
 * @param highlight 说明那行是不是用主题色画。用主题色的两种情形都是「点它有用」：
 *   这个软件本机没装、或者充话费那张压根认不出运营商。反之（装上了、或者还没查完）
 *   说明那行用普通颜色 —— 还没查完就上色等于先说了句可能是假话。
 */
@Composable
private fun AppCard(
    app: SchoolAppsText.App,
    subtitle: String,
    highlight: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .aspectRatio(1f)
            .clickable(onClickLabel = "打开" + app.name, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = iconOf(app.key),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = app.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (highlight) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/**
 * 每个软件配一个图标。图标只在这一层出现，清单那一层不认识 Compose 的类型 ——
 * 这样清单才能用普通 JVM 单测钉住。
 *
 * 分派键用的是 [SchoolAppsText] 里那几个 `KEY_` 常量（两边同一个常量，改名编译不过），
 * 认不出的键一律回落到一颗星星、**不崩**：哪天清单里加了新软件而这里忘了加一行，
 * 页面上顶多是图标不好看，不会是白屏或者闪退。
 */
private fun iconOf(key: String): ImageVector = when (key) {
    SchoolAppsText.KEY_PHONE_BILL -> Icons.Filled.SimCard
    SchoolAppsText.KEY_CAMPUS_CARD -> Icons.Filled.AccountBalanceWallet
    SchoolAppsText.KEY_PANGKUAI -> Icons.Filled.LocalLaundryService
    SchoolAppsText.KEY_RUNNING -> Icons.Filled.DirectionsRun
    SchoolAppsText.KEY_HUYOU -> Icons.Filled.Forum
    SchoolAppsText.KEY_ALIPAY -> Icons.Filled.Payments
    SchoolAppsText.KEY_WECHAT -> Icons.Filled.Chat
    SchoolAppsText.KEY_CHAOXING -> Icons.Filled.MenuBook
    SchoolAppsText.KEY_CHSI -> Icons.Filled.VerifiedUser
    SchoolAppsText.KEY_CPDAILY -> Icons.Filled.EventAvailable
    SchoolAppsText.KEY_DREAM -> Icons.Filled.EmojiEvents
    else -> Icons.Filled.Star
}

/**
 * 读 SIM 卡与当前网络报出来的运营商名字，交给纯逻辑 [SchoolAppsText.carrierOf] 去认。
 *
 * 这两条读取（`getSimOperatorName` / `getNetworkOperatorName`）**不需要任何权限**，
 * 所以这一页一个权限都不申请；但设备上没有电话功能（平板）时 `getSystemService` 会回
 * `null`，个别 ROM 上也见过抛 `SecurityException`，所以整段兜在 `runCatching` 里，
 * 拿不到就当两个空串传下去 —— 空串在 [SchoolAppsText.carrierOf] 里落成
 * [Carrier.UNKNOWN]，卡片会如实说认不出，**绝不猜一家**。
 */
private fun readCarrier(ctx: Context): Carrier {
    val names = runCatching {
        val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        Pair(tm?.simOperatorName.orEmpty(), tm?.networkOperatorName.orEmpty())
    }.getOrDefault(Pair("", ""))
    return SchoolAppsText.carrierOf(names.first, names.second)
}

/**
 * 逐个候选包名问系统「这个包装上了吗」，返回第一个问到的包名；一个都没有回 `null`。
 *
 * 两条都试的理由：`getLaunchIntentForPackage` 问的是「能不能拉起来」（没有启动入口的包会回
 * `null`），`getPackageInfo` 问的是「这个包在不在」。**两条都可能因为系统把别的应用藏起来
 * 而一起扑空**（Android 11 起，清单里没声明过就看不见别人的包，见文件头那段），
 * 所以这里的判断只当参考；真点下去的时候 [openApp] 还会再拉一次启动意图。
 */
private fun installedPackage(pm: PackageManager, packages: List<String>): String? {
    for (pkg in packages) {
        if (runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() != null) return pkg
        if (runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() != null) return pkg
    }
    return null
}

/**
 * 三步退让地打开一个软件，返回一句要说给用户听的话（空串＝真的打开了）。
 *
 * ① 本机装了 → 直接拉起它的启动页；
 * ② 没装 → 去应用商店（`market://details?id=…`，国产 ROM 上落到机器里那个商店）；
 * ③ 连商店都没有 → 退到网页（[SchoolAppsText.webUri]）。
 *
 * 每一步都 `runCatching` 兜住，任何一种失败（不只是包名不存在）都往下退一步；
 * 三条路都走不通时返回 [SchoolAppsText.openFailed] 那句话，由界面写在页面上 ——
 * **宁可明说没打开，也不许「点了没反应」**。
 *
 * 每一步都加 `FLAG_ACTIVITY_NEW_TASK`：拉别的应用与拉起商店、浏览器都算新开一个任务，
 * 这一页留在后面，用户按返回能回来。
 */
private fun openApp(ctx: Context, app: SchoolAppsText.App): String {
    val pm = ctx.packageManager

    // ① 本机装了就直接拉起。这里再逐个试一遍候选包名：上面那趟查包可能因为包可见性扑空，
    //    但在这一层试一次是白试的、几乎没有代价，真能拉起来就省掉了商店那一步。
    for (pkg in app.packages) {
        val launch = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() ?: continue
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(launch) }.isSuccess) return ""
    }

    // ② 应用商店。用清单里挑好的那一条包名（多数商店页只认它）。
    val toStore = Intent(Intent.ACTION_VIEW, Uri.parse(SchoolAppsText.storeUri(app)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(toStore) }.isSuccess) return ""

    // ③ 网页兜底。
    val toWeb = Intent(Intent.ACTION_VIEW, Uri.parse(SchoolAppsText.webUri(app)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(toWeb) }.isSuccess) return ""

    return SchoolAppsText.openFailed(app.name)
}

/**
 * 「充话费」那张卡点下去。
 *
 * 认得出运营商：[openApp] 那三步照旧走 —— 认出来的那一家就是「对应的那个软件」，
 * 装了直接打开，没装去它自己的商店页。
 *
 * 认不出运营商（[Carrier.UNKNOWN]）：**只**去商店里搜「手机营业厅」（[SchoolAppsText.phoneBillStoreUri]），
 * 搜不动才退到应用宝的搜索页。这里**故意不去打开本机已经装着的营业厅**：
 * 三家都可能装着，随便拉起一个就是替用户挑了一家，而且卡上的说明明明写的是「去商店里搜」，
 * 说一套做一套比慢一步更糟。
 */
private fun openPhoneBill(ctx: Context, carrier: Carrier): String {
    if (carrier != Carrier.UNKNOWN) return openApp(ctx, SchoolAppsText.phoneBillApp(carrier))

    val toStore = Intent(Intent.ACTION_VIEW, Uri.parse(SchoolAppsText.phoneBillStoreUri(carrier)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(toStore) }.isSuccess) return ""

    val toWeb = Intent(Intent.ACTION_VIEW, Uri.parse(SchoolAppsText.phoneBillWebUri(carrier)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(toWeb) }.isSuccess) return ""

    return SchoolAppsText.openFailed(SchoolAppsText.phoneBillName(carrier))
}
