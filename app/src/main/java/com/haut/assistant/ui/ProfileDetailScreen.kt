package com.haut.assistant.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.export.DocBuild
import com.haut.assistant.export.ExportWriter
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.net.api.StudentPhoto
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 这一页的标题。个人主页上点自己那张卡片就进这里。 */
private const val MINE_TITLE = "我的信息"

/**
 * 本机自定义头像落盘的位置（用户从相册挑的那张图）。
 *
 * **按账号分文件**，理由与教务照片一样：换账号不能把上一个同学的头像留在同一个文件里。
 * 挑图时把这一个文件整个覆盖掉，所以不会越攒越多。
 */
private fun localAvatarFile(ctx: Context, accountId: Long): File =
    File(ctx.filesDir, "touxiang_" + accountId + ".jpg")

/** 头像直径。与个人主页那张卡上的尺寸对齐，点进来不会有「换了一张图」的突兀感。 */
private val AVATAR_SIZE = 96.dp

/** 教务照片的显示尺寸（比头像大：这张要看清楚） */
private val PHOTO_SIZE = 120.dp

/**
 * 裁剪框的边长（正方形）。**框里看到什么，存下来就是什么** ——
 * 不做「先存再裁」，也不做「按人脸自动找中心」（认不出脸时那种裁法会把头顶切掉）。
 */
private val CROP_BOX = 240.dp

/** 裁剪后落盘的头像最长边：头像最大也只显示到 96dp，512 足够清楚，又不会把原图整张塞进去 */
private const val CROP_MAX_SIDE = 512

/**
 * 「保存照片」落盘的位置：**用学号命名**，用户自己在文件管理器里也认得出这是谁的照片。
 *
 * 学号为空时退到账号号：文件名不能是空的，否则会写成一个谁也不知道是什么的文件。
 * 这是 App 自己的目录（`filesDir`），别的应用读不到，**也不需要任何存储权限**。
 */
private fun savedPhotoFile(ctx: Context, studentNo: String, accountId: Long): File {
    val tag = studentNo.trim().ifBlank { "账号" + accountId }
    return File(ctx.filesDir, "zhaopian_" + tag + ".jpg")
}

/**
 * 「我的信息」：把教务里的学籍信息拉出来，一屏看完。
 *
 * ## 数据是从哪来的
 * 全部来自教务的**个人信息页**（`InfoPages.ALL` 的第一项，`/jwglxt/xsxxx/xsxxx_cxXsxx.html`），
 * 本机只在 Room 里缓存一份（`InfoRepo`）。这一页**不写回教务**，也不上传到任何服务器。
 *
 * ## 为什么先出缓存
 * 教务那台服务器一次请求要好几秒，点进来先看一片空白很糟。缓存里就是上次拉到的
 * 同一页，先把人眼睛填上、新数据回来再顶掉。但**失败时必须说失败**：
 * 刷新失败而缓存还在时，页面上要写清「这次没拉到、下面是本机缓存」。
 *
 * ## 照片有两张，别混
 *   · **本机头像**（`vm.ui.avatarPath`）：用户在更多页自己选的，或者把教务照片存下来的；
 *   · **教务照片**（这一页拉的字节，落盘成 `files/zhaopian_<账号号>.jpg`）：只读。
 * 顶上那张圆头像画的是前者；「入学照片」那一块画的是后者，并给一颗
 * 「存成我的本机头像」把后者拷成前者。**教务没给照片时就明说没给，不画假头像。**
 */
