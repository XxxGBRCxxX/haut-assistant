package com.haut.assistant.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.xueshi.XsExport
import com.haut.assistant.xueshi.XsAuto
import com.haut.assistant.xueshi.XsCategory
import com.haut.assistant.xueshi.XsExcel
import com.haut.assistant.xueshi.XsImport
import com.haut.assistant.xueshi.XsMaterial
import com.haut.assistant.xueshi.XsRule
import com.haut.assistant.xueshi.XsShare
import com.haut.assistant.xueshi.XsStore
import com.haut.assistant.xueshi.XsZip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **学时：粘贴导入**（2026-11-30 用户要求「学时自动化」）。
 *
 * 贴一段活动文案 → [XsAuto] 切条归类 → 预览（**每条都能改、也能补截图**）→ 一键入库 →
 * 就地生成汇总表。
 *
 * ## 为什么先预览再入库
 * 归类是按关键词打分的，会有「各类分数太接近」的情况；直接入库等于把不确定的判断
 * 写进你要交给老师的表里。预览里每条都写着**判据**，不确定的会标出来，你自己决定要不要。
 *
 * ## 材料为什么这么挂（2026-11-30 第二批）
 * 有两条路，**都不猜**：
 * 1. 文件名里带活动名（`团日活动七一讲话1.jpg`）→ 点「选截图」批量选，按活动名前四个字自动挂；
 * 2. 相册里的名字是 `IMG_2026…`，对不上 → 用那一条右边的「＋截图」单独选，挂到你自己指的那条。
 *
 * 入库时图会**真的写进手机**：`filesDir/xueshi/img/<六大类>/<活动名N学时>/1.jpg`，
 * 与导出 zip 里的结构逐字一致（见 [XsMaterial]）。读不出来（没给读权限）会说清楚，
 * 不会当成「这条没有材料」。
 */