@Composable
fun ProfileDetailScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId
    val ctx = LocalContext.current

    // 一个账号都没有：整页换成空态。没有学号，教务那边查不到任何人。
    if (accountId == 0L) {
        GdBackPage(nav = nav, title = MINE_TITLE, actions = {}) { inner ->
            Box(modifier = Modifier.fillMaxSize().padding(inner)) {
                GdEmpty(
                    title = "还没有登录",
                    hint = "登录之后才能从教务拉你的学籍信息",
                    action = {
                        Button(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去登录") }
                    }
                )
            }
        }
        return
    }

    // 学生信息页的 key / 路径 / 标题都从清单里取，不在这一页写死路径 ——
    // 教务改 gnmkdm 时只要改 InfoPages 一处。
    val catalog = remember { InfoPages.ALL.first() }
    val session = vm.sessions.current()
    val scope = rememberCoroutineScope()

    // 教务照片落盘的位置。**按账号分文件**：换账号时不能把上一个同学的照片
    // 留在同一个文件里（那会把别人的脸显示成本人）。
    val photoFile = remember(accountId) { File(ctx.filesDir, "zhaopian_" + accountId + ".jpg") }

    var page by remember { mutableStateOf<InfoPage?>(null) }
    var cacheChecked by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // 刷新触发器：0 表示还没开始读缓存，每按一次刷新加一
    var fetchTick by remember { mutableStateOf(0) }

    var photoReady by remember { mutableStateOf(false) }
    var photoNote by remember { mutableStateOf("") }
    var avatarNote by remember { mutableStateOf("") }
    var avatarBad by remember { mutableStateOf(false) }
    var localNote by remember { mutableStateOf("") }
    var localBad by remember { mutableStateOf(false) }

    // 「保存照片」与「换头像」的结果分开说：两件事合在一句提示里，
    // 用户分不清到底是照片没存下、还是头像没换成。
    var saveNote by remember { mutableStateOf("") }
    var saveBad by remember { mutableStateOf(false) }

    // 待裁剪的图。**不是**相册里那张原图：原图可能 4000×3000，整张解进内存
    // 在低端机上会 OOM，所以先按 `PhotoCrop.sampleSize` 降采样再进裁剪框。
    var cropBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // 本地自定义头像：走系统相册选择器（`GetContent`），**不申请任何存储权限**；
    // 挑中的图片先裁成正方形、再复制进本应用目录，之后与相册再无关系
    // （用户把相册原图删了，这里照样显示）。
    val localPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val decoded = withContext(Dispatchers.IO) { runCatching { decodeForCrop(ctx, uri) } }
            decoded.onSuccess { bmp ->
                localBad = false
                localNote = ""
                cropBitmap = bmp
            }.onFailure { e ->
                localBad = true
                localNote = "这张图读不出来：" + (e.message ?: "相册没有给出能用的图片") + "。"
            }
        }
    }

    var showExport by remember { mutableStateOf(false) }
    var exportNote by remember { mutableStateOf("") }
    var exportBad by remember { mutableStateOf(false) }

    // 「几分钟前」这种字要能自己往上走，否则停在这一页十分钟还是写着「刚刚」
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTick = System.currentTimeMillis()
        }
    }

    // 换账号（同一个页面对象被复用）时先把上一个账号的东西清干净，
    // 否则会出现「头像已经是新账号的、信息还是上一个同学的」这种最糟的组合。
    LaunchedEffect(accountId) {
        page = null
        cacheChecked = false
        loading = false
        error = ""
        fetchTick = 0
        photoReady = false
        photoNote = ""
        avatarNote = ""
        avatarBad = false
        localNote = ""
        localBad = false
        saveNote = ""
        saveBad = false
        cropBitmap = null
        exportNote = ""
        exportBad = false
    }

    // 1) 本机缓存先上屏
    LaunchedEffect(accountId) {
        val cached = withContext(Dispatchers.IO) { vm.repo.info.byKey(accountId, catalog.key) }
        page = cached
        cacheChecked = true
        // 缓存读完再触发刷新：两个请求不要同时打出去
        fetchTick = 1
    }

    // 2) 再在 IO 上刷一次
    LaunchedEffect(accountId, fetchTick) {
        if (fetchTick < 1) return@LaunchedEffect
        val s = session
        if (s == null) {
            // 账号在、会话没开（冷启动还没恢复出来，或者 Cookie 已经被清了）
            error = "还没有登录教务系统，先登录再回来"
            return@LaunchedEffect
        }
        loading = true
        error = ""
        // 必须切到 IO：`InfoApi.fetch` 底下是 OkHttp 的同步 `execute()`，
        // 而 LaunchedEffect 跑在主线程 —— 直接调会抛 NetworkOnMainThreadException。
        var outcome = withContext(Dispatchers.IO) {
            runCatching { InfoApi(s).fetch(catalog.key, catalog.path, catalog.title) }
                .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
        }
        // 个人信息页打不开时，按需求文档第 10 节的顺序退到别的来源（教务首页的用户信息面板 →
        // 修改个人信息页）。**只有真拿到内容才换**；都失败就保留第一次的失败原因报出去，
        // 不把「三个来源都打不开」说成一句含糊的失败。
        if (outcome.valueOrNull() == null && catalog.key == InfoPages.STUDENT_INFO_KEY) {
            for (alt in InfoPages.PROFILE_FALLBACKS) {
                val next = withContext(Dispatchers.IO) {
                    runCatching { InfoApi(s).fetch(alt.key, alt.path, alt.title) }
                        .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
                }
                if (next.valueOrNull() != null) {
                    outcome = next
                    break
                }
            }
        }
        // is NetResult.Ok 分支里 r.data 的静态类型是 Any（Kotlin 不细化泛型实参），
        // 只能走 valueOrNull()。
        val raw = outcome.valueOrNull()
        // 兜底来源拿到的内容也按「个人信息」这一条存，下次进来先上屏的就是它
        val got = raw?.copy(key = catalog.key)
        if (got != null) {
            vm.markLoggedIn()
            withContext(Dispatchers.IO) { vm.repo.info.save(got, accountId) }
            page = got
            // 这一页是真的从教务拉到的（不是缓存里那份）—— 记一次同步时间
            vm.touchSync()
            // 这一页里有中文姓名时顺手把它写进本机账号资料（英文名绝不写）：
            // 个人主页的标题、账号卡片都读这个字段，不写的话它们会一直显示教务的拼音名。
            rememberRealNameOfPage(vm, got)
        } else {
            if (outcome is NetResult.NeedLogin) {
                // 会话过期：把人引到登录页，但要留着上面那份缓存，别清屏
                vm.onNeedLogin(outcome.hint)
                nav.push(Route.UnifiedLogin)
            }
            error = outcome.message("请求失败")
        }
        loading = false
    }

    // 3) 入学照片
    LaunchedEffect(accountId, session, fetchTick) {
        if (fetchTick < 1) return@LaunchedEffect
        val s = session
        if (s == null) {
            photoReady = false
            photoNote = "还没有登录教务系统，取不到教务上的照片"
            return@LaunchedEffect
        }
        val outcome = withContext(Dispatchers.IO) {
            runCatching { InfoApi(s).fetchStudentPhoto() }
                .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
        }
        val bytes = outcome.valueOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            // 写到文件里再显示：几十 KB 的字节留在内存状态里，一切页就没了，
            // 而且 Coil 对文件有磁盘缓存，下次进这一页不用重新下载。
            val wrote = withContext(Dispatchers.IO) {
                runCatching {
                    FileOutputStream(photoFile).use { out -> out.write(bytes) }
                }.isSuccess
            }
            photoReady = wrote
            // 取到了也要说清「这是哪张图」：教务那边这个学号只存着一张默认头像时，
            // 显示出来的是人形占位图 —— 不说一句，用户会以为自己的照片就是这样。
            photoNote = when {
                !wrote -> "教务给了照片，但写到这台手机上失败了（可能是没空间了）"
                StudentPhoto.looksLikeDefaultAvatar(bytes) ->
                    "教务现在给这个账号的是一张默认头像（不是本人的照片）：学校把入学照片补上以后，这里会自动换成真的。"
                else -> "这张是教务里存的入学照片。"
            }
        } else {
            photoReady = false
            photoNote = outcome.message("教务里没有可用的学生照片")
        }
    }

    /**
     * 把教务照片存成本机头像。
     *
     * 三步都要说清结果：文件在不在、写库成没成、界面刷没刷。**失败必须说失败** ——
     * 说「已经换好了」而其实没写进去，用户下次打开看到旧头像会以为应用坏了。
     */
    fun saveAvatar() {
        if (!photoReady || !photoFile.exists() || photoFile.length() <= 0L) {
            avatarBad = true
            avatarNote = "本机还没有教务照片文件，先点右上角的刷新拉一次。"
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { vm.repo.accounts.setAvatar(accountId, photoFile.absolutePath) }
                    .getOrDefault(false)
            }
            if (ok) {
                // 让 vm.ui.avatarPath 跟上，顶上那张圆头像才会立刻换掉
                vm.refreshAccount()
                avatarBad = false
                avatarNote = "已经把这台手机上的头像换成教务照片。"
            } else {
                avatarBad = true
                avatarNote = "头像没存上：写本机账号资料失败了，请再试一次。"
            }
        }
    }

    /**
     * 「保存照片」：把教务那张入学照片另存一份到 App 自己的目录里，**用学号命名**。
     *
     * 为什么不写进系统相册：那要申请相册权限（Android 10 起还得处理分区存储），
     * 而这个按钮的全部价值就是「把照片留在这台手机上」—— App 自己的目录不需要任何
     * 权限、也不会因为用户关掉相册权限就失效。**成功要说清存到哪了**，
     * 失败要说清为什么（没拉到照片 / 写文件失败），两件事分开说。
     */
    fun savePhoto() {
        if (!photoReady || !photoFile.exists() || photoFile.length() <= 0L) {
            saveBad = true
            saveNote = "本机还没有教务照片，先点右上角的刷新拉一次再保存。"
            return
        }
        val no = vm.ui.studentNo
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val target = savedPhotoFile(ctx, no, accountId)
                    photoFile.copyTo(target, overwrite = true)
                    if (target.length() <= 0L) error("写出来的文件是空的")
                    target
                }
            }
            outcome.onSuccess { f ->
                saveBad = false
                val kb = (f.length() + 512L) / 1024L
                saveNote = "照片已经存到这台手机上：" + f.absolutePath + "（" + kb + " KB）。" +
                    (if (no.isBlank()) "" else "文件名就是你的学号。")
            }.onFailure { e ->
                saveBad = true
                saveNote = "照片没存下来：" + (e.message ?: "写文件失败") + "。"
            }
        }
    }

    /**
     * 裁剪确认之后：按 [PhotoCrop] 算出来的方块切下来、缩到 [CROP_MAX_SIDE] 以内、
     * 覆盖本机头像文件，再写进账号资料。
     *
     * **失败时说清「原来的头像没有动」** —— 用户最担心的就是裁坏了把旧头像也弄丢。
     * 取消那条路根本不进这里（见裁剪弹窗的 dismissButton）。
     */
    fun cropAndSave(src: Bitmap, zoom: Float, dx: Float, dy: Float, boxPx: Int) {
        cropBitmap = null
        localBad = false
        localNote = "正在裁剪这张图…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val one = PhotoCrop.cropSource(src.width, src.height, boxPx, zoom, dx, dy)
                    if (one.size <= 0) error("裁剪框里没有内容")
                    val square = Bitmap.createBitmap(src, one.left, one.top, one.size, one.size)
                    val side = PhotoCrop.outSize(one.size, CROP_MAX_SIDE)
                    val out = if (side > 0 && side != one.size) {
                        Bitmap.createScaledBitmap(square, side, side, true)
                    } else {
                        square
                    }
                    val target = localAvatarFile(ctx, accountId)
                    FileOutputStream(target).use { os ->
                        if (!out.compress(Bitmap.CompressFormat.JPEG, 90, os)) error("写图片失败")
                    }
                    if (target.length() <= 0L) error("写出来的头像文件是空的")
                    if (!vm.repo.accounts.setAvatar(accountId, target.absolutePath)) {
                        error("写本机账号资料失败")
                    }
                    target
                }
            }
            outcome.onSuccess { f ->
                // 让 vm.ui.avatarPath 跟上，个人主页与这一页的头像才会立刻换掉
                vm.refreshAccount()
                localBad = false
                localNote = "头像已经换成你裁的这一张（" + f.name + "）。"
            }.onFailure { e ->
                localBad = true
                localNote = "裁剪没成功：" + (e.message ?: "这张图读不出来") +
                    "。原来的头像没有动，可以再挑一张试试。"
            }
        }
    }

    /**
     * 去掉本机头像：把库里存的那条路径写空（**不删文件**）。
     *
     * 文件留着是有意的：用户很可能只是换回默认的「姓名首字」，过一会儿又想换回来 ——
     * 那时不用再翻一次相册。头像文件在应用私有目录里，别的应用读不到。
     */
    fun clearAvatar() {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { vm.repo.accounts.setAvatar(accountId, null) }.getOrDefault(false)
            }
            if (ok) {
                vm.refreshAccount()
                localBad = false
                localNote = "本机头像已经去掉了，个人主页上改用姓名或学号的首字。"
            } else {
                localBad = true
                localNote = "去掉头像没成功：写本机账号资料失败了，请再试一次。"
            }
        }
    }

    /**
     * 导出这一页（需求第 6 条：所有可渲染页面支持导出 PDF，全部页面支持生成图片）。
     *
     * 导的是**本机已经拿到的这一页**：还没拉到时明确说「还没有内容可导出」，
     * 而不是导出一张只有标题的空纸。
     */
    fun export(pdf: Boolean) {
        val p = page
        if (p == null) {
            exportBad = true
            exportNote = "这一页还没有内容可导出，先点右上角刷新拉一次。"
            return
        }
        // 抬头上要写中文姓名：账号里存的可能是教务那边的拼音名（`Wang Hanning`），
        // 那种字符串摆在导出件的抬头里，用户会以为导错了人。
        val who = ProfileDetailText.displayNameOf(
            vm.ui.accountName,
            ProfileDetailText.names(p, vm.ui.studentNo).chinese
        ).ifBlank { vm.ui.studentNo }
        val label = listOf(who, vm.ui.studentNo).filter { it.isNotBlank() }.distinct()
            .joinToString("　")
        val doc = DocBuild.infoPage(p, label)
        exportNote = "正在导出…"
        exportBad = false
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                if (pdf) ExportWriter.writeDoc(ctx, doc, p.title) else ExportWriter.writeImage(ctx, doc, p.title)
            }
            when (outcome) {
                is ExportWriter.Outcome.Ok -> {
                    val f = outcome.file
                    val extra = if (outcome.note.isBlank()) "" else outcome.note
                    var note = "已经导出${outcome.what}（${ExportWriter.sizeText(f.length())}）：${f.name}。$extra"
                    val mime = if (outcome.what == "PDF") ExportWriter.MIME_PDF else ExportWriter.MIME_PNG
                    val intent = ExportWriter.shareIntent(ctx, f, mime)
                    val opened = intent != null && runCatching { ctx.startActivity(intent) }.isSuccess
                    if (!opened) {
                        exportBad = true
                        note += " 但是没能叫起分享面板，文件在应用的导出目录里：${f.absolutePath}"
                    } else {
                        note += " 分享面板里可以存到「文件」或直接发给别人。"
                    }
                    exportNote = note
                }
                is ExportWriter.Outcome.Fail -> {
                    exportBad = true
                    exportNote = "导出失败：${outcome.message}"
                }
            }
        }
    }

    // 裁剪界面：只在挑完图之后出现；取消就把这张待裁的图丢掉、**原来的头像一动不动**。
    val pendingCrop = cropBitmap
    if (pendingCrop != null) {
        CropDialog(
            bitmap = pendingCrop,
            onCancel = { cropBitmap = null },
            onDone = { zoom, dx, dy, boxPx ->
                cropAndSave(pendingCrop, zoom, dx, dy, boxPx)
            }
        )
    }

    GdBackPage(
        nav = nav,
        title = MINE_TITLE,
        actions = {
            Box {
                IconButton(onClick = { showExport = true }) {
                    Icon(Icons.Filled.Share, contentDescription = "导出与分享")
                }
                DropdownMenu(expanded = showExport, onDismissRequest = { showExport = false }) {
                    DropdownMenuItem(
                        text = { Text("导出 PDF") },
                        onClick = {
                            showExport = false
                            export(pdf = true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导出图片") },
                        onClick = {
                            showExport = false
                            export(pdf = false)
                        }
                    )
                }
            }
            if (loading) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { fetchTick++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新学籍信息")
                }
            }
        }
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize().padding(inner)) {
            val p = page
            when {
                p != null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "这次没拉到最新的一份：$error。下面显示的是本机缓存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (exportNote.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = exportNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (exportBad) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    // 顶上写的名字**必须是中文姓名**：账号里存的那份可能是教务回的
                    // 拼音名（真账号上是 `Wang Hanning`），拿它当标题就成了「昵称是拼音」。
                    val ns = ProfileDetailText.names(p, vm.ui.studentNo)
                    // 页首要显眼的那四项（姓名 / 英文名 / 出生日期 / 学号）里，
                    // 认出来的才画进卡里；认不出的那一项**根本没有这一行**，
                    // 不拿「—」或「未知」占位冒充教务给的内容。
                    val facts = ProfileDetailText.headline(p, vm.ui.studentNo)
                    MineHeadCard(
                        name = ProfileDetailText.displayNameOf(vm.ui.accountName, ns.chinese),
                        studentNo = vm.ui.studentNo,
                        avatarPath = vm.ui.avatarPath,
                        freshness = ProfileDetailText.freshnessText(p.fetchedAt, nowTick),
                        englishName = factValue(facts, "英文名"),
                        birthday = factValue(facts, "出生日期")
                    )

                    // 这一份是「什么、从哪儿来的」——教务那一页的标题 + 只在本机这一步
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = ProfileDetailText.sourceLine(p),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 按栏目分组显示（姓名 / 英文名 / 出生日期 / 家庭成员…各就各位）：
                    // 带标签的行优先，散段里认出来的标注补空缺，认不出的整段落到「其他」
                    // 原样显示，**一项都不许丢**；空组根本不画出来。
                    val groups = ProfileDetailText.profileGroups(p, vm.ui.studentNo)
                    val other = groups.firstOrNull { it.cat == ProfileDetailText.Cat.OTHER }
                    val markNote = ProfileDetailText.marksNote(p, vm.ui.studentNo)
                    if (markNote.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = markNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (groups.isEmpty()) {
                        GdSection("其他")
                        // 「页面回来了但读不出字段」与「教务那页就是空的」是两件事，
                        // 这一支说的是前者（见 ProfileDetailText.emptyReason）
                        Text(
                            text = ProfileDetailText.emptyReason(true, p),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    for (g in groups) {
                        // 「其他」放到最后（头像那两块之后）再画，见下面的 GdSection(other.cat.title)
                        if (g.cat == ProfileDetailText.Cat.OTHER) continue
                        GdSection(g.cat.title)
                        if (g.rows.isNotEmpty()) {
                            GdInfoCard {
                                for ((label, value) in g.rows) {
                                    GdField(label, ProfileDetailText.displayValue(value))
                                }
                            }
                        }
                        for (line in g.texts) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    GdSection("入学照片")
                    if (photoReady) {
                        AsyncImage(
                            model = photoFile,
                            contentDescription = "教务系统上的入学照片",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(PHOTO_SIZE)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = ProfileDetailText.photoHint(
                                hasPhoto = true,
                                saved = avatarIsThisPhoto(vm.ui.avatarPath, photoFile)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        // 两颗按钮竖着放：横着排在窄屏上「存成我的本机头像」会被挤断行
                        OutlinedButton(onClick = { saveAvatar() }) { Text("存成我的本机头像") }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(onClick = { savePhoto() }) { Text("保存照片") }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "「保存照片」是把这张入学照片另存一份到应用自己的目录里（用你的学号命名）；" +
                                "「存成我的本机头像」是把它设成头像。两件事不一样。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (saveNote.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = saveNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (saveBad) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    } else {
                        // 没有照片就说没有，**不画一个假头像**（灰底人形那种）
                        Text(
                            text = photoNote.ifBlank { "正在取教务上的照片…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (avatarNote.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = avatarNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (avatarBad) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    GdSection("本机头像")
                    Text(
                        text = if (vm.ui.avatarPath.isBlank()) {
                            "现在没有本机头像：个人主页与这一页顶上用的是姓名或学号的首字。"
                        } else {
                            "现在用的是这张本机头像（顶上那张圆圈就是它）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        OutlinedButton(onClick = { localPick.launch("image/*") }) {
                            Text("从相册挑一张，然后裁成正方形")
                        }
                        if (vm.ui.avatarPath.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { clearAvatar() }) { Text("去掉头像") }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "挑好的图片会先进裁剪界面：拖动图片换位置、双指或滑杆缩放，" +
                            "框里看到的那块正方形就是最后存下来的头像。裁好之后的头像会被复制到" +
                            "应用自己的目录里，相册里的原图删了这里照样显示；" +
                            "这张图只存在这台手机上，不会上传到任何地方。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (localNote.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = localNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (localBad) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    // 「其他」组放在最后：认不出栏目的字段与不成对的成段文字都在这里。
                    // 它们**不许被丢掉** —— 教务改了排版时，这一组就是全部证据。
                    if (other != null) {
                        GdSection(other.cat.title)
                        if (other.rows.isNotEmpty()) {
                            GdInfoCard {
                                for ((label, value) in other.rows) {
                                    GdField(label, ProfileDetailText.displayValue(value))
                                }
                            }
                        }
                        for (line in other.texts) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "这些内容只缓存在这台手机上，不会上传到任何服务器。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                !cacheChecked -> GdLoading("正在读本机的学籍信息")

                loading -> GdLoading("正在从教务拉你的学籍信息")

                // 会话没开时先给「去登录」这条路：这一种情况下 error 里写的也是
                // 「还没有登录教务系统」，把它画成带重试按钮的错误页等于让用户
                session == null -> GdEmpty(
                    title = "还没有登录教务系统",
                    hint = "登录之后才能从教务拉你的学籍信息",
                    action = {
                        OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去登录") }
                    }
                )

                // 「教务那边这一页是空的」与「拉到了但解析不出东西」是两件事，
                // 分开说；这一支是前者（空的/结构变了由纯逻辑 emptyReason 给话）
                else -> GdEmpty(
                    title = "教务那边没给内容",
                    hint = ProfileDetailText.emptyReason(true, null)
                )
            }
        }
    }
}

/**
 * 顶上那张卡：圆头像 + 姓名（没有姓名就用学号）+ 学号 + 这一份数据是什么时候拉的。
 *
 * [englishName] 与 [birthday] 是教务那一页**确实给了**时才传进来的（认不出来就传空串，
 * 那样**这两行根本不画** —— 不拿「—」「未知」占位，用户会把占位当成教务给的内容）。
 *
 * 头像优先用**本机那张**（用户在更多页选的，或者从教务照片存下来的）；
 * 没有本机头像时画学号或姓名的首字，**不加载教务照片来顶替** ——
 * 教务照片还没拉回来时短暂显示别人的脸是不可想象的。
 */
@Composable
private fun MineHeadCard(
    name: String,
    studentNo: String,
    avatarPath: String,
    freshness: String,
    englishName: String = "",
    birthday: String = ""
) {
    // 文件读盘只在 path 变化时做一次，不要每次重组都 stat 一遍
    val hasAvatarFile = remember(avatarPath) {
        avatarPath.isNotBlank() && File(avatarPath).exists()
    }
    val title = name.ifBlank { studentNo }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasAvatarFile) {
                AsyncImage(
                    model = File(avatarPath),
                    contentDescription = "我的头像",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(AVATAR_SIZE)
                        .clip(CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(AVATAR_SIZE)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initialOf(title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { "教务没给姓名" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (studentNo.isNotBlank()) {
                    Text(
                        text = "学号 " + studentNo,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 英文名 / 出生日期：教务那一页给了才画（见上面 KDoc）
                if (englishName.isNotBlank()) {
                    Text(
                        text = "英文名 " + englishName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (birthday.isNotBlank()) {
                    Text(
                        text = "出生日期 " + birthday,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = freshness,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 从 [ProfileDetailText.headline] 那四项里取一项的值。
 *
 * 列表里**没有这一项**（没认出来）就回空串 —— 界面据此决定那一行画不画，
 * 所以这里绝不许回「—」「未知」这类占位内容。
 */
private fun factValue(facts: List<Pair<String, String>>, label: String): String =
    facts.firstOrNull { it.first == label }?.second.orEmpty()

/** 头像上那个字：取第一个非空白字符，取不到回一个问号（空字符串会让圆圈看着像坏了）。 */
private fun initialOf(text: String): String {
    for (c in text) {
        if (!c.isWhitespace()) return c.toString()
    }
    return "？"
}

/** 本机头像是不是就是这一张教务照片（用来决定那句说明怎么写）。 */
private fun avatarIsThisPhoto(avatarPath: String, photoFile: File): Boolean =
    avatarPath.isNotBlank() && photoFile.absolutePath == avatarPath

// ---------------------------------------------------------------- 头像裁剪

/**
 * 把相册给的这张图解码成能在裁剪框里用的位图。
 *
 * 两步走：先只读尺寸（`inJustDecodeBounds`），再按 [PhotoCrop.sampleSize] 降采样解第二遍 ——
 * 相册里一张 4000×3000 的图整张解开要 48MB，低端机上会直接 OOM 崩掉。
 *
 * 竖拍的照片要按 EXIF 方向转正：不转的话它在裁剪框里会横着显示，
 * 用户会以为是我们把图转坏了。
 */
private fun decodeForCrop(ctx: Context, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) error("这张图读不出来")
    val opts = BitmapFactory.Options().apply {
        inSampleSize = PhotoCrop.sampleSize(w, h, CROP_MAX_SIDE)
    }
    val raw = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: error("这张图读不出来")
    val orientation = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    return rotateForExif(raw, orientation)
}

/**
 * 按 EXIF 方向把位图转正。
 *
 * 只处理 90 / 180 / 270 三种；转不过去（内存不够之类）就**原样返回** ——
 * 让用户用拖动和缩放对付一下，总比让整个裁剪界面崩掉强。
 */
private fun rotateForExif(src: Bitmap, orientation: Int): Bitmap {
    val deg = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> return src
    }
    return runCatching {
        val m = Matrix()
        m.postRotate(deg)
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }.getOrDefault(src)
}

/**
 * 裁剪界面：正方形框 + 可拖动可缩放的图片，**框里就是最后存下来的头像**。
 *
 * 一根手指拖动改位置、双指捏合或下面那根滑杆改大小（两种都做，是因为一只手拿手机时
 * 捏合不太方便）。框外部分用 `clipToBounds` 裁掉。
 *
 * 这条路上没有任何「自动找人脸」的猜测：认不出脸时那种裁法会把头顶切掉，
 * 让用户自己拖比猜错强。
 *
 * **位图不回收**：`asImageBitmap` 画的就是它，弹窗还没关就 recycle 会崩。
 */
@Composable
private fun CropDialog(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onDone: (zoom: Float, dx: Float, dy: Float, boxPx: Int) -> Unit
) {
    val density = LocalDensity.current
    val boxPx = with(density) { CROP_BOX.toPx().roundToInt() }
    val minScale = remember(bitmap, boxPx) {
        PhotoCrop.minScale(bitmap.width, bitmap.height, boxPx)
    }
    var zoom by remember(bitmap, boxPx) { mutableStateOf(minScale) }
    var dx by remember(bitmap, boxPx) { mutableStateOf(0f) }
    var dy by remember(bitmap, boxPx) { mutableStateOf(0f) }

    fun settle() {
        val draw = boxPx * zoom
        dx = PhotoCrop.clampOffset(dx, draw, boxPx.toFloat())
        dy = PhotoCrop.clampOffset(dy, draw, boxPx.toFloat())
    }

    val shown = remember(bitmap) { bitmap.asImageBitmap() }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("裁剪头像") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(CROP_BOX)
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(2.dp, MaterialTheme.colorScheme.primary)
                        .pointerInput(bitmap, boxPx) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                zoom = PhotoCrop.clampScale(zoom * gestureZoom, minScale)
                                dx += pan.x
                                dy += pan.y
                                settle()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = shown,
                        contentDescription = "正在裁剪的图片：拖动可以换位置，双指或下面那根滑杆可以缩放",
                        modifier = Modifier
                            .size(
                                with(density) { (bitmap.width * zoom).toDp() },
                                with(density) { (bitmap.height * zoom).toDp() }
                            )
                            .offset { IntOffset(dx.roundToInt(), dy.roundToInt()) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "框里这块正方形就是最后存下来的头像：拖动图片换位置，双指或下面那根滑杆缩放。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Slider(
                    value = zoom,
                    onValueChange = {
                        zoom = PhotoCrop.clampScale(it, minScale)
                        settle()
                    },
                    valueRange = minScale..(minScale * PhotoCrop.MAX_ZOOM_FACTOR),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onDone(zoom, dx, dy, boxPx) }) { Text("就用这一块") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("取消") }
        }
    )
}