@Composable
fun XsPasteScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId

    var text by remember { mutableStateOf("") }
    /** 预览里的一行一条（类别、学时都可能是人改过的）。 */
    var rows by remember { mutableStateOf<List<XsAuto.Draft>>(emptyList()) }
    /** 材料名 → 相册给的 uri（入库时才读字节）。 */
    var uriByName by remember { mutableStateOf<Map<String, Uri>>(emptyMap()) }
    /** 选进来但没挂到任何一条上的材料名。 */
    var orphans by remember { mutableStateOf<List<String>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf(false) }
    var xlsxPath by remember { mutableStateOf("") }
    var pickRow by remember { mutableStateOf(-1) }
    var catFor by remember { mutableStateOf(-1) }
    var hoursFor by remember { mutableStateOf(-1) }
    var hoursInput by remember { mutableStateOf("") }
    var hoursBad by remember { mutableStateOf("") }

    /** 相册给的文件名；拿不到就叫「截图」（不编一个像真的名字）。 */
    fun nameOf(uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "截图"

    /**
     * 收下选好的图。
     *
     * @param rowIndex -1 表示「批量选」，按活动名自动挂；否则挂到这一条上
     */
    fun takeMaterials(uris: List<Uri>, rowIndex: Int) {
        if (uris.isEmpty()) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val used = HashSet(uriByName.keys)
                uris.map { u -> (XsZip.uniqueName(nameOf(u), used)) to u }
            }
            val next = uriByName.toMutableMap()
            for ((n, u) in loaded) next[n] = u
            uriByName = next
            val names = loaded.map { it.first }
            if (rowIndex >= 0 && rowIndex < rows.size) {
                rows = rows.mapIndexed { i, d ->
                    if (i == rowIndex) d.rematerials(d.materials + names) else d
                }
                orphans = orphans.filterNot { names.contains(it) }
                note = "给第 " + (rowIndex + 1) + " 条挂了 " + names.size + " 张截图"
            } else {
                val o = XsAuto.attach(rows, names)
                rows = o.drafts
                orphans = (orphans + o.orphans).distinct()
                val hit = names.size - o.orphans.size
                note = "按文件名挂上 " + hit + " 张" +
                    if (o.orphans.isNotEmpty()) "；" + o.orphans.size + " 张对不上活动名，用每条的「＋截图」单独挂" else ""
            }
            imported = false
            xlsxPath = ""
        }
    }

    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        takeMaterials(uris, -1)
    }
    val rowPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val idx = pickRow
        pickRow = -1
        if (idx >= 0) takeMaterials(uris, idx)
    }

    /** 重新按文案切条，并按文件名把手上已有的材料挂回去。 */
    fun reparse() {
        val drafts = XsAuto.draftsOf(text)
        if (drafts.isEmpty()) {
            rows = emptyList()
            note = "没有解析出任何活动"
            return
        }
        val o = XsAuto.attach(drafts, uriByName.keys.toList())
        rows = o.drafts
        orphans = o.orphans
        note = XsAuto.summary(o)
        imported = false
        xlsxPath = ""
    }

    /** 入库：先把图写进手机，再建条目；写失败的单独数出来。 */
    fun doImport() {
        if (rows.none { it.ready }) {
            note = "没有能直接入库的条目：学时待填的那几条先补上学时"
            return
        }
        busy = true
        scope.launch {
            val root = XsStore.imageDir(ctx)
            var wrote = 0
            var failed = 0
            // 两条同名同学时的活动会落进同一个文件夹：序号接着往下排，
            // 免得第二条的 1.jpg 把第一条的 1.jpg 冲掉（文件名撞了就真覆盖了）。
            val nextIndex = HashMap<String, Int>()
            val entries = withContext(Dispatchers.IO) {
                rows.mapNotNull { d ->
                    if (!d.ready) return@mapNotNull null
                    val paths = ArrayList<String>()
                    val folderKey = d.category + "|" + XsAuto.folderNameOf(d)
                    d.materials.forEach { nm ->
                        val u = uriByName[nm]
                        val bytes = if (u == null) null else runCatching {
                            ctx.contentResolver.openInputStream(u)?.use { it.readBytes() }
                        }.getOrNull()
                        if (bytes == null) {
                            failed++
                        } else {
                            val idx = (nextIndex[folderKey] ?: 0) + 1
                            val p = XsMaterial.save(root, d.category, XsAuto.folderNameOf(d), idx, bytes, nm)
                            if (p == null) failed++ else {
                                nextIndex[folderKey] = idx
                                paths.add(p)
                                wrote++
                            }
                        }
                    }
                    XsAuto.entryOf(d, paths)
                }
            }
            val book = XsStore.load(ctx, accountId)
            val (merged, added) = XsImport.merge(book, entries)
            XsStore.save(ctx, accountId, merged)
            busy = false
            imported = true
            note = buildString {
                append("已入库 ").append(added).append(" 条")
                if (added < entries.size) append("（").append(entries.size - added).append(" 条已在册）")
                append(if (wrote > 0) "，写进 " else "，这一批没有截图")
                if (wrote > 0) append(wrote).append(" 张")
                if (failed > 0) append("；有 ").append(failed).append(" 张没写成（读不出来或存储写不进）")
            }
            rows = emptyList()
            orphans = emptyList()
            uriByName = emptyMap()
            text = ""
        }
    }

    /** 就地生成汇总表（A2）：入库之后不用再翻到「导出」页。 */
    fun exportXlsx() {
        val book = XsStore.load(ctx, accountId)
        if (book.entries.isEmpty()) {
            note = "还没有记录，先入库一条再生成汇总表"
            return
        }
        val bytes = XsExcel.build(book)
        val base = book.profile.folderName(book.totalHours).ifBlank { "学时" }
        xlsxPath = XsExport.write(ctx, base + "个人汇总表.xlsx", bytes)
        note = if (xlsxPath.isBlank()) "写文件失败：存储空间不足或没有权限" else "已导出汇总表"
    }

    GdBackPage(nav = vm.nav, title = "粘贴导入学时") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "一行一条，或空行分段。学时写在文案里（如「2学时」），没写的会标成待填 —— 待填的补上学时就能一起入库。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("活动文案") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5,
                maxLines = 12
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { reparse() }, enabled = text.isNotBlank() && !busy) { Text("解析") }
                Button(
                    enabled = rows.any { it.ready } && !busy,
                    onClick = { doImport() }
                ) { Text(if (busy) "正在入库…" else "全部入库") }
            }

            if (note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall)
            }

            // ── 材料 ──
            Spacer(Modifier.height(12.dp))
            GdSection("证明材料")
            Text(
                "文件名里带活动名的（如「团日活动七一讲话1.jpg」）会自己挂上去；" +
                    "相册里叫 IMG_… 的，用每条右边的「＋截图」单独挂。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { batchPicker.launch("image/*") }
                ) { Text("选截图（可多张）") }
                if (uriByName.isNotEmpty()) {
                    Text(
                        "手上 " + uriByName.size + " 张",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
            }
            if (orphans.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "还没挂上的：" + orphans.joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // ── 预览 ──
            if (rows.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                GdSection("解析结果")
                Text(
                    "类别与学时都可以改：「无法确定」是打分拿不准，按你自己的判断选一个。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                rows.forEachIndexed { i, d ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (d.category == XsCategory.UNKNOWN)
                                MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                d.title.ifBlank { "（没认出名字）" } + " · " +
                                    (d.hours?.let { XsRule.hoursText(it) } ?: "学时待填"),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                d.category,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (d.category == XsCategory.UNKNOWN)
                                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            if (d.why.isNotBlank()) {
                                Text(
                                    d.why,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (d.materials.isNotEmpty()) {
                                Text(
                                    "材料 " + d.materials.size + " 张：" + d.materials.joinToString("、"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { catFor = i }) { Text("改类别") }
                                TextButton(onClick = {
                                    hoursFor = i
                                    hoursInput = d.hours?.let { XsRule.hoursText(it) } ?: ""
                                    hoursBad = ""
                                }) { Text("改学时") }
                                TextButton(onClick = {
                                    pickRow = i
                                    rowPicker.launch("image/*")
                                }) { Text("＋截图") }
                                if (d.materials.isNotEmpty()) {
                                    TextButton(onClick = {
                                        orphans = (orphans + d.materials).distinct()
                                        rows = rows.mapIndexed { k, x ->
                                            if (k == i) x.rematerials(emptyList()) else x
                                        }
                                    }) { Text("清掉材料") }
                                }
                            }
                        }
                    }
                }
            }

            // ── 入库之后 ──
            if (imported) {
                Spacer(Modifier.height(12.dp))
                GdSection("下一步")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(enabled = !busy, onClick = { exportXlsx() }) { Text("生成汇总表") }
                    OutlinedButton(enabled = !busy, onClick = { vm.nav.push(Route.Xueshi) }) {
                        Text("去学时页")
                    }
                }
                if (xlsxPath.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            val ok = XsShare.share(ctx, xlsxPath, XsShare.mimeOf(xlsxPath), "学时汇总表")
                            if (!ok) note = "没找到能接收文件的应用（或者那份文件已经不在原处了）"
                        }) { Text("分享出去") }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("导出到：", style = MaterialTheme.typography.bodySmall)
                    Text(
                        xlsxPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "截图落在 手机存储/Android/data/" + ctx.packageName + "/files/xueshi/img/ 下，按六大类分好文件夹。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "「无法确定」的条目也会入库，导出时会单独放一栏 —— 类别是打分判的，" +
                    "分数接近时会如实标不确定。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    // ── 改类别的弹窗 ──
    if (catFor in rows.indices) {
        val i = catFor
        AlertDialog(
            onDismissRequest = { catFor = -1 },
            title = { Text("这一条属于哪一类？") },
            text = {
                Column {
                    for (c in XsCategory.ALL + XsCategory.UNKNOWN) {
                        TextButton(onClick = {
                            rows = rows.mapIndexed { k, d -> if (k == i) d.recategory(c) else d }
                            catFor = -1
                            note = "第 " + (i + 1) + " 条改成「" + c + "」"
                            imported = false
                        }) { Text(c) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { catFor = -1 }) { Text("不改") } }
        )
    }

    // ── 改学时的弹窗 ──
    if (hoursFor in rows.indices) {
        val i = hoursFor
        AlertDialog(
            onDismissRequest = { hoursFor = -1 },
            title = { Text("这一条几学时？") },
            text = {
                Column {
                    OutlinedTextField(
                        value = hoursInput,
                        onValueChange = { hoursInput = it; hoursBad = "" },
                        label = { Text("学时（可以写 1.5）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (hoursBad.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(hoursBad, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = hoursInput.trim().toDoubleOrNull()
                    if (v == null || v <= 0.0) {
                        hoursBad = "填一个大于 0 的数字（可以是 1.5 这样的小数）"
                    } else {
                        rows = rows.mapIndexed { k, d -> if (k == i) d.rehours(v) else d }
                        hoursFor = -1
                        note = "第 " + (i + 1) + " 条改成 " + XsRule.hoursText(v) + " 学时"
                        imported = false
                    }
                }) { Text("改好") }
            },
            dismissButton = { TextButton(onClick = { hoursFor = -1 }) { Text("算了") } }
        )
    }
}
